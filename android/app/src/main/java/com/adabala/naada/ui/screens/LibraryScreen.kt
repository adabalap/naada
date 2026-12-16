package com.adabala.naada.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adabala.naada.data.SyncState
import com.adabala.naada.ui.LocalGraph
import com.adabala.naada.ui.components.ScrollToTopButton
import com.adabala.naada.ui.LocalNav
import com.adabala.naada.ui.components.Artwork
import com.adabala.naada.ui.theme.Brand
import com.adabala.naada.ui.theme.LocalNaadaStyle
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val lib by graph.library.library.collectAsState()
    val sync by graph.library.syncState.collectAsState()
    val downloads by graph.playback.downloads.collectAsState()
    val settings by graph.settings.state.collectAsState()
    val grid = settings.libraryGrid
    var creating by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var newMenu by remember { mutableStateOf(false) }
    var creatingFolder by remember { mutableStateOf(false) }
    var actionFor by remember { mutableStateOf<com.adabala.naada.data.Song?>(null) }
    // Folders first, then playlists that aren't inside a folder.
    val inFolders = remember(lib.folders) { lib.folders.flatMap { it.playlistIds }.toSet() }
    var sort by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("recent") }
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var finding by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val q = query.trim().lowercase()
    val topPlaylists = lib.playlists.filter { it.id !in inFolders }.let { ps ->
        when (sort) {
            "az" -> ps.sortedBy { it.name.lowercase() }
            "size" -> ps.sortedByDescending { it.songs.size }
            else -> ps
        }
    }
    val folders = if (sort == "az") lib.folders.sortedBy { it.name.lowercase() } else lib.folders
    val entries: List<LibItem> = (folders.map { LibItem.F(it) } + topPlaylists.map { LibItem.P(it) }).filter {
        q.isEmpty() || when (it) {
            is LibItem.F -> it.folder.name.lowercase().contains(q)
            is LibItem.P -> it.playlist.name.lowercase().contains(q)
        }
    }
    // "Find in your library": songs from liked, playlists, downloads and history.
    val songMatches = remember(q, lib, downloads) {
        if (q.length < 2) emptyList() else (lib.likes + lib.playlists.flatMap { it.songs } +
            downloads.values.filter { it.done }.map { it.song } + lib.history.map { it.song })
            .distinctBy { it.id }
            .filter { s -> listOf(s.title, s.artist, s.album).any { it.lowercase().contains(q) } }
            .take(40)
    }

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = { scope.launch { refreshing = true; graph.library.sync(); refreshing = false } },
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Your library", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                    val (icon, desc) = when (sync) {
                        SyncState.Syncing -> Icons.Rounded.CloudSync to "Syncing"
                        SyncState.Offline -> Icons.Rounded.CloudOff to "Offline — changes will sync later"
                        SyncState.Error -> Icons.Rounded.ErrorOutline to "Sync problem — check Settings"
                        SyncState.Idle -> Icons.Rounded.CloudDone to "Synced with your server"
                    }
                    IconButton(onClick = { finding = !finding; if (!finding) query = "" }) {
                        Icon(androidx.compose.material.icons.Icons.Rounded.Search, "Find in your library")
                    }
                    IconButton(onClick = { graph.library.scheduleSync() }) {
                        Icon(icon, desc, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Box {
                        IconButton(onClick = { newMenu = true }) { Icon(Icons.Rounded.Add, "New playlist or folder") }
                        androidx.compose.material3.DropdownMenu(expanded = newMenu, onDismissRequest = { newMenu = false }) {
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text("New playlist") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null) },
                                onClick = { newMenu = false; creating = true })
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text("New folder") },
                                leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, null) },
                                onClick = { newMenu = false; creatingFolder = true })
                        }
                    }
                }
            }
            if (finding) item {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text("Songs, artists, playlists…") },
                    leadingIcon = { Icon(androidx.compose.material.icons.Icons.Rounded.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(androidx.compose.material.icons.Icons.Rounded.Close, "Clear") }
                    },
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            if (songMatches.isNotEmpty()) {
                item {
                    Text("Songs in your library", style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 4.dp))
                }
                items(songMatches.size) { i ->
                    val s = songMatches[i]
                    com.adabala.naada.ui.components.SongRow(s, onClick = { graph.player.play(songMatches, i) }, onMore = { actionFor = s })
                }
            }
            if (q.isEmpty()) item {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickTile("Liked", "${lib.likes.size} songs", Icons.Rounded.Favorite,
                        Brush.linearGradient(LocalNaadaStyle.current.hero.take(2).reversed()), Modifier.weight(1f), nav::liked)
                    QuickTile("Downloads", "${downloads.values.count { it.done }} offline", Icons.Rounded.DownloadForOffline,
                        Brush.linearGradient(listOf(Brand.Teal, Brand.Purple)), Modifier.weight(1f), nav::downloads)
                }
            }
            if (q.isEmpty()) item {
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = nav::history).padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.History, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(16.dp))
                    Text("Recently played", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Text("${lib.history.size}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Playlists", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = { scope.launch { graph.settings.setLibraryGrid(!grid) } }) {
                        Icon(if (grid) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                            if (grid) "Show as list" else "Show as tiles")
                    }
                }
                if (lib.folders.size + topPlaylists.size > 2) Row(
                    Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("recent" to "Recent", "az" to "A–Z", "size" to "Most songs").forEach { (key, label) ->
                        androidx.compose.material3.FilterChip(selected = sort == key, onClick = { sort = key }, label = { Text(label) })
                    }
                }
                if (lib.folders.isNotEmpty() && topPlaylists.isNotEmpty()) com.adabala.naada.ui.components.GestureTip(
                    "tip_folder_drag", "Long-press a playlist and drop it on a folder to file it.")
            }
            if (entries.isEmpty() && q.isEmpty()) item {
                Text(
                    "Create playlists and folders with +, or from any song's ⋮ menu. They sync to your server, so they're safe across phones.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
            }
            if (grid) items(entries.chunked(2)) { pair ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    pair.forEach { item -> LibraryEntry(item, grid = true, modifier = Modifier.weight(1f)) }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            } else items(entries) { item -> LibraryEntry(item, grid = false) }
        }
        ScrollToTopButton(listState, tab = "library")
    }

    actionFor?.let { s -> com.adabala.naada.ui.components.SongActionsSheet(s, onDismiss = { actionFor = null }) }
    if (creatingFolder) {
        NameDialog("New folder", "", onDismiss = { creatingFolder = false }) { name ->
            graph.library.createFolder(name)
            creatingFolder = false
        }
    }
    if (creating) {
        NameDialog("New playlist", "", onDismiss = { creating = false }) { name ->
            val id = graph.library.createPlaylist(name)
            creating = false
            nav.userPlaylist(id)
        }
    }
}

