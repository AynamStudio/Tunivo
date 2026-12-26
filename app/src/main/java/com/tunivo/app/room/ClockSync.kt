package com.tunivo.app.room

/**
 * NTP-style offset estimation between this device's monotonic clock and the host's.
 *
 * A sample is the four timestamps of one ping: local send time [t0], host time [t1] when it
 * replied, local receive time [t2]. The offset (host minus local) is `t1 - (t0 + t2) / 2`; its error
 * is bounded by half the round trip, so the sample with the smallest round trip is the most
 * trustworthy and is the one that is kept. Only monotonic nanosecond clocks are used, so wall-clock
 * changes cannot disturb it.
 */
class ClockSyncManager(private val windowSize: Int = 8) {
    private class Sample(val offsetNanos: Long, val rttNanos: Long)

    private val samples = ArrayDeque<Sample>()
    private var smoothed: Double? = null

    @Volatile var offsetNanos: Long = 0L
        private set

    @Volatile var rttNanos: Long = 0L
        private set

    @Volatile var sampleCount: Int = 0
        private set

    val isSynced: Boolean get() = sampleCount > 0

    @Synchronized
    fun addSample(t0: Long, t1: Long, t2: Long) {
        val rtt = t2 - t0
        if (rtt < 0) return
        val offset = t1 - (t0 + t2) / 2
        samples.addLast(Sample(offset, rtt))
        while (samples.size > windowSize) samples.removeFirst()
        val best = samples.minBy { it.rttNanos }
        // Smooth across refreshes so one lucky sample cannot make playback jump.
        val previous = smoothed
        smoothed = if (previous == null) best.offsetNanos.toDouble() else previous * 0.5 + best.offsetNanos * 0.5
        offsetNanos = smoothed!!.toLong()
        rttNanos = samples.map { it.rttNanos }.sorted()[samples.size / 2]
        sampleCount = samples.size
    }

    /** Converts a host timestamp into this device's clock. */
    fun toLocal(hostNanos: Long): Long = hostNanos - offsetNanos

    fun toHost(localNanos: Long): Long = localNanos + offsetNanos

    @Synchronized
    fun reset() {
        samples.clear()
        smoothed = null
        offsetNanos = 0
        rttNanos = 0
        sampleCount = 0
    }
}
