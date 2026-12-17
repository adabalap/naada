package com.adabala.naada.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BedtimeOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.adabala.naada.ui.theme.LocalNaadaStyle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.adabala.naada.data.Song
import com.adabala.naada.playback.PlayerUi
import com.adabala.naada.ui.LocalGraph
import com.adabala.naada.ui.components.Artwork
import com.adabala.naada.ui.components.Load
import com.adabala.naada.ui.components.SongActionsSheet
import com.adabala.naada.ui.components.formatTime
import com.adabala.naada.ui.components.rememberArtColors
import com.adabala.naada.ui.components.rememberLoader
import com.adabala.naada.ui.theme.Brand
import com.adabala.naada.ui.toast
import kotlin.math.abs

private enum class Panel { Art, Lyrics, Story, Queue }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NowPlayingScreen(onClose: () -> Unit, startOnQueue: Boolean = false) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val ui by graph.player.ui.collectAsState()
    val lib by graph.library.library.collectAsState()
    val downloads by graph.playback.downloads.collectAsState()
    val sleep by graph.player.sleep.collectAsState()
    val song = ui.song ?: return
    val art = rememberArtColors(song.image)
    val liked = lib.likes.any { it.id == song.id }
    val dl = downloads[song.id]
    var panel by remember(startOnQueue) { mutableStateOf(if (startOnQueue) Panel.Queue else Panel.Art) }
    val orbit = LocalNaadaStyle.current.orbit
    var showActions by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var dragY by remember { mutableFloatStateOf(0f) }

    val bgTop = art?.dark ?: Brand.Night
    Surface(color = Color.Black, modifier = Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { translationY = dragY.coerceAtLeast(0f) }
                .background(
                    if (orbit) Brush.verticalGradient(listOf(
                        (art?.vibrant ?: bgTop).copy(alpha = .38f).compositeOver(bgTop.copy(alpha = .7f).compositeOver(Color(0xFF05060B))),
                        bgTop.copy(alpha = .35f).compositeOver(Color(0xFF05060B)), Color(0xFF020308)))
                    else Brush.verticalGradient(listOf((art?.vibrant ?: bgTop).copy(alpha = .35f).compositeOver(bgTop), bgTop, Color(0xFF0B0710)))
                )
        ) {
            if (orbit) com.adabala.naada.ui.components.Starfield()
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp)) {
                // Top bar — drag it down to close.
                Row(
                    Modifier.fillMaxWidth().pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = { if (dragY > 220f) onClose(); dragY = 0f },
                            onDragCancel = { dragY = 0f },
                        ) { _, delta -> dragY += delta }
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Close", tint = Color.White, modifier = Modifier.size(32.dp)) }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (orbit) com.adabala.naada.ui.components.HudLabel("Now playing", color = LocalNaadaStyle.current.glow)
                        else Text("NOW PLAYING", color = Color.White.copy(alpha = .6f), fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(song.album.ifBlank { song.artist }, color = Color.White, style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    }
                    val navL = com.adabala.naada.ui.LocalNav.current
                    com.adabala.naada.playback.CastButton(Color.White)
                    IconButton(onClick = { navL.listen() }) {
                        Icon(Icons.Rounded.Groups, "Listen together", tint = Color.White)
                    }
                    IconButton(onClick = { showActions = true }) { Icon(Icons.Rounded.MoreVert, "More", tint = Color.White) }
                }

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    AnimatedContent(panel, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(180)) }, label = "panel") { p ->
                        when (p) {
                            Panel.Art -> ArtPanel(song, ui)
                            Panel.Lyrics -> if (song.isPodcast) NotesPanel(song) else LyricsPanel(song, ui.positionMs)
                            Panel.Story -> StoryPanel(song)
                            Panel.Queue -> QueuePanel(ui)
                        }
                    }
                }

                // The current lyric line, live under the cover (tap for all lyrics).
                if (!song.isPodcast && panel == Panel.Art) LiveLyricLine(song, ui.positionMs, art?.vibrant) { panel = Panel.Lyrics }

                // Title row (the artist name opens the artist)
                val goToArtist = com.adabala.naada.ui.components.rememberGoToArtist()
                if (!song.isPodcast) com.adabala.naada.ui.components.GestureTip("tip_player",
                    "Double-tap the cover to like. Tap the artist's name to open their page.",
                    Modifier.padding(top = 8.dp), onDark = true)
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(song.title, color = Color.White, style = MaterialTheme.typography.headlineSmall,
                            maxLines = 1, modifier = Modifier.basicMarquee())
                        Text(song.artist, color = Color.White.copy(alpha = .7f), style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable(enabled = !song.isPodcast && song.artist.isNotBlank()) {
                                onClose(); goToArtist(song)
                            })
                    }
                    val heartScale by animateFloatAsState(if (liked) 1.15f else 1f, spring(dampingRatio = .35f), label = "heart")
                    val haptics = LocalHapticFeedback.current
                    if (!song.isPodcast) IconButton(onClick = { graph.library.toggleLike(song); haptics.performHapticFeedback(HapticFeedbackType.LongPress) }) {
                        Icon(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Like",
                            tint = if (liked) Brand.Rose else Color.White, modifier = Modifier.size(28.dp).scale(heartScale))
                    }
                }

                SeekBar(ui, onSeek = { graph.player.seekTo(it) })

                // Transport
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    // Episodes: jump back 10 s / ahead 30 s instead of shuffle / repeat.
                    if (song.isPodcast) IconButton(onClick = { graph.player.skipBy(-10_000) }) {
                        Icon(Icons.Rounded.Replay10, "Back 10 seconds", tint = Color.White, modifier = Modifier.size(30.dp))
                    } else IconButton(onClick = graph.player::toggleShuffle) {
                        Icon(Icons.Rounded.Shuffle, "Shuffle", tint = if (ui.shuffle) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = .7f))
                    }
                    val tapFeel = LocalHapticFeedback.current
                    val big = com.adabala.naada.ui.theme.LocalLargeButtons.current
                    IconButton(onClick = { tapFeel.performHapticFeedback(HapticFeedbackType.TextHandleMove); graph.player.previous() }, modifier = Modifier.size(56.dp)) {
                        Icon(Icons.Rounded.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(40.dp))
                    }
                    Box(
                        Modifier.size(if (big) 88.dp else 76.dp).clip(CircleShape).background(Color.White)
                            .clickable { tapFeel.performHapticFeedback(HapticFeedbackType.TextHandleMove); graph.player.togglePlay() },
                        contentAlignment = Alignment.Center
                    ) {
                        if (ui.buffering && !ui.isPlaying) CircularProgressIndicator(Modifier.size(30.dp), color = Color.Black, strokeWidth = 3.dp)
                        else Icon(if (ui.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/pause",
                            tint = art?.dark?.takeIf { it.luminance() < .35f } ?: Color.Black, modifier = Modifier.size(42.dp))
                    }
                    IconButton(onClick = { tapFeel.performHapticFeedback(HapticFeedbackType.TextHandleMove); graph.player.next() }, modifier = Modifier.size(56.dp)) {
                        Icon(Icons.Rounded.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(40.dp))
                    }
                    if (song.isPodcast) IconButton(onClick = { graph.player.skipBy(30_000) }) {
                        Icon(Icons.Rounded.Forward30, "Ahead 30 seconds", tint = Color.White, modifier = Modifier.size(30.dp))
                    } else IconButton(onClick = graph.player::cycleRepeat) {
                        Icon(
                            if (ui.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, "Repeat",
                            tint = if (ui.repeatMode != Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = .7f)
                        )
                    }
                }

                // Panels + tools
                Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    if (song.isPodcast) {
                        PanelButton(Icons.AutoMirrored.Rounded.Notes, "Notes", panel == Panel.Lyrics) { panel = if (panel == Panel.Lyrics) Panel.Art else Panel.Lyrics }
                        SpeedButton(ui.speed) { graph.player.setPodcastSpeed(it) }
                    } else {
                        PanelButton(Icons.Rounded.Lyrics, "Lyrics", panel == Panel.Lyrics) { panel = if (panel == Panel.Lyrics) Panel.Art else Panel.Lyrics }
                        PanelButton(Icons.Rounded.AutoAwesome, "Story", panel == Panel.Story) { panel = if (panel == Panel.Story) Panel.Art else Panel.Story }
                    }
                    PanelButton(Icons.AutoMirrored.Rounded.QueueMusic, "Queue", panel == Panel.Queue) { panel = if (panel == Panel.Queue) Panel.Art else Panel.Queue }
                    if (!song.isPodcast) SoundButton()
                    PanelButton(if (sleep != null) Icons.Rounded.Bedtime else Icons.Rounded.BedtimeOff, sleepLabel(sleep), sleep != null) { showSleep = true }
                    PanelButton(if (dl?.done == true) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                        when { dl?.done == true -> "Saved"; dl?.active == true -> "${dl.percent.toInt().coerceAtLeast(0)}%"; else -> "Save" },
                        dl?.done == true) {
                        if (dl == null || dl.failed) { graph.player.download(listOf(song)); toast(context, "Downloading for offline") }
                    }
                }
            }
        }
    }

    if (showActions) SongActionsSheet(song, onDismiss = { showActions = false })
    if (showSleep) SleepDialog(onPick = { graph.player.setSleepTimer(it); showSleep = false }, onDismiss = { showSleep = false })
}

