package com.adabala.naada.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.TextButton
import com.adabala.naada.playback.SavedQueue
import kotlinx.coroutines.delay
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.adabala.naada.ui.screens.AlbumScreen
import com.adabala.naada.ui.screens.ArtistScreen
import com.adabala.naada.ui.screens.ChartsScreen
import com.adabala.naada.ui.screens.DownloadsScreen
import com.adabala.naada.ui.screens.HistoryScreen
import com.adabala.naada.ui.screens.HomeScreen
import com.adabala.naada.ui.screens.LibraryScreen
import com.adabala.naada.ui.screens.LikedScreen
import com.adabala.naada.ui.screens.MiniPlayer
import com.adabala.naada.ui.screens.MoodScreen
import com.adabala.naada.ui.screens.RoutineScreen
import com.adabala.naada.ui.screens.MixScreen
import com.adabala.naada.ui.screens.WrappedScreen
import com.adabala.naada.ui.screens.ListenScreen
import com.adabala.naada.ui.screens.HitsScreen
import com.adabala.naada.ui.screens.FreshScreen
import com.adabala.naada.ui.screens.ListenBar
import androidx.navigation.navArgument
import com.adabala.naada.ui.screens.NowPlayingScreen
import com.adabala.naada.ui.screens.PlaylistScreen
import com.adabala.naada.ui.screens.SearchScreen
import com.adabala.naada.ui.screens.SettingsScreen
import com.adabala.naada.ui.screens.SharedPlaylistScreen
import com.adabala.naada.ui.screens.ProfilesScreen
import com.adabala.naada.ui.screens.FolderScreen
import com.adabala.naada.ui.screens.AddProfileScreen
import com.adabala.naada.ui.screens.AdminScreen
import com.adabala.naada.ui.screens.TriviaScreen
import com.adabala.naada.ui.screens.PodcastsScreen
import com.adabala.naada.ui.screens.BriefingSetupScreen
import com.adabala.naada.ui.screens.PodShowScreen
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.outlined.Podcasts
import com.adabala.naada.ui.screens.NewReleasesScreen
import com.adabala.naada.ui.screens.FeaturedPlaylistsScreen
import com.adabala.naada.ui.components.LocalTabReselect
import kotlinx.coroutines.flow.MutableSharedFlow
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.outlined.Person
import kotlinx.coroutines.launch
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.adabala.naada.ui.screens.UserPlaylistScreen

