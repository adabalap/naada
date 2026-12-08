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
        val graph = (application as NaadaApp).graph
        graph.player.connect()
        setContent {
            NaadaTheme(choice = ThemeChoice.Sunset) {
                AlarmContent(
                    graph = graph,
                    onStop = {
                        graph.player.pause()
                        dismissNotification(); finish()
                    },
                    onSnooze = {
                        graph.player.pause()
                        AlarmScheduler.snooze(this, 10)
                        dismissNotification(); finish()
                    },
                    onKeepListening = {
                        dismissNotification()
                        startActivity(Intent(this, MainActivity::class.java)
                            .putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        finish()
                    },
                )
            }
        }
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
) {
    val ui by graph.player.ui.collectAsState()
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
            } else {
                Text("Starting your routine…", color = Color.White.copy(alpha = 0.8f))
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
