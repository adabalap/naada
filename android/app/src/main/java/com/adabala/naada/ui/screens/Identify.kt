package com.adabala.naada.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.adabala.naada.data.IdentifyResult
import com.adabala.naada.data.NaadaJson
import com.adabala.naada.data.Song
import com.adabala.naada.ui.LocalGraph
import com.adabala.naada.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Songs you've identified, newest first (kept on this phone). */
object IdentifiedHistory {
    private const val KEY = "list"
    fun load(c: Context): List<Song> = runCatching {
        NaadaJson.decodeFromString(kotlinx.serialization.builtins.ListSerializer(Song.serializer()),
            c.getSharedPreferences("identified", 0).getString(KEY, "[]")!!)
    }.getOrDefault(emptyList())
    fun add(c: Context, s: Song) {
        val list = (listOf(s.forStorage()) + load(c).filter { it.id != s.id }).take(30)
        c.getSharedPreferences("identified", 0).edit()
            .putString(KEY, NaadaJson.encodeToString(kotlinx.serialization.builtins.ListSerializer(Song.serializer()), list)).apply()
    }
}

private sealed interface IdState {
    data object Idle : IdState
    data class Listening(val secondsLeft: Int) : IdState
    data object Thinking : IdState
    data class Done(val result: IdentifyResult) : IdState
    data class Failed(val message: String) : IdState
}

/**
 * "What's this song?" — listens for 10 seconds through the microphone, works out
 * the song on your Naada server, and lets you play it here.
 */
@Composable
fun IdentifyScreen() {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<IdState>(IdState.Idle) }
    var history by remember { mutableStateOf(IdentifiedHistory.load(context)) }

    fun start() {
        if (state is IdState.Listening || state is IdState.Thinking) return
        scope.launch {
            // Pause Naada so we hear the other music, not ourselves.
            val wasPlaying = graph.player.ui.value.isPlaying
            if (wasPlaying) graph.player.pause()
            val file = File(context.cacheDir, "listen.m4a")
            val rec = runCatching { startRecording(context, file) }.getOrElse {
                state = IdState.Failed("Couldn't use the microphone: ${it.message}"); return@launch
            }
            try {
                for (s in 10 downTo 1) { state = IdState.Listening(s); delay(1000) }
            } finally {
                // Always let go of the microphone — also when you leave the screen mid-listen.
                runCatching { rec.stop() }; runCatching { rec.release() }
            }
            state = IdState.Thinking
            val bytes = withContext(Dispatchers.IO) { runCatching { file.readBytes() }.getOrDefault(ByteArray(0)) }
            val result = runCatching { graph.api.identify(bytes, "audio/mp4") }
            state = result.fold(
                onSuccess = { r ->
                    when (r.error) {
                        "" -> IdState.Done(r)
                        "daily_limit" -> IdState.Failed("You've used today's smart requests. Try again tomorrow.")
                        "unavailable" -> IdState.Failed("Song recognition isn't set up on your Naada server yet.")
                        else -> IdState.Failed("The recording didn't come through. Try again.")
                    }
                },
                onFailure = { IdState.Failed("Couldn't reach your Naada server.") },
            )
            val found = (state as? IdState.Done)?.result?.matches?.firstOrNull()
            found?.let { IdentifiedHistory.add(context, it); history = IdentifiedHistory.load(context) }
            // Nothing found: carry on with what you were listening to.
            if (found == null && wasPlaying) graph.player.resume()
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) start() else state = IdState.Failed("Naada needs the microphone to listen. You can allow it in Settings → Apps → Naada → Permissions.")
    }
    fun listen() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) start()
        else permission.launch(Manifest.permission.RECORD_AUDIO)
    }
    // Opening the screen starts listening straight away, like Shazam.
    LaunchedEffect(Unit) { listen() }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackTitle("What's this song?")
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            item {
                val listening = state is IdState.Listening
                val thinking = state is IdState.Thinking
                ListenOrb(active = listening || thinking, onClick = { if (state !is IdState.Listening && state !is IdState.Thinking) listen() })
                Text(
                    when (val s = state) {
                        is IdState.Listening -> "Listening… ${s.secondsLeft}"
                        IdState.Thinking -> "Working out the song…"
                        is IdState.Done -> if (s.result.matches.isEmpty()) "Couldn't recognise it" else "Found it"
                        is IdState.Failed -> "Something went wrong"
                        IdState.Idle -> "Tap to listen"
                    },
                    style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    when (state) {
                        is IdState.Listening -> "Hold your phone near the music"
                        is IdState.Done, is IdState.Failed -> "Tap the circle to try again"
                        else -> " "
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when (val s = state) {
                is IdState.Done -> {
                    val g = s.result.guess
                    if (g != null && (g.title.isNotBlank() || g.lyricsHeard.isNotBlank())) item { GuessCard(g) }
                    if (s.result.matches.isEmpty()) item {
                        Text("Try again closer to the speaker, while someone is singing.", textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp))
                    } else {
                        item { SectionHeader(if (s.result.matches.size == 1) "Play it" else "Best matches") }
                        items(s.result.matches, key = { "m" + it.id }) { song -> MatchRow(song, s.result.matches) }
                    }
                }
                is IdState.Failed -> item {
                    Text(s.message, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(24.dp))
                }
                else -> {}
            }
            if (history.isNotEmpty() && state !is IdState.Listening) {
                item { SectionHeader("Songs you've identified") }
                items(history, key = { "h" + it.id }) { song -> MatchRow(song, history) }
            }
        }
    }
}

