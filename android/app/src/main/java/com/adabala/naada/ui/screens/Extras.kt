package com.adabala.naada.ui.screens

import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.adabala.naada.data.MonthStats
import com.adabala.naada.playback.AlarmScheduler
import com.adabala.naada.playback.Routine
import com.adabala.naada.playback.RoutineRunner
import com.adabala.naada.playback.describeNext
import com.adabala.naada.ui.LocalGraph
import com.adabala.naada.ui.LocalNav
import com.adabala.naada.ui.components.Artwork
import com.adabala.naada.ui.components.Load
import com.adabala.naada.ui.components.LoadingBox
import com.adabala.naada.ui.components.MessageBox
import com.adabala.naada.ui.components.rememberLoader
import com.adabala.naada.ui.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.YearMonth
import java.time.format.DateTimeFormatter

// ── Made for you ────────────────────────────────────────────────────────────

@Composable
fun MixScreen(key: String) {
    val graph = LocalGraph.current
    val mixes by graph.mixes.mixes.collectAsState()
    val mix = mixes.firstOrNull { it.key == key }
    if (mix == null) {
        // Process restarted: rebuild, then this recomposes.
        LaunchedEffect(key) { graph.mixes.refresh(graph.profiles.state.value.active ?: "", graph.currentLang()) }
        LoadingBox()
        return
    }
    CollectionScaffold(mix.title, mix.subtitle, "", mix.songs, mosaicImages = mix.images,
        emptyTitle = "Nothing in this mix yet", emptyBody = "Play a few more songs and check back.")
}

// ── Wake-up routine ─────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoutineScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val r by graph.routine.routine.collectAsState()
    val lib by graph.library.library.collectAsState()
    val time = rememberTimePickerState(initialHour = r.hour, initialMinute = r.minute, is24Hour = false)
    fun save(f: (Routine) -> Routine) = graph.routine.save(f(graph.routine.routine.value))
    var picking by remember { mutableStateOf<String?>(null) }
    var soundCheck by remember { mutableStateOf(false) }
    if (picking == "song") SongPickerSheet(onDismiss = { picking = null }) { song ->
        save { it.copy(start = "song", startSong = song.forStorage()) }; picking = null
    }
    if (picking == "playlist") PlaylistPickerSheet(lib.playlists, onDismiss = { picking = null }) { id ->
        save { it.copy(start = "playlist:$id") }; picking = null
    }

    LaunchedEffect(time) {
        snapshotFlow { time.hour to time.minute }.collect { (h, m) ->
            if (h != graph.routine.routine.value.hour || m != graph.routine.routine.value.minute)
                save { it.copy(hour = h, minute = m) }
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = nav::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("Wake-up routine", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            Switch(checked = r.enabled, onCheckedChange = { on -> save { it.copy(enabled = on) } },
                modifier = Modifier.padding(end = 16.dp))
        }
        Text(
            "Wake up to music instead of a beep: something calm, then today's news, then your songs — rising gently in volume.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        Text(if (r.enabled) "Next: ${describeNext(r)}" else "Off", color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))

        PermissionNotes()

        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) { TimePicker(state = time) }

        RoutineSection("Days") {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("M", "T", "W", "T", "F", "S", "S").forEachIndexed { i, label ->
                    val day = i + 1
                    val on = day in r.days
                    Box(
                        Modifier.size(40.dp).clip(CircleShape)
                            .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable { save { it.copy(days = if (on) it.days - day else it.days + day) } },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(label, color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = r.days == setOf(1, 2, 3, 4, 5), onClick = { save { it.copy(days = setOf(1, 2, 3, 4, 5)) } }, label = { Text("Weekdays") })
                FilterChip(selected = r.days.size == 7, onClick = { save { it.copy(days = (1..7).toSet()) } }, label = { Text("Every day") })
            }
        }

        RoutineSection("Start with") {
            val chosenPlaylist = lib.playlists.firstOrNull { "playlist:${it.id}" == r.start }
            StartOption("Suprabhatam (devotional)", null, r.start == "devotional") { save { it.copy(start = "devotional") } }
            StartOption("Your liked songs", "${lib.likes.size} songs, shuffled", r.start == "liked") { save { it.copy(start = "liked") } }
            StartOption(
                "A song you love", if (r.start == "song") r.startSong?.let { "${it.title} · ${it.artist}" } else "Search any song",
                r.start == "song", action = if (r.start == "song") "Change" else "Search",
            ) { picking = "song" }
            StartOption(
                "One of your playlists", chosenPlaylist?.let { "${it.name} · ${it.songs.size} songs" } ?: "${lib.playlists.size} playlists",
                chosenPlaylist != null, action = if (chosenPlaylist != null) "Change" else "Choose",
            ) { picking = "playlist" }
            StartOption("Nothing — go straight on", null, r.start == "none") { save { it.copy(start = "none") } }
        }

        RoutineSection("Then") {
            ToggleRow("Today's news briefing", "Your chosen bulletins (set them up in Daily briefing)", r.briefing) { on -> save { it.copy(briefing = on) } }
            ToggleRow("Your music", "Songs from your recent listening", r.music) { on -> save { it.copy(music = on) } }
            ToggleRow("Fade in", "Start at a quarter volume and rise over 30 seconds", r.fadeIn) { on -> save { it.copy(fadeIn = on) } }
        }

        Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = {
                // A real test: the alarm fires in 1 minute, exactly as it will tomorrow.
                com.adabala.naada.playback.AlarmScheduler.snooze(context, 1)
                toast(context, "Ringing in 1 minute — lock your phone and wait")
            }) { Text("Test in 1 minute") }
            OutlinedButton(onClick = { soundCheck = true }) { Text("Sound check") }
        }
        if (soundCheck) SoundCheckDialog(onDismiss = { soundCheck = false })
        OutlinedButton(onClick = { nav.briefing() }, modifier = Modifier.padding(start = 20.dp)) { Text("Choose news sources") }
        Text(
            "The routine plays on your phone's alarm volume, like a normal alarm. If no sound comes out, the wake-up screen says why and rings your phone's own alarm tone instead. Some phones (Xiaomi, Oppo, Vivo) need Naada allowed to \"auto-start\" for alarms to fire reliably.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun StartOption(title: String, subtitle: String?, selected: Boolean, action: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (action != null) androidx.compose.material3.TextButton(onClick = onClick) { Text(action) }
    }
}