private fun sleepLabel(t: com.adabala.naada.playback.SleepTimer?): String = when {
    t == null -> "Sleep"
    t.endOfTrack -> "End"
    t.endsAtMs != null -> "${((t.endsAtMs - System.currentTimeMillis()) / 60_000).coerceAtLeast(0) + 1}m"
    else -> "Sleep"
}

@Composable
private fun PanelButton(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    val tint = if (active) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = .75f)
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, label, tint = tint)
        Text(label, color = tint, fontSize = 11.sp)
    }
}

@Composable
private fun ArtPanel(song: Song, ui: PlayerUi) {
    val graph = LocalGraph.current
    val orbit = LocalNaadaStyle.current.orbit
    var dragX by remember { mutableFloatStateOf(0f) }
    val scale by animateFloatAsState(if (ui.isPlaying) 1f else .88f, spring(dampingRatio = .6f), label = "artScale")
    // Double-tap the art to like: a heart blooms and fades.
    var heart by remember { mutableIntStateOf(0) }
    val heartAlpha = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(heart) {
        if (heart > 0) { heartAlpha.snapTo(1f); heartAlpha.animateTo(0f, tween(900)) }
    }
    val likeFeel = LocalHapticFeedback.current
    val likeTap = Modifier.pointerInput(song.id) {
        detectTapGestures(onDoubleTap = {
            likeFeel.performHapticFeedback(HapticFeedbackType.LongPress)
            if (graph.library.library.value.likes.none { it.id == song.id }) graph.library.toggleLike(song)
            heart++
        })
    }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxHeight) - 8.dp
        if (orbit) {
            val progress = if (ui.durationMs > 0) ui.positionMs.toFloat() / ui.durationMs else 0f
            Box(
                Modifier.size(side).graphicsLayer { translationX = dragX; alpha = 1f - abs(dragX) / 1400f }.scale(scale).then(likeTap)
                    .pointerInput(song.id + "s") {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                when { dragX < -180f -> graph.player.next(); dragX > 180f -> graph.player.previous() }
                                dragX = 0f
                            },
                            onDragCancel = { dragX = 0f },
                        ) { _, d -> dragX += d }
                    },
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                    drawCircle(Color.White.copy(alpha = .12f), radius = size.minDimension / 2 - 2f,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f,
                            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6f, 10f))))
                }
                com.adabala.naada.ui.components.Orb(song.image, ui.isPlaying, progress, side - 24.dp, ringWidth = 4.dp)
            }
        } else Artwork(
            song.image,
            Modifier.size(side)
                .graphicsLayer { translationX = dragX; rotationZ = dragX / 60f; alpha = 1f - abs(dragX) / 1400f }
                .scale(scale)
                .shadow(24.dp, RoundedCornerShape(20.dp))
                .then(likeTap)
                .pointerInput(song.id) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            when {
                                dragX < -180f -> graph.player.next()
                                dragX > 180f -> graph.player.previous()
                            }
                            dragX = 0f
                        },
                        onDragCancel = { dragX = 0f },
                    ) { _, d -> dragX += d }
                },
            shape = RoundedCornerShape(20.dp),
        )
        if (heartAlpha.value > 0f) Icon(
            Icons.Rounded.Favorite, null, tint = Color.White.copy(alpha = heartAlpha.value),
            modifier = Modifier.size(96.dp).scale(1.4f - heartAlpha.value * .4f)
        )
    }
}

