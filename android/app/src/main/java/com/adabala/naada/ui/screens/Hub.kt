package com.adabala.naada.ui.screens

import androidx.compose.material.icons.rounded.FamilyRestroom

import androidx.compose.material.icons.rounded.DirectionsCar

import com.adabala.naada.ui.components.Load

import com.adabala.naada.ui.components.rememberLoader

import androidx.compose.material3.OutlinedTextField

import androidx.compose.material3.AlertDialog

import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight

import androidx.compose.material.icons.rounded.Edit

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
import androidx.compose.material.icons.rounded.GraphicEq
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

private val MOODS = listOf(
    Triple("Rainy evening", "Rainy evening melodies", listOf(Color(0xFF334155), Color(0xFF0EA5E9))),
    Triple("Road trip", "Road trip energy", listOf(Color(0xFFF97316), Color(0xFFEAB308))),
    Triple("Devotional morning", "Devotional morning", listOf(Color(0xFFF59E0B), Color(0xFFDC2626))),
    Triple("Late-night unwind", "Late-night unwind", listOf(Color(0xFF312E81), Color(0xFF7C3AED))),
    Triple("90s classics", "90s Telugu classics", listOf(Color(0xFF9D174D), Color(0xFFF43F5E))),
    Triple("Workout", "Workout pump", listOf(Color(0xFF16A34A), Color(0xFF65A30D))),
    Triple("Romantic duets", "Romantic duets", listOf(Color(0xFFDB2777), Color(0xFFA855F7))),
    Triple("Party hits", "Party hits", listOf(Color(0xFF7C3AED), Color(0xFF06B6D4))),
)

@Composable
fun ExploreScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val lang = graph.currentLang()
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        HubHeader("Explore", "Discover")
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().height(52.dp).clip(RoundedCornerShape(26.dp))
                .background(cs.surfaceContainerHigh).border(1.dp, cs.outlineVariant, RoundedCornerShape(26.dp))
                .clickable { nav.search() }.padding(start = 18.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Search, null, tint = cs.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            Text("Search songs, artists…", color = cs.onSurfaceVariant, maxLines = 1, modifier = Modifier.weight(1f))
            IconButton(onClick = { nav.identify() }) { Icon(Icons.Rounded.GraphicEq, "What's this song?", tint = cs.primary) }
            IconButton(onClick = { nav.search(voice = true) }) { Icon(Icons.Rounded.Mic, "Voice search", tint = cs.primary) }
        }

        FestivalCard(Modifier.padding(top = 8.dp))
        // Charts, as real covers.
        val (top, fresh) = rememberChartCovers(lang)
        val label = lang.replaceFirstChar { it.uppercase() }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            com.adabala.naada.ui.components.CollageTile("Naada Top 50", "$label · this week", top, Color(0xFF7C3AED), Modifier.weight(1f)) { nav.hits(lang) }
            com.adabala.naada.ui.components.CollageTile("Fresh releases", "New film songs", fresh, Color(0xFF0EA5E9), Modifier.weight(1f)) { nav.fresh(lang) }
        }

        // Moods: each its own colour.
        com.adabala.naada.ui.components.SectionHeader("Moods & moments")
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MOODS.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (name, prompt, colours) ->
                        Box(
                            Modifier.weight(1f).height(72.dp).clip(RoundedCornerShape(16.dp))
                                .background(Brush.linearGradient(colours)).clickable { nav.mood(prompt) }.padding(14.dp)
                        ) {
                            Text(name, color = Color.White, style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.align(Alignment.BottomStart), maxLines = 2)
                        }
                    }
                }
            }
        }

        // New albums, with covers.
        val albums = rememberLoader("exp-albums-$lang") { graph.api.newReleases(lang).albums }
        (albums.state as? Load.Ready)?.value?.takeIf { it.isNotEmpty() }?.let { list ->
            com.adabala.naada.ui.components.SectionHeader("New albums", action = "See all", onAction = { nav.newReleases(lang) })
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(list.take(12), key = { it.id }) { a ->
                    com.adabala.naada.ui.components.CoverCard(a.title, a.artist, a.image, { nav.album(a.id) }, width = 132.dp)
                }
            }
        }

        // Curated playlists, with covers.
        val lists = rememberLoader("exp-pl-$lang") { graph.api.featured(lang).playlists }
        (lists.state as? Load.Ready)?.value?.takeIf { it.isNotEmpty() }?.let { list ->
            com.adabala.naada.ui.components.SectionHeader("Curated playlists", action = "See all", onAction = { nav.featured(lang) })
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(list.take(12), key = { it.id }) { p ->
                    com.adabala.naada.ui.components.CoverCard(p.title, p.count, p.image, { nav.playlist(p.id) }, width = 132.dp)
                }
            }
        }

        com.adabala.naada.ui.components.SectionHeader("More to explore")
        Column(Modifier.padding(horizontal = 8.dp)) {
            YouRow(Icons.Rounded.Podcasts, "Podcasts", "Shows in your language") { nav.podcasts() }
            YouRow(Icons.AutoMirrored.Rounded.TrendingUp, "JioSaavn charts", "Top songs on JioSaavn") { nav.charts(lang) }
        }
    }
}

