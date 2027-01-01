package com.adabala.naada.ui.screens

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.SwitchAccount
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.foundation.lazy.rememberLazyListState
import com.adabala.naada.ui.components.ScrollToTopButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import com.adabala.naada.ui.toast
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.border
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adabala.naada.ui.LocalGraph
import com.adabala.naada.ui.LocalNav
import com.adabala.naada.ui.components.AlbumShelf
import com.adabala.naada.ui.components.Load
import com.adabala.naada.ui.components.LoadingBox
import com.adabala.naada.ui.components.MessageBox
import com.adabala.naada.ui.components.PlaylistShelf
import com.adabala.naada.ui.components.SongCardShelf
import com.adabala.naada.ui.components.rememberLoader
import com.adabala.naada.ui.theme.Brand
import com.adabala.naada.ui.theme.LocalNaadaStyle
import kotlinx.coroutines.launch
import java.util.Calendar

val LANGS = listOf("telugu" to "తెలుగు", "hindi" to "हिन्दी", "tamil" to "தமிழ்", "english" to "English")

private fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 4..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    in 17..21 -> "Good evening"
    else -> "Still up"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val settings by graph.settings.state.collectAsState()
    val lib by graph.library.library.collectAsState()
    val profiles by graph.profiles.state.collectAsState()
    val lang = profiles.current?.lang?.takeIf { it.isNotEmpty() } ?: settings.homeLang
    val home = rememberLoader(lang, settings.serverUrl, settings.token, profiles.active) { graph.api.home(lang) }
    val recent = remember(lib.history) { graph.library.recentSongs(16) }
    val listState = rememberLazyListState()
    var vibe by remember { mutableStateOf(false) }
    val ui by graph.player.ui.collectAsState()
    val update by graph.updater.state.collectAsState()
    val mixes by graph.mixes.mixes.collectAsState()
    androidx.compose.runtime.LaunchedEffect(profiles.active, lang, lib.history.size / 10) {
        runCatching { graph.mixes.refresh(profiles.active ?: "", lang) }
    }

    val orbitOn = com.adabala.naada.ui.theme.LocalNaadaStyle.current.orbit
    if (vibe) VibeSheet(onDismiss = { vibe = false }) { vibe = false; nav.mood(it) }
    PullToRefreshBox(
        isRefreshing = home.refreshing,
        onRefresh = { home.reload(); graph.library.scheduleSync() },
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("నాద", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        val nick = Nicknames.get(androidx.compose.ui.platform.LocalContext.current, profiles.current)
                        val g = greeting()
                        Text(
                            if (nick == null) "$g!" else if (g == "Still up") "Still up, $nick?" else "$g, $nick",
                            style = MaterialTheme.typography.headlineMedium, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                    val me = profiles.current
                    Box(Modifier.clip(CircleShape).clickable { nav.tab("you") }.padding(4.dp)) {
                        if (me != null) Avatar(me.name, me.color, 40.dp)
                        else Icon(Icons.Rounded.AccountCircle, "Profile & settings", Modifier.size(40.dp))
                    }
                }
            }
            if (update !is com.adabala.naada.data.Updater.State.Idle) item { UpdateBanner(update) }
            item { QuickPills(onVibe = { vibe = true }) }
            if (ui.song != null && orbitOn) item {
                com.adabala.naada.ui.components.GestureTip("tip_island",
                    "The song bar: tap to open the player, long-press for the queue, or swipe it left/right to skip.",
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            item { MomentCard(mixes) }
            item { FestivalCard() }
            item { HitsTiles(lang) }

            // Home follows the day: new music first in the morning, your mixes first in the evening.
            val hour = java.time.LocalTime.now().hour
            val jump: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {
                if (recent.isNotEmpty()) item {
                    SongCardShelf("Jump back in", recent, onPlay = { graph.player.play(recent, it) }, action = "History", onAction = nav::history)
                }
            }
            val made: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = { if (mixes.isNotEmpty()) item { MadeForYouShelf(mixes) } }
            val fresh: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = { item { FollowedShelf() }; item { FreshShelf(lang) } }
            when (hour) {
                in 5..10 -> { fresh(); jump(); made() }
                in 17..23, in 0..4 -> { made(); jump(); fresh() }
                else -> { jump(); made(); fresh() }
            }

            when (val s = home.state) {
                is Load.Loading -> item { LoadingBox() }
                is Load.Failed -> item {
                    MessageBox("Couldn't load Home", s.message, action = if (s.auth) "Join or sign in" else "Retry",
                        onAction = { if (s.auth) nav.profiles() else home.reload() })
                }
                is Load.Ready -> {
                    val h = s.value
                    val langLabel = LANGS.firstOrNull { it.first == lang }?.second ?: ""
                    item {
                        SongCardShelf("Top charts · $langLabel", h.trending.take(15), onPlay = { graph.player.play(h.trending, it) },
                            action = "Naada Top 50", onAction = { nav.hits(lang) })
                    }
                    item { AlbumShelf("New releases", h.newAlbums, onSeeAll = { nav.newReleases(lang) }) { nav.album(it.id) } }
                    item { PlaylistShelf("Curated playlists", h.playlists, onSeeAll = { nav.featured(lang) }) { nav.playlist(it.id) } }
                }
            }
        }
        // Home has only a handful of (tall) sections, so show ↑ after the first two.
        ScrollToTopButton(listState, tab = "home", afterItems = 2)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileMenuSheet(onDismiss: () -> Unit) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val profiles by graph.profiles.state.collectAsState()
    val settings by graph.settings.state.collectAsState()
    val sync by graph.library.syncState.collectAsState()
    val me = profiles.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (me != null) Avatar(me.name, me.color, 52.dp)
                else Icon(Icons.Rounded.AccountCircle, null, Modifier.size(52.dp))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(me?.name ?: "No profile yet", style = MaterialTheme.typography.titleMedium)
                    Text(
                        when {
                            me == null -> "Using the owner's library"
                            me.isAdmin -> "Owner · " + syncLabel(sync)
                            else -> syncLabel(sync)
                        },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            Text("Music language", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 24.dp, top = 4.dp))
            val lang = graph.currentLang()
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(LANGS) { (code, label) ->
                    FilterChip(selected = lang == code, onClick = { graph.setLang(code) }, label = { Text(label) })
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            MenuRow(Icons.Rounded.SwitchAccount, if (profiles.profiles.size > 1) "Switch profile" else "Profiles") { onDismiss(); nav.profiles() }
            MenuRow(Icons.Rounded.PersonAdd, "Add a profile") { onDismiss(); nav.addProfile() }
            if (me?.isAdmin == true) MenuRow(Icons.Rounded.Groups, "Family & friends") { onDismiss(); nav.admin() }
            MenuRow(Icons.Rounded.Groups, "Listen together") { onDismiss(); nav.listen() }
            MenuRow(Icons.Rounded.Insights, "Your month in music") { onDismiss(); nav.wrapped() }
            MenuRow(Icons.Rounded.Alarm, "Wake-up routine") { onDismiss(); nav.routine() }
            MenuRow(Icons.Rounded.Settings, "Settings") { onDismiss(); nav.settings() }
        }
    }
}