/** Search the whole catalogue and pick one song. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SongPickerSheet(onDismiss: () -> Unit, onPick: (com.adabala.naada.data.Song) -> Unit) {
    val graph = LocalGraph.current
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<com.adabala.naada.data.Song>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(q) {
        if (q.trim().length < 2) { results = emptyList(); return@LaunchedEffect }
        kotlinx.coroutines.delay(350)
        busy = true
        results = runCatching { graph.api.searchSongs(q.trim()).songs.take(25) }.getOrDefault(emptyList())
        busy = false
    }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().fillMaxSize(0.85f)) {
            Text("Wake up to…", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp))
            androidx.compose.material3.OutlinedTextField(
                value = q, onValueChange = { q = it }, singleLine = true,
                placeholder = { Text("Song, film or artist") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
            )
            if (busy) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            androidx.compose.foundation.lazy.LazyColumn {
                items(results.size) { i ->
                    val s = results[i]
                    com.adabala.naada.ui.components.SongRow(s, onClick = { onPick(s) }, onMore = { onPick(s) },
                        trailing = { androidx.compose.material3.TextButton(onClick = { onPick(s) }) { Text("Pick") } })
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistPickerSheet(playlists: List<com.adabala.naada.data.UserPlaylist>, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var q by remember { mutableStateOf("") }
    val shown = playlists.filter { q.isBlank() || it.name.contains(q.trim(), ignoreCase = true) }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().fillMaxSize(0.85f)) {
            Text("Choose a playlist", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp))
            androidx.compose.material3.OutlinedTextField(
                value = q, onValueChange = { q = it }, singleLine = true, placeholder = { Text("Find a playlist") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
            )
            androidx.compose.foundation.lazy.LazyColumn {
                items(shown.size) { i ->
                    val p = shown[i]
                    Row(Modifier.fillMaxWidth().clickable { onPick(p.id) }.padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${p.songs.size} songs", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionNotes() {
    val context = LocalContext.current
    val exactOk = AlarmScheduler.canSchedule(context)
    val fullScreenOk = Build.VERSION.SDK_INT < 34 ||
        context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
    if (exactOk && fullScreenOk) return
    Column(
        Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.errorContainer).padding(14.dp)
    ) {
        if (!exactOk) {
            Text("Allow Naada to set alarms so the routine starts on time.", color = MaterialTheme.colorScheme.onErrorContainer)
            OutlinedButton(onClick = {
                if (Build.VERSION.SDK_INT >= 31) runCatching {
                    context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")))
                }
            }) { Text("Allow alarms") }
        }
        if (!fullScreenOk) {
            Text("Allow full-screen alerts so the wake-up screen shows over your lock screen.", color = MaterialTheme.colorScheme.onErrorContainer)
            OutlinedButton(onClick = {
                if (Build.VERSION.SDK_INT >= 34) runCatching {
                    context.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}")))
                }
            }) { Text("Allow full-screen") }
        }
    }
}

@Composable
private fun RoutineSection(title: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(6.dp))
        content()
        Spacer(Modifier.height(8.dp))
        HorizontalDivider()
    }
}

@Composable
private fun ToggleRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

// ── Naada Wrapped: your month in music ──────────────────────────────────────

@Composable
fun WrappedScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var month by remember { mutableStateOf(YearMonth.now()) }
    val l = rememberLoader(month.toString()) { graph.api.monthStats(month.toString()) }
    val layer = rememberGraphicsLayer()
    val who = graph.profiles.state.value.current?.name.orEmpty()

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = nav::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("Your month in music", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            val ready = (l.state as? Load.Ready)?.value?.plays?.let { it > 0 } == true
            if (ready) IconButton(onClick = {
                scope.launch {
                    val bmp = layer.toImageBitmap().asAndroidBitmap()
                    val uri = withContext(Dispatchers.IO) {
                        val dir = File(context.cacheDir, "share").apply { mkdirs() }
                        val f = File(dir, "naada-$month.png")
                        f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                        FileProvider.getUriForFile(context, "${context.packageName}.files", f)
                    }
                    val send = Intent(Intent.ACTION_SEND).setType("image/png")
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .putExtra(Intent.EXTRA_TEXT, "My ${month.format(DateTimeFormatter.ofPattern("MMMM"))} on Naada 🎶")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(Intent.createChooser(send, "Share your month"))
                }
            }) { Icon(Icons.Rounded.Share, "Share") }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { month = month.minusMonths(1) }) { Icon(Icons.Rounded.ChevronLeft, "Previous month") }
            Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            IconButton(enabled = month < YearMonth.now(), onClick = { month = month.plusMonths(1) }) {
                Icon(Icons.Rounded.ChevronRight, "Next month")
            }
        }
        when (val s = l.state) {
            is Load.Loading -> LoadingBox()
            is Load.Failed -> MessageBox("Couldn't load your stats", s.message, action = "Retry", onAction = l.reload)
            is Load.Ready -> if (s.value.plays == 0) {
                MessageBox("No listening this month", "Play some music and your month will fill up here.")
            } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Box(Modifier.drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                }) { WrappedCard(s.value, month, who) }
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

@Composable
private fun WrappedCard(st: MonthStats, month: YearMonth, who: String) {
    val gold = Color(0xFFFFC857)
    Column(
        Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF2B0F4C), Color(0xFF6A1B4D), Color(0xFFB4441E))))
            .padding(24.dp)
    ) {
        Text("NAADA · నాద", color = gold, style = MaterialTheme.typography.labelLarge, letterSpacing = 3.sp)
        Text(
            (if (who.isNotBlank()) "$who's " else "Your ") + month.format(DateTimeFormatter.ofPattern("MMMM")),
            color = Color.White, style = MaterialTheme.typography.headlineSmall
        )
        Spacer(Modifier.height(18.dp))
        Text("%,d".format(st.minutes), color = Color.White, fontSize = 64.sp, fontWeight = FontWeight.Black, lineHeight = 64.sp)
        Text("minutes of music", color = Color.White.copy(alpha = .8f))
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Stat("${st.plays}", "plays")
            Stat("${st.uniqueSongs}", "songs")
            Stat("${st.daysActive}", "days")
            Stat("${st.longestStreak}", "day streak")
        }
        st.busiestHour?.let { h ->
            Spacer(Modifier.height(14.dp))
            val label = when (h) { in 4..11 -> "a morning listener"; in 12..16 -> "an afternoon listener"; in 17..21 -> "an evening listener"; else -> "a night owl" }
            Text("You're $label — most plays around ${hourLabel(h)}", color = gold, style = MaterialTheme.typography.bodyMedium)
        }
        if (st.topSongs.isNotEmpty()) {
            Spacer(Modifier.height(20.dp))
            Text("Top songs", color = Color.White, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            st.topSongs.take(5).forEachIndexed { i, sp ->
                Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", color = gold, fontWeight = FontWeight.Bold, modifier = Modifier.width(22.dp))
                    Artwork(sp.song.image, size = 42.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(sp.song.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(sp.song.artist, color = Color.White.copy(alpha = .7f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Text("${sp.plays}×", color = Color.White.copy(alpha = .8f), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        if (st.topArtists.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            Text("Top artists", color = Color.White, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            st.topArtists.take(5).forEachIndexed { i, a ->
                Text("${i + 1}. ${a.name}", color = Color.White.copy(alpha = if (i == 0) 1f else .85f),
                    fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 2.dp))
            }
        }
        if (st.languages.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            Text("Languages", color = Color.White, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            val total = st.languages.sumOf { it.plays }.coerceAtLeast(1)
            st.languages.take(4).forEach { lp ->
                val frac = lp.plays.toFloat() / total
                Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(lp.language.replaceFirstChar { it.uppercase() }.ifBlank { "Other" }, color = Color.White,
                        modifier = Modifier.width(84.dp), maxLines = 1)
                    Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(Color.White.copy(alpha = .15f))) {
                        Box(Modifier.fillMaxWidth(frac).height(10.dp).clip(RoundedCornerShape(5.dp)).background(gold))
                    }
                    Text(" ${(frac * 100).toInt()}%", color = Color.White.copy(alpha = .8f), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(label, color = Color.White.copy(alpha = .7f), style = MaterialTheme.typography.labelSmall)
    }
}

private fun hourLabel(h: Int) = "${if (h % 12 == 0) 12 else h % 12} ${if (h < 12) "AM" else "PM"}"
