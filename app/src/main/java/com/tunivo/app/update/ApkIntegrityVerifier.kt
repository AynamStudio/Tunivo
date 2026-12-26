package com.tunivo.app.update

import java.io.File
import java.io.IOException
import java.security.MessageDigest

enum class VerificationFailure(val userMessage: String) {
    UNREADABLE("The downloaded file could not be read."),
    SIZE_MISMATCH("The downloaded file does not have the announced size, so it was discarded."),
    CHECKSUM_MISMATCH("The downloaded file does not match the published checksum, so it was discarded."),
    NOT_AN_APK("The downloaded file is not a valid, correctly signed Android package."),
    WRONG_PACKAGE("The downloaded file is a different app, so it was discarded."),
    WRONG_VERSION_CODE("The downloaded file is not the release that was announced, so it was discarded."),
    WRONG_VERSION_NAME("The downloaded file's version does not match the announced release, so it was discarded."),
    NO_SIGNER("The downloaded file has no signing certificate, so it was discarded."),
    SIGNER_NOT_OFFICIAL("The downloaded file is not signed with the official Tunivo key, so it was discarded."),
    SIGNER_MISMATCH("The downloaded file is signed by a different key than the installed Tunivo, so it was discarded."),
}

sealed interface Verification {
    data class Verified(val info: ApkInfo) : Verification
    data class Rejected(val failure: VerificationFailure) : Verification
}

/**
 * Nothing reaches the package installer until every check here passes:
 *  1. the file has the announced size and its SHA-256 equals the backend's checksum;
 *  2. the package manager can parse it and verify its signature;
 *  3. package id, version code and version name are the announced release for this app;
 *  4. the signing certificate equals the installed app's certificate and, when the build supplies it, the pinned
 *     official production certificate. A checksum alone is never treated as proof of authenticity.
 */
class ApkIntegrityVerifier(private val inspector: PackageInspector, private val config: UpdateConfig) {

    fun verify(file: File, expected: UpdateManifest): Verification {
        if (file.isFile && expected.fileSize > 0 && file.length() != expected.fileSize) return Verification.Rejected(VerificationFailure.SIZE_MISMATCH)
        val actual = try {
            sha256(file)
        } catch (_: IOException) {
            return Verification.Rejected(VerificationFailure.UNREADABLE)
        }
        if (!actual.equals(expected.sha256, ignoreCase = true)) return Verification.Rejected(VerificationFailure.CHECKSUM_MISMATCH)

        val info = inspector.inspectArchive(file) ?: return Verification.Rejected(VerificationFailure.NOT_AN_APK)
        if (info.packageName != inspector.packageName) return Verification.Rejected(VerificationFailure.WRONG_PACKAGE)
        if (info.versionCode != expected.latestVersionCode) return Verification.Rejected(VerificationFailure.WRONG_VERSION_CODE)
        if (info.versionName != expected.latestVersion) return Verification.Rejected(VerificationFailure.WRONG_VERSION_NAME)
        if (info.signerSha256.isEmpty()) return Verification.Rejected(VerificationFailure.NO_SIGNER)
        if (config.officialCertSha256.isNotEmpty() && !config.officialCertSha256.containsAll(info.signerSha256)) {
            return Verification.Rejected(VerificationFailure.SIGNER_NOT_OFFICIAL)
        }
        if (info.signerSha256 != inspector.installedSigners()) return Verification.Rejected(VerificationFailure.SIGNER_MISMATCH)
        return Verification.Verified(info)
    }

    companion object {
        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