@Composable
private fun SeekBar(ui: PlayerUi, onSeek: (Long) -> Unit) {
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val dur = ui.durationMs.coerceAtLeast(1)
    val value = if (dragging) dragValue else (ui.positionMs.toFloat() / dur).coerceIn(0f, 1f)
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Slider(
            value = value,
            onValueChange = { dragging = true; dragValue = it },
            onValueChangeFinished = { onSeek((dragValue * dur).toLong()); dragging = false },
            colors = SliderDefaults.colors(
                thumbColor = Color.White, activeTrackColor = Color.White,
                inactiveTrackColor = Color.White.copy(alpha = .25f),
            ),
        )
        Row(Modifier.fillMaxWidth()) {
            Text(formatTime((value * dur).toLong()), color = Color.White.copy(alpha = .7f), fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text(if (ui.durationMs > 0) formatTime(ui.durationMs) else "--:--", color = Color.White.copy(alpha = .7f), fontSize = 12.sp)
        }
    }
}

// ── Podcast extras ──────────────────────────────────────────────────────────

private val SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

private fun speedLabel(x: Float) = (if (x % 1f == 0f) "${x.toInt()}" else "$x".trimEnd('0')) + "×"

/** Playback speed for episodes (music always stays at 1×). */
@Composable
private fun SpeedButton(current: Float, onPick: (Float) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val graph = LocalGraph.current
    val settings by graph.settings.state.collectAsState()
    val scope = rememberCoroutineScope()
    Box {
        PanelButton(Icons.Rounded.Speed, speedLabel(current), current != 1f || settings.skipSilence) { open = true }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SPEEDS.forEach { x ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(speedLabel(x), fontWeight = if (x == current) FontWeight.Bold else null) },
                    onClick = { open = false; onPick(x) })
            }
            androidx.compose.material3.HorizontalDivider()
            // Trim pauses in talk shows — applies from the next episode or when you resume.
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(if (settings.skipSilence) "✓ Skip silences" else "Skip silences") },
                onClick = { open = false; scope.launch { graph.settings.setSkipSilence(!settings.skipSilence) } })
        }
    }
}

