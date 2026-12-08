package com.adabala.naada.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adabala.naada.AppGraph
import com.adabala.naada.data.BriefingSource
import com.adabala.naada.ui.LocalGraph
import com.adabala.naada.ui.LocalNav
import com.adabala.naada.ui.components.Load
import com.adabala.naada.ui.components.LoadingBox
import com.adabala.naada.ui.components.MessageBox
import com.adabala.naada.ui.components.friendlyError
import com.adabala.naada.ui.components.rememberLoader
import com.adabala.naada.ui.theme.LocalNaadaStyle
import com.adabala.naada.ui.toast
import kotlinx.coroutines.launch

private fun AppGraph.profileKey() = profiles.state.value.active ?: ""

private fun AppGraph.podLang() = when (currentLang()) {
    "telugu" -> "te"; "hindi" -> "hi"; "tamil" -> "ta"; "english" -> "en"; else -> ""
}

/** The one-tap card on Home and Podcasts. */
@Composable
fun BriefingCard(modifier: Modifier = Modifier) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs by graph.podcasts.prefs.collectAsState()
    val profiles by graph.profiles.state.collectAsState()
    val chosen = prefs.briefing[profiles.active ?: ""].orEmpty()
    var busy by remember { mutableStateOf(false) }

    fun play() {
        busy = true
        scope.launch {
            runCatching {
                // First time: use the server's suggestions for your language.
                val ids = chosen.ifEmpty {
                    graph.api.briefingSources(graph.podLang()).defaults.also {
                        if (it.isNotEmpty()) graph.podcasts.setBriefing(graph.profileKey(), it)
                    }
                }
                graph.api.briefing(ids)
            }.onSuccess { r ->
                if (r.items.isEmpty()) {
                    toast(context, "No fresh bulletins right now — try again later")
                } else {
                    val music = if (prefs.briefingThenMusic) graph.library.recentSongs(20).shuffled() else emptyList()
                    graph.player.playBriefing(r.items, music)
                    val skipped = if (r.skipped.isNotEmpty()) " · ${r.skipped.size} had nothing new" else ""
                    toast(context, "Playing ${r.items.size} bulletin${if (r.items.size == 1) "" else "s"}$skipped")
                }
            }.onFailure { toast(context, friendlyError(it).message) }
            busy = false
        }
    }

    val style = LocalNaadaStyle.current
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(style.corner))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable { nav.briefing() }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Newspaper, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Daily briefing", style = MaterialTheme.typography.titleMedium)
            Text(
                if (chosen.isEmpty()) "Today's news in your language — tap ▶ or pick sources"
                else "${chosen.size} source${if (chosen.size == 1) "" else "s"} · latest bulletins" +
                    if (prefs.briefingThenMusic) ", then your music" else "",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = { nav.briefing() }) { Icon(Icons.Rounded.Tune, "Choose news sources") }
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).clickable(enabled = !busy) { play() },
            contentAlignment = Alignment.Center
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
            else Icon(Icons.Rounded.PlayArrow, "Play briefing", tint = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

/** Pick which bulletins make up your briefing. Live status for each source. */
@Composable
fun BriefingSetupScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val prefs by graph.podcasts.prefs.collectAsState()
    val profiles by graph.profiles.state.collectAsState()
    val key = profiles.active ?: ""
    val lang = remember { graph.podLang() }
    var showAll by remember { mutableStateOf(false) }
    val l = rememberLoader(lang, showAll) { graph.api.briefingSources(if (showAll) "" else lang) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = nav::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("Daily briefing", style = MaterialTheme.typography.headlineSmall)
        }
        when (val s = l.state) {
            is Load.Loading -> LoadingBox()
            is Load.Failed -> MessageBox("Couldn't check news sources", s.message, action = "Retry", onAction = l.reload)
            is Load.Ready -> {
                val sources = s.value.sources
                val selected = prefs.briefing[key] ?: s.value.defaults
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    item {
                        Text(
                            "Free bulletins from public broadcasters and established newsrooms. Each is checked live — only today's " +
                                "bulletins play. Order follows the order you tick them.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                        )
                    }
                    item {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Then continue with my music", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            Switch(checked = prefs.briefingThenMusic, onCheckedChange = { graph.podcasts.setBriefingThenMusic(it) })
                        }
                    }
                    listOf("world" to "World", "national" to "National", "regional" to "Regional").forEach { (scope, title) ->
                        val group = sources.filter { it.scope == scope }
                        if (group.isNotEmpty()) {
                            item {
                                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp))
                            }
                            items(group) { src ->
                                SourceRow(src, checked = src.id in selected, order = selected.indexOf(src.id) + 1) { on ->
                                    graph.podcasts.setBriefing(key, if (on) selected + src.id else selected - src.id)
                                }
                            }
                        }
                    }
                    if (!showAll) item {
                        Text("Show sources in all languages", color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(20.dp).clickable { showAll = true })
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceRow(src: BriefingSource, checked: Boolean, order: Int, onToggle: (Boolean) -> Unit) {
    val ok = src.status == "ok"
    val alpha = if (ok) 1f else .5f
    Row(
        Modifier.fillMaxWidth().clickable(enabled = ok || checked) { onToggle(!checked) }.padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = if (ok || checked) onToggle else null)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (checked && order > 0) Text("$order. ", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text(src.name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha))
            }
            Text("${src.publisher} · ${langName(src.lang)} · ${src.cadence}", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha))
            Text(statusLine(src), style = MaterialTheme.typography.bodySmall,
                color = when (src.status) { "ok" -> MaterialTheme.colorScheme.primary; "stale" -> MaterialTheme.colorScheme.onSurfaceVariant; else -> MaterialTheme.colorScheme.error })
        }
        if (src.quality == "high") Box(Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFF16A34A)).padding(horizontal = 6.dp, vertical = 2.dp)) {
            Text("HQ", color = Color.White, style = MaterialTheme.typography.labelSmall)
        }
    }
}

private fun langName(code: String) = when (code) {
    "te" -> "తెలుగు"; "hi" -> "हिन्दी"; "ta" -> "தமிழ்"; "kn" -> "ಕನ್ನಡ"; "en" -> "English"; else -> code
}

private fun statusLine(s: BriefingSource): String {
    val quality = s.bitrateKbps?.let { k ->
        " · $k kbps (" + when (s.quality) { "high" -> "high quality"; "standard" -> "clear speech"; "low" -> "low quality"; else -> "?" } + ")"
    } ?: ""
    return when (s.status) {
        "ok" -> {
            val h = s.ageHours
            (if (h < 1) "Updated under an hour ago" else "Updated ${h.toInt()} h ago") + quality
        }
        "stale" -> "No new bulletin in the last ${s.ageHours.toInt()} h"
        else -> "Unavailable right now · " + when {
            "404" in s.reason -> "not published at this address"
            "feed_not_found" in s.reason -> "couldn't find its feed"
            "no_bulletins" in s.reason -> "no bulletins listed"
            "no_playable" in s.reason -> "no playable episodes"
            "Timeout" in s.reason || "Connection" in s.reason -> "source not responding"
            else -> "source error"
        }
    }
}
