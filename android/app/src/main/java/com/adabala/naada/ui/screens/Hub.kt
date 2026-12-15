package com.adabala.naada.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwitchAccount
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adabala.naada.playback.FocusController
import com.adabala.naada.ui.LocalGraph
import com.adabala.naada.ui.LocalNav
import com.adabala.naada.ui.components.HudLabel
import com.adabala.naada.ui.theme.LocalNaadaStyle
import com.adabala.naada.ui.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ── Shared pieces ───────────────────────────────────────────────────────────

@Composable
private fun HubHeader(kicker: String, title: String) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp)) {
        HudLabel(kicker)
        Text(title, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A glass tile with a coloured glyph — the building block of Explore and You. */
@Composable
private fun HubTile(icon: ImageVector, title: String, body: String, tint: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).background(cs.surfaceContainer)
            .border(1.dp, cs.outlineVariant, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick).padding(14.dp)
    ) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(tint.copy(alpha = .18f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(body, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TileGrid(tiles: List<@Composable (Modifier) -> Unit>) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        tiles.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { it(Modifier.weight(1f)) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

// ── Explore: search + every way to discover ─────────────────────────────────

private val MOODS = listOf("Rainy evening melodies", "Road trip energy", "Devotional morning", "Late-night unwind",
    "90s Telugu classics", "Workout pump", "Romantic duets", "Party hits")

@Composable
fun ExploreScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val lang = graph.currentLang()
    val style = LocalNaadaStyle.current
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        HubHeader("Explore", "Discover")
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().height(52.dp).clip(RoundedCornerShape(26.dp))
                .background(cs.surfaceContainerHigh).border(1.dp, cs.outline, RoundedCornerShape(26.dp))
                .clickable { nav.search() }.padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Search, null, tint = cs.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            Text("Songs, albums, artists, podcasts", color = cs.onSurfaceVariant, modifier = Modifier.weight(1f))
            IconButton(onClick = { nav.search(voice = true) }) { Icon(Icons.Rounded.Mic, "Voice search", tint = cs.primary) }
        }
        Spacer(Modifier.height(10.dp))
        TileGrid(listOf(
            { m -> HubTile(Icons.AutoMirrored.Rounded.TrendingUp, "Naada Top 50", "Combined charts by language", cs.primary, m) { nav.hits(lang) } },
            { m -> HubTile(Icons.Rounded.NewReleases, "Fresh releases", "New and pre-release film songs", style.glow, m) { nav.fresh(lang) } },
            { m -> HubTile(Icons.Rounded.Album, "New albums", "Latest from JioSaavn", cs.primary, m) { nav.newReleases(lang) } },
            { m -> HubTile(Icons.AutoMirrored.Rounded.QueueMusic, "Curated playlists", "Hand-picked collections", style.glow, m) { nav.featured(lang) } },
            { m -> HubTile(Icons.Rounded.Podcasts, "Podcasts", "Shows, in your language", cs.primary, m) { nav.podcasts() } },
            { m -> HubTile(Icons.Rounded.Newspaper, "My briefing", "Today's news, your order", style.glow, m) { nav.briefing() } },
            { m -> HubTile(Icons.AutoMirrored.Rounded.TrendingUp, "JioSaavn charts", "Top songs on JioSaavn", cs.primary, m) { nav.charts(lang) } },
            { m -> HubTile(Icons.Rounded.CenterFocusStrong, "Focus", "Timed sessions with music", style.glow, m) { nav.focus() } },
        ))
        Spacer(Modifier.height(18.dp))
        HudLabel("Moods", Modifier.padding(start = 20.dp, bottom = 8.dp), color = cs.onSurfaceVariant)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(MOODS) { m ->
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(listOf(cs.primary.copy(alpha = .25f), style.glow.copy(alpha = .2f))))
                        .border(1.dp, cs.outlineVariant, RoundedCornerShape(50)).clickable { nav.mood(m) }.padding(horizontal = 16.dp, vertical = 10.dp)
                ) { Text(m, style = MaterialTheme.typography.labelLarge) }
            }
        }
    }
}