/** The sound preset (equaliser) for music. */
@Composable
private fun SoundButton() {
    val graph = LocalGraph.current
    val settings by graph.settings.state.collectAsState()
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    Box {
        PanelButton(Icons.Rounded.GraphicEq, EQ_PRESETS.firstOrNull { it.first == settings.eq }?.second ?: "Sound", settings.eq != "normal") { open = true }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            EQ_PRESETS.forEach { (id, label, hint) ->
                androidx.compose.material3.DropdownMenuItem(
                    text = {
                        Column {
                            Text(label, fontWeight = if (id == settings.eq) FontWeight.Bold else null)
                            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    onClick = { open = false; scope.launch { graph.settings.setEq(id) } })
            }
        }
    }
}

internal val EQ_PRESETS = listOf(
    Triple("normal", "Normal", "As recorded"),
    Triple("bass", "Bass", "Deeper beats for film songs"),
    Triple("vocal", "Vocal", "Clearer singing and words"),
    Triple("devotional", "Devotional", "Warm, soft temple sound"),
    Triple("night", "Night", "Gentle — less boom, less hiss"),
)

/** Show notes for the playing episode. */
@Composable
private fun NotesPanel(song: Song) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) {
        Text(song.album, color = Color.White.copy(alpha = .6f), style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(6.dp))
        Text(song.title, color = Color.White, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(12.dp))
        Text(song.description.ifBlank { "No show notes for this episode." },
            color = Color.White.copy(alpha = .85f), fontSize = 16.sp, lineHeight = 24.sp)
    }
}

