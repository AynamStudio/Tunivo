package com.tunivo.app.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.tunivo.app.core.ThemeMode
import com.tunivo.app.ui.theme.TunivoTheme
import com.tunivo.app.ui.update.MANDATORY_DESCRIPTION
import com.tunivo.app.ui.update.MANDATORY_TITLE
import com.tunivo.app.ui.update.MandatoryUpdateScreen
import com.tunivo.app.ui.update.OPTIONAL_DESCRIPTION
import com.tunivo.app.ui.update.OPTIONAL_TITLE
import com.tunivo.app.ui.update.UpdateAvailableDialog
import com.tunivo.app.update.Fixtures
import com.tunivo.app.update.MandatoryLock
import com.tunivo.app.update.UpdateError
import com.tunivo.app.update.UpdateErrorKind
import com.tunivo.app.update.UpdatePhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class MandatoryUpdateUiTest {
    @get:Rule val compose = createComposeRule()

    private val lock = MandatoryLock(Fixtures.manifest(latest = 10, mandatory = true, size = 12_000_000), 0)
    private var updates = 0
    private var support = 0

    private fun show(phase: UpdatePhase) = compose.setContent {
        TunivoTheme(ThemeMode.DARK, false) {
            MandatoryUpdateScreen(lock, "0.5.0", 5, phase, { updates++ }, {}, { support++ }, {})
        }
    }

    @Test fun `shows the required copy, both versions, size and release notes`() {
        show(UpdatePhase.Idle)
        compose.onNodeWithText(MANDATORY_TITLE).assertIsDisplayed()
        compose.onNodeWithText(MANDATORY_DESCRIPTION).assertIsDisplayed()
        assertEquals("Update Required", MANDATORY_TITLE)
        assertEquals("This version of TUNIVO is no longer supported. Please install the latest version to continue using TUNIVO.", MANDATORY_DESCRIPTION)
        compose.onNodeWithTag("installed_version").assertIsDisplayed()
        compose.onNodeWithText("Installed version: 0.5.0 (build 5)").assertIsDisplayed()
        compose.onNodeWithText("Required version: 9.9.10 (build 10)").assertIsDisplayed()
        compose.onNodeWithTag("apk_size").assertIsDisplayed()
        compose.onNodeWithText("\u2022  First note").assertIsDisplayed()
        compose.onNodeWithTag("needs_internet").assertExists()
    }

    @Test fun `offers no way to dismiss, skip, close or continue offline`() {
        show(UpdatePhase.Idle)
        listOf("Later", "Skip", "Dismiss", "Close", "Continue Offline", "Continue offline", "Not now", "Cancel").forEach {
            assertTrue("'$it' must not be offered", compose.onAllNodesWithText(it, ignoreCase = true).fetchSemanticsNodes().isEmpty())
        }
        compose.onNodeWithText("Update Now").assertIsDisplayed()
        compose.onNodeWithTag("support_link").assertExists()
    }

    @Test fun `update now starts the update`() {
        show(UpdatePhase.Idle)
        compose.onNodeWithText("Update Now").performClick()
        assertEquals(1, updates)
    }

    @Test fun `download progress and verification status are shown without an update button`() {
        show(UpdatePhase.Downloading(3_000_000, 12_000_000))
        compose.onNodeWithText("Downloading the update").assertIsDisplayed()
        compose.onAllNodesWithText("Update Now").assertCountEquals(0)
    }

    @Test fun `verifying status is shown`() {
        show(UpdatePhase.Verifying)
        compose.onNodeWithText("Verifying the update").assertIsDisplayed()
    }

    @Test fun `an offline failure explains the connection need and offers retry and support`() {
        show(UpdatePhase.Failed(UpdateError(UpdateErrorKind.OFFLINE, "An internet connection is required to download the update. Connect and try again.")))
        compose.onNodeWithTag("update_error").assertIsDisplayed()
        compose.onNodeWithTag("needs_internet").assertExists()
        compose.onNodeWithText("Retry").performClick()
        assertEquals(1, updates)
        compose.onNodeWithTag("support_link").performScrollTo().performClick()
        assertEquals(1, support)
    }

    @Test fun `optional dialog has the required copy, both versions and exactly Update Now and Later`() {
        var later = 0
        compose.setContent {
            TunivoTheme(ThemeMode.DARK, false) {
                UpdateAvailableDialog(Fixtures.manifest(latest = 10, size = 5_000_000), "0.5.0", { updates++ }, { later++ })
            }
        }
        compose.onNodeWithText(OPTIONAL_TITLE).assertIsDisplayed()
        compose.onNodeWithText(OPTIONAL_DESCRIPTION).assertIsDisplayed()
        assertEquals("A New Version of TUNIVO is Here!", OPTIONAL_TITLE)
        assertEquals("Update to the latest version for a smoother music experience.", OPTIONAL_DESCRIPTION)
        compose.onNodeWithText("Current version: 0.5.0").assertIsDisplayed()
        compose.onNodeWithText("New version: 9.9.10").assertIsDisplayed()
        compose.onNodeWithText("Later").performClick()
        assertEquals(1, later)
        compose.onNodeWithText("Update Now").performClick()
        assertEquals(1, updates)
    }
}
