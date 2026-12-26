package com.tunivo.app.update

import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class UpdateErrorKind { OFFLINE, SERVER, INSUFFICIENT_STORAGE, VERIFICATION, INSTALL_FAILED, INSTALL_CANCELLED, UNTRUSTED_URL, OTHER }

data class UpdateError(val kind: UpdateErrorKind, val message: String)

sealed interface UpdatePhase {
    data object Idle : UpdatePhase
    data class Downloading(val bytes: Long, val total: Long) : UpdatePhase
    data object Verifying : UpdatePhase
    data object AwaitingInstallPermission : UpdatePhase
    data object AwaitingInstaller : UpdatePhase
    data class Failed(val error: UpdateError) : UpdatePhase
}

data class UpdateUiState(
    val phase: UpdatePhase = UpdatePhase.Idle,
    val checking: Boolean = false,
    /** An optional release the person should be offered now (not dismissed recently). */
    val optionalPrompt: UpdateManifest? = null,
    /** The newest release newer than the installed app, optional or mandatory. */
    val knownRelease: UpdateManifest? = null,
    val lastResult: UpdateResult? = null,
    val lastSuccessfulCheckAt: Long = 0L,
)

/**
 * Orchestrates checking, downloading, verifying and installing. It owns no enforcement itself: the lock lives in
 * [UpdatePolicyGate]. The one thing it must never do is unlock the app because the installer was opened; the lock
 * ends only through the gate, when the real installed version code satisfies it.
 */
