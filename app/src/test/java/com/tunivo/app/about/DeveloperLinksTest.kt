package com.tunivo.app.about

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class DeveloperLinksTest {
    @Test fun `developer links are exactly the four official profiles`() {
        assertEquals(
            listOf(
                "https://www.instagram.com/amp.hitter",
                "https://www.youtube.com/@devanshlags",
                "https://x.com/amphitter",
                "https://github.com/amphitter",
            ),
            DeveloperLinks.socials.map { it.url },
        )
        assertEquals(listOf("Instagram", "YouTube", "X", "GitHub"), DeveloperLinks.socials.map { it.label })
    }

    @Test fun `credit strings and site addresses are exact`() {
        assertEquals("Created with love by Amphitter", DeveloperLinks.MADE_WITH_LOVE)
        assertEquals("Built independently with passion for music and technology", DeveloperLinks.DEVELOPED_UNDER)
        assertEquals("Developer & Creator of Tunivo", DeveloperLinks.DEVELOPER_ROLE)
        assertEquals("https://tunivo.aynam.in", DeveloperLinks.WEBSITE)
        assertEquals("https://tunivo.aynam.in/privacy", DeveloperLinks.PRIVACY_POLICY_URL)
    }

    @Test fun `every link opens through a standard view intent`() {
        DeveloperLinks.socials.forEach {
            val intent = ExternalLinks.viewIntent(it.url)
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertEquals(it.url, intent.data.toString())
            assertEquals("https", intent.data!!.scheme)
        }
    }

    @Test fun `opening a link launches the activity when a browser exists`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertTrue(ExternalLinks.open(app, DeveloperLinks.socials[0].url))
        val started = shadowOf(app).nextStartedActivity
        assertEquals(DeveloperLinks.socials[0].url, started.data.toString())
    }

    @Test fun `a phone with no browser gets a message instead of a crash`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).checkActivities(true)
        assertFalse(ExternalLinks.open(app, DeveloperLinks.WEBSITE))
        val clip = (app.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).primaryClip
        assertEquals(DeveloperLinks.WEBSITE, clip!!.getItemAt(0).text.toString())
    }
}
