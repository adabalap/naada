package com.adabala.naada.ui.screens

import android.net.Uri
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adabala.naada.data.PodShow
import com.adabala.naada.data.PodShows
import com.adabala.naada.data.Song
import com.adabala.naada.ui.LocalGraph
import com.adabala.naada.ui.LocalNav
import com.adabala.naada.ui.components.Artwork
import com.adabala.naada.ui.components.Load
import com.adabala.naada.ui.components.LoadingBox
import com.adabala.naada.ui.components.MessageBox
import com.adabala.naada.ui.components.ScrollToTopButton
import com.adabala.naada.ui.components.SectionHeader
import com.adabala.naada.ui.components.friendlyError
import com.adabala.naada.ui.components.rememberLoader
import com.adabala.naada.ui.toast
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Podcast language filters (codes as podcast feeds declare them). */
private val POD_LANGS = listOf("" to "All", "te" to "తెలుగు", "hi" to "हिन्दी", "ta" to "தமிழ்", "en" to "English")

/** Music language (Home) → podcast language code. */
private fun podLangFor(musicLang: String) = when (musicLang) {
    "telugu" -> "te"; "hindi" -> "hi"; "tamil" -> "ta"; "english" -> "en"; else -> ""
}

private fun langLabel(code: String): String {
    val c = code.lowercase().take(2)
    return POD_LANGS.firstOrNull { it.first == c && c.isNotEmpty() }?.second ?: code.uppercase().take(5)
}

private fun looksLikeFeed(q: String) = q.trim().let { it.startsWith("http://", true) || it.startsWith("https://", true) }

fun formatMinutes(ms: Long): String {
    val m = (ms / 60_000).coerceAtLeast(0)
    return if (m >= 60) "${m / 60} hr ${m % 60} min" else "$m min"
}

private fun formatDate(unix: Long): String =
    if (unix <= 0) "" else SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(unix * 1000))

/** Route key for a show: Podcast Index feed id, or the feed URL. */
fun showKey(s: PodShow) = if (s.feedId.isNotBlank()) "pi:${s.feedId}|${s.feedUrl}" else "rss:${s.feedUrl}"

// ── Podcasts tab ────────────────────────────────────────────────────────────