class UpdateManager(
    private val prefs: UpdatePreferences,
    private val gate: UpdatePolicyGate,
    private val checker: UpdateChecker,
    private val analytics: UpdateAnalytics,
    private val downloader: UpdateDownloader,
    private val verifier: ApkIntegrityVerifier,
    private val installer: InstallerPort,
    private val notifier: UpdateNotifier,
    private val registrar: DeviceRegistrar,
    private val inspector: PackageInspector,
    private val scope: CoroutineScope,
    private val isUiVisible: () -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _ui = MutableStateFlow(UpdateUiState(knownRelease = prefs.knownRelease, lastSuccessfulCheckAt = prefs.lastSuccessfulCheckAt))
    val ui: StateFlow<UpdateUiState> = _ui.asStateFlow()

    private val checkLock = Mutex()
    private var launchChecked = false
    private var job: Job? = null
    private var target: UpdateManifest? = null

    // ---- checking -----------------------------------------------------------------------------------

    /** Runs a check unless a cooldown says it is too soon. Returns null when skipped. */
    suspend fun check(trigger: CheckTrigger): UpdateResult? {
        if (!shouldCheck(trigger)) return null
        return checkLock.withLock {
            _ui.update { it.copy(checking = true) }
            val result = try {
                checker.check()
            } finally {
                _ui.update { it.copy(checking = false) }
            }
            afterCheck(trigger, result)
            result
        }
    }

    private fun shouldCheck(trigger: CheckTrigger): Boolean {
        val since = now() - prefs.lastCheckAttemptAt
        return when (trigger) {
            CheckTrigger.LAUNCH -> if (!launchChecked) { launchChecked = true; true } else since >= FOREGROUND_COOLDOWN_MS
            CheckTrigger.FOREGROUND -> since >= (if (gate.isLocked) LOCKED_COOLDOWN_MS else FOREGROUND_COOLDOWN_MS)
            else -> true
        }
    }

    private fun afterCheck(trigger: CheckTrigger, result: UpdateResult) {
        val target = when (result) {
            is UpdateResult.OptionalAvailable -> result.manifest
            is UpdateResult.MandatoryRequired -> result.manifest
            else -> null
        }
        analytics.track(UpdateEvent.UPDATE_CHECK, target, failure = (result as? UpdateResult.Failed)?.let { checkFailureCode(it.reason) })
        _ui.update { it.copy(lastResult = result, knownRelease = prefs.knownRelease, lastSuccessfulCheckAt = prefs.lastSuccessfulCheckAt) }
        when (result) {
            is UpdateResult.Failed -> Unit
            is UpdateResult.UpToDate -> _ui.update { it.copy(optionalPrompt = null) }
            is UpdateResult.OptionalAvailable -> {
                val show = trigger == CheckTrigger.MANUAL || trigger == CheckTrigger.PUSH || !prefs.isDismissed(result.manifest.latestVersionCode, now())
                _ui.update { it.copy(optionalPrompt = if (show) result.manifest else null) }
                if (!isUiVisible()) notifyOnce("O:${result.manifest.latestVersionCode}", prefs.notificationsEnabled) { notifier.optional(result.manifest) }
            }
            is UpdateResult.MandatoryRequired -> {
                _ui.update { it.copy(optionalPrompt = null) }
                if (!isUiVisible()) notifyOnce("M:${result.manifest.latestVersionCode}:${result.manifest.policyRevision}", true) { notifier.mandatory(result.manifest) }
            }
        }
        scope.launch { analytics.flush(); runCatching { registrar.registerIfNeeded() } }
    }

    private fun checkFailureCode(reason: CheckFailure) = when (reason) {
        CheckFailure.OFFLINE, CheckFailure.TIMEOUT -> FailureCode.NETWORK_ERROR
        CheckFailure.SERVER, CheckFailure.RATE_LIMITED -> FailureCode.HTTP_ERROR
        CheckFailure.INVALID_RESPONSE, CheckFailure.DISABLED -> FailureCode.UNKNOWN
    }

    private fun notifyOnce(key: String, allowed: Boolean, send: () -> Unit) {
        if (!allowed || prefs.lastNotifiedKey == key) return
        prefs.lastNotifiedKey = key
        send()
    }

    // ---- lifecycle ----------------------------------------------------------------------------------

    /** Called whenever the app comes to the front (including cold start). */
    fun onForeground(cold: Boolean) {
        reconcileInstall()
        if (phaseIs<UpdatePhase.AwaitingInstallPermission>() && installer.canInstall()) continueAfterPermission()
        scope.launch { check(if (cold) CheckTrigger.LAUNCH else CheckTrigger.FOREGROUND) }
    }

    /**
     * Compares what Android says is installed with what was stored. Success is recorded only now, when the
     * updated app is running and has read its own version, never when the installer was merely opened.
     */
    fun reconcileInstall() {
        val installed = inspector.installedVersionCode()
        val pending = prefs.pendingInstallVersionCode
        if (pending > 0 && installed >= pending) {
            val confirmed = listOfNotNull(prefs.knownRelease, prefs.lock()?.manifest).firstOrNull { it.latestVersionCode == pending }
            analytics.track(UpdateEvent.UPDATE_CONFIRMED, confirmed)
            prefs.pendingInstallVersionCode = 0
            _ui.update { it.copy(phase = UpdatePhase.Idle) }
            runCatching { downloader.cleanup(installed, null) }
        } else if (pending > 0 && !phaseIs<UpdatePhase.AwaitingInstaller>()) {
            prefs.pendingInstallVersionCode = 0
        }
        val outcome = gate.reevaluate()
        if (outcome is UpdatePolicyGate.Reevaluation.SatisfiedByInstall) {
            _ui.update { it.copy(phase = UpdatePhase.Idle, knownRelease = prefs.knownRelease) }
        }
        if (installed >= (prefs.knownRelease?.latestVersionCode ?: Long.MAX_VALUE)) prefs.knownRelease = null
        _ui.update { it.copy(knownRelease = prefs.knownRelease) }
    }

    // ---- update flow --------------------------------------------------------------------------------

    /** Start (or retry) the download-verify-install flow for the locked release, or the optional one on offer. */
    fun startUpdate() {
        val lock = (gate.state.value as? GateState.Locked)?.lock
        val known = _ui.value.knownRelease
        // A newer published release that still satisfies the lock is installed in preference to the locked one, so the
        // lock can be cleared even if the originally locked build was withdrawn. The lock itself is never altered here.
        val satisfiesLock = lock != null && known != null &&
            known.latestVersionCode >= lock.requiredVersionCode && known.policyRevision >= lock.policyRevision
        val manifest = if (satisfiesLock) known else lock?.manifest ?: known ?: return
        if (job?.isActive == true) return
        target = manifest
        analytics.track(UpdateEvent.UPDATE_BUTTON_CLICKED, manifest)
        job = scope.launch { runUpdate(manifest) }
    }

    /** Called when the person returns from Android's "install unknown apps" screen. */
    fun continueAfterPermission() {
        val manifest = target ?: return startUpdate()
        if (job?.isActive == true) return
        job = scope.launch {
            val file = downloader.targetFile(manifest)
            if (file.isFile) verifyAndInstall(file, manifest) else runUpdate(manifest)
        }
    }

    fun permissionIntent() = installer.permissionIntent()

    private suspend fun runUpdate(manifest: UpdateManifest) {
        setPhase(UpdatePhase.Downloading(0, manifest.fileSize))
        analytics.track(UpdateEvent.APK_DOWNLOAD_STARTED, manifest, downloadedBytes = 0, totalBytes = manifest.fileSize)
        when (val result = downloader.download(manifest) { done, total -> setPhase(UpdatePhase.Downloading(done, total)) }) {
            is DownloadResult.Failed -> {
                analytics.track(UpdateEvent.DOWNLOAD_FAILED, manifest, failure = downloadFailureCode(result.kind))
                setPhase(UpdatePhase.Failed(downloadError(result)))
            }
            is DownloadResult.Done -> {
                analytics.track(UpdateEvent.APK_DOWNLOAD_COMPLETED, manifest, downloadedBytes = result.file.length(), totalBytes = manifest.fileSize)
                verifyAndInstall(result.file, manifest)
            }
        }
    }

    private suspend fun verifyAndInstall(file: File, manifest: UpdateManifest) {
        setPhase(UpdatePhase.Verifying)
        when (val v = withContext(Dispatchers.IO) { verifier.verify(file, manifest) }) {
            is Verification.Rejected -> {
                file.delete()
                trackVerificationFailure(manifest, v.failure)
                setPhase(UpdatePhase.Failed(UpdateError(UpdateErrorKind.VERIFICATION, v.failure.userMessage)))
                return
            }
            is Verification.Verified -> Unit
        }
        if (!installer.canInstall()) {
            analytics.track(UpdateEvent.INSTALL_FAILED, manifest, failure = FailureCode.INSTALLER_PERMISSION_REQUIRED)
            setPhase(UpdatePhase.AwaitingInstallPermission)
            return
        }
        prefs.pendingInstallVersionCode = manifest.latestVersionCode
        analytics.track(UpdateEvent.INSTALLER_LAUNCHED, manifest)
        setPhase(UpdatePhase.AwaitingInstaller)
        try {
            withContext(Dispatchers.IO) { installer.install(file) }
        } catch (e: Exception) {
            prefs.pendingInstallVersionCode = 0
            analytics.track(UpdateEvent.INSTALL_FAILED, manifest, failure = FailureCode.INSTALL_FAILED)
            setPhase(UpdatePhase.Failed(UpdateError(UpdateErrorKind.INSTALL_FAILED, "Android could not start the installer. Try again.")))
        }
    }

    /** The installer's verdict, delivered by [InstallResultReceiver]. */
    fun onInstallStatus(status: InstallStatus) {
        when (status) {
            InstallStatus.Succeeded -> reconcileInstall()
            InstallStatus.Cancelled -> {
                prefs.pendingInstallVersionCode = 0
                analytics.track(UpdateEvent.INSTALLER_CANCELLED, target, failure = FailureCode.INSTALLER_CANCELLED)
                setPhase(
                    if (gate.isLocked) UpdatePhase.Failed(UpdateError(UpdateErrorKind.INSTALL_CANCELLED, "The installation was cancelled. Tunivo cannot be used until the update is installed."))
                    else UpdatePhase.Idle,
                )
            }
            is InstallStatus.Failed -> {
                prefs.pendingInstallVersionCode = 0
                analytics.track(UpdateEvent.INSTALL_FAILED, target, failure = FailureCode.INSTALL_FAILED)
                setPhase(UpdatePhase.Failed(UpdateError(UpdateErrorKind.INSTALL_FAILED, status.message)))
            }
        }
    }

    // ---- optional prompt ----------------------------------------------------------------------------

    fun optionalPromptShown(manifest: UpdateManifest) = analytics.track(UpdateEvent.PROMPT_IMPRESSION, manifest)

    fun dismissOptional() {
        val manifest = _ui.value.optionalPrompt ?: return
        prefs.dismissOptional(manifest.latestVersionCode, now())
        _ui.update { it.copy(optionalPrompt = null, phase = if (it.phase is UpdatePhase.Failed) UpdatePhase.Idle else it.phase) }
    }

    /** Settings: bring the offer back even if it was dismissed earlier. */
    fun showOptionalPrompt() {
        val release = _ui.value.knownRelease ?: return
        if (!gate.isLocked) _ui.update { it.copy(optionalPrompt = release) }
    }

    fun clearError() {
        if (phaseIs<UpdatePhase.Failed>() && !gate.isLocked) setPhase(UpdatePhase.Idle)
    }

    // ---- push and registration ----------------------------------------------------------------------

    /** The person tapped an update notification (action TUNIVO_OPEN_UPDATE): ask the backend and show the answer. */
    fun onOpenUpdateRequested() {
        scope.launch { check(CheckTrigger.PUSH) }
    }

    suspend fun onPush(message: PushMessage) {
        if (message.requiresPolicyCheck) {
            check(CheckTrigger.PUSH)
        } else if (prefs.notificationsEnabled) {
            val title = message.title ?: return
            notifier.announcement(title, message.message.orEmpty())
        }
    }

    fun onNewPushToken(token: String) {
        prefs.pushToken = token
        scope.launch { runCatching { registrar.registerIfNeeded() } }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        prefs.notificationsEnabled = enabled
        scope.launch { runCatching { registrar.registerIfNeeded() } }
    }

    val notificationsEnabled: Boolean get() = prefs.notificationsEnabled

    // ---- helpers ------------------------------------------------------------------------------------

    private fun setPhase(phase: UpdatePhase) = _ui.update { it.copy(phase = phase) }

    private inline fun <reified T : UpdatePhase> phaseIs() = _ui.value.phase is T

    private fun downloadFailureCode(kind: DownloadResult.Kind) = when (kind) {
        DownloadResult.Kind.OFFLINE -> FailureCode.NETWORK_ERROR
        DownloadResult.Kind.SERVER -> FailureCode.HTTP_ERROR
        DownloadResult.Kind.INSUFFICIENT_STORAGE -> FailureCode.INSUFFICIENT_STORAGE
        DownloadResult.Kind.IO -> FailureCode.DOWNLOAD_INTERRUPTED
        DownloadResult.Kind.SIZE_MISMATCH -> FailureCode.CHECKSUM_MISMATCH
        DownloadResult.Kind.UNTRUSTED_URL -> FailureCode.UNKNOWN
    }

    private fun trackVerificationFailure(manifest: UpdateManifest, failure: VerificationFailure) {
        val (event, code) = when (failure) {
            VerificationFailure.CHECKSUM_MISMATCH, VerificationFailure.SIZE_MISMATCH -> UpdateEvent.CHECKSUM_FAILED to FailureCode.CHECKSUM_MISMATCH
            VerificationFailure.NO_SIGNER, VerificationFailure.SIGNER_NOT_OFFICIAL, VerificationFailure.SIGNER_MISMATCH -> UpdateEvent.SIGNATURE_FAILED to FailureCode.SIGNATURE_MISMATCH
            VerificationFailure.WRONG_PACKAGE, VerificationFailure.WRONG_VERSION_CODE, VerificationFailure.WRONG_VERSION_NAME -> UpdateEvent.PACKAGE_MISMATCH to FailureCode.PACKAGE_MISMATCH
            VerificationFailure.UNREADABLE, VerificationFailure.NOT_AN_APK -> UpdateEvent.SIGNATURE_FAILED to FailureCode.SIGNATURE_MISMATCH
        }
        analytics.track(event, manifest, failure = code)
    }

    private fun downloadError(f: DownloadResult.Failed): UpdateError = when (f.kind) {
        DownloadResult.Kind.OFFLINE -> UpdateError(UpdateErrorKind.OFFLINE, "An internet connection is required to download the update. Connect and try again.")
        DownloadResult.Kind.SERVER -> UpdateError(UpdateErrorKind.SERVER, "The update server did not return the file (${f.detail ?: "error"}). Try again shortly.")
        DownloadResult.Kind.INSUFFICIENT_STORAGE -> UpdateError(UpdateErrorKind.INSUFFICIENT_STORAGE, "There is not enough free storage to download the update. Free some space and try again.")
        DownloadResult.Kind.UNTRUSTED_URL -> UpdateError(UpdateErrorKind.UNTRUSTED_URL, "The update address is not an official Tunivo address, so nothing was downloaded.")
        DownloadResult.Kind.SIZE_MISMATCH -> UpdateError(UpdateErrorKind.VERIFICATION, "The file offered does not have the announced size, so it was not downloaded.")
        DownloadResult.Kind.IO -> UpdateError(UpdateErrorKind.OTHER, "The download was interrupted. Retry to continue.")
    }

    companion object {
        const val FOREGROUND_COOLDOWN_MS = 15 * 60 * 1000L
        const val LOCKED_COOLDOWN_MS = 60 * 1000L
    }
}
