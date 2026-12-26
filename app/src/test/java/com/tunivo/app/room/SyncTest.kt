package com.tunivo.app.room

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SyncTest {
    private val ms = 1_000_000L

    @Test fun clockOffsetIsRecoveredFromSymmetricDelay() {
        val sync = ClockSyncManager()
        // Host clock is 5 s ahead; one-way delay 10 ms each way.
        sync.addSample(t0 = 0, t1 = 5_000 * ms + 10 * ms, t2 = 20 * ms)
        assertTrue(abs(sync.offsetNanos - 5_000 * ms) < ms)
        assertEquals(1_000 * ms, sync.toLocal(6_000 * ms) - 0)
    }

    @Test fun lowestRoundTripSampleWins() {
        val sync = ClockSyncManager()
        // One sample is badly asymmetric (200 ms out, 0 back => wrong offset, large RTT).
        sync.addSample(0, 200 * ms, 200 * ms)
        sync.addSample(1_000 * ms, 1_001 * ms, 1_002 * ms)
        assertTrue("offset ${sync.offsetNanos}", abs(sync.offsetNanos) < 60 * ms)
        assertTrue(sync.isSynced)
    }

    @Test fun negativeRttSampleIsIgnored() {
        val sync = ClockSyncManager()
        sync.addSample(10, 5, 2)
        assertFalse(sync.isSynced)
    }

    @Test fun driftControllerIgnoresSmallNudgesModerateAndSeeksLarge() {
        val c = DriftController()
        assertEquals(DriftAction.None, c.decide(10, 1000, 0))
        assertEquals(DriftAction.None, c.decide(-24, 1000, 0))
        val ahead = c.decide(120, 1000, 10) as DriftAction.Speed
        assertTrue(ahead.factor < 1f && ahead.factor >= 0.97f)
        val behind = c.decide(-120, 1000, 20) as DriftAction.Speed
        assertTrue(behind.factor > 1f && behind.factor <= 1.03f)
        // Hysteresis: while nudging, a 20 ms error keeps nudging, 5 ms restores normal speed.
        assertTrue(c.decide(20, 1000, 30) is DriftAction.Speed)
        assertEquals(DriftAction.Speed(1f), c.decide(5, 1000, 40))
    }

    @Test fun seeksAreRateLimited() {
        val c = DriftController()
        assertEquals(DriftAction.SeekTo(5000), c.decide(900, 5000, 10_000))
        val next = c.decide(900, 5100, 10_500)
        assertTrue(next is DriftAction.Speed)
        assertTrue(c.decide(900, 9000, 14_000) is DriftAction.SeekTo)
    }

    private class FakePlayer : SyncPlayer {
        var pos = 0L
        var playing = false
        var buffering = false
        var currentSpeed = 1f
        override fun positionMs() = pos
        override fun isPlaying() = playing
        override fun isBuffering() = buffering
        override fun play() { playing = true }
        override fun pause() { playing = false }
        override fun seekTo(positionMs: Long) { pos = positionMs }
        override fun setSpeed(speed: Float) { currentSpeed = speed }
    }

    private class FakeClock(var now: Long) : NanoClock {
        override fun nanos() = now
    }

    private fun syncedFixture(offsetNanos: Long, clock: FakeClock): ClockSyncManager {
        val sync = ClockSyncManager()
        sync.addSample(clock.now, clock.now + offsetNanos, clock.now)
        return sync
    }

    @Test fun scheduledStartWaitsThenPlaysAtTheRightPosition() {
        val clock = FakeClock(1_000 * ms)
        val player = FakePlayer()
        val sync = syncedFixture(offsetNanos = 3_000 * ms, clock = clock)
        val manager = PlaybackSyncManager(player, sync, clock, wallMs = { clock.now / ms })
        // Host says: at host time 4_500 ms (= local 1_500 ms) the track is at 0 and playing.
        manager.onTimeline(Timeline("t", 0, 4_500 * ms, playing = true), trackReady = true)
        assertFalse(player.playing)
        clock.now = 1_400 * ms
        assertFalse(manager.tick().synced)
        assertFalse(player.playing)
        clock.now = 1_520 * ms
        manager.tick()
        assertTrue(player.playing)
        assertEquals(20L, player.pos)
    }

    @Test fun reportsUnverifiedWhileBufferingAndSyncedOnlyAfterMeasuring() {
        val clock = FakeClock(0)
        val player = FakePlayer()
        val sync = syncedFixture(0, clock)
        val manager = PlaybackSyncManager(player, sync, clock, wallMs = { clock.now / ms })
        manager.onTimeline(Timeline("t", 0, 0, playing = true), trackReady = true)
        player.pos = 0
        clock.now = 1_000 * ms
        player.pos = 1_005
        val ok = manager.tick()
        assertTrue(ok.synced)
        assertEquals(5L, ok.driftMs)
        player.buffering = true
        val buffering = manager.tick()
        assertFalse(buffering.synced)
        assertEquals(null, buffering.driftMs)
    }

    @Test fun lateReceiverSnapsToHostPositionAndManualOffsetShiftsIt() {
        val clock = FakeClock(0)
        val player = FakePlayer()
        val sync = syncedFixture(0, clock)
        val manager = PlaybackSyncManager(player, sync, clock, wallMs = { clock.now / ms }, manualOffsetMs = { 80 })
        clock.now = 30_000 * ms
        manager.onTimeline(Timeline("t", 0, 0, playing = true), trackReady = true)
        assertTrue(player.playing)
        assertEquals(30_080L, player.pos)
    }

    @Test fun refreshDoesNotRestartPlayback() {
        val clock = FakeClock(0)
        val player = FakePlayer()
        val sync = syncedFixture(0, clock)
        val manager = PlaybackSyncManager(player, sync, clock, wallMs = { clock.now / ms })
        manager.onTimeline(Timeline("t", 0, 0, playing = true), trackReady = true)
        clock.now = 2_000 * ms
        player.pos = 2_000
        manager.onTimeline(Timeline("t", 2_000, 2_000 * ms, playing = true), trackReady = true, refresh = true)
        assertEquals(2_000L, player.pos)
        manager.onTimeline(Timeline("t", 2_000, 2_000 * ms, playing = false), trackReady = true)
        assertFalse(player.playing)
    }
}
