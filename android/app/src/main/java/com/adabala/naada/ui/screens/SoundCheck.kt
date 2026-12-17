package com.adabala.naada.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.adabala.naada.playback.EvenVolumeProcessor
import com.adabala.naada.ui.LocalGraph
import kotlinx.coroutines.delay

/**
 * Plays a song the way the wake-up alarm does (alarm volume, phone speaker) for
 * 10 seconds, watching what really happens, then shows a report you can copy.
 */
@Composable
fun SoundCheckDialog(onDismiss: () -> Unit) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    var report by remember { mutableStateOf("Playing a test song the way the alarm does… listen for 10 seconds.") }
    var done by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val am = context.getSystemService(AudioManager::class.java)
        val r = graph.routine.routine.value
        val song = r.startSong ?: graph.library.library.value.likes.firstOrNull() ?: graph.library.recentSongs(1).firstOrNull()
        val lines = mutableListOf<String>()
        fun dev(d: AudioDeviceInfo?) = d?.let { "${typeName(it.type)} \"${it.productName}\"" } ?: "?"
        lines += "Naada ${runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()} · Android ${Build.VERSION.RELEASE} · ${Build.MANUFACTURER} ${Build.MODEL}"
        lines += "Test song: ${song?.title ?: "none found"}"
        lines += "Ringer: ${when (am.ringerMode) { AudioManager.RINGER_MODE_SILENT -> "silent"; AudioManager.RINGER_MODE_VIBRATE -> "vibrate"; else -> "normal" }}" +
            " · Do not disturb: ${runCatching { context.getSystemService(android.app.NotificationManager::class.java).currentInterruptionFilter }.getOrDefault(-1)}"
        fun vols() = "alarm ${am.getStreamVolume(AudioManager.STREAM_ALARM)}/${am.getStreamMaxVolume(AudioManager.STREAM_ALARM)}" +
            " · media ${am.getStreamVolume(AudioManager.STREAM_MUSIC)}/${am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)}"
        lines += "Volumes before: ${vols()}"
        lines += "Outputs: " + am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).joinToString { dev(it) }
        if (song == null) { report = lines.joinToString("\n"); done = true; return@LaunchedEffect }

        graph.player.connect()
        graph.player.awaitReady()
        graph.player.alarmAudio.value = true
        delay(300)
        graph.player.setVolume(1f)
        graph.player.play(listOf(song), 0)
        var maxLevel = 0f
        var playingSec = 0
        var firstSoundAt = -1
        for (i in 1..20) {
            delay(500)
            val ui = graph.player.ui.value
            if (ui.isPlaying) playingSec++
            maxLevel = maxOf(maxLevel, EvenVolumeProcessor.level)
            if (firstSoundAt < 0 && System.currentTimeMillis() - EvenVolumeProcessor.lastSoundAtMs < 600) firstSoundAt = i
            if (i == 10) {
                lines += "At 5 s: playing=${ui.isPlaying} buffering=${ui.buffering} error=${ui.error ?: "none"}"
                lines += "Music active (system): ${am.isMusicActive}"
                runCatching {
                    am.activePlaybackConfigurations.forEach { c ->
                        val usage = c.audioAttributes.usage
                        val where = if (Build.VERSION.SDK_INT >= 33) dev(c.audioDeviceInfo) else "(Android 13+ only)"
                        lines += "Stream: usage=${usageName(usage)} → $where"
                    }
                }
            }
        }
        lines += "Playing for ${playingSec / 2} of 10 s · loudest level ${"%.3f".format(maxLevel)} (0 = silence)" +
            if (firstSoundAt > 0) " · sound from ${firstSoundAt / 2.0}s" else " · NO SOUND LEFT THE APP"
        lines += "Volumes during: ${vols()}"
        graph.player.pause()
        graph.player.alarmAudio.value = false
        report = lines.joinToString("\n")
        done = true
    }
    AlertDialog(
        onDismissRequest = { if (done) onDismiss() },
        title = { Text("Sound check") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(report, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                if (done) Text("\nDid you hear the song? Tap Copy and paste this to Claude.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(enabled = done, onClick = {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Naada sound check", report))
                com.adabala.naada.ui.toast(context, "Copied")
            }) { Text("Copy") }
        },
        dismissButton = { TextButton(enabled = done, onClick = onDismiss) { Text("Close") } },
    )
}

private fun usageName(u: Int) = when (u) {
    android.media.AudioAttributes.USAGE_MEDIA -> "media"
    android.media.AudioAttributes.USAGE_ALARM -> "alarm"
    android.media.AudioAttributes.USAGE_NOTIFICATION -> "notification"
    else -> u.toString()
}

private fun typeName(t: Int) = when (t) {
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "speaker"
    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "earpiece"
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "bluetooth"
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "bluetooth-call"
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> "wired"
    AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE -> "usb"
    26 -> "ble-headset"
    27 -> "ble-speaker"
    else -> "type$t"
}
