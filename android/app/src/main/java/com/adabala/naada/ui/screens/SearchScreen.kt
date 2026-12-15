package com.adabala.naada.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.adabala.naada.ui.components.rememberLoader
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.adabala.naada.data.Album
import com.adabala.naada.data.Artist
import com.adabala.naada.data.Song
import com.adabala.naada.ui.LocalGraph
import com.adabala.naada.ui.LocalNav
import com.adabala.naada.ui.components.CoverCard
import com.adabala.naada.ui.components.Load
import com.adabala.naada.ui.components.LoadingBox
import com.adabala.naada.ui.components.MessageBox
import com.adabala.naada.ui.components.SongActionsSheet
import com.adabala.naada.ui.components.SongRow
import com.adabala.naada.ui.components.friendlyError
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.remember

private val TYPES = listOf("Songs", "Albums", "Artists")

/** Results survive leaving Search (open an album, come back — no reload). */
private object SearchCache {
    private val map = object : LinkedHashMap<String, List<Any>>(32, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Any>>?) = size > 30
    }
    @Suppress("UNCHECKED_CAST")
    fun <T> get(type: Int, q: String): List<T>? = synchronized(map) { map["$type|${q.lowercase()}"] as List<T>? }
    fun put(type: Int, q: String, v: List<Any>) = synchronized(map) { map["$type|${q.lowercase()}"] = v }
}

@Composable
fun SearchScreen(startVoice: Boolean = false) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val settings by graph.settings.state.collectAsState()
    val lib by graph.library.library.collectAsState()
    val downloads by graph.playback.downloads.collectAsState()
    val ui by graph.player.ui.collectAsState()

    var query by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableIntStateOf(0) }
    var songs by remember { mutableStateOf<Load<List<Song>>?>(null) }
    var albums by remember { mutableStateOf<Load<List<Album>>?>(null) }
    var artists by remember { mutableStateOf<Load<List<Artist>>?>(null) }
    var actionFor by remember { mutableStateOf<Song?>(null) }
    val focus = remember { FocusRequester() }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // Tapping Search again: back to the top and ready to type.
    com.adabala.naada.ui.components.ScrollToTopOnReselect("search") {
        runCatching { listState.scrollToItem(0) }
        runCatching { focus.requestFocus() }
        keyboard?.show()
    }

    LaunchedEffect(query, type) {
        val q = query.trim()
        if (q.length < 2) { songs = null; albums = null; artists = null; return@LaunchedEffect }
        when (type) {
            0 -> SearchCache.get<Song>(0, q)?.let { songs = Load.Ready(it); return@LaunchedEffect }
            1 -> SearchCache.get<Album>(1, q)?.let { albums = Load.Ready(it); return@LaunchedEffect }
            else -> SearchCache.get<Artist>(2, q)?.let { artists = Load.Ready(it); return@LaunchedEffect }
        }
        delay(350)   // debounce typing
        try {
            when (type) {
                0 -> { songs = Load.Loading; val r = graph.api.searchSongs(q).songs; SearchCache.put(0, q, r); songs = Load.Ready(r) }
                1 -> { albums = Load.Loading; val r = graph.api.searchAlbums(q).albums; SearchCache.put(1, q, r); albums = Load.Ready(r) }
                else -> { artists = Load.Loading; val r = graph.api.searchArtists(q).artists; SearchCache.put(2, q, r); artists = Load.Ready(r) }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val f = friendlyError(e)
            when (type) { 0 -> songs = f; 1 -> albums = f; else -> artists = f }
        }
    }

    fun commit() {
        keyboard?.hide()
        scope.launch { graph.settings.addRecentSearch(query) }
    }

    // Voice search: the phone's own speech recognition (understands Indian English,
    // and film/artist names spoken in Telugu or Hindi come back in English letters).
    val context = androidx.compose.ui.platform.LocalContext.current
    val voice = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { r ->
        r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            ?.takeIf { it.isNotBlank() }?.let { query = it; commit() }
    }
    fun listen() {
        val i = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Say a song, film or artist")
        runCatching { voice.launch(i) }.onFailure { com.adabala.naada.ui.toast(context, "Voice search isn't available on this phone") }
    }
    LaunchedEffect(startVoice) { if (startVoice) listen() }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        com.adabala.naada.ui.components.BackTitle("Search")
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            placeholder = { Text("Songs, albums, artists, movies") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = {
                Row {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Clear, "Clear") }
                    IconButton(onClick = ::listen) { Icon(Icons.Rounded.Mic, "Voice search") }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { commit() }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus),
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(16.dp)) {
            TYPES.forEachIndexed { i, label ->
                SegmentedButton(
                    selected = type == i, onClick = { type = i },
                    shape = SegmentedButtonDefaults.itemShape(i, TYPES.size),
                ) { Text(label) }
            }
        }

        if (query.trim().length < 2) {
            Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                if (settings.recentSearches.isNotEmpty()) RecentSearches(settings.recentSearches.take(5), onPick = { query = it; commit() }, onClear = {
                    scope.launch { graph.settings.clearRecentSearches() }
                })
                SearchStart(onPick = { query = it; commit() })
            }
            return@Column
        }

        val state: Load<List<*>>? = when (type) { 0 -> songs; 1 -> albums; else -> artists }
        when (state) {
            null, is Load.Loading -> LoadingBox()
            is Load.Failed -> MessageBox("Search failed", state.message)
            is Load.Ready -> if (state.value.isEmpty()) {
                MessageBox("No results", "Try a different spelling, or the movie name.", icon = Icons.Rounded.SearchOff)
            } else when (type) {
                0 -> {
                    val list = (songs as Load.Ready).value
                    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
                        itemsIndexed(list) { i, s ->
                            SongRow(
                                s, onClick = { commit(); graph.player.play(list, i) }, onMore = { actionFor = s },
                                playing = ui.song?.id == s.id, liked = lib.likes.any { it.id == s.id },
                                downloaded = downloads[s.id]?.done == true,
                            )
                        }
                    }
                }
                1 -> Grid((albums as Load.Ready).value.map { Triple(it.title, it.artist.ifBlank { it.year }, it.image) }) { i ->
                    commit(); nav.album((albums as Load.Ready).value[i].id)
                }
                else -> Grid((artists as Load.Ready).value.map { Triple(it.name, it.role, it.image) }, circle = true) { i ->
                    commit(); nav.artist((artists as Load.Ready).value[i].id)
                }
            }
        }
    }

    actionFor?.let { s -> SongActionsSheet(s, onDismiss = { actionFor = null }) }
}

