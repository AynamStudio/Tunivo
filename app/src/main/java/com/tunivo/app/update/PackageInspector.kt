package com.tunivo.app.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.security.MessageDigest

/** What the package manager reports about an APK file. */
data class ApkInfo(val packageName: String, val versionCode: Long, val versionName: String?, val signerSha256: Set<String>)

/** Reads real package facts from Android. Kept behind an interface so the checks that use it can be tested. */
interface PackageInspector {
    val packageName: String
    fun installedVersionCode(): Long
    fun installedVersionName(): String
    fun installedSigners(): Set<String>

    /** Null when the file is not a parseable package or its signature does not verify. */
    fun inspectArchive(file: File): ApkInfo?
}

class AndroidPackageInspector(private val context: Context) : PackageInspector {
    override val packageName: String get() = context.packageName

    override fun installedVersionCode(): Long = installed()?.let(PackageInfoCompat::getLongVersionCode) ?: 0L

    override fun installedVersionName(): String = installed()?.versionName.orEmpty()

    override fun installedSigners(): Set<String> = installed()?.let(::signers).orEmpty()

    override fun inspectArchive(file: File): ApkInfo? {
        val info = runCatching { context.packageManager.getPackageArchiveInfo(file.absolutePath, SIGNING_FLAGS) }.getOrNull() ?: return null
        return ApkInfo(info.packageName.orEmpty(), PackageInfoCompat.getLongVersionCode(info), info.versionName, signers(info))
    }

    private fun installed(): PackageInfo? =
        runCatching { context.packageManager.getPackageInfo(context.packageName, SIGNING_FLAGS) }.getOrNull()

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String> {
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.map { it.toByteArray() }.orEmpty()
        } else {
            info.signatures?.map { it.toByteArray() }.orEmpty()
        }
        return raw.map(::sha256Hex).toSet()
    }

    private companion object {
        @Suppress("DEPRECATION")
        val SIGNING_FLAGS = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    }
}

fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