@Composable
private fun QuickTile(title: String, subtitle: String, icon: ImageVector, brush: Brush, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(brush).clickable(onClick = onClick).padding(16.dp)
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(18.dp))
        Text(title, color = Color.White, style = MaterialTheme.typography.titleMedium)
        Text(subtitle, color = Color.White.copy(alpha = .8f), style = MaterialTheme.typography.bodySmall)
    }
}

/**
 * Cover for a playlist or folder. Playlists: four different covers → 2×2,
 * otherwise one cover. Folders ([mixed]): every album inside gets a share —
 * 2 side by side, 3 as one big + two small, 4 as 2×2.
 */
@Composable
fun PlaylistMosaic(images: List<String>, size: androidx.compose.ui.unit.Dp = 56.dp, mixed: Boolean = false, title: String = "") {
    val distinct = images.filter { !com.adabala.naada.ui.components.isPlaceholderArt(it) }.distinct()
    val imgs = when {
        mixed -> distinct.take(4)
        distinct.size >= 4 -> distinct.take(4)
        else -> distinct.take(1)
    }
    val sq = RoundedCornerShape(0.dp)
    Box(Modifier.size(size).clip(RoundedCornerShape(LocalNaadaStyle.current.corner * 0.7f)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        when (imgs.size) {
            // No covers yet: a colour of its own with the playlist's first letter.
            0 -> if (title.isNotBlank()) Box(
                Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.linearGradient(
                    listOf(MaterialTheme.colorScheme.primary.copy(alpha = .55f), LocalNaadaStyle.current.glow.copy(alpha = .35f)))),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.material3.Text(title.trim().take(1).uppercase(), color = androidx.compose.ui.graphics.Color.White,
                    fontFamily = com.adabala.naada.ui.theme.Sora, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    fontSize = (size.value * 0.36f).coerceAtLeast(14f).sp)
            } else Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, Modifier.align(Alignment.Center), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            1 -> Artwork(imgs[0], Modifier.fillMaxSize(), shape = sq)
            2 -> Row(Modifier.fillMaxSize()) {
                Artwork(imgs[0], Modifier.weight(1f).fillMaxHeight(), shape = sq)
                Artwork(imgs[1], Modifier.weight(1f).fillMaxHeight(), shape = sq)
            }
            3 -> Row(Modifier.fillMaxSize()) {
                Artwork(imgs[0], Modifier.weight(1f).fillMaxHeight(), shape = sq)
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Artwork(imgs[1], Modifier.weight(1f).fillMaxWidth(), shape = sq)
                    Artwork(imgs[2], Modifier.weight(1f).fillMaxWidth(), shape = sq)
                }
            }
            else -> Column(Modifier.fillMaxSize()) {
                Row(Modifier.weight(1f)) {
                    Artwork(imgs[0], Modifier.weight(1f).fillMaxSize(), shape = sq)
                    Artwork(imgs[1], Modifier.weight(1f).fillMaxSize(), shape = sq)
                }
                Row(Modifier.weight(1f)) {
                    Artwork(imgs[2], Modifier.weight(1f).fillMaxSize(), shape = sq)
                    Artwork(imgs[3], Modifier.weight(1f).fillMaxSize(), shape = sq)
                }
            }
        }
    }
}

@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }) },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onConfirm(name.trim()) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
