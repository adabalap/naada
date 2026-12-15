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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.text.style.TextDecoration
import com.adabala.naada.playback.BriefSegment
import com.adabala.naada.ui.components.DragGrip
import com.adabala.naada.ui.components.ReorderState

private fun AppGraph.profileKey() = profiles.state.value.active ?: ""

private fun AppGraph.podLang() = when (currentLang()) {
    "telugu" -> "te"; "hindi" -> "hi"; "tamil" -> "ta"; "english" -> "en"; else -> ""
}

/** Build the briefing in your running order and play it. */
internal suspend fun playMyBriefing(graph: AppGraph, context: android.content.Context) {
    runCatching { graph.buildBriefing() }
        .onSuccess { r ->
            if (r.items.isEmpty()) {
                val key = graph.profiles.state.value.active ?: ""
                val muted = graph.podcasts.prefs.value.mutedLangs[key].orEmpty()
                val lineup = graph.podcasts.lineup(key)
                toast(context, when {
                    lineup.isNotEmpty() && lineup.all { it.muted || it.language in muted } ->
                        "Everything in your briefing is muted — open the dial to turn some on"
                    else -> "No fresh bulletins right now — try again later"
                })
            } else {
                val prefs = graph.podcasts.prefs.value
                val music = if (prefs.briefingThenMusic) graph.library.recentSongs(20).shuffled() else emptyList()
                graph.player.playBriefing(r.items, music)
                val skipped = if (r.skipped.isNotEmpty()) " · ${r.skipped.size} had nothing new" else ""
                toast(context, "Playing ${r.items.size} item${if (r.items.size == 1) "" else "s"}$skipped")
            }
        }
        .onFailure { toast(context, friendlyError(it).message) }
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
    val key = profiles.active ?: ""
    val lineup = remember(prefs, key) { graph.podcasts.lineup(key) }
    val active = lineup.filter { !it.muted && it.language !in prefs.mutedLangs[key].orEmpty() }
    var busy by remember { mutableStateOf(false) }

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
            Text("My briefing", style = MaterialTheme.typography.titleMedium)
            Text(
                if (lineup.isEmpty()) "Today's news in your language — tap ▶ or set it up"
                else active.joinToString(" · ") { it.label.ifBlank { it.id } }.ifBlank { "Everything is muted" },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = { nav.briefing() }) { Icon(Icons.Rounded.Tune, "Set up my briefing") }
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary)
                .clickable(enabled = !busy) { busy = true; scope.launch { playMyBriefing(graph, context); busy = false } },
            contentAlignment = Alignment.Center
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
            else Icon(Icons.Rounded.PlayArrow, "Play briefing", tint = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

private val MUTE_LANGS = listOf("te" to "Telugu", "hi" to "Hindi", "ta" to "Tamil", "en" to "English")

/** Your briefing: what plays, in which order, what's muted. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BriefingSetupScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs by graph.podcasts.prefs.collectAsState()
    val profiles by graph.profiles.state.collectAsState()
    val key = profiles.active ?: ""
    val lang = remember { graph.podLang() }
    val lineup = remember(prefs, key) { graph.podcasts.lineup(key) }
    val mutedLangs = prefs.mutedLangs[key].orEmpty()
    val all = rememberLoader("briefing-all") { graph.api.briefingSources("") }
    val statusById = (all.state as? Load.Ready)?.value?.sources.orEmpty().associateBy { it.id }
    var adding by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    // First visit: start from the server's picks. Older lineups: fill in names and languages.
    LaunchedEffect(all.state) {
        val ready = all.state as? Load.Ready ?: return@LaunchedEffect
        val cur = graph.podcasts.lineup(key)
        if (cur.isEmpty()) {
            val d = runCatching { graph.api.briefingSources(lang).defaults }.getOrDefault(emptyList())
            graph.podcasts.setLineup(key, d.mapNotNull { id -> statusById[id]?.let { BriefSegment("source", id, it.name, it.lang) } })
        } else if (cur.any { it.kind == "source" && it.label.isBlank() }) {
            graph.podcasts.setLineup(key, cur.map { seg ->
                val src = ready.value.sources.firstOrNull { it.id == seg.id }
                if (seg.kind == "source" && seg.label.isBlank() && src != null) seg.copy(label = src.name, lang = src.lang) else seg
            })
        }
    }

    val listState = rememberLazyListState()
    val rows = remember { mutableStateListOf<BriefSegment>() }
    val reorder = remember(listState) {
        ReorderState(rows, listState, firstIndex = 2) { from, to ->
            val cur = graph.podcasts.lineup(key).toMutableList()
            if (from in cur.indices && to in cur.indices) { cur.add(to, cur.removeAt(from)); graph.podcasts.setLineup(key, cur) }
        }
    }
    LaunchedEffect(lineup) { if (reorder.dragging == null) { rows.clear(); rows.addAll(lineup) } }
    fun update(seg: BriefSegment, f: (BriefSegment) -> BriefSegment?) =
        graph.podcasts.setLineup(key, lineup.mapNotNull { if (it.key == seg.key) f(it) else it })

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = nav::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("My briefing", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            Button(enabled = !busy && lineup.isNotEmpty(), onClick = { busy = true; scope.launch { playMyBriefing(graph, context); busy = false } },
                modifier = Modifier.padding(end = 12.dp)) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                else { Icon(Icons.Rounded.PlayArrow, null); Text("Play") }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Text(
                    "Today's bulletins from public broadcasters, played in your order. Mute what you don't want today; it stays in the list.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                )
            }
            item {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp)) {
                    Text("Skip languages", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MUTE_LANGS.forEach { (code, label) ->
                            val off = code in mutedLangs
                            FilterChip(selected = off, onClick = {
                                graph.podcasts.setMutedLangs(key, if (off) mutedLangs - code else mutedLangs + code)
                            }, label = { Text(label, textDecoration = if (off) TextDecoration.LineThrough else null) },
                                leadingIcon = if (off) ({ Icon(Icons.AutoMirrored.Rounded.VolumeOff, null, Modifier.size(16.dp)) }) else null)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("Running order · drag ≡ to reorder", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
            itemsIndexed(rows) { i, seg ->
                SegmentRow(
                    seg, index = i, reorder = reorder,
                    status = statusById[seg.id]?.takeIf { seg.kind == "source" },
                    langMuted = seg.language in mutedLangs,
                    onMute = { update(seg) { it.copy(muted = !it.muted) } },
                    onRemove = { update(seg) { null } },
                )
            }
            if (rows.isEmpty()) item {
                Text("Nothing here yet — add a bulletin below.", color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp))
            }
            item {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { adding = "source" }) { Icon(Icons.Rounded.Radio, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Add a bulletin") }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Then continue with my music", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(checked = prefs.briefingThenMusic, onCheckedChange = { graph.podcasts.setBriefingThenMusic(it) })
                }
            }
        }
    }

    if (adding == "source") ModalBottomSheet(onDismissRequest = { adding = null }) {
        val sources = (all.state as? Load.Ready)?.value?.sources.orEmpty()
            .filter { s -> lineup.none { it.kind == "source" && it.id == s.id } }
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            item { Text("Add a bulletin", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
            if (sources.isEmpty()) item { Text("All available bulletins are already in your briefing.", modifier = Modifier.padding(20.dp)) }
            listOf("world" to "World", "national" to "National", "regional" to "Regional").forEach { (sc, title) ->
                val group = sources.filter { it.scope == sc }.sortedBy { if (it.lang == lang || it.lang == "en") 0 else 1 }
                if (group.isNotEmpty()) {
                    item { Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 20.dp, top = 12.dp)) }
                    items(group) { src ->
                        SourceRow(src, checked = false, order = 0) {
                            graph.podcasts.setLineup(key, graph.podcasts.lineup(key) + BriefSegment("source", src.id, src.name, src.lang))
                            adding = null
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SegmentRow(
    seg: BriefSegment, index: Int, reorder: ReorderState<BriefSegment>, status: BriefingSource?,
    langMuted: Boolean, onMute: () -> Unit, onRemove: () -> Unit,
) {
    val off = seg.muted || langMuted
    Column(
        reorder.rowModifier(index).fillMaxWidth()
            .background(if (reorder.dragging == index) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.background)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("${index + 1}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary.copy(alpha = if (off) .4f else 1f),
                modifier = Modifier.width(22.dp))
            Icon(
                Icons.Rounded.Radio,
                null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (off) .4f else 1f)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(seg.label.ifBlank { seg.id }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (off) .45f else 1f),
                    textDecoration = if (off) TextDecoration.LineThrough else null)
                val sub = when {
                    langMuted -> "Skipped · ${langName(seg.language)} is muted"
                    seg.muted -> "Muted"
                    status != null -> "${status.publisher} · ${langName(status.lang)} · " + statusLine(status)
                    else -> langName(seg.language)
                }
                Text(sub, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (status != null && status.status != "ok" && !off) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onMute) {
                Icon(if (seg.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    if (seg.muted) "Unmute" else "Mute", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onRemove) { Icon(Icons.Rounded.Close, "Remove", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            DragGrip(reorder, index, MaterialTheme.colorScheme.onSurfaceVariant)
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
