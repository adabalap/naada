package com.adabala.naada.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.FamilyRestroom
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Person
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adabala.naada.data.Song
import com.adabala.naada.ui.LocalGraph
import com.adabala.naada.ui.LocalNav
import com.adabala.naada.ui.toast
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongActionsSheet(
    song: Song,
    onDismiss: () -> Unit,
    fromUserPlaylist: String? = null,
    fromFolder: String? = null,
) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lib by graph.library.library.collectAsState()
    val downloads by graph.playback.downloads.collectAsState()
    val liked = lib.likes.any { it.id == song.id }
    val dl = downloads[song.id]
    var pickPlaylist by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    var toFolder by remember { mutableStateOf(false) }
    val inFolderLoose = fromFolder != null && lib.folders.firstOrNull { it.id == fromFolder }?.songs?.any { it.song.id == song.id } == true
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val goToArtist = rememberGoToArtist()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        fun close(block: () -> Unit) { block(); scope.launch { state.hide() }.invokeOnCompletion { onDismiss() } }
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(song.image, size = 56.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        song.artist + if (!song.isPodcast && song.artist.isNotBlank()) "  ›" else "",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(enabled = !song.isPodcast && song.artist.isNotBlank()) { close { goToArtist(song) } }
                    )
                }
            }
            // The everyday actions, one tap each.
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                QuickAction(Icons.Rounded.SkipNext, "Play next") { close { graph.player.playNext(song); toast(context, "Playing next") } }
                QuickAction(Icons.AutoMirrored.Rounded.QueueMusic, "Queue") { close { graph.player.addToQueue(listOf(song)); toast(context, "Added to queue") } }
                if (!song.isPodcast) QuickAction(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (liked) "Liked" else "Like", active = liked) {
                    close { graph.library.toggleLike(song) }
                }
                when {
                    dl?.done == true -> QuickAction(Icons.Rounded.DownloadDone, "Saved", active = true) { close { graph.player.removeDownload(song.id); toast(context, "Download removed") } }
                    dl?.active == true -> QuickAction(Icons.Rounded.Download, "${dl.percent.toInt().coerceAtLeast(0)}%") {}
                    else -> QuickAction(Icons.Rounded.Download, "Download") { close { graph.player.download(listOf(song)); toast(context, "Downloading") } }
                }
                QuickAction(Icons.Rounded.Share, "Share") { sharing = true }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            // Go somewhere
            if (!song.isPodcast && song.artist.isNotBlank()) Action(Icons.Rounded.Person, "Go to artist") { close { goToArtist(song) } }
            if (song.albumId.isNotEmpty()) Action(Icons.Rounded.Album, "Go to album") { close { nav.album(song.albumId) } }
            // Organise
            Action(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to playlist") { pickPlaylist = true }
            Action(Icons.AutoMirrored.Rounded.DriveFileMove, if (fromUserPlaylist != null) "Move to folder…" else "Add to folder…") { toFolder = true }
            if (inFolderLoose) Action(Icons.Rounded.FolderOff, "Take out of folder") {
                close { graph.library.removeSongFromFolder(fromFolder!!, song.id); toast(context, "Back where it came from") }
            }
            if (fromUserPlaylist != null) Action(Icons.Rounded.RemoveCircleOutline, "Remove from this playlist") {
                close { graph.library.removeFromPlaylist(fromUserPlaylist, song.id) }
            }
            // More
            if (!song.isPodcast) Action(Icons.Rounded.Radio, "Start song radio") {
                close {
                    graph.scope.launch {
                        val songs = runCatching { graph.api.radio(song.id, song.language.ifEmpty { "hindi" }).songs }.getOrDefault(emptyList())
                        graph.player.play(listOf(song) + songs.filter { it.id != song.id })
                        toast(context, if (songs.isEmpty()) "Radio unavailable — playing the song" else "Radio started")
                    }
                }
            }
            if (!song.isPodcast) Action(Icons.Rounded.NotificationsActive, "Make a ringtone") { close { nav.ringtone(song) } }
            if (!song.isPodcast && graph.profiles.state.value.current != null) Action(Icons.Rounded.FamilyRestroom, "Add to family playlist") {
                close {
                    graph.scope.launch {
                        val ok = com.adabala.naada.ui.screens.addToFamily(graph, song)
                        toast(context, if (ok) "Added to the family playlist" else "Couldn't add — check your connection")
                    }
                }
            }
            val listenMode by graph.listen.mode.collectAsState()
            (listenMode as? com.adabala.naada.playback.ListenTogether.Mode.Listening)?.let { lm ->
                if (!song.isPodcast) Action(Icons.Rounded.Groups, "Suggest to ${lm.session.host.name}") {
                    close { graph.listen.suggest(song) { msg -> toast(context, msg) } }
                }
            }
        }
    }

    if (toFolder) {
        com.adabala.naada.ui.screens.MoveToFolderDialog(
            if (fromUserPlaylist != null) "Move “${song.title}” to…" else "Add “${song.title}” to…",
            onDismiss = { toFolder = false }
        ) { fid ->
            graph.library.addSongToFolder(fid, song, fromUserPlaylist)
            toast(context, if (fromUserPlaylist != null) "Moved to folder" else "Added to folder")
            toFolder = false
            onDismiss()
        }
    }
    if (sharing) {
        ShareSheet(song.title, listOf(song)) { sharing = false; onDismiss() }
    }
    if (pickPlaylist) {
        AddToPlaylistDialog(listOf(song)) { pickPlaylist = false; onDismiss() }
    }
}

