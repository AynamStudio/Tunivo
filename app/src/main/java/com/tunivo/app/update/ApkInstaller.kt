package com.tunivo.app.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import java.io.File

sealed interface InstallStatus {
    data object Succeeded : InstallStatus
    data object Cancelled : InstallStatus
    data class Failed(val message: String) : InstallStatus
}

/** Starting an installation is separate from the platform so the update flow can be tested without a device. */
interface InstallerPort {
    fun canInstall(): Boolean
    fun permissionIntent(): Intent
    /** Hands a verified file to Android's own installer. The user confirms; nothing is installed silently. */
    fun install(file: File)
}

/**
 * Uses Android's PackageInstaller session API and its confirmation screen. No root, no hidden API, no silent
 * install: Android always asks the person, and tells this app the result through [InstallResultReceiver].
 */
class ApkInstaller(private val context: Context) : InstallerPort {
    override fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    override fun permissionIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    override fun install(file: File) {
        val installer = context.packageManager.packageInstaller
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                file.inputStream().use { input -> session.openWrite("tunivo-update.apk", 0, file.length()).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                } }
                val callback = Intent(context, InstallResultReceiver::class.java).setPackage(context.packageName)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                session.commit(PendingIntent.getBroadcast(context, id, callback, flags).intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }
}

/** Receives the installer's progress. A confirmation request is shown to the person; the outcome goes to the manager. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as? com.tunivo.app.TunivoApplication)?.container ?: return
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                if (confirm != null) {
                    runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        .onFailure { container.updateManager.onInstallStatus(InstallStatus.Failed("Android could not show the install confirmation.")) }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> container.updateManager.onInstallStatus(InstallStatus.Succeeded)
            PackageInstaller.STATUS_FAILURE_ABORTED -> container.updateManager.onInstallStatus(InstallStatus.Cancelled)
            else -> container.updateManager.onInstallStatus(
                InstallStatus.Failed(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.take(160) ?: "Android could not install the update (code $status)."),
            )
        }
    }
}
