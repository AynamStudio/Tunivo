package com.tunivo.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tunivo.app.database.entities.SongEntity
import com.tunivo.app.ui.LocalContainer
import com.tunivo.app.ui.MainViewModel
import com.tunivo.app.ui.theme.LocalExtras
import java.text.DateFormat
import java.util.Date

/** Which dialog is showing for which song. Owned by the app shell, driven from every list. */
class SongActionsState {
    var menuSongId by mutableStateOf<Long?>(null)
    var playlistPickerFor by mutableStateOf<Long?>(null)
    var editFor by mutableStateOf<Long?>(null)
    var detailsFor by mutableStateOf<Long?>(null)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongActionsHost(state: SongActionsState, vm: MainViewModel, onMessage: (String) -> Unit) {
    val container = LocalContainer.current
    state.menuSongId?.let { id ->
        val song by container.library.observeSong(id).collectAsState(initial = null)
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { state.menuSongId = null }, sheetState = sheet) {
            val s = song
            Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SquareArtwork(id, 52.dp)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(s?.title ?: "", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(s?.artist ?: "Unknown artist", style = MaterialTheme.typography.bodyMedium, color = LocalExtras.current.secondaryText, maxLines = 1)
                    }
                }
                ActionItem(Icons.Rounded.PlaylistPlay, "Play next") {
                    container.player.playNext(listOf(id)); state.menuSongId = null; onMessage("Playing next")
                }
                ActionItem(Icons.Rounded.QueueMusic, "Add to queue") {
                    container.player.addToQueue(listOf(id)); state.menuSongId = null; onMessage("Added to queue")
                }
                ActionItem(Icons.Rounded.PlaylistAdd, "Add to playlist") {
                    state.playlistPickerFor = id; state.menuSongId = null
                }
                val fav = s?.favorite == true
                ActionItem(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (fav) "Remove from favorites" else "Add to favorites") {
                    vm.toggleFavorite(id, !fav); state.menuSongId = null
                }
                ActionItem(Icons.Rounded.Edit, "Edit info") { state.editFor = id; state.menuSongId = null }
                ActionItem(Icons.Rounded.Info, "Details") { state.detailsFor = id; state.menuSongId = null }
            }
        }
    }

    state.playlistPickerFor?.let { songId ->
        PlaylistPickerDialog(
            vm = vm,
            onDismiss = { state.playlistPickerFor = null },
            onPicked = { playlistId, name ->
                vm.addToPlaylist(playlistId, listOf(songId))
                state.playlistPickerFor = null
                onMessage("Added to $name")
            },
            onCreate = { name ->
                vm.createPlaylist(name, listOf(songId))
                state.playlistPickerFor = null
                onMessage("Created $name")
            },
        )
    }

    state.editFor?.let { id ->
        EditSongDialog(id, onDismiss = { state.editFor = null }) { title, artist, album, albumArtist, genre ->
            vm.editSong(id, title, artist, album, albumArtist, genre)
            state.editFor = null
            onMessage("Saved. Changes live in TUNIVO; the audio file is not modified.")
        }
    }

    state.detailsFor?.let { id -> SongDetailsSheet(id, vm) { state.detailsFor = null } }
}

@Composable
private fun ActionItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(18.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun PlaylistPickerDialog(
    vm: MainViewModel,
    onDismiss: () -> Unit,
    onPicked: (Long, String) -> Unit,
    onCreate: (String) -> Unit,
) {
    val playlists by vm.playlists.collectAsState()
    var creating by remember { mutableStateOf(false) }
    if (creating) {
        TextInputDialog("New playlist", "", "Create", onDismiss = { creating = false }, onConfirm = onCreate)
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to playlist") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(
                    Modifier.fillMaxWidth().clickable { creating = true }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Text("New playlist", style = MaterialTheme.typography.titleSmall)
                }
                playlists.forEach { p ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPicked(p.id, p.name) }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(pluralSongs(p.trackCount), style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun EditSongDialog(
    id: Long,
    onDismiss: () -> Unit,
    onSave: (String, String?, String?, String?, String?) -> Unit,
) {
    val container = LocalContainer.current
    var loaded by remember { mutableStateOf<SongEntity?>(null) }
    LaunchedEffect(id) { loaded = container.library.song(id) }
    val song = loaded ?: return
    var title by remember { mutableStateOf(song.title) }
    var artist by remember { mutableStateOf(song.artist.orEmpty()) }
    var album by remember { mutableStateOf(song.album.orEmpty()) }
    var albumArtist by remember { mutableStateOf(song.albumArtist.orEmpty()) }
    var genre by remember { mutableStateOf(song.genre.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit info") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Title") }, singleLine = true)
                OutlinedTextField(artist, { artist = it }, label = { Text("Artist") }, singleLine = true)
                OutlinedTextField(album, { album = it }, label = { Text("Album") }, singleLine = true)
                OutlinedTextField(albumArtist, { albumArtist = it }, label = { Text("Album artist") }, singleLine = true)
                OutlinedTextField(genre, { genre = it }, label = { Text("Genre") }, singleLine = true)
                Text(
                    "Saved inside TUNIVO only. The audio file and its tags are never changed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalExtras.current.secondaryText,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(title, artist, album, albumArtist, genre) }, enabled = title.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SongDetailsSheet(id: Long, vm: MainViewModel, onDismiss: () -> Unit) {
    val container = LocalContainer.current
    LaunchedEffect(id) { vm.enrich(id) }
    val song by container.library.observeSong(id).collectAsState(initial = null)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        val s = song ?: return@ModalBottomSheet
        Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(s.title, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            if (s.metadataGuessed) {
                Text(
                    "Title and artist were inferred from the file name because the file has no usable tags.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
                Spacer(Modifier.height(12.dp))
            }
            val dateFmt = DateFormat.getDateInstance(DateFormat.MEDIUM)
            DetailRow("Artist", s.artist)
            DetailRow("Album", s.album)
            DetailRow("Album artist", s.albumArtist)
            DetailRow("Genre", s.genre)
            DetailRow("Year", s.year.takeIf { it > 0 }?.toString())
            DetailRow("Track", s.trackNumber.takeIf { it > 0 }?.let { n -> if (s.discNumber > 0) "$n (disc ${s.discNumber})" else "$n" })
            DetailRow("Duration", formatDuration(s.durationMs))
            DetailRow("Format", s.mimeType ?: s.displayName.substringAfterLast('.', "").uppercase().ifEmpty { null })
            DetailRow("Size", formatBytes(s.sizeBytes))
            DetailRow("Bitrate", s.bitrate.takeIf { it > 0 }?.let { "${it / 1000} kbps" } ?: if (s.enriched) null else "Reading…")
            DetailRow("Sample rate", s.sampleRate.takeIf { it > 0 }?.let { "%.1f kHz".format(it / 1000.0) })
            DetailRow("Location", s.folder?.takeIf { it.isNotBlank() } ?: s.uri)
            DetailRow("File", s.displayName)
            DetailRow("Added", dateFmt.format(Date(s.dateAddedSec * 1000)))
            DetailRow("Plays", s.playCount.toString())
            DetailRow("Last played", s.lastPlayedAt.takeIf { it > 0 }?.let { dateFmt.format(Date(it)) } ?: "Never")
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String?) {
    if (value.isNullOrBlank()) return
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = LocalExtras.current.secondaryText, modifier = Modifier.width(104.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}
