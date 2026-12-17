package com.adabala.naada.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adabala.naada.data.Song
import com.adabala.naada.ui.LocalGraph
import com.adabala.naada.ui.LocalNav
import com.adabala.naada.ui.components.*
import com.adabala.naada.ui.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate

// ── Family ───────────────────────────────────────────────────────────────────

/** Who's listening to what, and the playlist the whole family adds to. */
@Composable
fun FamilyScreen() {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by graph.settings.state.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    val l = rememberLoader("family-$tick") { graph.api.family() }
    // Refresh every 30 s while open, to see what changes.
    LaunchedEffect(Unit) { while (true) { delay(30_000); tick++ } }
    var menuFor by remember { mutableStateOf<Song?>(null) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackTitle("Family", "What everyone's playing")
        when (val s = l.state) {
            is Load.Loading -> LoadingBox()
            is Load.Failed -> MessageBox("Couldn't load", s.message, onAction = { l.reload() }, action = "Try again")
            is Load.Ready -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                val info = s.value
                item {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Share what I'm playing", style = MaterialTheme.typography.bodyLarge)
                            Text("Family on your Naada server can see your current song", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(settings.shareListening, { on ->
                            scope.launch {
                                graph.settings.setShareListening(on)
                                if (!on) runCatching { graph.api.putNowPlaying(null, false) }
                            }
                        })
                    }
                }
                item { SectionHeader("Listening now") }
                items(info.people, key = { it.id }) { p ->
                    val now = p.now
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = now != null) { now?.let { graph.player.play(listOf(it.song), 0) } }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box {
                            Avatar(p.name, p.color, 48.dp)
                            if (now?.playing == true) Box(Modifier.align(Alignment.BottomEnd).size(14.dp).clip(CircleShape)
                                .background(Color(0xFF22C55E)))
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.name + if (p.me) " (you)" else "", style = MaterialTheme.typography.titleSmall)
                            Text(
                                when {
                                    now == null -> "Not playing"
                                    now.playing -> "♪ ${now.song.title} · ${now.song.artist}"
                                    else -> "Paused · ${now.song.title}"
                                },
                                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = if (now?.playing == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (now != null) Artwork(now.song.image, Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)))
                    }
                }
                item {
                    SectionHeader("Family playlist",
                        action = if (info.playlist.songs.isNotEmpty()) "Play all" else null,
                        onAction = { graph.player.play(info.playlist.songs.map { it.toSong() }, 0) })
                }
                if (info.playlist.songs.isEmpty()) item {
                    Text("Empty so far. Anyone can add a song: open a song's menu and tap \"Add to family playlist\".",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp))
                }
                items(info.playlist.songs, key = { "f" + it.id }) { fs ->
                    val song = fs.toSong()
                    Row(
                        Modifier.fillMaxWidth().clickable { graph.player.play(info.playlist.songs.map { it.toSong() }, info.playlist.songs.indexOf(fs)) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Artwork(song.image, Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(song.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${song.artist}${if (fs.addedBy.isNotBlank()) " · added by ${fs.addedBy}" else ""}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = {
                            scope.launch {
                                runCatching { graph.api.familyRemove(song.id) }.onSuccess { tick++ }
                                    .onFailure { toast(context, "Couldn't remove") }
                            }
                        }) { Icon(Icons.Rounded.RemoveCircleOutline, "Remove from family playlist") }
                    }
                }
            }
        }
    }
}

/** For song menus: add one song to the family playlist. */
suspend fun addToFamily(graph: com.adabala.naada.AppGraph, song: Song): Boolean =
    runCatching { graph.api.familyAdd(listOf(song)) }.isSuccess

// ── Festivals ────────────────────────────────────────────────────────────────

/** Festivals Naada builds a playlist for, with dates (checked against 2026–27 panchang listings). */
internal data class Festival(val name: String, val date: LocalDate, val queries: List<String>, val colours: List<Color>)

internal val FESTIVALS = listOf(
    Festival("Christmas", LocalDate.of(2026, 12, 25), listOf("Christmas songs", "Jesus devotional songs"), listOf(Color(0xFFDC2626), Color(0xFF16A34A))),
    Festival("New Year", LocalDate.of(2027, 1, 1), listOf("new year party songs", "celebration songs"), listOf(Color(0xFF7C3AED), Color(0xFFF59E0B))),
    Festival("Sankranti", LocalDate.of(2027, 1, 14), listOf("Sankranti songs", "Bhogi songs", "harvest festival songs"), listOf(Color(0xFFF59E0B), Color(0xFFEA580C))),
    Festival("Maha Shivaratri", LocalDate.of(2027, 3, 6), listOf("Shiva devotional songs", "Shivaratri songs"), listOf(Color(0xFF1E3A8A), Color(0xFF6366F1))),
    Festival("Holi", LocalDate.of(2027, 3, 22), listOf("Holi songs", "colours festival songs"), listOf(Color(0xFFEC4899), Color(0xFF22C55E))),
    Festival("Ugadi", LocalDate.of(2027, 4, 7), listOf("Ugadi songs", "Telugu new year songs"), listOf(Color(0xFF65A30D), Color(0xFFF59E0B))),
    Festival("Sri Rama Navami", LocalDate.of(2027, 4, 15), listOf("Sri Rama devotional songs", "Rama Navami songs"), listOf(Color(0xFFEA580C), Color(0xFFDC2626))),
    Festival("Raksha Bandhan", LocalDate.of(2027, 8, 17), listOf("Rakhi songs", "brother sister songs"), listOf(Color(0xFFDB2777), Color(0xFFF59E0B))),
    Festival("Krishnashtami", LocalDate.of(2027, 8, 25), listOf("Krishna devotional songs", "Janmashtami songs"), listOf(Color(0xFF2563EB), Color(0xFFF59E0B))),
    Festival("Vinayaka Chavithi", LocalDate.of(2027, 9, 4), listOf("Vinayaka Chavithi songs", "Ganesh devotional songs"), listOf(Color(0xFFEA580C), Color(0xFFDC2626))),
    Festival("Dasara", LocalDate.of(2027, 10, 9), listOf("Dasara songs", "Durga devotional songs"), listOf(Color(0xFFB91C1C), Color(0xFFF59E0B))),
    Festival("Deepavali", LocalDate.of(2027, 10, 29), listOf("Deepavali songs", "Diwali songs"), listOf(Color(0xFFF59E0B), Color(0xFF7C2D12))),
)

