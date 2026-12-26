package com.tunivo.app.update

/**
 * Fetches the backend policy and applies it to the gate. The rules that matter:
 *  - a failed, malformed, rate-limited or unreachable check changes nothing, so an optional update can never become
 *    a lock and an existing lock can never be lifted by the network being down;
 *  - only a valid response can activate a lock, and only a real install (see [UpdatePolicyGate]) can end one;
 *  - a response with no release, or an optional one, never touches a stored mandatory lock.
 */
class UpdateChecker(
    private val repository: UpdateRepository,
    private val prefs: UpdatePreferences,
    private val gate: UpdatePolicyGate,
    private val inspector: PackageInspector,
    private val config: UpdateConfig,
    private val now: () -> Long = System::currentTimeMillis,
) {
    suspend fun check(): UpdateResult {
        prefs.lastCheckAttemptAt = now()
        val installed = inspector.installedVersionCode()
        val name = inspector.installedVersionName()
        val key = "$installed|$name|${config.channel}"
        val cached = prefs.cachedCheck(key)
        val request = UpdateCheckRequest(installed, name, config.channel, prefs.installId(), cached?.first)
        return when (val fetched = repository.fetchManifest(request)) {
            is UpdateRepository.Fetched.Failed -> UpdateResult.Failed(fetched.reason, fetched.detail)
            UpdateRepository.Fetched.NotModified -> {
                val body = cached?.second ?: return UpdateResult.Failed(CheckFailure.INVALID_RESPONSE, "304 without a cached answer")
                prefs.lastSuccessfulCheckAt = now()
                applyParsed(installed, UpdateManifest.parse(body, config))
            }
            is UpdateRepository.Fetched.Release -> {
                prefs.lastSuccessfulCheckAt = now()
                prefs.saveCachedCheck(key, fetched.etag, fetched.body)
                apply(installed, fetched.manifest)
            }
            is UpdateRepository.Fetched.NoRelease -> {
                prefs.lastSuccessfulCheckAt = now()
                prefs.saveCachedCheck(key, fetched.etag, fetched.body)
                prefs.knownRelease = null
                UpdateResult.UpToDate
            }
        }
    }

    private fun applyParsed(installed: Long, parsed: UpdateManifest.Parsed): UpdateResult = when (parsed) {
        is UpdateManifest.Parsed.Release -> apply(installed, parsed.manifest)
        is UpdateManifest.Parsed.NoRelease -> { prefs.knownRelease = null; UpdateResult.UpToDate }
        is UpdateManifest.Parsed.Invalid -> UpdateResult.Failed(CheckFailure.INVALID_RESPONSE, parsed.reason)
    }

    /** Public for tests: applies an already validated manifest. */
    fun apply(installed: Long, manifest: UpdateManifest): UpdateResult =
        when (UpdatePolicy.evaluate(installed, manifest)) {
            is PolicyDecision.Mandatory -> {
                prefs.knownRelease = manifest
                UpdateResult.MandatoryRequired(manifest, newlyLocked = gate.activate(manifest))
            }
            is PolicyDecision.Optional -> {
                prefs.knownRelease = manifest
                UpdateResult.OptionalAvailable(manifest)
            }
            PolicyDecision.UpToDate -> {
                prefs.knownRelease = null
                UpdateResult.UpToDate
            }
        }
}