private data class Tab(val route: String, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

private val tabs = listOf(
    Tab("home", "Home", Icons.Outlined.Home, Icons.Rounded.Home),
    Tab("explore", "Explore", Icons.Outlined.Explore, Icons.Rounded.Explore),
    Tab("library", "Library", Icons.Outlined.LibraryMusic, Icons.Rounded.LibraryMusic),
    Tab("you", "You", Icons.Outlined.Person, Icons.Rounded.Person),
)
private val tabRoutes = tabs.map { it.route }.toSet()

@Composable
fun NaadaRoot(
    openPlayer: Boolean,
    onPlayerOpened: () -> Unit,
    sharedId: String? = null,
    onSharedOpened: () -> Unit = {},
) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val nc = rememberNavController()
    val nav = remember(nc) { Nav(nc) }
    val ui by graph.player.ui.collectAsState()
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var playerOnQueue by remember { mutableStateOf(false) }
    val style = com.adabala.naada.ui.theme.LocalNaadaStyle.current
    var currentTab by rememberSaveable { mutableStateOf("home") }
    val reselect = remember { MutableSharedFlow<String>(extraBufferCapacity = 1) }
    var undo by remember { mutableStateOf<SavedQueue?>(null) }
    LaunchedEffect(undo) { if (undo != null) { delay(5000); undo = null } }
    LaunchedEffect(ui.song?.id) { if (ui.song != null) undo = null }

    LaunchedEffect(openPlayer) {
        if (openPlayer) { showPlayer = true; onPlayerOpened() }
    }
    // First run: ask who's listening, or send newcomers to join if the server needs it.
    LaunchedEffect(Unit) {
        val ps = graph.profiles.state.value
        if (ps.askOnLaunch && ps.profiles.size >= 2) { nav.profiles(); return@LaunchedEffect }
        if (ps.profiles.isEmpty() && graph.settings.state.value.token.isBlank()) {
            val info = runCatching { graph.api.serverInfo() }.getOrNull()
            if (info != null && info.tokenRequired && info.user == null) nav.addProfile()
        }
    }
    LaunchedEffect(sharedId) {
        if (sharedId != null) {
            showPlayer = false
            when {
                sharedId.startsWith("do:") -> runShortcut(sharedId.removePrefix("do:"), graph, nav, context) { showPlayer = true }
                sharedId.startsWith("listen:") -> runCatching { nav.listen(sharedId.removePrefix("listen:")) }
                else -> runCatching { nav.shared(sharedId) }
            }
            onSharedOpened()
        }
    }
    LaunchedEffect(Unit) { graph.listen.events.collect { toast(context, it) } }
    LaunchedEffect(ui.error) {
        ui.error?.let { toast(context, it); graph.player.clearError() }
    }
    BackHandler(enabled = showPlayer) { showPlayer = false }

    // The full player is a sheet: 1 = hidden below the screen, 0 = fully open.
    // Pulling up the song bar moves it with your finger.
    val sheet = remember { androidx.compose.animation.core.Animatable(if (showPlayer) 0f else 1f) }
    val sheetScope = rememberCoroutineScope()
    val screenPx = with(androidx.compose.ui.platform.LocalDensity.current) {
        androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp.toPx()
    }
    var pulling by remember { mutableStateOf(false) }
    LaunchedEffect(showPlayer) {
        if (!pulling) sheet.animateTo(if (showPlayer) 0f else 1f, tween(if (showPlayer) 320 else 260))
    }
    val sleep by graph.player.sleep.collectAsState()
    val islandArt = com.adabala.naada.ui.components.rememberArtColors(ui.song?.image)

    CompositionLocalProvider(LocalNav provides nav, LocalTabReselect provides reselect) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                com.adabala.naada.ui.components.Starfield()
                val backStack by nc.currentBackStackEntryAsState()
                val route = backStack?.destination?.route
                // Landing on a tab's main screen (by back, deep link…) makes it the current tab.
                LaunchedEffect(route) { if (route in tabRoutes) currentTab = route!! }
                // The island folds while you scroll down and unfolds when you scroll back up.
                var folded by remember { mutableStateOf(false) }
                LaunchedEffect(route) { folded = false }
                val foldOnScroll = remember {
                    object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
                        override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                            if (available.y < -6f) folded = true else if (available.y > 6f) folded = false
                            return androidx.compose.ui.geometry.Offset.Zero
                        }
                    }
                }
                // Going anywhere new closes the full-screen player (e.g. "Go to album").
                var lastEntry by remember { mutableStateOf<String?>(null) }
                LaunchedEffect(backStack?.id) {
                    val id = backStack?.id
                    if (lastEntry != null && id != lastEntry) showPlayer = false
                    lastEntry = id
                }

                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).then(if (style.orbit) Modifier.nestedScroll(foldOnScroll) else Modifier)) {
                        NavHost(
                            nc, startDestination = "home",
                            enterTransition = { fadeIn(tween(220)) },
                            exitTransition = { fadeOut(tween(180)) },
                        ) {
                            composable("home") { HomeScreen() }
                            composable("search?voice={voice}", arguments = listOf(navArgument("voice") { defaultValue = false; type = androidx.navigation.NavType.BoolType })) {
                                SearchScreen(startVoice = it.arguments?.getBoolean("voice") == true)
                            }
                            composable("explore") { com.adabala.naada.ui.screens.ExploreScreen() }
                            composable("you") { com.adabala.naada.ui.screens.YouScreen() }
                            composable("focus") { com.adabala.naada.ui.screens.FocusScreen() }
                            composable("ringtone") { com.adabala.naada.ui.screens.RingtoneScreen() }
                            composable("library") { LibraryScreen() }
                            composable("album/{id}") { AlbumScreen(it.arg("id")) }
                            composable("artist/{id}") { ArtistScreen(it.arg("id")) }
                            composable("playlist/{id}") { PlaylistScreen(it.arg("id")) }
                            composable("userpl/{id}") { UserPlaylistScreen(it.arg("id")) }
                            composable("charts/{lang}") { ChartsScreen(it.arg("lang")) }
                            composable("newreleases/{lang}") { NewReleasesScreen(it.arg("lang")) }
                            composable("featured/{lang}") { FeaturedPlaylistsScreen(it.arg("lang")) }
                            composable("mood/{prompt}") { MoodScreen(it.arg("prompt")) }
                            composable("liked") { LikedScreen() }
                            composable("history") { HistoryScreen() }
                            composable("downloads") { DownloadsScreen() }
                            composable("settings") { SettingsScreen() }
                            composable("trivia") { TriviaScreen() }
                            composable("family") { com.adabala.naada.ui.screens.FamilyScreen() }
                            composable("identify") { com.adabala.naada.ui.screens.IdentifyScreen() }
                            composable("podcasts") { PodcastsScreen() }
                            composable("briefing") { BriefingSetupScreen() }
                            composable("podshow/{key}") { PodShowScreen(it.arg("key")) }
                            composable("shared/{id}") { SharedPlaylistScreen(it.arg("id")) }
                            composable("profiles") { ProfilesScreen() }
                            composable("folder/{id}") { FolderScreen(it.arg("id")) }
                            composable("addprofile") { AddProfileScreen() }
                            composable("admin") { AdminScreen() }
                            composable("routine") { RoutineScreen() }
                            composable("hits/{lang}") { HitsScreen(it.arg("lang")) }
                            composable("fresh/{lang}") { FreshScreen(it.arg("lang")) }
                            composable("mix/{key}") { MixScreen(it.arg("key")) }
                            composable("wrapped") { WrappedScreen() }
                            composable("listen?code={code}", arguments = listOf(navArgument("code") { defaultValue = "" })) {
                                ListenScreen(it.arguments?.getString("code").orEmpty())
                            }
                        }
                        // Soft fade where lists meet the bottom bar, instead of a hard cut-off edge.
                        if (style.orbit) Box(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(36.dp).background(
                                androidx.compose.ui.graphics.Brush.verticalGradient(listOf(
                                    androidx.compose.ui.graphics.Color.Transparent, MaterialTheme.colorScheme.background.copy(alpha = .92f))))
                        )
                    }

                    ListenBar(onOpen = { showPlayer = false; nav.listen() })
                    AnimatedVisibility(visible = ui.song != null && !style.orbit) {
                        MiniPlayer(onOpen = { showPlayer = true }, onDismiss = { undo = graph.player.dismiss() })
                    }
                    AnimatedVisibility(visible = undo != null) {
                        UndoBar("Player closed", onUndo = {
                            undo?.let { graph.player.restore(it) }
                            undo = null
                        })
                    }

                    fun selectTab(target: String) {
                        showPlayer = false
                        val selected = currentTab == target
                        when {
                            selected && route == target -> reselect.tryEmit(target)
                            selected && nc.popBackStack(target, inclusive = false) -> Unit
                            else -> { currentTab = target; nav.tab(target) }
                        }
                    }
                    if (style.orbit) com.adabala.naada.ui.components.NowIsland(
                        items = tabs.map { com.adabala.naada.ui.components.DockItem(it.route, it.label, if (currentTab == it.route) it.selectedIcon else it.icon) },
                        current = currentTab,
                        onSelect = ::selectTab,
                        collapsed = folded,
                        title = ui.song?.title,
                        artist = ui.song?.artist.orEmpty(),
                        art = ui.song?.image,
                        playing = ui.isPlaying,
                        buffering = ui.buffering,
                        progress = if (ui.durationMs > 0) ui.positionMs.toFloat() / ui.durationMs else 0f,
                        onOpen = { playerOnQueue = false; showPlayer = true },
                        onQueue = { playerOnQueue = true; showPlayer = true },
                        onPlayPause = graph.player::togglePlay,
                        onSkip = { next -> if (next) graph.player.next() else graph.player.previous() },
                        onDismiss = { undo = graph.player.dismiss() },
                        accent = islandArt?.vibrant,
                        upNext = run {
                            val left = ui.durationMs - ui.positionMs
                            val nxt = ui.queue.getOrNull(ui.index + 1)
                            if (!ui.shuffle && nxt != null && ui.durationMs > 60_000 && left in 1..30_000 && ui.song?.isPodcast != true) nxt.title else null
                        },
                        sleepText = sleep?.let { t ->
                            if (t.endOfTrack) "end of song"
                            else t.endsAtMs?.let { "${((it - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1)} min" }
                        },
                        onPull = { d -> pulling = true; sheetScope.launch { sheet.snapTo((1f - d / screenPx).coerceIn(0f, 1f)) } },
                        onPullEnd = { d ->
                            pulling = false
                            if (d > 90f) { playerOnQueue = false; showPlayer = true; sheetScope.launch { sheet.animateTo(0f, tween(240)) } }
                            else sheetScope.launch { sheet.animateTo(1f, tween(200)) }
                        },
                    ) else NavigationBar(tonalElevation = 0.dp, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                        tabs.forEach { tab ->
                            val selected = currentTab == tab.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    showPlayer = false
                                    when {
                                        // Already on this tab's main screen: scroll it to the top.
                                        selected && route == tab.route -> reselect.tryEmit(tab.route)
                                        // Deeper inside this tab: go back to its main screen.
                                        selected && nc.popBackStack(tab.route, inclusive = false) -> Unit
                                        // Another tab: switch, keeping each tab's own history.
                                        else -> {
                                            currentTab = tab.route
                                            nc.navigate(tab.route) {
                                                popUpTo(nc.graph.findStartDestination().id) { saveState = true }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        }
                                    }
                                },
                                icon = { Icon(if (selected) tab.selectedIcon else tab.icon, tab.label) },
                                label = { Text(tab.label, maxLines = 1, softWrap = false) },
                            )
                        }
                    }
                }

                if (ui.song != null && sheet.value < 1f) Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        translationY = sheet.value * size.height
                        alpha = (1.6f - sheet.value * 1.2f).coerceIn(0f, 1f)
                    }
                ) {
                    NowPlayingScreen(onClose = { showPlayer = false }, startOnQueue = playerOnQueue)
                }
                // Car mode covers everything until you exit.
                val car by com.adabala.naada.ui.screens.CarMode.on.collectAsState()
                if (car) com.adabala.naada.ui.screens.CarModeScreen()
            }
        }
    }
}

/** Home-screen shortcuts: long-press the app icon. */
private fun runShortcut(what: String, graph: com.adabala.naada.AppGraph, nav: Nav, context: android.content.Context, openPlayer: () -> Unit) {
    graph.scope.launch {
        when (what) {
            "briefing" -> { if (graph.player.awaitReady()) com.adabala.naada.ui.screens.playMyBriefing(graph, context) }
            "resume" -> { if (graph.player.awaitReady()) { graph.player.resume(); openPlayer() } }
            "liked" -> {
                val likes = graph.library.library.value.likes
                if (likes.isEmpty()) toast(context, "No liked songs yet")
                else if (graph.player.awaitReady()) { graph.player.play(likes, shuffle = true); openPlayer() }
            }
            "focus" -> nav.focus()
        }
    }
}

@Composable
private fun UndoBar(text: String, onUndo: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.inverseSurface,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, color = MaterialTheme.colorScheme.inverseOnSurface, modifier = Modifier.weight(1f))
            TextButton(onClick = onUndo) { Text("Undo", color = MaterialTheme.colorScheme.inversePrimary) }
        }
    }
}

private fun androidx.navigation.NavBackStackEntry.arg(name: String): String =
    Uri.decode(arguments?.getString(name).orEmpty())