private fun startRecording(context: Context, file: File): MediaRecorder {
    val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
    r.setAudioSource(MediaRecorder.AudioSource.MIC)
    r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
    r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
    r.setAudioSamplingRate(44_100)
    r.setAudioChannels(1)
    r.setAudioEncodingBitRate(96_000)
    r.setOutputFile(file.absolutePath)
    r.prepare()
    r.start()
    return r
}

@Composable
private fun ListenOrb(active: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val t = rememberInfiniteTransition(label = "orb")
    val pulse by t.animateFloat(1f, 1.18f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "pulse")
    Box(Modifier.padding(top = 28.dp, bottom = 12.dp).size(220.dp), contentAlignment = Alignment.Center) {
        if (active) Box(Modifier.size(200.dp).scale(pulse).clip(CircleShape).background(cs.primary.copy(alpha = .18f)))
        Box(
            Modifier.size(150.dp).clip(CircleShape)
                .background(Brush.linearGradient(listOf(cs.primary, com.adabala.naada.ui.theme.LocalNaadaStyle.current.glow)))
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.GraphicEq, "Listen", tint = Color.White, modifier = Modifier.size(72.dp)) }
    }
}

@Composable
private fun GuessCard(g: com.adabala.naada.data.IdentifyGuess) {
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(16.dp)
    ) {
        if (g.title.isNotBlank()) {
            Text(g.title, style = MaterialTheme.typography.titleLarge)
            Text(listOf(g.artist, g.album).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (g.lyricsHeard.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text("Words heard: “${g.lyricsHeard.take(160)}”", style = MaterialTheme.typography.bodySmall)
        }
        if (g.confidence == "low" || g.confidence == "medium") Text(
            "Not completely sure — check the matches below.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun MatchRow(song: Song, all: List<Song>) {
    val graph = LocalGraph.current
    val lib by graph.library.library.collectAsState()
    val liked = lib.likes.any { it.id == song.id }
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable { graph.player.play(all, all.indexOf(song).coerceAtLeast(0)) }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(song.image, Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(song.artist, song.album).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = { graph.library.toggleLike(song) }) {
            Icon(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (liked) "Liked" else "Like",
                tint = if (liked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
    }
    if (menu) SongActionsSheet(song, onDismiss = { menu = false })
}