@Composable
private fun UpdateBanner(state: com.adabala.naada.data.Updater.State) {
    val graph = LocalGraph.current
    val (text, action) = when (state) {
        is com.adabala.naada.data.Updater.State.Available -> "Naada ${state.release.versionName} is available" to "Update"
        is com.adabala.naada.data.Updater.State.Downloading -> "Downloading Naada ${state.release.versionName}…" to null
        is com.adabala.naada.data.Updater.State.Failed -> state.message to "Retry"
        else -> return
    }
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.primaryContainer).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.SystemUpdate, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        Spacer(Modifier.width(10.dp))
        Text(text, Modifier.weight(1f), color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodyMedium)
        if (action != null) androidx.compose.material3.TextButton(onClick = {
            when (state) {
                is com.adabala.naada.data.Updater.State.Available -> graph.updater.download(state.release)
                else -> graph.updater.checkNow()
            }
        }) { Text(action) }
        if (state !is com.adabala.naada.data.Updater.State.Downloading)
            IconButton(onClick = { graph.updater.dismiss() }) { Icon(Icons.Rounded.Close, "Dismiss") }
    }
}

/** One-tap actions as pills: the industry pattern for quick actions above a feed. */
@Composable
private fun QuickPills(onVibe: () -> Unit) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            // Briefing: tap to play, the dial opens your running order.
            Row(
                Modifier.height(42.dp).clip(RoundedCornerShape(50)).background(cs.primary),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.fillMaxHeight().clickable(enabled = !busy) {
                        busy = true
                        scope.launch { playMyBriefing(graph, context); busy = false }
                    }.padding(start = 14.dp, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (busy) androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = cs.onPrimary)
                    else Icon(Icons.Rounded.PlayArrow, null, tint = cs.onPrimary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("My briefing", color = cs.onPrimary, style = MaterialTheme.typography.labelLarge)
                }
                Box(Modifier.width(1.dp).height(22.dp).background(cs.onPrimary.copy(alpha = .3f)))
                Box(Modifier.fillMaxHeight().clickable { nav.briefing() }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Tune, "Set up my briefing", tint = cs.onPrimary, modifier = Modifier.size(18.dp))
                }
            }
        }
        item { HomePill(Icons.Rounded.AutoAwesome, "Play a vibe", onVibe) }
        item { HomePill(Icons.Rounded.GraphicEq, "What's this song?") { nav.identify() } }
        item { HomePill(Icons.Rounded.CenterFocusStrong, "Focus") { nav.focus() } }
        item {
            HomePill(Icons.Rounded.Shuffle, "Shuffle liked") {
                val likes = graph.library.library.value.likes
                if (likes.isEmpty()) toast(context, "Like a few songs first") else graph.player.play(likes, shuffle = true)
            }
        }
        item { HomePill(Icons.Rounded.Groups, "Listen together") { nav.listen() } }
    }
}

