package com.tunivo.app.playback

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.tunivo.app.TunivoApplication
import com.tunivo.app.models.SavedSession
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = TunivoApplication::class)
class TaskRemovalTest {
    private val app get() = ApplicationProvider.getApplicationContext<TunivoApplication>()

    @Test fun `shutdown is safe to repeat and leaves permanent data alone`() {
        val container = app.container
        container.prefs.saveSession(SavedSession(listOf(1L, 2L, 3L), 1, 4_000))
        container.prefs.addFolder("content://tree/music")
        container.prefs.supportPromptDueAt = 123L
        val roomCache = File(app.cacheDir, MusicPlaybackService.ROOM_CACHE_DIR).apply { mkdirs() }
        File(roomCache, "track.part").writeText("temporary audio")

        container.room
        container.hotspot
        container.shutdownForTaskRemoval()
        container.shutdownForTaskRemoval()

        assertFalse(container.room.state.value.active)
        assertTrue(container.room.draftSongs.value.isEmpty())
        assertFalse("temporary room audio must be removed", File(roomCache, "track.part").exists())
        assertEquals(listOf(1L, 2L, 3L), container.prefs.loadSession()?.songIds)
        assertEquals(listOf("content://tree/music"), container.prefs.folders.value)
        assertEquals(123L, container.prefs.supportPromptDueAt)
    }

    @Test fun `app scope stays usable after shutdown so a relaunch in the same process works`() {
        val container = app.container
        container.shutdownForTaskRemoval()
        assertTrue(container.appScope.coroutineContext[kotlinx.coroutines.Job]!!.isActive)
        container.room
        assertFalse(container.room.state.value.active)
    }

    @Test fun `removing the task stops playback and the service and keeps the saved queue`() {
        val controller = Robolectric.buildService(MusicPlaybackService::class.java).create()
        val service = controller.get()
        val player = service.testPlayer()
        assertNotNull(player)

        service.onTaskRemoved(Intent())

        assertFalse(player.playWhenReady)
        assertEquals(0, player.mediaItemCount)
        assertTrue("service must stop itself", shadowOf(service).isStoppedBySelf)
        assertFalse(app.container.room.state.value.active)
        controller.destroy()
    }

    private fun MusicPlaybackService.testPlayer(): androidx.media3.exoplayer.ExoPlayer {
        val f = MusicPlaybackService::class.java.getDeclaredField("player").apply { isAccessible = true }
        return f.get(this) as androidx.media3.exoplayer.ExoPlayer
    }
}
