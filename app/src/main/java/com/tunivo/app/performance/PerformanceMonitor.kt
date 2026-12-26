package com.tunivo.app.performance

import android.os.Debug
import android.os.Process
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

data class ScanMetrics(
    val durationMs: Long,
    val songsSeen: Int,
    val added: Int,
    val updated: Int,
    val removed: Int,
    val skippedByFastPath: Boolean,
)

data class PerfSnapshot(
    val coldStartMs: Long? = null,
    val lastScan: ScanMetrics? = null,
    val lastSearchMs: Long? = null,
    val lastPlaybackStartMs: Long? = null,
)

/**
 * Records real timings measured on the device the app is running on. Nothing here polls: values
 * are written at the moment an operation finishes and read when the diagnostics screen is opened.
 */
class PerformanceMonitor {
    private val _snapshot = MutableStateFlow(PerfSnapshot())
    val snapshot: StateFlow<PerfSnapshot> = _snapshot

    @Volatile private var coldStartRecorded = false

    fun onFirstFrame() {
        if (coldStartRecorded) return
        coldStartRecorded = true
        val ms = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
        _snapshot.update { it.copy(coldStartMs = ms) }
    }

    fun onScan(metrics: ScanMetrics) = _snapshot.update { it.copy(lastScan = metrics) }

    fun onSearch(ms: Long) = _snapshot.update { it.copy(lastSearchMs = ms) }

    fun onPlaybackStart(ms: Long) = _snapshot.update { it.copy(lastPlaybackStartMs = ms) }

    /** Proportional set size of this process in KiB, the figure Android Studio's profiler reports. */
    fun currentPssKb(): Int {
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        return info.totalPss
    }

    fun javaHeapUsedKb(): Long {
        val rt = Runtime.getRuntime()
        return (rt.totalMemory() - rt.freeMemory()) / 1024
    }
}
