package com.adabala.naada.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.adabala.naada.playback.RingtoneMaker
import com.adabala.naada.playback.RingtoneTarget
import com.adabala.naada.ui.LocalGraph
import com.adabala.naada.ui.components.Artwork
import com.adabala.naada.ui.components.BackTitle
import com.adabala.naada.ui.components.HudLabel
import com.adabala.naada.ui.components.MessageBox
import com.adabala.naada.ui.components.formatTime
import com.adabala.naada.ui.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Pick a part of a song and make it a ringtone — for one contact or the whole phone. */
@OptIn(UnstableApi::class)
@Composable
fun RingtoneScreen() {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val song = remember { RingtoneTarget.song }
    if (song == null) { MessageBox("No song chosen", "Open a song's menu and pick “Make a ringtone”."); return }
    val ui by graph.player.ui.collectAsState()
    val durMs = remember {
        (song.duration * 1000L).takeIf { it > 0 } ?: if (ui.song?.id == song.id) ui.durationMs else 240_000L
    }
    // Start where you are if this song is playing, else a third of the way in (often the chorus).
    val initialStart = (if (ui.song?.id == song.id && ui.positionMs > 0) ui.positionMs else durMs / 3)
        .coerceIn(0L, (durMs - RingtoneMaker.MIN_MS).coerceAtLeast(0L))
    var range by remember {
        mutableStateOf(initialStart.toFloat()..(initialStart + 30_000).coerceIn(initialStart + 1, maxOf(durMs, initialStart + 1)).toFloat())
    }
    var fade by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var made by remember { mutableStateOf<Uri?>(null) }

    // Preview: a separate little player that plays just the chosen part.
    val preview = remember { ExoPlayer.Builder(context).setHandleAudioBecomingNoisy(true).build() }
    var previewing by remember { mutableStateOf(false) }
    var previewPos by remember { mutableStateOf(0L) }
    DisposableEffect(Unit) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) previewing = false }
        }
        preview.addListener(l)
        onDispose { preview.release() }
    }
    LaunchedEffect(previewing) { while (previewing) { previewPos = preview.currentPosition; delay(200) } }
    fun startPreview() = scope.launch {
        val url = runCatching { RingtoneMaker.streamUrl(graph.api, song) }.getOrNull() ?: run { toast(context, "Couldn't reach the song"); return@launch }
        val audioAttrs = androidx.media3.common.AudioAttributes.Builder().setUsage(androidx.media3.common.C.USAGE_MEDIA)
            .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MUSIC).build()
        preview.setAudioAttributes(audioAttrs, true)   // pauses the main player while previewing
        preview.setMediaItem(MediaItem.Builder().setUri(url).setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder().setStartPositionMs(range.start.toLong()).setEndPositionMs(range.endInclusive.toLong()).build()
        ).build())
        preview.prepare(); preview.play(); previewing = true
    }

    val pickContact = rememberLauncherForActivityResult(ActivityResultContracts.PickContact()) { uri ->
        val ring = made
        if (uri != null && ring != null) {
            val who = runCatching { RingtoneMaker.setForContact(context, uri, ring) }.getOrNull()
            toast(context, if (who != null) "Ringtone set for $who" else "Couldn't set it for that contact")
        }
    }
    val contactsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.all { it }) pickContact.launch(null) else toast(context, "Naada needs contacts access to set a contact's ringtone")
    }
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) toast(context, "Storage access is needed on this Android version")
    }

    fun create() {
        if (Build.VERSION.SDK_INT < 29 && ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE); return
        }
        preview.pause(); previewing = false
        busy = true
        scope.launch {
            runCatching {
                val file = RingtoneMaker.cut(context, graph.api, song, range.start.toLong(), range.endInclusive.toLong(), fade)
                RingtoneMaker.publish(context, file, song.title)
            }.onSuccess { made = it; toast(context, "Saved to your Ringtones") }
             .onFailure { toast(context, "Couldn't make the ringtone: ${it.message ?: "unknown error"}") }
            busy = false
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())) {
        BackTitle("Make a ringtone", song.title)
        Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(song.image, size = 72.dp, shape = RoundedCornerShape(12.dp))
            Spacer(Modifier.width(14.dp))
            Column {
                Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                Text(song.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        HudLabel("Choose the part", Modifier.padding(start = 20.dp, top = 16.dp))
        RangeSlider(
            value = range,
            onValueChange = { r ->
                // Keep it between 5 and 40 seconds.
                var s = r.start; var e = r.endInclusive
                if (e - s > RingtoneMaker.MAX_MS) { if (s != range.start) e = s + RingtoneMaker.MAX_MS else s = e - RingtoneMaker.MAX_MS }
                if (e - s < RingtoneMaker.MIN_MS) { if (s != range.start) s = e - RingtoneMaker.MIN_MS else e = s + RingtoneMaker.MIN_MS }
                range = s.coerceAtLeast(0f)..e.coerceAtMost(durMs.toFloat())
                made = null
            },
            valueRange = 0f..durMs.toFloat(),
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
            Text(formatTime(range.start.toLong()), fontFamily = FontFamily.Monospace)
            Spacer(Modifier.weight(1f))
            Text("${((range.endInclusive - range.start) / 1000).toInt()} s", color = MaterialTheme.colorScheme.primary, fontFamily = FontFamily.Monospace)
            Spacer(Modifier.weight(1f))
            Text(formatTime(range.endInclusive.toLong()), fontFamily = FontFamily.Monospace)
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(-5_000L to "−5 s", 5_000L to "+5 s").forEach { (d, label) ->
                FilterChip(selected = false, onClick = {
                    val len = range.endInclusive - range.start
                    val s = (range.start + d).coerceIn(0f, durMs - len)
                    range = s..(s + len); made = null
                }, label = { Text("Move $label") })
            }
            listOf(20_000L, 30_000L).forEach { len ->
                FilterChip(selected = (range.endInclusive - range.start).toLong() == len, onClick = {
                    range = range.start..(range.start + len).coerceAtMost(durMs.toFloat()); made = null
                }, label = { Text("${len / 1000} s") })
            }
        }
        if (previewing) LinearProgressIndicator(
            progress = { (previewPos.toFloat() / (range.endInclusive - range.start)).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { if (previewing) { preview.pause(); previewing = false } else startPreview() }) {
                Icon(if (previewing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, null)
                Spacer(Modifier.width(6.dp))
                Text(if (previewing) "Stop" else "Preview")
            }
            Spacer(Modifier.weight(1f))
            Text("Fade in and out", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.width(8.dp))
            Switch(checked = fade, onCheckedChange = { fade = it; made = null })
        }
        Spacer(Modifier.height(8.dp))
        if (made == null) {
            Button(enabled = !busy, onClick = ::create, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(52.dp)) {
                Text(if (busy) "Cutting the ringtone…" else "Create ringtone")
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp))
        } else {
            HudLabel("Use it for", Modifier.padding(start = 20.dp, top = 8.dp, bottom = 6.dp))
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = {
                    val need = arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
                    if (need.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }) pickContact.launch(null)
                    else contactsPermission.launch(need)
                }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Icon(Icons.Rounded.Contacts, null); Spacer(Modifier.width(8.dp)); Text("A contact")
                }
                OutlinedButton(onClick = {
                    val ring = made ?: return@OutlinedButton
                    if (RingtoneMaker.canSetDefault(context)) {
                        runCatching { RingtoneMaker.setAsPhoneRingtone(context, ring) }
                            .onSuccess { toast(context, "Set as your phone's ringtone") }
                            .onFailure { toast(context, "Couldn't set the phone ringtone") }
                    } else {
                        toast(context, "Allow Naada to change system settings, then tap again")
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")))
                        }
                    }
                }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Icon(Icons.Rounded.PhoneInTalk, null); Spacer(Modifier.width(8.dp)); Text("My phone's ringtone")
                }
                OutlinedButton(onClick = {
                    runCatching { context.startActivity(Intent(Settings.ACTION_SOUND_SETTINGS)) }
                }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Icon(Icons.Rounded.LibraryMusic, null); Spacer(Modifier.width(8.dp)); Text("Open sound settings")
                }
            }
            Text(
                "It's saved in your phone's Ringtones folder as “${song.title} (Naada)”, so you can also pick it for alarms or notifications from system settings.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(20.dp)
            )
        }
        Spacer(Modifier.height(32.dp))
    }
}