/** The festival to feature: from 10 days before until 2 days after. */
internal fun upcomingFestival(today: LocalDate = LocalDate.now()): Festival? =
    FESTIVALS.firstOrNull { !today.isBefore(it.date.minusDays(10)) && !today.isAfter(it.date.plusDays(2)) }

/** Home / Explore tile for the coming festival. Tapping builds and plays the playlist. */
@Composable
fun FestivalCard(modifier: Modifier = Modifier) {
    val f = upcomingFestival() ?: return
    val graph = LocalGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val days = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), f.date)
    val whenText = when {
        days > 1 -> "in $days days"
        days == 1L -> "tomorrow"
        days == 0L -> "today"
        else -> "this week"
    }
    Row(
        modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(f.colours)).clickable(enabled = !busy) {
                busy = true
                scope.launch {
                    val lang = graph.currentLang()
                    val langWord = mapOf("te" to "Telugu", "hi" to "Hindi", "ta" to "Tamil", "en" to "").let { it[lang] ?: lang }
                    val songs = f.queries.map { q -> async { runCatching { graph.api.searchSongs("$langWord $q".trim()).songs }.getOrDefault(emptyList()) } }
                        .flatMap { it.await() }.distinctBy { it.id }
                    busy = false
                    if (songs.isEmpty()) toast(context, "Couldn't find ${f.name} songs right now")
                    else { graph.player.play(songs.shuffled().take(40), 0); toast(context, "Playing your ${f.name} playlist") }
                }
            }.padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("${f.name} is $whenText", color = Color.White, style = MaterialTheme.typography.titleMedium)
            Text("A playlist for the festival, in your language", color = Color.White.copy(alpha = .85f), style = MaterialTheme.typography.bodySmall)
        }
        if (busy) CircularProgressIndicator(Modifier.size(26.dp), color = Color.White, strokeWidth = 2.dp)
        else Icon(Icons.Rounded.PlayCircle, "Play", tint = Color.White, modifier = Modifier.size(40.dp))
    }
}

// ── Car mode ─────────────────────────────────────────────────────────────────

object CarMode { val on = MutableStateFlow(false) }

/** Big buttons, big text, nothing else — for driving. Keeps the screen on. */
@Composable
fun CarModeScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val ui by graph.player.ui.collectAsState()
    val lib by graph.library.library.collectAsState()
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    androidx.activity.compose.BackHandler { CarMode.on.value = false }
    val song = ui.song
    val liked = song != null && lib.likes.any { it.id == song.id }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    fun tap() = haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
    Column(
        Modifier.fillMaxSize().background(Color.Black).systemBarsPadding().padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Car mode", color = Color.White.copy(alpha = .6f), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = { CarMode.on.value = false }) { Text("Exit", color = Color.White, fontSize = 20.sp) }
        }
        Spacer(Modifier.weight(.6f))
        Text(song?.title ?: "Nothing playing", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        Text(song?.artist.orEmpty(), color = Color.White.copy(alpha = .7f), fontSize = 22.sp, textAlign = TextAlign.Center, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            CarButton(Icons.Rounded.SkipPrevious, "Previous", 96) { tap(); graph.player.previous() }
            CarButton(if (ui.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/pause", 132, primary = true) { tap(); graph.player.togglePlay() }
            CarButton(Icons.Rounded.SkipNext, "Next", 96) { tap(); graph.player.next() }
        }
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            CarButton(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (liked) "Liked" else "Like", 84) {
                tap(); song?.let { graph.library.toggleLike(it) }
            }
            CarButton(Icons.Rounded.Mic, "Voice search", 84) { tap(); CarMode.on.value = false; nav.search(voice = true) }
        }
        Spacer(Modifier.weight(.4f))
    }
}

@Composable
private fun CarButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, size: Int, primary: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(size.dp).clip(CircleShape)
            .background(if (primary) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = .12f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = if (primary) MaterialTheme.colorScheme.onPrimary else Color.White, modifier = Modifier.size((size * .5f).dp))
    }
}