// ── You: everything personal in one place ───────────────────────────────────

@Composable
fun YouScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val profiles by graph.profiles.state.collectAsState()
    val sync by graph.library.syncState.collectAsState()
    val focusState by graph.focus.state.collectAsState()
    val style = LocalNaadaStyle.current
    val cs = MaterialTheme.colorScheme
    val me = profiles.current
    val focusMin = remember(focusState.phase) { graph.focus.minutesThisMonth() }
    var editName by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("You", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = { nav.settings() }) { Icon(Icons.Rounded.Settings, "Settings") }
        }
        // Who you are — tap your name to change what Naada calls you.
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(cs.surfaceContainer).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (me != null) Avatar(me.name, me.color, 56.dp) else Icon(Icons.Rounded.AccountCircle, null, Modifier.size(56.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable(enabled = me != null) { editName = true }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Nicknames.get(context, me) ?: "Owner's library", style = MaterialTheme.typography.titleLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (me != null) Icon(Icons.Rounded.Edit, "Change name", tint = cs.onSurfaceVariant,
                        modifier = Modifier.padding(start = 6.dp).size(16.dp))
                }
                Text(listOfNotNull(if (me?.isAdmin == true) "Owner" else if (me != null) "Profile" else null, syncLabel(sync)).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                if (focusMin > 0) Text("$focusMin min of focus this month", style = MaterialTheme.typography.bodySmall, color = style.glow)
            }
            OutlinedButton(onClick = { nav.profiles() }) { Text(if (profiles.profiles.size > 1) "Switch" else "Profiles") }
        }
        if (editName && me != null) {
            var text by remember { mutableStateOf(Nicknames.get(context, me).orEmpty()) }
            AlertDialog(
                onDismissRequest = { editName = false },
                title = { Text("What should Naada call you?") },
                text = {
                    Column {
                        OutlinedTextField(text, { text = it.take(24) }, singleLine = true, label = { Text("Name") })
                        Text("Only changes greetings on this phone. You still sign in as ${me.name}.",
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                    }
                },
                confirmButton = { TextButton(onClick = { Nicknames.set(context, me.userId, text); editName = false }) { Text("Save") } },
                dismissButton = { TextButton(onClick = { editName = false }) { Text("Cancel") } },
            )
        }

        Text("Music language", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 20.dp, top = 14.dp))
        val lang = graph.currentLang()
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(LANGS) { (code, label) -> FilterChip(selected = lang == code, onClick = { graph.setLang(code) }, label = { Text(label) }) }
        }

        val libFollow by graph.library.library.collectAsState()
        if (libFollow.follows.isNotEmpty()) {
            Text("Artists you follow", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 20.dp, top = 10.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(libFollow.follows, key = { it.id }) { a ->
                    Column(Modifier.width(76.dp).clip(RoundedCornerShape(12.dp)).clickable { nav.artist(a.id) },
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        com.adabala.naada.ui.components.Artwork(a.image, Modifier.size(64.dp).clip(CircleShape))
                        Text(a.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        YouGroup("Your music") {
            YouRow(Icons.Rounded.Insights, "Your month", "Minutes, top songs, streaks") { nav.wrapped() }
            YouRow(Icons.Rounded.Favorite, "Liked songs", "Your favourites") { nav.liked() }
            YouRow(Icons.Rounded.Download, "Downloads", "Play without data") { nav.downloads() }
            YouRow(Icons.Rounded.History, "History", "Everything you've played") { nav.history() }
        }
        YouGroup("Features") {
            YouRow(Icons.Rounded.FamilyRestroom, "Family", "What everyone's playing, and a shared playlist") { nav.family() }
            YouRow(Icons.Rounded.Groups, "Listen together", "Play in sync with family") { nav.listen() }
            YouRow(Icons.Rounded.Alarm, "Wake-up routine", "Music instead of a beep") { nav.routine() }
            YouRow(Icons.Rounded.Lightbulb, "Trivia", "Stories behind the songs") { nav.trivia() }
            YouRow(Icons.Rounded.DirectionsCar, "Car mode", "Big buttons for driving") { nav.car() }
        }
        YouGroup("People") {
            YouRow(Icons.Rounded.PersonAdd, "Add a profile", "For family and friends") { nav.addProfile() }
            if (me?.isAdmin == true) YouRow(Icons.Rounded.SwitchAccount, "Family & friends", "Invites and profiles on your server") { nav.admin() }
        }
    }
}

/** A titled card holding a few rows. */
@Composable
private fun YouGroup(title: String, rows: @Composable () -> Unit) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, top = 18.dp, bottom = 6.dp))
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
        .background(MaterialTheme.colorScheme.surfaceContainer).padding(vertical = 4.dp)) { rows() }
}

@Composable
private fun YouRow(icon: ImageVector, title: String, body: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .6f))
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
