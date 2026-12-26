package com.tunivo.app.update

import android.content.Context
import android.content.Intent
import java.io.File
import org.json.JSONObject

/** Test-only builders and fakes. Nothing here is a production release, URL or checksum. */
object Fixtures {
    const val HOST = "updates.test.invalid"
    val config = UpdateConfig(
        baseUrl = "https://$HOST",
        trustedHosts = setOf(HOST),
        allowCleartext = false,
        officialCertSha256 = emptySet(),
        channel = "stable",
    )
    const val NOW = 1_800_000_000_000L
    const val SHA = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

    const val POLICY_ID = "7b0d4f3e-2c1a-4e55-9a67-3d2f1c0b9a88"

    fun releaseId(latest: Long) = "00000000-0000-4000-8000-%012d".format(latest)

    fun manifest(
        latest: Long = 10,
        minimum: Long = 1,
        mandatory: Boolean = false,
        name: String = "9.9.$latest",
        url: String? = null,
        sha: String = SHA,
        size: Long = 1000,
        revision: Long = 1,
    ) = UpdateManifest(
        policyId = POLICY_ID, policyRevision = revision, channel = "stable", checkedAt = "2026-01-01T00:00:00Z",
        latestVersion = name, latestVersionCode = latest, minimumSupportedVersionCode = minimum, updateAvailable = true,
        mandatory = mandatory, requiredVersionCode = if (mandatory) latest else null,
        mandatoryReason = if (mandatory) "release_mandatory" else null, releaseId = releaseId(latest),
        releaseTitle = "Test release", releaseNotes = listOf("First note", "Second note"),
        apkUrl = url ?: "https://$HOST/api/v1/android/releases/${releaseId(latest)}/download", sha256 = sha, fileSize = size,
        publishedAt = "2026-01-01T00:00:00Z",
    )

    fun prefs(context: Context, name: String = "test_update_${System.nanoTime()}", with: UpdateConfig = config) =
        UpdatePreferences(context.getSharedPreferences(name, Context.MODE_PRIVATE), with)
}

class FakeInspector(
    var code: Long = 5,
    var name: String = "0.5.0",
    var installedSigners: Set<String> = setOf("aa"),
    var archive: ApkInfo? = null,
) : PackageInspector {
    override val packageName = "com.tunivo.app"
    override fun installedVersionCode() = code
    override fun installedVersionName() = name
    override fun installedSigners() = installedSigners
    override fun inspectArchive(file: File) = archive
}

class FakeApi : UpdateApiService {
    var checkResult: ApiResult = ApiResult.Failure(CheckFailure.OFFLINE)
    var checks = 0
    var lastRequest: UpdateCheckRequest? = null
    val registrations = mutableListOf<Pair<String, JSONObject>>()
    var registerResult: ApiResult = ApiResult.Ok("""{"success":true,"installationId":"%ID%","registered":true,"serverTime":"2026-01-01T00:00:00Z","nextHeartbeatAfterSeconds":86400}""")
    val events: MutableList<JSONObject> = java.util.Collections.synchronizedList(mutableListOf<JSONObject>())
    var eventsOk = true
    override fun checkForUpdate(request: UpdateCheckRequest): ApiResult { checks++; lastRequest = request; return checkResult }
    override fun registerInstallation(installationId: String, body: JSONObject): ApiResult {
        registrations += installationId to body
        val r = registerResult
        return if (r is ApiResult.Ok) ApiResult.Ok(r.body.replace("%ID%", installationId)) else r
    }
    override fun sendEvents(body: JSONObject): ApiResult {
        if (!eventsOk) return ApiResult.Failure(CheckFailure.OFFLINE)
        val arr = body.getJSONArray("events")
        for (i in 0 until arr.length()) events += arr.getJSONObject(i)
        return ApiResult.Ok("""{"success":true,"acceptedCount":${arr.length()},"duplicateCount":0,"rejectedCount":0,"serverTime":"2026-01-01T00:00:00Z"}""")
    }
}

class FakeInstaller(var allowed: Boolean = true) : InstallerPort {
    val installed = mutableListOf<File>()
    override fun canInstall() = allowed
    override fun permissionIntent() = Intent("fake.permission")
    override fun install(file: File) { installed += file }
}

class FakeNotifier : UpdateNotifier {
    val mandatory = mutableListOf<UpdateManifest>()
    val optional = mutableListOf<UpdateManifest>()
    val announcements = mutableListOf<String>()
    override fun mandatory(manifest: UpdateManifest) { mandatory += manifest }
    override fun optional(manifest: UpdateManifest) { optional += manifest }
    override fun announcement(title: String, text: String) { announcements += title }
}

fun responseJson(m: UpdateManifest): String = m.toJson().toString()

fun noReleaseJson(revision: Long = 0): String =
    """{"success":true,"contractVersion":"1.0.0","policyId":null,"policyRevision":$revision,"channel":"stable","checkedAt":"2026-01-01T00:00:00Z","latestVersion":null,"latestVersionCode":null,"minimumSupportedVersionCode":null,"updateAvailable":false,"mandatory":false,"requiredVersionCode":null,"mandatoryReason":null,"releaseId":null,"releaseTitle":null,"releaseNotes":[],"apkUrl":null,"sha256":null,"fileSize":null,"publishedAt":null}"""
