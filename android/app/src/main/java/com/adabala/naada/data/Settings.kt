package com.adabala.naada.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.adabala.naada.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

private val Context.dataStore by preferencesDataStore(name = "naada_settings")

data class AppSettings(
    val serverUrl: String = BuildConfig.DEFAULT_SERVER,
    val token: String = "",
    val homeLang: String = "telugu",
    val recentSearches: List<String> = emptyList(),
    val theme: String = "orbit",         // see ThemeChoice
    val followArt: Boolean = true,       // tint the app with the playing song's artwork
    val libraryGrid: Boolean = false,
    val autoplay: Boolean = true,        // keep playing similar songs when the queue ends
    val reduceMotion: Boolean = false,   // no starfield drift, no spinning art
    val evenVolume: Boolean = true,      // level out loud/quiet songs
    val fadeSongs: Boolean = true,       // fade out the end / fade in the next song
    val smartDownloads: Boolean = false, // keep liked / Top 50 / mixes downloaded on Wi-Fi
    val smartLimitGb: Int = 2,
    val largeButtons: Boolean = false,   // bigger tap targets everywhere
    val eq: String = "normal",           // sound preset: normal | bass | vocal | devotional | night
    val shareListening: Boolean = true,  // family can see what you're playing
    val skipSilence: Boolean = false,    // podcasts: trim pauses
    val fewerRepeats: Boolean = true,    // autoplay & mixes skip songs heard in the last 3 days
    val textScale: Float = 1f,           // 1.0 / 1.15 / 1.3
)

class SettingsStore(private val context: Context, scope: CoroutineScope) {
    private object K {
        val server = stringPreferencesKey("server_url")
        val token = stringPreferencesKey("token")
        val lang = stringPreferencesKey("home_lang")
        val recents = stringPreferencesKey("recent_searches")
        val theme = stringPreferencesKey("theme")
        val followArt = booleanPreferencesKey("follow_art")
        val grid = booleanPreferencesKey("library_grid")
        val autoplay = booleanPreferencesKey("autoplay")
        val reduceMotion = booleanPreferencesKey("reduce_motion")
        val evenVolume = booleanPreferencesKey("even_volume")
        val fadeSongs = booleanPreferencesKey("fade_songs")
        val smartDownloads = booleanPreferencesKey("smart_downloads")
        val largeButtons = booleanPreferencesKey("large_buttons")
        val eq = androidx.datastore.preferences.core.stringPreferencesKey("eq")
        val shareListening = booleanPreferencesKey("share_listening")
        val skipSilence = booleanPreferencesKey("skip_silence")
        val fewerRepeats = booleanPreferencesKey("fewer_repeats")
        val smartLimitGb = androidx.datastore.preferences.core.intPreferencesKey("smart_limit_gb")
        val textScale = androidx.datastore.preferences.core.floatPreferencesKey("text_scale")
        val orbitIntro = booleanPreferencesKey("orbit_intro")
    }

    private val listSer = ListSerializer(String.serializer())

    private val flow = context.dataStore.data.map { p ->
        AppSettings(
            serverUrl = p[K.server]?.takeIf { it.isNotBlank() } ?: BuildConfig.DEFAULT_SERVER,
            token = p[K.token] ?: "",
            homeLang = p[K.lang] ?: "telugu",
            recentSearches = p[K.recents]?.let {
                runCatching { NaadaJson.decodeFromString(listSer, it) }.getOrNull()
            } ?: emptyList(),
            theme = p[K.theme] ?: "orbit",
            followArt = p[K.followArt] ?: true,
            libraryGrid = p[K.grid] ?: false,
            autoplay = p[K.autoplay] ?: true,
            reduceMotion = p[K.reduceMotion] ?: false,
            evenVolume = p[K.evenVolume] ?: true,
            fadeSongs = p[K.fadeSongs] ?: true,
            smartDownloads = p[K.smartDownloads] ?: false,
            smartLimitGb = p[K.smartLimitGb] ?: 2,
            largeButtons = p[K.largeButtons] ?: false,
            eq = p[K.eq] ?: "normal",
            shareListening = p[K.shareListening] ?: true,
            skipSilence = p[K.skipSilence] ?: false,
            fewerRepeats = p[K.fewerRepeats] ?: true,
            textScale = p[K.textScale] ?: 1f,
        )
    }

    /** Read synchronously once at startup so the first network call has a URL. */
    val state: StateFlow<AppSettings> = flow.stateIn(
        scope, SharingStarted.Eagerly, runBlocking { flow.first() }
    )

    suspend fun setServer(url: String, token: String) = context.dataStore.edit {
        it[K.server] = url.trim().trimEnd('/')
        it[K.token] = token.trim()
    }

    suspend fun setHomeLang(lang: String) = context.dataStore.edit { it[K.lang] = lang }

    suspend fun addRecentSearch(q: String) {
        val t = q.trim()
        if (t.length < 2) return
        val list = (listOf(t) + state.value.recentSearches.filter { !it.equals(t, true) }).take(10)
        context.dataStore.edit { it[K.recents] = NaadaJson.encodeToString(listSer, list) }
    }

    suspend fun setTheme(theme: String) = context.dataStore.edit { it[K.theme] = theme }
    suspend fun setFollowArt(on: Boolean) = context.dataStore.edit { it[K.followArt] = on }
    suspend fun setAutoplay(on: Boolean) = context.dataStore.edit { it[K.autoplay] = on }
    suspend fun setReduceMotion(on: Boolean) = context.dataStore.edit { it[K.reduceMotion] = on }
    suspend fun setEvenVolume(on: Boolean) = context.dataStore.edit { it[K.evenVolume] = on }
    suspend fun setFadeSongs(on: Boolean) = context.dataStore.edit { it[K.fadeSongs] = on }
    suspend fun setSmartDownloads(on: Boolean) = context.dataStore.edit { it[K.smartDownloads] = on }
    suspend fun setSmartLimitGb(gb: Int) = context.dataStore.edit { it[K.smartLimitGb] = gb }
    suspend fun setLargeButtons(on: Boolean) = context.dataStore.edit { it[K.largeButtons] = on }
    suspend fun setEq(v: String) = context.dataStore.edit { it[K.eq] = v }
    suspend fun setShareListening(on: Boolean) = context.dataStore.edit { it[K.shareListening] = on }
    suspend fun setSkipSilence(on: Boolean) = context.dataStore.edit { it[K.skipSilence] = on }
    suspend fun setFewerRepeats(on: Boolean) = context.dataStore.edit { it[K.fewerRepeats] = on }
    suspend fun setTextScale(v: Float) = context.dataStore.edit { it[K.textScale] = v }

    init {
        // The Orbit redesign becomes everyone's look once; afterwards your choice sticks.
        scope.launch {
            context.dataStore.edit { p ->
                if (p[K.orbitIntro] != true) { p[K.theme] = "orbit"; p[K.orbitIntro] = true }
            }
        }
    }
    suspend fun setLibraryGrid(on: Boolean) = context.dataStore.edit { it[K.grid] = on }

    suspend fun clearRecentSearches() = context.dataStore.edit { it.remove(K.recents) }
}
