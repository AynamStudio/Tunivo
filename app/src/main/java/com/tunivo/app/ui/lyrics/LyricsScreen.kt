package com.tunivo.app.ui.lyrics

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunivo.app.lyrics.LyricsLine
import com.tunivo.app.lyrics.LyricsMatcher
import com.tunivo.app.lyrics.LyricsResult
import com.tunivo.app.lyrics.LyricsSource
import com.tunivo.app.lyrics.SongLyricsQuery
import com.tunivo.app.ui.LocalContainer
import com.tunivo.app.ui.components.ScreenTopBar
import com.tunivo.app.ui.theme.LocalExtras
import kotlinx.coroutines.delay

@Composable
fun LyricsScreen(onBack: () -> Unit, contentPadding: PaddingValues) {
    val container = LocalContainer.current
    val player = container.player
    val playback by player.state.collectAsState()
    val song by remember(playback.songId) {
        playback.songId?.let { container.library.observeSong(it) }
            ?: kotlinx.coroutines.flow.flowOf(null)
    }.collectAsState(initial = null)

    var result by remember { mutableStateOf<LyricsResult?>(null) }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(playback.songId, playback.title, playback.artist, playback.album, playback.durationMs, song?.uri) {
        val id = playback.songId
        val title = playback.title
        if (id == null || title.isNullOrBlank()) {
            result = LyricsResult.Unavailable
            loading = false
            return@LaunchedEffect
        }
        loading = true
        result = null
        val query = SongLyricsQuery(
            songId = id,
            title = title,
            artist = playback.artist ?: song?.artist,
            album = playback.album ?: song?.album,
            durationMs = playback.durationMs.takeIf { it > 0 } ?: song?.durationMs ?: 0L,
            uri = song?.uri,
        )
        result = container.lyrics.lyricsFor(query)
        loading = false
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(contentPadding),
    ) {
        ScreenTopBar(
            title = "Lyrics",
            onBack = onBack,
        )
        Text(
            playback.title ?: "Nothing playing",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 20.dp),
            maxLines = 1,
        )
        Text(
            playback.artist ?: "",
            style = MaterialTheme.typography.bodyMedium,
            color = LocalExtras.current.secondaryText,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
            maxLines = 1,
        )
        sourceLabel(result)?.let { label ->
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = LocalExtras.current.secondaryText,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            when {
                loading || result == null -> CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                result is LyricsResult.Unavailable || playback.songId == null -> EmptyLyricsState(
                    noSong = playback.songId == null,
                )
                result is LyricsResult.Synced -> SyncedLyrics(
                    lines = (result as LyricsResult.Synced).lines,
                    isPlaying = playback.isPlaying,
                    songId = playback.songId,
                    onSeek = { player.seekTo(it) },
                    positionMs = { player.positionMs() },
                )
                result is LyricsResult.Plain -> PlainLyrics((result as LyricsResult.Plain).text)
            }
        }
    }
}

@Composable
private fun EmptyLyricsState(noSong: Boolean) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            if (noSong) "Nothing is playing" else "Lyrics unavailable",
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            if (noSong) {
                "Open a song from your library, then come back for lyrics."
            } else {
                "No imported, local, embedded, or online lyrics were found for this track."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = LocalExtras.current.secondaryText,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun PlainLyrics(text: String) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 8.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 28.sp),
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}

@Composable
private fun SyncedLyrics(
    lines: List<LyricsLine>,
    isPlaying: Boolean,
    songId: Long?,
    onSeek: (Long) -> Unit,
    positionMs: () -> Long,
) {
    val listState = rememberLazyListState()
    var active by remember { mutableIntStateOf(-1) }
    val extras = LocalExtras.current
    val autoScroll = true

    LaunchedEffect(songId, isPlaying, lines) {
        do {
            val index = LyricsMatcher.activeLineIndex(lines, positionMs())
            if (index != active) {
                active = index
                if (autoScroll && index >= 0) {
                    runCatching {
                        listState.animateScrollToItem(index.coerceAtLeast(0))
                    }
                }
            }
            if (isPlaying) delay(200) else break
        } while (isPlaying)
    }

    // Keep highlighting while paused (one-shot refresh).
    LaunchedEffect(songId, lines, isPlaying) {
        if (!isPlaying) active = LyricsMatcher.activeLineIndex(lines, positionMs())
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        itemsIndexed(lines, key = { i, line -> "${i}-${line.timeMs}-${line.text}" }) { index, line ->
            val current = index == active
            Text(
                line.text,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                    fontSize = if (current) 24.sp else 17.sp,
                    lineHeight = if (current) 32.sp else 26.sp,
                ),
                // Reference: active lyric is bright white; others stay muted.
                color = if (current) MaterialTheme.colorScheme.onBackground else extras.secondaryText.copy(alpha = 0.55f),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSeek(line.timeMs) }
                    .padding(vertical = 6.dp),
            )
        }
    }
}

private fun sourceLabel(result: LyricsResult?): String? {
    val source = when (result) {
        is LyricsResult.Synced -> result.source
        is LyricsResult.Plain -> result.source
        else -> return null
    }
    return when (source) {
        LyricsSource.USER_IMPORTED -> "Imported"
        LyricsSource.LOCALLY_STORED -> "Saved on this phone"
        LyricsSource.EMBEDDED -> "From the file"
        LyricsSource.ONLINE -> "Online (LRCLIB)"
    }
}
