package com.tunivo.app.about

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.tunivo.app.BuildConfig

/**
 * Feedback and bug reports are drafted on the phone and handed to an app the person picks. TUNIVO has no
 * feedback server and no built-in address; a recipient is pre-filled only if the build was configured with one.
 */
object Feedback {
    enum class Kind(val subject: String, val template: String) {
        FEEDBACK("TUNIVO feedback", "What do you love, or what should we improve?\n\n\n"),
        BUG(
            "TUNIVO bug report",
            "What happened?\n\n\nWhat did you expect to happen?\n\n\nHow can it be repeated?\n1. \n2. \n3. \n\n",
        ),
    }

    fun deviceDetails(): String = buildString {
        appendLine("--- Details added by TUNIVO ---")
        appendLine("TUNIVO ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        append("Phone ${Build.MANUFACTURER} ${Build.MODEL}")
    }

    fun body(kind: Kind): String = kind.template + deviceDetails()

    /** Intent for the real compose action. With a configured address it is a mailto; otherwise a share sheet. */
    fun intent(kind: Kind, recipient: String = BuildConfig.FEEDBACK_EMAIL): Intent {
        val subject = kind.subject + " " + BuildConfig.VERSION_NAME
        return if (recipient.isNotBlank()) {
            Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
                putExtra(Intent.EXTRA_EMAIL, arrayOf(recipient))
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, body(kind))
            }
        } else {
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, subject)
                    putExtra(Intent.EXTRA_TEXT, body(kind))
                },
                if (kind == Kind.BUG) "Report a bug with" else "Send feedback with",
            )
        }
    }

    /** Returns false when the phone has nothing that can handle the message, so the UI can say so honestly. */
    fun launch(context: Context, kind: Kind): Boolean = try {
        context.startActivity(intent(kind).apply { if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
        true
    } catch (_: android.content.ActivityNotFoundException) {
        false
    }
}
