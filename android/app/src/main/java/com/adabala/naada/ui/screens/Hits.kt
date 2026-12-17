package com.adabala.naada.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adabala.naada.data.FreshReleases
import com.adabala.naada.data.HitItem
import com.adabala.naada.data.HitMiss
import com.adabala.naada.data.HitsChart
import com.adabala.naada.data.Song
import com.adabala.naada.ui.LocalGraph
import com.adabala.naada.ui.LocalNav
import com.adabala.naada.ui.components.Artwork
import com.adabala.naada.ui.components.Load
import com.adabala.naada.ui.components.LoadingBox
import com.adabala.naada.ui.components.MessageBox
import com.adabala.naada.ui.components.ScrollToTopButton
import com.adabala.naada.ui.components.SongActionsSheet
import com.adabala.naada.ui.components.SongCardShelf
import com.adabala.naada.ui.components.SongRow
import com.adabala.naada.ui.components.rememberLoader
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private val HIT_LANGS = listOf("telugu" to "Telugu", "hindi" to "Hindi", "tamil" to "Tamil", "english" to "English", "punjabi" to "Punjabi")
private val Up = Color(0xFF22C55E)
private val Down = Color(0xFFEF4444)

@Composable
private fun LangChips(lang: String, onPick: (String) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(HIT_LANGS) { (code, label) ->
            FilterChip(selected = code == lang, onClick = { onPick(code) }, label = { Text(label) })
        }
    }
}

@Composable
private fun TopBar(title: String, onRefresh: (() -> Unit)? = null) {
    val nav = LocalNav.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = nav::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
        if (onRefresh != null) IconButton(onClick = onRefresh) { Icon(Icons.Rounded.Refresh, "Refresh") }
    }
}

// ── Naada Top 50 ────────────────────────────────────────────────────────────