@Composable
private fun QuickAction(icon: ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(if (active) cs.primary else cs.surfaceContainerHighest),
            contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = if (active) cs.onPrimary else cs.onSurface)
        }
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

@Composable
private fun Action(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(20.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun AddToPlaylistDialog(songs: List<Song>, onDone: () -> Unit) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val lib by graph.library.library.collectAsState()
    var creating by remember { mutableStateOf(lib.playlists.isEmpty()) }
    var name by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(if (creating) "New playlist" else "Add to playlist") },
        text = {
            if (creating) {
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") })
            } else {
                LazyColumn {
                    item {
                        Row(
                            Modifier.fillMaxWidth().clickable { creating = true }.padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Add, null)
                            Spacer(Modifier.width(12.dp))
                            Text("New playlist", fontWeight = FontWeight.SemiBold)
                        }
                    }
                    items(lib.playlists) { p ->
                        Text(
                            "${p.name}  ·  ${p.songs.size}",
                            Modifier.fillMaxWidth().clickable {
                                graph.library.addToPlaylist(p.id, songs)
                                toast(context, "Added to ${p.name}")
                                onDone()
                            }.padding(vertical = 12.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (creating) TextButton(enabled = name.isNotBlank(), onClick = {
                graph.library.createPlaylist(name, songs)
                toast(context, "Created ${name.trim()}")
                onDone()
            }) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}


/**
 * "Go to artist": opens the artist's page. Songs with several artists ask
 * which one; older saved songs without artist ids look the name up.
 */
@Composable
fun rememberGoToArtist(): (Song) -> Unit {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val context = LocalContext.current
    var choices by remember { mutableStateOf<List<com.adabala.naada.data.ArtistRef>?>(null) }
    choices?.let { list ->
        AlertDialog(
            onDismissRequest = { choices = null },
            title = { Text("Go to artist") },
            text = {
                Column {
                    list.forEach { a ->
                        Text(a.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp)).clickable { choices = null; nav.artist(a.id) }.padding(vertical = 12.dp, horizontal = 4.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choices = null }) { Text("Cancel") } },
        )
    }
    return remember(graph, nav) {
        { song: Song ->
            when {
                song.artists.size > 1 -> choices = song.artists
                song.artists.size == 1 -> nav.artist(song.artists[0].id)
                song.artistId.isNotBlank() -> nav.artist(song.artistId)
                else -> graph.scope.launch {
                    val name = song.artist.split(",", "&").first().trim()
                    val hit = runCatching { graph.api.searchArtists(name).artists.firstOrNull() }.getOrNull()
                    if (hit != null) nav.artist(hit.id) else toast(context, "Couldn't find $name")
                }
            }
        }
    }
}
