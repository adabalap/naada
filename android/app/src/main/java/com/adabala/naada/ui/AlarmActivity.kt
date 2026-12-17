package com.adabala.naada.ui

import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.adabala.naada.NaadaApp
import com.adabala.naada.playback.AlarmScheduler
import com.adabala.naada.ui.theme.NaadaTheme
import com.adabala.naada.ui.theme.ThemeChoice
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Full-screen wake-up screen; shows over the lock screen and turns the display on. */
class AlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // The volume keys on this screen change the alarm volume — the one the music now uses.
        volumeControlStream = android.media.AudioManager.STREAM_ALARM
        // An alarm you can't hear is no alarm: lift the alarm volume to at least 70% while
        // it rings, and put it back afterwards.
        runCatching {
            val am = getSystemService(android.media.AudioManager::class.java)
            val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_ALARM)
            val cur = am.getStreamVolume(android.media.AudioManager.STREAM_ALARM)
            val want = (max * 0.7f).toInt().coerceAtLeast(1)
            if (cur < want) { savedAlarmVolume = cur; am.setStreamVolume(android.media.AudioManager.STREAM_ALARM, want, 0) }
        }
        val graph = (application as NaadaApp).graph
        graph.player.connect()
        setContent {
            NaadaTheme(choice = ThemeChoice.Sunset) {
                AlarmContent(
                    graph = graph,
                    onStop = {
                        stopTone(); graph.player.pause(); graph.player.alarmAudio.value = false
                        dismissNotification(); finish()
                    },
                    onSnooze = {
                        stopTone(); graph.player.pause(); graph.player.alarmAudio.value = false
                        AlarmScheduler.snooze(this, 10)
                        dismissNotification(); finish()
                    },
                    onKeepListening = {
                        stopTone(); graph.player.alarmAudio.value = false
                        dismissNotification()
                        startActivity(Intent(this, MainActivity::class.java)
                            .putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        finish()
                    },
                    onBackupTone = ::startTone,
                    onMusicPlaying = ::stopTone,
                )
            }
        }
    }

    // Backup: if the music hasn't started after a while (no internet, server down),
    // ring the phone's own alarm sound so you still wake up.
    private var tone: android.media.Ringtone? = null
    private fun startTone() {
        if (tone?.isPlaying == true) return
        val uri = android.media.RingtoneManager.getActualDefaultRingtoneUri(this, android.media.RingtoneManager.TYPE_ALARM)
            ?: android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE)
        tone = runCatching {
            android.media.RingtoneManager.getRingtone(this, uri)?.apply {
                audioAttributes = android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ALARM)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                if (Build.VERSION.SDK_INT >= 28) isLooping = true
                play()
            }
        }.getOrNull()
    }
    private fun stopTone() { runCatching { tone?.stop() }; tone = null }

    private var savedAlarmVolume = -1
    override fun onDestroy() {
        stopTone()
        if (savedAlarmVolume >= 0) runCatching {
            getSystemService(android.media.AudioManager::class.java)
                .setStreamVolume(android.media.AudioManager.STREAM_ALARM, savedAlarmVolume, 0)
        }
        super.onDestroy()
    }

    private fun dismissNotification() {
        runCatching { getSystemService(NotificationManager::class.java).cancel(AlarmScheduler.NOTIF_ID) }
    }
}

