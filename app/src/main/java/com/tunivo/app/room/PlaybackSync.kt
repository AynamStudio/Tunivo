package com.tunivo.app.room

import kotlin.math.abs

/** "At [refHostNanos] on the host's clock the track is at [positionMs]; it is [playing] or paused there." */
data class Timeline(val trackId: String, val positionMs: Long, val refHostNanos: Long, val playing: Boolean) {
    /** Where the track should be at the given host-clock instant. Before a scheduled start this is the start position. */
    fun expectedMs(hostNowNanos: Long): Long =
        if (!playing) positionMs else positionMs + maxOf(0L, (hostNowNanos - refHostNanos) / 1_000_000L)

    fun toBody(): Array<Pair<String, Any?>> =
        arrayOf("trackId" to trackId, "positionMs" to positionMs, "refNanos" to refHostNanos, "playing" to playing)

    companion object {
        fun from(msg: Msg, playing: Boolean? = null): Timeline? {
            val id = msg.str("trackId")
            if (id.isEmpty() || !msg.body.has("positionMs") || !msg.body.has("refNanos")) return null
            return Timeline(id, msg.long("positionMs").coerceAtLeast(0), msg.long("refNanos"), playing ?: msg.bool("playing"))
        }
    }
}

sealed interface DriftAction {
    data object None : DriftAction
    data class Speed(val factor: Float) : DriftAction
    data class SeekTo(val positionMs: Long) : DriftAction
}

/**
 * Turns a measured drift (positive = this phone is ahead of the host) into a correction: ignore
 * small errors, nudge playback speed for moderate ones so nothing audibly jumps, and seek only when
 * far off. Seeks are rate-limited so a bad measurement cannot cause a seeking storm.
 */
class DriftController(
    private val toleranceMs: Long = 25,
    private val settleMs: Long = 10,
    private val seekThresholdMs: Long = 300,
    private val maxNudge: Float = 0.03f,
    private val minSeekGapMs: Long = 3_000,
) {
    private var nudging = false
    private var lastSeekAtMs = Long.MIN_VALUE / 2

    fun reset() {
        nudging = false
        lastSeekAtMs = Long.MIN_VALUE / 2
    }

    fun decide(driftMs: Long, expectedMs: Long, nowMs: Long): DriftAction {
        val a = abs(driftMs)
        if (a > seekThresholdMs && nowMs - lastSeekAtMs >= minSeekGapMs) {
            lastSeekAtMs = nowMs
            nudging = false
            return DriftAction.SeekTo(expectedMs.coerceAtLeast(0))
        }
        if (a <= settleMs || (!nudging && a <= toleranceMs)) {
            return if (nudging) {
                nudging = false
                DriftAction.Speed(1f)
            } else {
                DriftAction.None
            }
        }
        nudging = true
        val factor = (-driftMs / 3000f).coerceIn(-maxNudge, maxNudge)
        return DriftAction.Speed(1f + factor)
    }
}

/** What the receiver needs from its local audio player; implemented over Media3 in the app and faked in tests. */
interface SyncPlayer {
    fun positionMs(): Long
    fun isPlaying(): Boolean
    fun isBuffering(): Boolean
    fun play()
    fun pause()
    fun seekTo(positionMs: Long)
    fun setSpeed(speed: Float)
}

data class SyncReport(val driftMs: Long?, val rttMs: Long, val buffering: Boolean, val synced: Boolean)

/**
 * Keeps a receiver's player on the host's timeline. [onTimeline] is fed by host messages; [tick]
 * (called a couple of times a second while a room is active) compares the player with where the
 * timeline says it should be and corrects. Nothing is reported as in sync until a drift has actually
 * been measured against a synchronised clock, and it stays "unverified" while the player buffers.
 */
class PlaybackSyncManager(
    private val player: SyncPlayer,
    private val clockSync: ClockSyncManager,
    private val clock: NanoClock,
    private val wallMs: () -> Long = System::currentTimeMillis,
    /** Per-device compensation for slow outputs such as Bluetooth: positive plays this phone earlier. */
    private val manualOffsetMs: () -> Int = { 0 },
    private val controller: DriftController = DriftController(),
) {
    @Volatile private var timeline: Timeline? = null
    private var startedForTimeline = false
    private var lastDrift: Long? = null

    /** The host's timeline. [refresh] marks the periodic re-announcement of an unchanged state, which must not restart anything. */
    fun onTimeline(t: Timeline, trackReady: Boolean, refresh: Boolean = false) {
        val previous = timeline
        timeline = t
        if (refresh && previous != null && previous.trackId == t.trackId && previous.playing == t.playing) {
            if (trackReady && !startedForTimeline) apply(t)
            return
        }
        startedForTimeline = false
        controller.reset()
        if (trackReady) apply(t)
    }

    /** True when the host's timeline says audio should be playing and this phone has already started it. */
    val expectsPlaying: Boolean get() = timeline?.playing == true && startedForTimeline

    /** Rejoins the host's timeline after this phone was paused locally (for example by unplugging headphones). */
    fun resync() {
        startedForTimeline = false
        controller.reset()
        timeline?.let(::apply)
    }

    fun trackBecameReady() {
        timeline?.let(::apply)
    }

    fun stop() {
        timeline = null
        startedForTimeline = false
        lastDrift = null
        controller.reset()
        player.setSpeed(1f)
        player.pause()
    }

    private fun apply(t: Timeline) {
        if (!t.playing) {
            player.setSpeed(1f)
            player.pause()
            player.seekTo(t.positionMs)
            startedForTimeline = true
            lastDrift = 0
            return
        }
        if (!clockSync.isSynced) return
        if (startedForTimeline) return
        val hostNow = clockSync.toHost(clock.nanos())
        val untilStartMs = (t.refHostNanos - hostNow) / 1_000_000L
        if (untilStartMs > 0) {
            // Too early: park at the start position; tick() will start playback at the scheduled instant.
            player.pause()
            player.seekTo(t.positionMs + manualOffsetMs())
        } else {
            player.seekTo(t.expectedMs(hostNow) + manualOffsetMs())
            player.play()
            startedForTimeline = true
        }
    }

    /** Returns the current sync status for reporting to the host and the UI. */
    fun tick(): SyncReport {
        val t = timeline
        val buffering = player.isBuffering()
        val rtt = clockSync.rttNanos / 1_000_000L
        if (t == null || !clockSync.isSynced) return SyncReport(null, rtt, buffering, false)
        if (!t.playing) return SyncReport(0, rtt, buffering, !buffering)
        val hostNow = clockSync.toHost(clock.nanos())
        if (!startedForTimeline) {
            if (hostNow >= t.refHostNanos) apply(t)
            return SyncReport(null, rtt, buffering, false)
        }
        if (buffering || !player.isPlaying()) return SyncReport(null, rtt, buffering, false)
        val expected = t.expectedMs(hostNow) + manualOffsetMs()
        val drift = player.positionMs() - expected
        lastDrift = drift
        when (val action = controller.decide(drift, expected, wallMs())) {
            DriftAction.None -> Unit
            is DriftAction.Speed -> player.setSpeed(action.factor)
            is DriftAction.SeekTo -> player.seekTo(action.positionMs)
        }
        return SyncReport(drift, rtt, false, abs(drift) <= 60)
    }
}