// ── Lyrics ──────────────────────────────────────────────────────────────────

private data class LrcLine(val timeMs: Long, val text: String)

private val LRC = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")

private fun parseLrc(lrc: String): List<LrcLine> = lrc.lines().flatMap { line ->
    val stamps = LRC.findAll(line).toList()
    if (stamps.isEmpty()) return@flatMap emptyList()
    val text = line.substring(stamps.last().range.last + 1).trim()
    stamps.map { m ->
        val frac = m.groupValues[3]
        val ms = when (frac.length) { 0 -> 0; 1 -> frac.toInt() * 100; 2 -> frac.toInt() * 10; else -> frac.take(3).toInt() }
        LrcLine(m.groupValues[1].toLong() * 60_000 + m.groupValues[2].toLong() * 1000 + ms, text)
    }
}.sortedBy { it.timeMs }

/** Romanises Telugu, Hindi, Tamil… lyrics on the phone (ICU, Android 10+). */
private object Romanizer {
    private val t: android.icu.text.Transliterator? by lazy {
        if (android.os.Build.VERSION.SDK_INT >= 29)
            runCatching { android.icu.text.Transliterator.getInstance("Any-Latin; Latin-ASCII") }.getOrNull()
        else null
    }
    val available get() = t != null
    fun apply(s: String): String = t?.let { tr -> runCatching { tr.transliterate(s) }.getOrDefault(s) } ?: s
}

private fun isLatin(s: String) = s.all { it.code < 0x0250 }

/** One fetch per song, shared by the live line and the lyrics panel. */
private object LyricsCache {
    private val map = object : LinkedHashMap<String, com.adabala.naada.data.Lyrics>(16, .75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, com.adabala.naada.data.Lyrics>?) = size > 30
    }
    suspend fun get(graph: com.adabala.naada.AppGraph, song: Song): com.adabala.naada.data.Lyrics =
        synchronized(map) { map[song.id] } ?: graph.api.lyrics(song).also { synchronized(map) { map[song.id] = it } }
}

