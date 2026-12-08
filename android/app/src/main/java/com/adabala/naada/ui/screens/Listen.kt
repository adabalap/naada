package com.adabala.naada.ui.screens

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adabala.naada.data.ListenUser
import com.adabala.naada.playback.ListenTogether.Mode
import com.adabala.naada.ui.LocalGraph
import com.adabala.naada.ui.LocalNav
import com.adabala.naada.ui.components.Artwork
import com.adabala.naada.ui.toast
import kotlinx.coroutines.launch

@Composable
fun ListenScreen(initialCode: String) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mode by graph.listen.mode.collectAsState()
    val ui by graph.player.ui.collectAsState()
    var code by remember { mutableStateOf(initialCode.uppercase()) }
    var busy by remember { mutableStateOf(false) }

    fun join() {
        busy = true
        scope.launch {
            graph.listen.join(code)?.let { toast(context, it) }
            busy = false
        }
    }
    // Opened from a link: join straight away.
    LaunchedEffect(initialCode) {
        if (initialCode.isNotBlank() && graph.listen.mode.value is Mode.Off) join()
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = nav::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("Listen together", style = MaterialTheme.typography.headlineSmall)
        }
        when (val m = mode) {
            is Mode.Off -> Column(Modifier.padding(20.dp)) {
                Text(
                    "Play the same song, at the same moment, with family and friends on your Naada server — wherever they are. Each phone streams on its own.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(20.dp))
                Card {
                    Text("Share what you're playing", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        ui.song?.let { "Starts with “${it.title}”. You stay in control; others follow along and can suggest songs." }
                            ?: "Start playing some music first.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(enabled = !busy && ui.song != null, onClick = {
                        busy = true
                        scope.launch { graph.listen.host()?.let { toast(context, it) }; busy = false }
                    }) { Icon(Icons.Rounded.Groups, null); Spacer(Modifier.width(8.dp)); Text("Start a session") }
                }
                Spacer(Modifier.height(16.dp))
                Card {
                    Text("Join someone", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = code, onValueChange = { code = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(6) },
                        label = { Text("6-character code") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { if (code.length == 6) join() }),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(enabled = !busy && code.length == 6, onClick = ::join) {
                        Icon(Icons.Rounded.Headphones, null); Spacer(Modifier.width(8.dp)); Text("Join")
                    }
                }
            }

            is Mode.Hosting -> Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("You're hosting", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(8.dp))
                Text(m.session.code, fontSize = 44.sp, fontWeight = FontWeight.Bold, letterSpacing = 8.sp)
                Text("Friends enter this code under Listen together, or open your link.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Button(onClick = {
                    val text = "Listen along with me on Naada 🎶 ${m.session.url}  (code ${m.session.code})"
                    context.startActivity(Intent.createChooser(
                        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Invite"))
                }) { Icon(Icons.Rounded.Share, null); Spacer(Modifier.width(8.dp)); Text("Invite via WhatsApp…") }
                Spacer(Modifier.height(24.dp))
                People(m.session.listeners, empty = "Nobody has joined yet")
                Spacer(Modifier.height(24.dp))
                NowLine(ui.song?.title, ui.song?.artist, ui.song?.image)
                Spacer(Modifier.height(24.dp))
                TextButton(onClick = { graph.listen.stop() }) { Text("End session", color = MaterialTheme.colorScheme.error) }
            }

            is Mode.Listening -> Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(m.session.host.name, m.session.host.color.ifBlank { "#E11D75" }, 64.dp)
                Spacer(Modifier.height(10.dp))
                Text("Listening with ${m.session.host.name}", style = MaterialTheme.typography.titleLarge)
                Text(if (m.inSync) "In sync" else "Catching up…",
                    color = if (m.inSync) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(20.dp))
                NowLine(ui.song?.title, ui.song?.artist, ui.song?.image)
                Spacer(Modifier.height(20.dp))
                People(m.session.listeners, empty = "Just you and ${m.session.host.name}")
                Spacer(Modifier.height(16.dp))
                Text("Want to add a song? Long-press any song and choose “Suggest to ${m.session.host.name}”.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                Spacer(Modifier.height(20.dp))
                OutlinedButton(onClick = { graph.listen.stop() }) { Text("Leave") }
            }
        }
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(16.dp)
    ) { content() }
}

@Composable
private fun People(people: List<ListenUser>, empty: String) {
    if (people.isEmpty()) {
        Text(empty, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Text("Listening now", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        people.take(8).forEach { p ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(p.name, p.color.ifBlank { "#7C3AED" }, 44.dp)
                Text(p.name.substringBefore(' '), style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}

@Composable
private fun NowLine(title: String?, artist: String?, image: String?) {
    if (title == null) return
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Artwork(image.orEmpty(), size = 52.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(artist.orEmpty(), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A slim bar above the mini-player while a session is on. */
@Composable
fun ListenBar(onOpen: () -> Unit) {
    val graph = LocalGraph.current
    val mode by graph.listen.mode.collectAsState()
    val text = when (val m = mode) {
        is Mode.Hosting -> "Hosting · ${m.session.code}" + if (m.session.listeners.isNotEmpty()) " · ${m.session.listeners.size} listening" else ""
        is Mode.Listening -> "Listening with ${m.session.host.name}"
        else -> null
    }
    AnimatedVisibility(visible = text != null) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primaryContainer).clickable(onClick = onOpen)
                .padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Groups, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.width(8.dp))
            Text(text.orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = { graph.listen.stop() }) {
                Text(if (mode is Mode.Hosting) "End" else "Leave", color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
}