// ── You: everything personal in one place ───────────────────────────────────

@Composable
fun YouScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val profiles by graph.profiles.state.collectAsState()
    val sync by graph.library.syncState.collectAsState()
    val settings by graph.settings.state.collectAsState()
    val focusState by graph.focus.state.collectAsState()
    val style = LocalNaadaStyle.current
    val cs = MaterialTheme.colorScheme
    val me = profiles.current
    val focusMin = remember(focusState.phase) { graph.focus.minutesThisMonth() }
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        HubHeader("You", me?.name ?: "Your space")
        Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (me != null) Avatar(me.name, me.color, 56.dp) else Icon(Icons.Rounded.AccountCircle, null, Modifier.size(56.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(when { me == null -> "Using the owner's library"; me.isAdmin -> "Owner"; else -> "Profile" },
                    style = MaterialTheme.typography.titleSmall)
                Text(syncLabel(sync), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                if (focusMin > 0) Text("$focusMin min of focus this month", style = MaterialTheme.typography.bodySmall, color = style.glow)
            }
            OutlinedButton(onClick = { nav.profiles() }) { Text(if (profiles.profiles.size > 1) "Switch" else "Profiles") }
        }
        HudLabel("Music language", Modifier.padding(start = 20.dp, top = 14.dp), color = cs.onSurfaceVariant)
        val lang = graph.currentLang()
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(LANGS) { (code, label) -> FilterChip(selected = lang == code, onClick = { graph.setLang(code) }, label = { Text(label) }) }
        }
        Spacer(Modifier.height(8.dp))
        TileGrid(listOf(
            { m -> HubTile(Icons.Rounded.Insights, "Your month", "Minutes, top songs, streaks", cs.primary, m) { nav.wrapped() } },
            { m -> HubTile(Icons.Rounded.CenterFocusStrong, "Focus", if (focusState.phase == FocusController.Phase.Off) "Start a session" else "Session running", style.glow, m) { nav.focus() } },
            { m -> HubTile(Icons.Rounded.Groups, "Listen together", "Play in sync with family", cs.primary, m) { nav.listen() } },
            { m -> HubTile(Icons.Rounded.Alarm, "Wake-up routine", "Music instead of a beep", style.glow, m) { nav.routine() } },
            { m -> HubTile(Icons.Rounded.Lightbulb, "Trivia", "Stories behind the songs", cs.primary, m) { nav.trivia() } },
            { m -> HubTile(Icons.Rounded.History, "History", "Everything you've played", style.glow, m) { nav.history() } },
            { m -> HubTile(Icons.Rounded.Favorite, "Liked songs", "Your favourites", cs.primary, m) { nav.liked() } },
            { m -> HubTile(Icons.Rounded.Download, "Downloads", "Play without data", style.glow, m) { nav.downloads() } },
        ))
        val libFollow by graph.library.library.collectAsState()
        if (libFollow.follows.isNotEmpty()) {
            HudLabel("Artists you follow", Modifier.padding(start = 20.dp, top = 14.dp), color = cs.onSurfaceVariant)
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(libFollow.follows, key = { it.id }) { a ->
                    Column(Modifier.width(76.dp).clip(RoundedCornerShape(12.dp)).clickable { nav.artist(a.id) },
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        com.adabala.naada.ui.components.Artwork(a.image, Modifier.size(64.dp).clip(androidx.compose.foundation.shape.CircleShape))
                        Text(a.name, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Column(Modifier.padding(horizontal = 8.dp)) {
            YouRow(Icons.Rounded.Palette, "Appearance", com.adabala.naada.ui.theme.ThemeChoice.of(settings.theme).label) { nav.settings() }
            YouRow(Icons.Rounded.PersonAdd, "Add a profile", "For family and friends") { nav.addProfile() }
            if (me?.isAdmin == true) YouRow(Icons.Rounded.SwitchAccount, "Family & friends", "Invites and profiles on your server") { nav.admin() }
            YouRow(Icons.Rounded.Settings, "Settings", "Server, playback, about") { nav.settings() }
        }
    }
}

@Composable
private fun YouRow(icon: ImageVector, title: String, body: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ── Focus sessions ──────────────────────────────────────────────────────────

private val FOCUS_PRESETS = listOf(Triple(25, 5, "25 / 5"), Triple(50, 10, "50 / 10"), Triple(90, 15, "90 / 15"))
private val FOCUS_SOUNDS = listOf("lofi" to "Lo-fi", "carnatic" to "Carnatic instrumental", "piano" to "Piano", "rain" to "Rain", "mine" to "My liked songs")

@Composable
fun FocusScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val st by graph.focus.state.collectAsState()
    val style = LocalNaadaStyle.current
    val cs = MaterialTheme.colorScheme
    var preset by remember { mutableStateOf(FOCUS_PRESETS.firstOrNull { it.first == st.workMin } ?: FOCUS_PRESETS[0]) }
    var sound by remember { mutableStateOf(st.sound) }
    var busy by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(st.phase) { while (st.phase != FocusController.Phase.Off) { now = System.currentTimeMillis(); delay(1000) } }
    val running = st.phase != FocusController.Phase.Off
    val remaining = if (running) (st.endsAt - now).coerceAtLeast(0) else preset.first * 60_000L
    val fraction = if (running) 1f - remaining.toFloat() / st.totalMs else 0f

    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = nav::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("Focus", style = MaterialTheme.typography.headlineSmall)
        }
        HudLabel(when (st.phase) {
            FocusController.Phase.Focus -> "Focus · round ${st.round}"
            FocusController.Phase.Break -> "Break · music paused"
            else -> "Ready"
        }, Modifier.padding(top = 8.dp))
        Box(Modifier.padding(24.dp).size(260.dp), contentAlignment = Alignment.Center) {
            val ringColor = if (st.phase == FocusController.Phase.Break) style.glow else cs.primary
            Canvas(Modifier.fillMaxSize()) {
                val sw = 10.dp.toPx()
                val r = size.minDimension / 2 - sw
                drawCircle(cs.outlineVariant, r, style = Stroke(sw))
                drawArc(Brush.sweepGradient(listOf(style.glow, ringColor, style.glow)), -90f, 360f * fraction, false,
                    topLeft = Offset(center.x - r, center.y - r), size = Size(r * 2, r * 2), style = Stroke(sw, cap = StrokeCap.Round))
            }
            val mins = remaining / 60_000; val secs = (remaining / 1000) % 60
            Text("%02d:%02d".format(mins, secs), fontSize = 54.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Light)
        }
        if (!running) {
            HudLabel("Work / break (minutes)", color = cs.onSurfaceVariant)
            Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FOCUS_PRESETS.forEach { p -> FilterChip(selected = preset == p, onClick = { preset = p }, label = { Text(p.third) }) }
            }
            HudLabel("Sound", color = cs.onSurfaceVariant)
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(FOCUS_SOUNDS) { (id, label) -> FilterChip(selected = sound == id, onClick = { sound = id }, label = { Text(label) }) }
            }
            Button(enabled = !busy, modifier = Modifier.padding(16.dp).height(52.dp).width(220.dp), onClick = {
                busy = true
                scope.launch {
                    graph.focus.start(preset.first, preset.second, sound)?.let { toast(context, it) }
                    busy = false
                }
            }) { Text(if (busy) "Starting…" else "Start focusing") }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (st.phase == FocusController.Phase.Break) OutlinedButton(onClick = { graph.focus.skipBreak() }) { Text("Skip break") }
                Button(onClick = { graph.focus.stop() }) { Text("End session") }
            }
        }
        Text("${graph.focus.minutesThisMonth()} minutes of focus this month",
            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(20.dp))
    }
}
