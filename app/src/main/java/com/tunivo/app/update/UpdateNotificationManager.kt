package com.tunivo.app.update

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.tunivo.app.MainActivity
import com.tunivo.app.R
import com.tunivo.app.notifications.NotificationChannels

/** What the update system can tell the person while the app is not in front. */
interface UpdateNotifier {
    fun mandatory(manifest: UpdateManifest)
    fun optional(manifest: UpdateManifest)
    fun announcement(title: String, text: String)
}

class UpdateNotificationManager(private val context: Context) : UpdateNotifier {
    override fun mandatory(manifest: UpdateManifest) =
        post(ID_MANDATORY, "Tunivo update required", "Version ${manifest.latestVersion} is needed to keep using Tunivo. Tap to update.")

    override fun optional(manifest: UpdateManifest) =
        post(ID_OPTIONAL, "A new version of Tunivo is here", "Version ${manifest.latestVersion} is ready to install.")

    override fun announcement(title: String, text: String) = post(ID_ANNOUNCE, title, text)

    @SuppressLint("MissingPermission")
    private fun post(id: Int, title: String, text: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        NotificationChannels.ensure(context)
        val open = PendingIntent.getActivity(
            context, id,
            Intent(context, MainActivity::class.java).setAction(PushMessage.OPEN_UPDATE_ACTION).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, NotificationChannels.UPDATES)
            .setSmallIcon(R.drawable.ic_stat_update)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching { manager.notify(id, notification) }
    }

    fun clear() {
        NotificationManagerCompat.from(context).apply { cancel(ID_MANDATORY); cancel(ID_OPTIONAL) }
    }

    private companion object {
        const val ID_MANDATORY = 7101
        const val ID_OPTIONAL = 7102
        const val ID_ANNOUNCE = 7103
    }
}