@Composable
private fun AlarmContent(
    graph: com.adabala.naada.AppGraph,
    onStop: () -> Unit,
    onSnooze: () -> Unit,
    onKeepListening: () -> Unit,
    onBackupTone: () -> Unit,
    onMusicPlaying: () -> Unit,
) {
    val ui by graph.player.ui.collectAsState()
    // Watch what actually comes out. Ring the backup tone if music hasn't started in
    // 40 s, or if it "plays" but no sound has left the app for 15 s.
    val context = androidx.compose.ui.platform.LocalContext.current
    var waited by remember { mutableStateOf(0) }
    var level by remember { mutableStateOf(0f) }
    var silentFor by remember { mutableStateOf(0L) }
    var route by remember { mutableStateOf("") }
    var alarmVol by remember { mutableStateOf(-1) }
    LaunchedEffect(Unit) {
        val am = context.getSystemService(android.media.AudioManager::class.java)
        while (true) {
            level = com.adabala.naada.playback.EvenVolumeProcessor.level
            val last = com.adabala.naada.playback.EvenVolumeProcessor.lastSoundAtMs
            silentFor = if (last == 0L) Long.MAX_VALUE else System.currentTimeMillis() - last
            alarmVol = runCatching {
                100 * am.getStreamVolume(android.media.AudioManager.STREAM_ALARM) / am.getStreamMaxVolume(android.media.AudioManager.STREAM_ALARM)
            }.getOrDefault(-1)
            route = runCatching {
                am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
                    it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                        it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET || (Build.VERSION.SDK_INT >= 31 && it.type == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET)
                }?.productName?.toString().orEmpty()
            }.getOrDefault("")
            delay(250)
        }
    }
    LaunchedEffect(Unit) { while (true) { delay(1000); waited++ } }
    LaunchedEffect(Unit) {
        delay(6_000)
        if (graph.player.ui.value.song == null) {
            val app = context.applicationContext as com.adabala.naada.NaadaApp
            com.adabala.naada.playback.RoutineRunner.start(app, from = "wake screen retry")
        }
    }
    val hearing = ui.isPlaying && silentFor < 3_000
    LaunchedEffect(hearing, waited >= 40, ui.isPlaying && silentFor > 15_000 && waited >= 15) {
        when {
            hearing -> onMusicPlaying()
            waited >= 40 -> onBackupTone()
            ui.isPlaying && silentFor > 15_000 && waited >= 15 -> onBackupTone()
        }
    }
    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) { while (true) { now = LocalTime.now(); delay(1000) } }
    val greeting = when (now.hour) { in 3..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" }

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Color(0xFF2B1B4A), Color(0xFF7A3B2E), Color(0xFFE29A4B)))
        )
    ) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 64.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(greeting, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text(
                now.format(DateTimeFormatter.ofPattern("h:mm")),
                color = Color.White, fontSize = 88.sp, fontWeight = FontWeight.Light,
            )
            Text(now.format(DateTimeFormatter.ofPattern("a")), color = Color.White.copy(alpha = 0.7f))
            Spacer(Modifier.weight(1f))
            val song = ui.song
            if (song != null) {
                AsyncImage(
                    model = song.image, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(168.dp).clip(RoundedCornerShape(20.dp)),
                )
                Spacer(Modifier.height(16.dp))
                Text(song.title, color = Color.White, style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                Text(song.artist, color = Color.White.copy(alpha = 0.75f), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                Spacer(Modifier.height(10.dp))
                // Say honestly whether music is coming out, and offer a way to start it.
                if (ui.isPlaying) {
                    // A live level meter: moving bars = sound is really coming out.
                    Row(Modifier.height(22.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        val l = (level * 6f).coerceIn(0f, 1f)
                        listOf(.6f, 1f, .8f, .5f, .9f).forEachIndexed { i, k ->
                            Box(Modifier.width(4.dp).fillMaxHeight((0.12f + l * k * (0.7f + 0.3f * ((waited + i) % 3) / 2f)).coerceIn(.12f, 1f))
                                .background(Color.White.copy(alpha = .85f), RoundedCornerShape(2.dp)))
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when {
                            hearing -> "♪ Playing · alarm volume ${alarmVol.coerceAtLeast(0)}%"
                            silentFor > 15_000 && waited >= 15 -> "No sound from the song — ringing your alarm tone instead"
                            else -> "Starting the sound…"
                        } + if (route.isNotEmpty()) "\nAlso connected: $route" else "",
                        color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                }
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (ui.buffering) "Loading the song…" else "Not playing yet", color = Color.White.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.size(8.dp))
                    OutlinedButton(onClick = { graph.player.alarmAudio.value = true; graph.player.resume() }) {
                        Text("Play", color = Color.White)
                    }
                }
            } else {
                Text("Starting your routine…", color = Color.White.copy(alpha = 0.8f))
                // If Naada crashed in the last 15 minutes, say where.
                val crash = remember { com.adabala.naada.CrashLog.read(context)?.takeIf { System.currentTimeMillis() - it.first < 15 * 60_000 } }
                if (crash != null && waited >= 5) {
                    Spacer(Modifier.height(10.dp))
                    Text("Naada crashed just now:\n" + crash.second.lines().take(6).joinToString("\n"),
                        color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelSmall,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                }
                // Show the steps, so a stuck start explains itself (screenshot this for Claude).
                val steps by com.adabala.naada.playback.RoutineRunner.log.collectAsState()
                if (waited >= 8 && steps.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(steps.joinToString("\n"), color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.labelSmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                }
                if (waited >= 12) {
                    Spacer(Modifier.height(12.dp))
                    Text("Taking longer than it should. Your alarm tone rings at 40 seconds if nothing starts.",
                        color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = {
                        val likes = graph.library.library.value.likes.shuffled()
                        if (likes.isNotEmpty()) { graph.player.alarmAudio.value = true; graph.player.setVolume(1f); graph.player.play(likes, 0) }
                    }) { Text("Play my liked songs", color = Color.White) }
                }
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onSnooze, modifier = Modifier.weight(1f).height(56.dp)) {
                    Text("Snooze 10 min", color = Color.White)
                }
                Button(onClick = onStop, modifier = Modifier.weight(1f).height(56.dp)) { Text("Stop") }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onKeepListening, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("I'm up — keep playing", color = Color.White)
            }
        }
    }
}