@Composable
fun PodcastsScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val keyboard = LocalSoftwareKeyboardController.current
    val progress by graph.podcasts.episodes.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var lang by rememberSaveable { mutableStateOf(podLangFor(graph.currentLang())) }
    var submitted by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()

    // Debounced search as you type (shows only — episodes come from the show page).
    LaunchedEffect(query) {
        if (looksLikeFeed(query)) return@LaunchedEffect
        delay(450)
        submitted = query.trim()
    }
    val searching = submitted.length >= 2
    val results = rememberLoader(submitted, lang) {
        if (searching) graph.api.podSearch(submitted, lang) else graph.api.podTrending(lang)
    }
    val continueListening = remember(progress) { graph.podcasts.inProgress().take(10) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp)) {
                    Text("Podcasts", style = MaterialTheme.typography.headlineMedium)
                    Text("Shows and talks — kept separate from your music",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (!searching) item { BriefingCard() }
            item {
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    placeholder = { Text("Search shows, or paste an RSS feed link") },
                    leadingIcon = { Icon(if (looksLikeFeed(query)) Icons.Rounded.Link else Icons.Rounded.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Clear, "Clear") } },
                    singleLine = true, shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        keyboard?.hide()
                        if (looksLikeFeed(query)) nav.podShow("rss:${query.trim()}") else submitted = query.trim()
                    }),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
            if (looksLikeFeed(query)) item {
                Button(onClick = { keyboard?.hide(); nav.podShow("rss:${query.trim()}") },
                    modifier = Modifier.padding(horizontal = 16.dp)) {
                    Icon(Icons.Rounded.Link, null); Spacer(Modifier.width(8.dp)); Text("Open this feed")
                }
            }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(POD_LANGS) { (code, label) ->
                        FilterChip(selected = lang == code, onClick = { lang = code }, label = { Text(label) })
                    }
                }
            }
            if (!searching && continueListening.isNotEmpty()) {
                item { SectionHeader("Continue listening") }
                items(continueListening) { p ->
                    EpisodeRow(p.song, onPlay = { graph.player.playEpisode(p.song, listOf(p.song)) }, showShow = true)
                }
            }
            item {
                SectionHeader(if (searching) "Shows" else "Popular" + (if (lang.isNotEmpty()) " in ${langLabel(lang)}" else ""))
            }
            when (val s = results.state) {
                is Load.Loading -> item { LoadingBox() }
                is Load.Failed -> item { MessageBox("Couldn't load podcasts", s.message, action = "Retry", onAction = results.reload) }
                is Load.Ready -> {
                    val r: PodShows = s.value
                    when {
                        r.error == "podcastindex_not_configured" -> item {
                            MessageBox("Search to find shows",
                                "Popular lists need Podcast Index keys on your server. Search still works (via Apple Podcasts), and you can paste any RSS feed.",
                                icon = Icons.Rounded.Podcasts)
                        }
                        r.shows.isEmpty() -> item {
                            MessageBox("No shows found",
                                if (lang.isNotEmpty()) "Try “All” languages — many feeds don't label their language." else "Try a different spelling.",
                                icon = Icons.Rounded.Podcasts)
                        }
                        else -> {
                            if (searching && lang.isNotEmpty() && r.source == "itunes") item {
                                Text("Language filter needs Podcast Index — showing all languages.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 20.dp))
                            }
                            items(r.shows) { show -> ShowRow(show) { nav.podShow(showKey(show)) } }
                        }
                    }
                }
            }
        }
        ScrollToTopButton(listState, tab = "podcasts")
    }
}

