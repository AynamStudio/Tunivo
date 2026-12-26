package com.tunivo.app.about

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

object ExternalLinks {
    fun viewIntent(url: String): Intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)

    /**
     * Opens [url] with whatever app the phone offers for web links. When none exists the link is copied
     * instead and the person is told, so the tap never fails silently. Returns true if an app was launched.
     */
    fun open(context: Context, url: String): Boolean {
        val intent = viewIntent(url).apply { if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            copyToClipboard(context, url)
            Toast.makeText(context, "No app can open this link here. It was copied instead.", Toast.LENGTH_LONG).show()
            false
        } catch (_: SecurityException) {
            copyToClipboard(context, url)
            Toast.makeText(context, "This link could not be opened. It was copied instead.", Toast.LENGTH_LONG).show()
            false
        }
    }

    private fun copyToClipboard(context: Context, url: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText("TUNIVO link", url))
    }
}
