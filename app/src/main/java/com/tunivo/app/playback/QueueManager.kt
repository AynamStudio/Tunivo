package com.tunivo.app.playback

import androidx.media3.common.Player

/** A slice of a long list that fits in the player queue, with the start index inside the slice. */
data class QueueWindow(val ids: List<Long>, val startIndex: Int)

/**
 * Queue helpers. Long lists (a 10,000 song library) are never loaded into the player at once:
 * a bounded window around the tapped song is used, which keeps memory and start latency flat.
 */
object QueueManager {
    const val MAX_QUEUE = 1000

    fun window(ids: List<Long>, startIndex: Int, max: Int = MAX_QUEUE): QueueWindow {
        if (ids.size <= max) return QueueWindow(ids, startIndex.coerceIn(0, (ids.size - 1).coerceAtLeast(0)))
        val start = startIndex.coerceIn(0, ids.lastIndex)
        val from = (start - max / 4).coerceAtLeast(0).coerceAtMost(ids.size - max)
        return QueueWindow(ids.subList(from, from + max), start - from)
    }

    fun playNext(player: Player, songIds: List<Long>) {
        if (songIds.isEmpty()) return
        val at = if (player.mediaItemCount == 0) 0 else player.currentMediaItemIndex + 1
        player.addMediaItems(at, songIds.map(MediaItems::reference))
    }

    fun append(player: Player, songIds: List<Long>) {
        if (songIds.isEmpty()) return
        player.addMediaItems(songIds.map(MediaItems::reference))
    }

    fun remove(player: Player, index: Int) {
        if (index in 0 until player.mediaItemCount) player.removeMediaItem(index)
    }

    fun move(player: Player, from: Int, to: Int) {
        if (from in 0 until player.mediaItemCount && to in 0 until player.mediaItemCount && from != to) {
            player.moveMediaItem(from, to)
        }
    }
}