@Composable
private fun ShowRow(show: PodShow, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Artwork(show.image, size = 64.dp, shape = RoundedCornerShape(12.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(show.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(show.author, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (show.language.isNotBlank()) Badge(langLabel(show.language))
                if (show.episodeCount > 0) Text("${show.episodeCount} episodes", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Badge(text: String) {
    Box(Modifier.clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.secondaryContainer)
        .padding(horizontal = 6.dp, vertical = 1.dp)) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

// ── Show page ───────────────────────────────────────────────────────────────

@Composable
fun PodShowScreen(key: String) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val prefs by graph.podcasts.prefs.collectAsState()
    val (feedId, feedUrl) = remember(key) {
        when {
            key.startsWith("pi:") -> key.removePrefix("pi:").split("|", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            key.startsWith("rss:") -> "" to key.removePrefix("rss:")
            else -> "" to key
        }
    }
    val l = rememberLoader(key) { graph.api.podEpisodes(feedId, feedUrl) }
    val listState = rememberLazyListState()
    var expanded by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                IconButton(onClick = nav::back, modifier = Modifier.padding(4.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            }
            when (val s = l.state) {
                is Load.Loading -> item { LoadingBox() }
                is Load.Failed -> item {
                    MessageBox("Couldn't open this podcast",
                        if (feedId.isBlank()) "Check the feed link — it should be the show's RSS address." else s.message,
                        action = "Retry", onAction = l.reload)
                }
                is Load.Ready -> {
                    val show = s.value.show
                    val eps = s.value.episodes
                    item {
                        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                            Artwork(show?.image ?: eps.firstOrNull()?.image.orEmpty(), size = 120.dp, shape = RoundedCornerShape(16.dp))
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(show?.title ?: eps.firstOrNull()?.album.orEmpty(), style = MaterialTheme.typography.titleLarge,
                                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Text(show?.author.orEmpty(), style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    show?.language?.takeIf { it.isNotBlank() }?.let { Badge(langLabel(it)) }
                                    Text("${eps.size} episodes", style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    show?.description?.takeIf { it.isNotBlank() }?.let { d ->
                        item {
                            Text(d, style = MaterialTheme.typography.bodyMedium, maxLines = if (expanded) 20 else 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp).animateContentSize()
                                    .clickable { expanded = !expanded })
                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            val latest = eps.firstOrNull { it.playable }
                            Button(enabled = latest != null, onClick = { latest?.let { graph.player.playEpisode(it, eps) } }) {
                                Icon(Icons.Rounded.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Latest episode")
                            }
                            Spacer(Modifier.weight(1f))
                            Column(horizontalAlignment = Alignment.End) {
                                Text("Auto-play next", style = MaterialTheme.typography.labelMedium)
                                Switch(checked = prefs.autoNext, onCheckedChange = { graph.podcasts.setAutoNext(it) })
                            }
                        }
                    }
                    if (s.value.unplayable > 0) item {
                        Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.WarningAmber, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("${s.value.unplayable} episode(s) are on a host without a secure (https) link and can't be played.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                    if (eps.isEmpty()) item { MessageBox("No episodes", "This feed has no playable episodes.", icon = Icons.Rounded.Podcasts) }
                    items(eps) { ep -> EpisodeRow(ep, onPlay = { graph.player.playEpisode(ep, eps) }) }
                }
            }
        }
        ScrollToTopButton(listState)
    }
}

@Composable
fun EpisodeRow(ep: Song, onPlay: () -> Unit, showShow: Boolean = false) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val ui by graph.player.ui.collectAsState()
    val progressMap by graph.podcasts.episodes.collectAsState()
    val downloads by graph.playback.downloads.collectAsState()
    val p = progressMap[ep.id]
    val playing = ui.song?.id == ep.id
    var menu by remember { mutableStateOf(false) }
    val alpha = if (ep.playable) 1f else .45f

    Row(
        Modifier.fillMaxWidth().clickable(enabled = ep.playable) { onPlay() }
            .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Artwork(ep.image, size = 56.dp, shape = RoundedCornerShape(10.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            val meta = listOfNotNull(
                formatDate(ep.published).takeIf { it.isNotEmpty() },
                if (ep.duration > 0) formatMinutes(ep.duration * 1000L) else null,
            ).joinToString(" · ")
            if (showShow && ep.album.isNotBlank()) Text(ep.album, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary.copy(alpha = alpha), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(ep.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                fontWeight = if (playing) FontWeight.Bold else null)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (p?.finished == true) {
                    Icon(Icons.Rounded.CheckCircle, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(4.dp))
                    Text("Played · $meta", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (p != null && p.positionMs > 5_000) {
                    Text("${formatMinutes(p.remainingMs)} left · ${formatDate(ep.published)}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary)
                } else {
                    Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha))
                }
                if (downloads[ep.id]?.done == true) Text("  · Saved", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            if (p != null && !p.finished && p.positionMs > 5_000) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(progress = { p.fraction }, modifier = Modifier.fillMaxWidth(0.6f).height(3.dp).clip(RoundedCornerShape(2.dp)))
            }
            if (!ep.playable) Text("Can't play: this host has no secure (https) link", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error)
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (ep.playable) {
                    DropdownMenuItem(text = { Text("Play next") }, onClick = { menu = false; graph.player.playNext(ep); toast(context, "Playing next") })
                    if (downloads[ep.id]?.done == true) DropdownMenuItem(text = { Text("Remove download") },
                        onClick = { menu = false; graph.player.removeDownload(ep.id) })
                    else DropdownMenuItem(text = { Text("Download") },
                        onClick = { menu = false; graph.player.download(listOf(ep)); toast(context, "Downloading episode") })
                }
                DropdownMenuItem(text = { Text(if (p?.finished == true) "Mark as unplayed" else "Mark as played") },
                    onClick = { menu = false; graph.podcasts.markFinished(ep, p?.finished != true) })
            }
        }
    }
}