/** The line being sung right now, with the next one faded beneath it. Only for synced lyrics. */
@Composable
private fun LiveLyricLine(song: Song, positionMs: Long, accent: Color?, onOpen: () -> Unit) {
    val graph = LocalGraph.current
    var lines by remember(song.id) { mutableStateOf<List<LrcLine>>(emptyList()) }
    LaunchedEffect(song.id) {
        lines = runCatching { parseLrc(LyricsCache.get(graph, song).synced) }.getOrDefault(emptyList()).filter { it.text.isNotBlank() }
    }
    if (lines.isEmpty()) return
    val i = lines.indexOfLast { it.timeMs <= positionMs + 300 }
    val now = lines.getOrNull(i)?.text ?: "♪"
    val next = lines.getOrNull(i + 1)?.text
    Column(
        Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(14.dp))
            .background((accent ?: Color.White).copy(alpha = .12f)).clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedContent(now, transitionSpec = { (fadeIn(tween(250)) togetherWith fadeOut(tween(150))) }, label = "lyric") { t ->
            Text(t, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (next != null) Text(next, color = Color.White.copy(alpha = .45f), style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun LyricsPanel(song: Song, positionMs: Long) {
    val graph = LocalGraph.current
    val l = rememberLoader(song.id) { LyricsCache.get(graph, song) }
    var roman by remember { mutableStateOf(false) }
    var showMeaning by remember { mutableStateOf(false) }
    var meanings by remember(song.id) { mutableStateOf<List<String>?>(null) }
    var meaningNote by remember(song.id) { mutableStateOf<String?>(null) }
    when (val s = l.state) {
        is Load.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color.White) }
        is Load.Failed -> CenterNote("Lyrics unavailable right now")
        is Load.Ready -> {
            val synced = remember(s.value.synced) { parseLrc(s.value.synced) }
            val plain = remember(s.value.lyrics) {
                s.value.lyrics.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { LrcLine(-1, it) }
            }
            val lines = synced.ifEmpty { plain }
            if (lines.isEmpty()) { CenterNote("No lyrics found for this song"); return }
            val nonLatin = remember(lines) { !lines.all { isLatin(it.text) } }
            LaunchedEffect(showMeaning) {
                if (showMeaning && meanings == null) {
                    val r = runCatching { graph.api.lyricsMeaning(song, lines.map { it.text }) }.getOrNull()
                    when {
                        r == null -> meaningNote = "Couldn't reach the server"
                        r.error == "ai_disabled" -> meaningNote = "Meanings need a Gemini key on your server"
                        r.error == "daily_limit" -> meaningNote = "Today's AI allowance is used up"
                        r.meanings.none { it.isNotBlank() } -> meaningNote = "No meaning available right now"
                        else -> meanings = r.meanings
                    }
                }
            }
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (nonLatin && Romanizer.available) LyricChip(if (roman) "Original script" else "Read in English letters", roman) { roman = !roman }
                    LyricChip(if (showMeaning) "Hide meaning" else "Meaning in English", showMeaning) { showMeaning = !showMeaning }
                }
                if (showMeaning && meanings == null) Text(meaningNote ?: "Translating…", color = Color.White.copy(alpha = .6f),
                    fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                val display = remember(lines, roman) { if (roman) lines.map { it.copy(text = Romanizer.apply(it.text)) } else lines }
                LyricLines(display, if (synced.isNotEmpty()) positionMs else null, if (showMeaning) meanings else null) { graph.player.seekTo(it) }
                if (synced.isEmpty() && s.value.copyright.isNotBlank()) Text(s.value.copyright, color = Color.White.copy(alpha = .5f), fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun LyricChip(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (active) Color.White else Color.White.copy(alpha = .14f))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp)
    ) { Text(label, color = if (active) Color.Black else Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
}

/** Lyrics as lines: synced ones follow the song (tap to seek); meanings sit under each line. */
@Composable
private fun LyricLines(lines: List<LrcLine>, positionMs: Long?, meanings: List<String>?, onSeek: (Long) -> Unit) {
    val listState = rememberLazyListState()
    val current = remember(lines, positionMs) {
        if (positionMs == null) -1 else lines.indexOfLast { it.timeMs <= positionMs + 300 }.coerceAtLeast(0)
    }
    LaunchedEffect(current) { if (current >= 0) listState.animateScrollToItem((current - 2).coerceAtLeast(0)) }
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 16.dp)) {
        itemsIndexed(lines) { i, line ->
            val active = i == current
            val alpha by animateFloatAsState(
                when { current < 0 -> 1f; active -> 1f; i < current -> .35f; else -> .55f }, label = "lyricAlpha")
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = line.timeMs >= 0) { onSeek(line.timeMs) }.padding(vertical = 8.dp)
            ) {
                Text(line.text.ifBlank { "♪" }, color = Color.White.copy(alpha = alpha),
                    fontSize = if (active) 26.sp else if (current < 0) 20.sp else 22.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold)
                meanings?.getOrNull(i)?.takeIf { it.isNotBlank() }?.let { m ->
                    Text(m, color = Color.White.copy(alpha = alpha * .75f), fontSize = 15.sp, lineHeight = 20.sp,
                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
                }
            }
        }
    }
}

@Composable
private fun CenterNote(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = Color.White.copy(alpha = .7f), textAlign = TextAlign.Center)
    }
}

