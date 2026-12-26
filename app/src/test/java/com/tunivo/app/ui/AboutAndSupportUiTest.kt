package com.tunivo.app.ui

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.tunivo.app.AppContainer
import com.tunivo.app.TunivoApplication
import com.tunivo.app.about.DeveloperLinks
import com.tunivo.app.about.SupportPrompt
import com.tunivo.app.core.ThemeMode
import com.tunivo.app.ui.about.AboutScreen
import com.tunivo.app.ui.about.PrivacyPolicyScreen
import com.tunivo.app.ui.about.SupportPromptDialog
import com.tunivo.app.ui.about.SupportPromptHost
import com.tunivo.app.ui.theme.TunivoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TunivoApplication::class, sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class AboutAndSupportUiTest {
    @get:Rule val compose = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<TunivoApplication>()
    private fun freshContainer(): AppContainer = AppContainer(app)

    private fun actions(onNavigate: (Route) -> Unit = {}) = UiActions({}, onNavigate, {}, {}, {}, {}, {})

    @Test fun `dialog shows the required copy, four links and both actions`() {
        val opened = mutableListOf<String>()
        var support = 0
        var later = 0
        compose.setContent {
            TunivoTheme(ThemeMode.DARK, false) {
                SupportPromptDialog(onDismiss = {}, onRemindLater = { later++ }, onSupport = { support++ }, onOpenLink = { opened += it.url })
            }
        }
        compose.onNodeWithText("Enjoying Tunivo?").assertIsDisplayed()
        compose.onNodeWithText(
            "If you enjoy using Tunivo, a follow on social media would mean a lot and help support independent development.",
        ).assertIsDisplayed()
        compose.onNodeWithText(DeveloperLinks.DEVELOPED_UNDER).assertIsDisplayed()
        DeveloperLinks.socials.forEach { compose.onNodeWithText(it.label).performClick() }
        assertEquals(DeveloperLinks.socials.map { it.url }, opened)
        // Heading + button both say "Support the Developer"; click the button (index 1).
        compose.onAllNodesWithText("Support the Developer")[1].performClick()
        compose.onNodeWithText("Remind Me Later").performClick()
        compose.onNodeWithContentDescription("Close").assertIsDisplayed()
        assertEquals(1, support)
        assertEquals(1, later)
    }

    private fun host(container: AppContainer, setupDone: Boolean = true, roomActive: Boolean = false, onAbout: () -> Unit = {}) {
        compose.setContent {
            TunivoTheme(ThemeMode.DARK, false) { SupportPromptHost(container, setupDone, roomActive, onAbout) }
        }
    }

    @Test fun `appears on first launch, remind me later hides it for seven days, and it never repeats in one session`() {
        val container = freshContainer()
        host(container)
        compose.mainClock.advanceTimeBy(3_000)
        compose.onNodeWithTag("support_prompt").assertIsDisplayed()

        val before = System.currentTimeMillis()
        compose.onNodeWithText("Remind Me Later").performClick()
        compose.waitForIdle()
        val due = container.prefs.supportPromptDueAt
        assertTrue(due >= before + SupportPrompt.REMINDER_MS && due <= System.currentTimeMillis() + SupportPrompt.REMINDER_MS)
        compose.onNodeWithTag("support_prompt").assertDoesNotExist()
        assertTrue(container.supportPromptShown)
    }

    @Test fun `a new session within the seven days stays quiet and one after it is due shows again`() {
        val container = freshContainer()
        container.prefs.supportPromptDueAt = System.currentTimeMillis() + 3 * 24 * 60 * 60 * 1000L
        host(container)
        compose.mainClock.advanceTimeBy(3_000)
        compose.onNodeWithTag("support_prompt").assertDoesNotExist()
    }

    @Test fun `shows again once the reminder is due`() {
        val container = freshContainer()
        container.prefs.supportPromptDueAt = System.currentTimeMillis() - 1_000
        host(container)
        compose.mainClock.advanceTimeBy(3_000)
        compose.onNodeWithTag("support_prompt").assertIsDisplayed()
    }

    @Test fun `is not shown before first-run setup is finished`() {
        host(freshContainer(), setupDone = false)
        compose.mainClock.advanceTimeBy(3_000)
        compose.onNodeWithTag("support_prompt").assertDoesNotExist()
    }

    @Test fun `is not shown during a room session`() {
        host(freshContainer(), roomActive = true)
        compose.mainClock.advanceTimeBy(3_000)
        compose.onNodeWithTag("support_prompt").assertDoesNotExist()
    }

    @Test fun `close icon dismisses and schedules the reminder`() {
        val container = freshContainer()
        host(container)
        compose.mainClock.advanceTimeBy(3_000)
        compose.onNodeWithContentDescription("Close").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("support_prompt").assertDoesNotExist()
        assertTrue(container.prefs.supportPromptDueAt > System.currentTimeMillis() + 6 * 24 * 60 * 60 * 1000L)
    }

    @Test fun `support the developer opens About and stops the prompts`() {
        val container = freshContainer()
        var about = 0
        host(container, onAbout = { about++ })
        compose.mainClock.advanceTimeBy(3_000)
        compose.onAllNodesWithText("Support the Developer")[1].performClick()
        compose.waitForIdle()
        assertEquals(1, about)
        assertEquals(SupportPrompt.NEVER, container.prefs.supportPromptDueAt)
    }

    @Test fun `about lists support, social links, credits, privacy, feedback, bug report, version and licences`() {
        val navigated = mutableListOf<Route>()
        compose.setContent {
            TunivoTheme(ThemeMode.DARK, false) {
                CompositionLocalProvider(LocalActions provides actions { navigated += it }) { AboutScreen(onBack = {}) }
            }
        }
        listOf(
            "Support the Developer",
            "Instagram",
            "YouTube",
            "X",
            "GitHub",
            "Privacy Policy",
            "Send Feedback",
            "Report a Bug",
            "App Version",
            "Open Source Licences",
            DeveloperLinks.DEVELOPER_ROLE,
            DeveloperLinks.DEVELOPED_UNDER,
        ).forEach { label ->
            compose.onAllNodesWithText(label)[0].performScrollTo().assertIsDisplayed()
        }
        compose.onAllNodesWithText(DeveloperLinks.MADE_WITH_LOVE)[0].assertIsDisplayed()
        compose.onNodeWithText("Privacy Policy").performScrollTo().performClick()
        compose.onNodeWithText("Open Source Licences").performScrollTo().performClick()
        assertEquals(listOf(Route.PrivacyPolicy, Route.Licenses), navigated)

        compose.onNodeWithText("GitHub").performScrollTo().performClick()
        assertEquals("https://github.com/amphitter", shadowOf(app).nextStartedActivity.data.toString())

        compose.onNodeWithText("Report a Bug").performScrollTo().performClick()
        val chooser = shadowOf(app).nextStartedActivity
        assertEquals(android.content.Intent.ACTION_CHOOSER, chooser.action)
    }

    @Test fun `privacy policy screen renders the shared policy text`() {
        compose.setContent { TunivoTheme(ThemeMode.DARK, false) { PrivacyPolicyScreen(onBack = {}) } }
        compose.onNodeWithText("TUNIVO Privacy Policy").assertIsDisplayed()
        compose.onNodeWithText("B. Room Session and Local Network").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("H. Policy Updates").performScrollTo().assertIsDisplayed()
    }
}
