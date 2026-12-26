package com.tunivo.app.about

import android.content.Intent
import com.tunivo.app.BuildConfig
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FeedbackTest {
    @Test fun `no address is invented when none is configured`() {
        assertEquals("", BuildConfig.FEEDBACK_EMAIL)
        val chooser = Feedback.intent(Feedback.Kind.FEEDBACK, recipient = "")
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("text/plain", send.type)
        assertTrue(send.getStringExtra(Intent.EXTRA_SUBJECT)!!.startsWith("TUNIVO feedback"))
        assertTrue(send.getStringExtra(Intent.EXTRA_TEXT)!!.contains("TUNIVO ${BuildConfig.VERSION_NAME}"))
    }

    @Test fun `a configured address becomes a prefilled mail draft`() {
        val intent = Feedback.intent(Feedback.Kind.BUG, recipient = "support@example.test")
        assertEquals(Intent.ACTION_SENDTO, intent.action)
        assertEquals("mailto", intent.data!!.scheme)
        assertArrayEquals(arrayOf("support@example.test"), intent.getStringArrayExtra(Intent.EXTRA_EMAIL))
        assertTrue(intent.getStringExtra(Intent.EXTRA_SUBJECT)!!.startsWith("TUNIVO bug report"))
    }

    @Test fun `the message states what was added and nothing more`() {
        val body = Feedback.body(Feedback.Kind.BUG)
        assertTrue(body.contains("Android "))
        assertTrue(body.contains("Phone "))
        assertTrue(body.contains("What happened?"))
        assertTrue(!body.contains("@"))
    }

    @Test fun `launch reports failure when nothing can handle the message`() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        org.robolectric.Shadows.shadowOf(app).checkActivities(true)
        assertEquals(false, Feedback.launch(app, Feedback.Kind.FEEDBACK))
    }
}