// ── Story (AI) ──────────────────────────────────────────────────────────────

@Composable
private fun StoryPanel(song: Song) {
    val graph = LocalGraph.current
    val l = rememberLoader(song.id) { graph.api.anecdote(song) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = .08f)).padding(22.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = Brand.Gold)
                Spacer(Modifier.width(8.dp))
                Text("Behind the song", color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(14.dp))
            when (val s = l.state) {
                is Load.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = Brand.Gold)
                is Load.Failed -> Text(s.message, color = Color.White.copy(alpha = .8f))
                is Load.Ready -> {
                    val msg = when (s.value.error) {
                        "" -> s.value.text
                        "ai_disabled" -> "AI stories need a Gemini key on your server."
                        "cooldown" -> "The AI is resting for a minute — try again shortly."
                        "daily_limit" -> "You've enjoyed today's AI stories — more tomorrow!"
                        else -> "No story for this one yet."
                    }
                    Text(msg, color = Color.White, fontSize = 18.sp, lineHeight = 28.sp)
                    if (s.value.error.isEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text("AI-generated — details may be imperfect.", color = Color.White.copy(alpha = .45f), fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

// ── Queue ───────────────────────────────────────────────────────────────────

@Composable
private fun QueuePanel(ui: PlayerUi) {
    val graph = LocalGraph.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = ui.index.coerceAtLeast(0))
    val rows = remember { androidx.compose.runtime.mutableStateListOf<Song>() }
    val reorder = remember(listState) {
        com.adabala.naada.ui.components.ReorderState(rows, listState, firstIndex = 0) { from, to -> graph.player.move(from, to) }
    }
    // Follow the real queue, except mid-drag.
    LaunchedEffect(ui.queue) {
        if (reorder.dragging == null) { rows.clear(); rows.addAll(ui.queue) }
    }
    var saving by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Up next · ${(ui.queue.size - ui.index - 1).coerceAtLeast(0)}", color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(enabled = ui.queue.isNotEmpty(), onClick = { saving = true }) { Text("Save", color = Color.White.copy(alpha = .8f)) }
            TextButton(onClick = graph.player::clearUpcoming) { Text("Clear", color = Color.White.copy(alpha = .8f)) }
        }
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            itemsIndexed(rows) { i, s ->
                val current = i == ui.index
                Row(
                    reorder.rowModifier(i).fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .background(if (current || reorder.dragging == i) Color.White.copy(alpha = .12f) else Color.Transparent)
                        .clickable { graph.player.skipTo(i) }.padding(start = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Artwork(s.image, size = 44.dp, shape = RoundedCornerShape(6.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.title, color = if (current) MaterialTheme.colorScheme.primary else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        Text(s.artist, color = Color.White.copy(alpha = .6f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                    }
                    if (!current) {
                        if (i > ui.index + 1) IconButton(onClick = { graph.player.move(i, ui.index + 1) }) {
                            Icon(Icons.Rounded.KeyboardArrowUp, "Play next", tint = Color.White.copy(alpha = .7f))
                        }
                        IconButton(onClick = { graph.player.removeAt(i) }) {
                            Icon(Icons.Rounded.Close, "Remove", tint = Color.White.copy(alpha = .7f))
                        }
                    }
                    com.adabala.naada.ui.components.DragGrip(reorder, i, Color.White.copy(alpha = .6f))
                }
            }
        }
    }
    if (saving) com.adabala.naada.ui.screens.NameDialog("Save queue as playlist", "Queue ${java.time.LocalDate.now()}", onDismiss = { saving = false }) { name ->
        graph.library.createPlaylist(name, ui.queue.filter { !it.isPodcast })
        saving = false
        com.adabala.naada.ui.toast(context, "Saved “$name” to your library")
    }
}

@Composable
private fun SleepDialog(onPick: (Int?) -> Unit, onDismiss: () -> Unit) {
    val options = listOf(15 to "15 minutes", 30 to "30 minutes", 45 to "45 minutes", 60 to "1 hour", 0 to "End of this song")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sleep timer") },
        text = {
            Column {
                Text("Music fades out gently when the timer ends.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                options.forEach { (m, label) ->
                    Text(label, Modifier.fillMaxWidth().clickable { onPick(m) }.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyLarge)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(null) }) { Text("Turn off") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ── Mini player ─────────────────────────────────────────────────────────────

/**
 * The capsule above the tabs. Tap or swipe up → full player. Swipe left/right
 * → next/previous. Swipe down or tap ✕ → close the player (with undo).
 */
@Composable
fun MiniPlayer(onOpen: () -> Unit, onDismiss: () -> Unit) {
    val graph = LocalGraph.current
    val haptics = LocalHapticFeedback.current
    val ui by graph.player.ui.collectAsState()
    val song = ui.song ?: return
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val progress = if (ui.durationMs > 0) (ui.positionMs.toFloat() / ui.durationMs).coerceIn(0f, 1f) else 0f

    val orbitStyle = LocalNaadaStyle.current.orbit
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (orbitStyle) .94f else 1f),
        shape = RoundedCornerShape(LocalNaadaStyle.current.corner),
        shadowElevation = if (orbitStyle) 0.dp else 6.dp,
        border = if (orbitStyle) androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
        modifier = Modifier.fillMaxWidth().padding(horizontal = if (orbitStyle) 14.dp else 8.dp, vertical = 4.dp)
            .graphicsLayer {
                translationX = dragX
                translationY = dragY.coerceAtLeast(0f)
                alpha = 1f - (dragY.coerceAtLeast(0f) / 300f).coerceIn(0f, .7f)
            }
            .pointerInput(song.id) {
                detectDragGestures(
                    onDragEnd = {
                        val horizontal = abs(dragX) > abs(dragY)
                        when {
                            horizontal && dragX < -150f -> { graph.player.next(); haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                            horizontal && dragX > 150f -> { graph.player.previous(); haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                            !horizontal && dragY > 120f -> { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onDismiss() }
                            !horizontal && dragY < -80f -> onOpen()
                        }
                        dragX = 0f; dragY = 0f
                    },
                    onDragCancel = { dragX = 0f; dragY = 0f },
                ) { change, d ->
                    change.consume()
                    if (abs(dragX) >= abs(dragY)) dragX += d.x
                    if (abs(dragY) >= abs(dragX)) dragY += d.y
                }
            }
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 8.dp, top = 8.dp, bottom = 8.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!orbitStyle) { Artwork(song.image, size = 44.dp, shape = RoundedCornerShape(8.dp)); Spacer(Modifier.width(10.dp)) }
                else Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                    Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = graph.player::previous, modifier = Modifier.size(40.dp)) { Icon(Icons.Rounded.SkipPrevious, "Previous") }
                IconButton(onClick = graph.player::togglePlay, modifier = Modifier.size(44.dp)) {
                    if (ui.buffering && !ui.isPlaying) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    else Icon(if (ui.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/pause", modifier = Modifier.size(30.dp))
                }
                IconButton(onClick = graph.player::next, modifier = Modifier.size(40.dp)) { Icon(Icons.Rounded.SkipNext, "Next") }
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Close, "Close player", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Box(Modifier.fillMaxWidth().height(2.dp).background(MaterialTheme.colorScheme.outlineVariant)) {
                Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
            }
        }
    }
}