@Composable
private fun HomePill(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.height(42.dp).clip(RoundedCornerShape(50)).background(cs.surfaceContainerHigh)
            .border(1.dp, cs.outlineVariant, RoundedCornerShape(50)).clickable(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = LocalNaadaStyle.current.glow, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

/** "Play a vibe" opens as a sheet: type a mood, or tap one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VibeSheet(onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    val ideas = listOf("Rainy evening Ilaiyaraaja melodies", "Road trip energy", "Devotional morning", "Late-night unwind",
        "90s Telugu classics", "Workout pump", "Romantic duets", "Party hits")
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(bottom = 24.dp)) {
            MoodCard(onSubmit = onSubmit)
            Spacer(Modifier.height(12.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ideas) { idea -> HomePill(Icons.Rounded.AutoAwesome, idea) { onSubmit(idea) } }
            }
        }
    }
}

@Composable
private fun HitsTiles(lang: String) {
    val nav = LocalNav.current
    val label = lang.replaceFirstChar { it.uppercase() }
    val (top, fresh) = rememberChartCovers(lang)
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        com.adabala.naada.ui.components.CollageTile("Naada Top 50", "$label · this week", top,
            Color(0xFF7C3AED), Modifier.weight(1f)) { nav.hits(lang) }
        com.adabala.naada.ui.components.CollageTile("Fresh releases", "New film songs", fresh,
            Color(0xFF0EA5E9), Modifier.weight(1f)) { nav.fresh(lang) }
    }
}

/** Four covers each from Naada Top 50 and Fresh releases, for the chart tiles. */
@Composable
internal fun rememberChartCovers(lang: String): Pair<List<String>, List<String>> {
    val graph = LocalGraph.current
    // Kept for 20 minutes, so switching tabs doesn't fetch two charts every time.
    var covers: Pair<List<String>, List<String>> by remember(lang) {
        androidx.compose.runtime.mutableStateOf(ChartCovers.get(lang) ?: (emptyList<String>() to emptyList()))
    }
    LaunchedEffect(lang) {
        if (ChartCovers.get(lang) != null) return@LaunchedEffect
        val top = runCatching { graph.api.hits(lang).items.take(4).map { it.song.image } }.getOrDefault(emptyList())
        val fresh = runCatching { graph.api.fresh(lang).singles.take(4).map { it.image } }.getOrDefault(emptyList())
        covers = top to fresh
        if (top.isNotEmpty() || fresh.isNotEmpty()) ChartCovers.put(lang, covers)
    }
    return covers
}

private object ChartCovers {
    private val map = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Pair<List<String>, List<String>>>>()
    fun get(lang: String) = map[lang]?.takeIf { System.currentTimeMillis() - it.first < 20 * 60_000 }?.second
    fun put(lang: String, v: Pair<List<String>, List<String>>) { map[lang] = System.currentTimeMillis() to v }
}

@Composable
private fun HomeTile(title: String, body: String, colors: List<Color>, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(androidx.compose.ui.graphics.Brush.linearGradient(colors))
            .clickable(onClick = onClick).padding(14.dp)
    ) {
        Text(title, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(body, color = Color.White.copy(alpha = .85f), style = MaterialTheme.typography.bodySmall, maxLines = 2)
    }
}

@Composable
private fun FreshShelf(lang: String) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val l = rememberLoader("fresh-$lang") { graph.api.fresh(lang) }
    val singles = (l.state as? Load.Ready)?.value?.singles.orEmpty()
    if (singles.isEmpty()) return
    SongCardShelf("Fresh from the films", singles.take(15), onPlay = { graph.player.play(singles, it) },
        action = "See all", onAction = { nav.fresh(lang) })
}

/**
 * One suggestion that fits the time of day — the briefing in the morning, focus
 * in the afternoon, your mix in the evening, wind-down with a sleep timer at
 * night. "Not now" hides it until the next part of the day.
 */
@Composable
private fun MomentCard(mixes: List<com.adabala.naada.data.Mix>) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("tips", android.content.Context.MODE_PRIVATE) }
    val hour = java.time.LocalTime.now().hour
    val part = when (hour) { in 5..10 -> "morning"; in 11..16 -> "day"; in 17..20 -> "evening"; else -> "night" }
    val key = "moment_${java.time.LocalDate.now()}_$part"
    var hidden by remember(key) { mutableStateOf(prefs.getBoolean(key, false)) }
    if (hidden) return
    data class M(val icon: androidx.compose.ui.graphics.vector.ImageVector, val title: String, val body: String, val action: String, val go: () -> Unit,
                 val extra: String? = null, val extraGo: (() -> Unit)? = null)
    val m = when (part) {
        "morning" -> M(Icons.Rounded.WbSunny, "Start your day", "Your briefing: news and podcasts in your order.", "Play briefing",
            { scope.launch { if (graph.player.awaitReady()) playMyBriefing(graph, context) } })
        "day" -> M(Icons.Rounded.CenterFocusStrong, "Need to concentrate?", "A focus session with music that stays out of your way.", "Start focus", { nav.focus() })
        "evening" -> mixes.firstOrNull()?.let { mix ->
            M(Icons.Rounded.AutoAwesome, "Your evening mix", mix.title + " — made from what you play.", "Play", { graph.player.play(mix.songs, 0) })
        } ?: M(Icons.Rounded.AutoAwesome, "Evening wind-down", "Soft melodies for the end of the day.", "Play", { nav.mood("soft evening melodies") })
        else -> M(Icons.Rounded.Bedtime, "Winding down?", "Calm songs, and the music stops by itself.", "Calm songs", { nav.mood("calm sleepy songs") },
            "Stop in 30 min", { graph.player.setSleepTimer(30); com.adabala.naada.ui.toast(context, "Music will stop in 30 minutes") })
    }
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(cs.primary.copy(alpha = .22f), cs.surfaceContainerHigh)))
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(m.icon, null, tint = cs.primary, modifier = Modifier.padding(top = 2.dp).size(26.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(m.title, style = MaterialTheme.typography.titleMedium)
            Text(m.body, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            Row(Modifier.padding(top = 8.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Button(onClick = m.go, modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp)) { Text(m.action, maxLines = 1) }
                if (m.extra != null && m.extraGo != null) androidx.compose.material3.OutlinedButton(onClick = m.extraGo, modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp)) { Text(m.extra, maxLines = 1) }
                else Spacer(Modifier.weight(1f))
            }
        }
        IconButton(onClick = { prefs.edit().putBoolean(key, true).apply(); hidden = true }) {
            Icon(Icons.Rounded.Close, "Not now", tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
    }
}

/** New songs and albums from artists you follow (tap Follow on an artist's page). */
@Composable
private fun FollowedShelf() {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val lib by graph.library.library.collectAsState()
    val follows = lib.follows
    if (follows.isEmpty()) return
    val l = rememberLoader("followed-" + follows.joinToString(",") { it.id }) { graph.api.followedReleases(follows) }
    val r = (l.state as? Load.Ready)?.value ?: return
    if (r.songs.isNotEmpty()) {
        SongCardShelf("New from artists you follow", r.songs.take(15), onPlay = { graph.player.play(r.songs, it) })
    }
    if (r.albums.isNotEmpty()) Column(Modifier.padding(top = 8.dp)) {
        if (r.songs.isEmpty()) Text("New from artists you follow", style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 20.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(r.albums.take(12), key = { it.id }) { a ->
                Column(Modifier.width(140.dp).clip(RoundedCornerShape(14.dp)).clickable { nav.album(a.id) }.padding(4.dp)) {
                    com.adabala.naada.ui.components.Artwork(a.image, Modifier.size(132.dp).clip(RoundedCornerShape(12.dp)))
                    Spacer(Modifier.height(6.dp))
                    Text(a.title, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Text(a.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun MadeForYouShelf(mixes: List<com.adabala.naada.data.Mix>) {
    val nav = LocalNav.current
    Column(Modifier.padding(top = 12.dp)) {
        Text("Made for you", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp))
        Text("Fresh every day from your listening", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(mixes, key = { it.key }) { m ->
                Column(Modifier.width(150.dp).clip(RoundedCornerShape(14.dp)).clickable { nav.mix(m.key) }.padding(4.dp)) {
                    PlaylistMosaic(m.images, size = 142.dp, mixed = true)
                    Spacer(Modifier.height(6.dp))
                    Text(m.title, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Text(m.subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
        }
    }
}

internal fun syncLabel(s: com.adabala.naada.data.SyncState) = when (s) {
    com.adabala.naada.data.SyncState.Idle -> "Library synced"
    com.adabala.naada.data.SyncState.Syncing -> "Syncing…"
    com.adabala.naada.data.SyncState.Offline -> "Offline — will sync later"
    com.adabala.naada.data.SyncState.Error -> "Sync problem — check Settings"
}

@Composable
private fun MenuRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(20.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun MoodCard(onSubmit: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    Column(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(LocalNaadaStyle.current.heroBrush).padding(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White)
            Spacer(Modifier.width(8.dp))
            Text("Play a vibe", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        Text("Describe a mood and Naada builds the playlist.", color = Color.White.copy(alpha = .85f), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(12.dp))
        TextField(
            value = text, onValueChange = { text = it },
            placeholder = { Text("rainy evening Ilaiyaraaja melodies…") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.White.copy(alpha = .95f),
                unfocusedContainerColor = Color.White.copy(alpha = .9f),
                focusedTextColor = Color(0xFF1A1917), unfocusedTextColor = Color(0xFF1A1917),
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                focusedPlaceholderColor = Color(0xFF636059), unfocusedPlaceholderColor = Color(0xFF636059),
            ),
            trailingIcon = {
                IconButton(enabled = text.isNotBlank(), onClick = { onSubmit(text.trim()) }) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(Brand.Purple), contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, "Go", tint = Color.White)
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { if (text.isNotBlank()) onSubmit(text.trim()) }),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