@Composable
fun HitsScreen(initialLang: String) {
    val graph = LocalGraph.current
    var lang by rememberSaveable { mutableStateOf(initialLang.ifBlank { "telugu" }) }
    var forceRefresh by remember { mutableStateOf(false) }
    val l = rememberLoader(lang) { graph.api.hits(lang, refresh = forceRefresh).also { forceRefresh = false } }
    // While the server is still putting it together, check back.
    // While the server is still building, check back every 8 s until it's done.
    // (The loader keeps showing the old result while refreshing, so "building"
    // doesn't flip between checks — a key-based effect would only retry once.)
    val latest by androidx.compose.runtime.rememberUpdatedState(l)
    LaunchedEffect(lang) {
        while (true) {
            delay(8000)
            val st = latest.state
            if (st is Load.Ready && !st.value.building) break      // built: stop checking
            if (st is Load.Ready && st.value.building && !latest.refreshing) latest.reload()
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("Naada Top 50", onRefresh = { forceRefresh = true; l.reload() })
        LangChips(lang) { lang = it }
        Spacer(Modifier.height(4.dp))
        when (val s = l.state) {
            is Load.Loading -> LoadingBox()
            is Load.Failed -> MessageBox("Couldn't load the chart", s.message, action = "Retry", onAction = l.reload)
            is Load.Ready -> if (s.value.items.isEmpty()) {
                if (s.value.building) Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    LoadingBox()
                    Text(s.value.message.ifBlank { "Putting the chart together…" }, textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
                } else MessageBox("No chart yet", "None of the charts could be reached just now. Try refresh in a bit.",
                    action = "Retry", onAction = l.reload)
            } else HitsList(s.value)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HitsList(c: HitsChart) {
    val graph = LocalGraph.current
    val ui by graph.player.ui.collectAsState()
    val songs = remember(c) { c.items.map { it.song } }
    var actionFor by remember { mutableStateOf<Song?>(null) }
    val listState = rememberLazyListState()
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("Ranked across ${c.sources.filter { it.ok }.joinToString(", ") { it.name }}",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Updated ${ago(c.updatedAt)}" + if (c.building) " · refreshing…" else "",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        c.sources.forEach { src ->
                            Row(
                                Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(if (src.ok) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber, null, Modifier.size(14.dp),
                                    tint = if (src.ok) Up else MaterialTheme.colorScheme.error)
                                Spacer(Modifier.width(4.dp))
                                Text(src.name, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${c.items.size} songs", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        FilledTonalIconButton(onClick = { graph.player.play(songs, shuffle = true) }) { Icon(Icons.Rounded.Shuffle, "Shuffle") }
                        Spacer(Modifier.width(8.dp))
                        FilledIconButton(onClick = { graph.player.play(songs, 0) }, modifier = Modifier.size(56.dp)) {
                            Icon(Icons.Rounded.PlayArrow, "Play", Modifier.size(32.dp))
                        }
                    }
                }
            }
            if (c.rising.isNotEmpty()) item {
                val r = c.rising.map { it.song }
                SongCardShelf("Breaking out", r, onPlay = { graph.player.play(r, it) })
                Spacer(Modifier.height(8.dp))
            }
            itemsIndexed(c.items) { i, h ->
                HitRow(h, playing = ui.song?.id == h.song.id,
                    onClick = { graph.player.play(songs, i) }, onMore = { actionFor = h.song })
            }
            if (c.notOnSaavn.isNotEmpty()) {
                item {
                    Text("Charting elsewhere, not on JioSaavn yet", style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp))
                    Text("They'll join the chart once JioSaavn has them.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
                }
                items(c.notOnSaavn) { MissRow(it) }
            }
            item {
                Text(
                    "How it's ranked: each chart gives points by position, songs on several charts earn a bonus, and every outside entry is matched to the exact JioSaavn song — anything we can't match confidently is listed above instead of guessed." +
                        (c.matchRate?.let { " Matched this time: ${(it * 100).toInt()}% of outside entries." } ?: ""),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp)
                )
            }
        }
        ScrollToTopButton(listState)
    }
    actionFor?.let { s -> SongActionsSheet(s, onDismiss = { actionFor = null }) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HitRow(h: HitItem, playing: Boolean, onClick: () -> Unit, onMore: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onMore)
            .padding(start = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.width(44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${h.rank}", fontWeight = FontWeight.Bold, fontSize = 18.sp,
                color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            val moved = h.moved
            when {
                h.isNew -> Text("NEW", color = MaterialTheme.colorScheme.primary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                moved != null && moved > 0 -> Text("▲$moved", color = Up, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                moved != null && moved < 0 -> Text("▼${-moved}", color = Down, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                moved == 0 -> Text("–", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            }
        }
        Artwork(h.song.image, size = 52.dp, shape = RoundedCornerShape(8.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(h.song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium,
                color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            Text(h.song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(3.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                h.ranks.entries.sortedBy { it.value }.forEach { (src, r) ->
                    Text(
                        "${short(src)} #$r", fontSize = 10.sp, maxLines = 1,
                        modifier = Modifier.clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 5.dp, vertical = 1.dp),
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }
        IconButton(onClick = onMore) { Icon(Icons.Rounded.MoreVert, "More", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

private fun short(src: String) = src.replace("Apple Music", "Apple").replace("JioSaavn", "Saavn")

@Composable
private fun MissRow(m: HitMiss) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(m.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(m.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .7f))
        }
        Text("${m.source} #${m.rank}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun ago(epoch: Double): String {
    if (epoch <= 0) return "just now"
    val mins = ((System.currentTimeMillis() / 1000.0 - epoch) / 60).toLong()
    return when {
        mins < 2 -> "just now"
        mins < 60 -> "$mins min ago"
        mins < 48 * 60 -> "${mins / 60} h ago"
        else -> "${mins / 1440} days ago"
    }
}

// ── Fresh singles ───────────────────────────────────────────────────────────

@Composable
fun FreshScreen(initialLang: String) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    var lang by rememberSaveable { mutableStateOf(initialLang.ifBlank { "telugu" }) }
    val l = rememberLoader(lang) { graph.api.fresh(lang) }
    var actionFor by remember { mutableStateOf<Song?>(null) }
    val ui by graph.player.ui.collectAsState()
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("Fresh releases", onRefresh = l.reload)
        LangChips(lang) { lang = it }
        when (val s = l.state) {
            is Load.Loading -> LoadingBox()
            is Load.Failed -> MessageBox("Couldn't load new releases", s.message, action = "Retry", onAction = l.reload)
            is Load.Ready -> FreshList(s.value, ui.song?.id, onMore = { actionFor = it }, onAlbum = { nav.album(it) })
        }
    }
    actionFor?.let { s -> SongActionsSheet(s, onDismiss = { actionFor = null }) }
}

@Composable
private fun FreshList(f: FreshReleases, playingId: String?, onMore: (Song) -> Unit, onAlbum: (String) -> Unit) {
    val graph = LocalGraph.current
    if (f.singles.isEmpty() && f.albums.isEmpty()) {
        MessageBox("Nothing new in the last few weeks", "Check back soon — this refreshes every few hours.")
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        if (f.singles.isNotEmpty()) {
            item {
                Row(Modifier.padding(start = 20.dp, end = 12.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("New singles", style = MaterialTheme.typography.titleLarge)
                        Text("Film songs released ahead of the full album, and new standalone songs",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FilledIconButton(onClick = { graph.player.play(f.singles, 0) }) { Icon(Icons.Rounded.PlayArrow, "Play all") }
                }
            }
            itemsIndexed(f.singles) { i, song ->
                Column {
                    SongRow(song, onClick = { graph.player.play(f.singles, i) }, onMore = { onMore(song) }, playing = playingId == song.id)
                    val tag = listOfNotNull(
                        if (song.preRelease && song.film.isNotBlank()) "Pre-release · ${song.film}" else song.film.ifBlank { null },
                        released(song.released),
                    ).joinToString(" · ")
                    if (tag.isNotBlank()) Text(tag, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 82.dp, bottom = 4.dp))
                }
            }
        }
        if (f.albums.isNotEmpty()) {
            item { Text("New albums", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 4.dp)) }
            items(f.albums) { a ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .clickable { onAlbum(a.id) }.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Artwork(a.image, size = 56.dp, shape = RoundedCornerShape(8.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull("${a.songs} songs", released(a.released), a.artist.ifBlank { null }).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (f.coming.isNotEmpty()) {
            item {
                Text("Out on YouTube, not on JioSaavn yet", style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp))
                Text("Usually a lyrical video before the audio release. They'll show up above once they land.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp))
            }
            items(f.coming) { MissRow(it) }
        }
    }
}

private fun released(iso: String): String? {
    val d = runCatching { LocalDate.parse(iso.take(10)) }.getOrNull() ?: return null
    return when (val days = ChronoUnit.DAYS.between(d, LocalDate.now())) {
        in Long.MIN_VALUE..0 -> "Out today"
        1L -> "Yesterday"
        in 2..13 -> "$days days ago"
        else -> "${days / 7} weeks ago"
    }
}