@Composable
private fun Grid(items: List<Triple<String, String, String>>, circle: Boolean = false, onOpen: (Int) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(items.size) { i ->
            val (t, sub, img) = items[i]
            CoverCard(t, sub, img, { onOpen(i) }, width = 170.dp, circle = circle)
        }
    }
}

@Composable
private fun RecentSearches(recents: List<String>, onPick: (String) -> Unit, onClear: () -> Unit) {
    if (recents.isEmpty()) {
        MessageBox("Find your music", "Search JioSaavn's whole catalogue — Telugu, Hindi, Tamil and more.", icon = Icons.Rounded.Search)
        return
    }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Recent searches", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = onClear) { Text("Clear") }
    }
    recents.forEach { r ->
        Row(
            Modifier.fillMaxWidth().clickable { onPick(r) }.padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.History, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(16.dp))
            Text(r, style = MaterialTheme.typography.bodyLarge)
        }
    }
}


/** What Search shows before you type: trending searches, quick ways in, and moods. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SearchStart(onPick: (String) -> Unit) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val lang = graph.currentLang()
    val cs = MaterialTheme.colorScheme
    val trending = rememberLoader("trend-$lang") { graph.api.hits(lang).items.take(10).map { it.song.title } }
    val names = (trending.state as? Load.Ready)?.value.orEmpty()

    if (names.isNotEmpty()) {
        Text("Trending now", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 6.dp))
        androidx.compose.foundation.layout.FlowRow(
            Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            names.forEachIndexed { i, n ->
                androidx.compose.material3.AssistChip(onClick = { onPick(n) },
                    label = { Text("${i + 1}  $n", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.TrendingUp, null, Modifier.size(16.dp)) })
            }
        }
    }

    Text("Jump into", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 8.dp))
    val label = lang.replaceFirstChar { it.uppercase() }
    val tiles = listOf(
        Triple("Naada Top 50", "$label chart", listOf(Color(0xFF7C3AED), Color(0xFFE11D75))) to { nav.hits(lang) },
        Triple("Fresh releases", "New film songs", listOf(Color(0xFF0EA5E9), Color(0xFF10B981))) to { nav.fresh(lang) },
        Triple("Podcasts", "Shows & news", listOf(Color(0xFFF59E0B), Color(0xFFEF4444))) to { nav.podcasts() },
        Triple("Focus", "Music to work to", listOf(Color(0xFF6366F1), Color(0xFF06B6D4))) to { nav.focus() },
    )
    tiles.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { (t, go) ->
                Column(
                    Modifier.weight(1f).height(84.dp).clip(RoundedCornerShape(16.dp))
                        .background(androidx.compose.ui.graphics.Brush.linearGradient(t.third)).clickable { go() }.padding(14.dp)
                ) {
                    Text(t.first, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    Text(t.second, color = Color.White.copy(alpha = .85f), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    Text("Moods", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 6.dp))
    androidx.compose.foundation.layout.FlowRow(
        Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        listOf("Melody" to "soft melodious songs", "Romantic" to "romantic love songs", "Party" to "high energy party songs",
            "Devotional" to "devotional songs", "Sad" to "sad emotional songs", "Workout" to "energetic workout songs",
            "Retro" to "classic old hits", "Sleep" to "calm sleepy songs").forEach { (l, prompt) ->
            androidx.compose.material3.SuggestionChip(onClick = { nav.mood(prompt) }, label = { Text(l) },
                colors = androidx.compose.material3.SuggestionChipDefaults.suggestionChipColors(containerColor = cs.surfaceContainerHigh))
        }
    }
}
