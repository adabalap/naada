package com.adabala.naada.playback

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.adabala.naada.AppGraph
import com.adabala.naada.data.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * The browse tree Android Auto (and other media browsers) shows:
 *
 *   For you  → Made-for-you mixes, Jump back in
 *   Library  → Liked, playlists, downloads
 *   Charts   → Top songs in your language and others
 *   News     → Today's briefing (one tap)
 *
 * A song row's id is "c|<container>|<songId>"; tapping it plays the whole
 * container from that song, just like tapping a song in the phone app.
 */
class AutoBrowser(private val graph: AppGraph) {
    private val cache = ConcurrentHashMap<String, List<Song>>()

    fun root(): MediaItem = folder(ROOT, "Naada")

    suspend fun children(parentId: String): List<MediaItem> = withContext(Dispatchers.IO) {
        when (parentId) {
            ROOT -> listOf(
                folder(FOR_YOU, "For you"), folder(LIBRARY, "Library"),
                folder(CHARTS, "Charts"), folder(NEWS, "News"),
            )
            FOR_YOU -> buildList {
                if (graph.library.recentSongs(1).isNotEmpty()) add(folder("recent", "Jump back in", playable = true))
                runCatching { graph.mixes.refresh(graph.profiles.state.value.active ?: "", graph.currentLang()) }
                graph.mixes.mixes.value.forEach { m ->
                    cache["mix:${m.key}"] = m.songs
                    add(folder("mix:${m.key}", m.title, m.subtitle, m.images.firstOrNull(), playable = true))
                }
            }
            LIBRARY -> buildList {
                add(folder("liked", "Liked songs", "${graph.library.library.value.likes.size} songs", playable = true))
                add(folder("downloads", "Downloads", "Play without data", playable = true))
                graph.library.library.value.playlists.forEach { p ->
                    add(folder("pl:${p.id}", p.name, "${p.songs.size} songs", p.songs.firstOrNull()?.image, playable = true))
                }
            }
            CHARTS -> LANGS.map { (code, label) -> folder("chart:$code", "Top $label", playable = true) }
            NEWS -> listOf(
                MediaItem.Builder().setMediaId(BRIEFING)
                    .setMediaMetadata(meta("Today's briefing", "Fresh bulletins, then your music", null, playable = true, browsable = false))
                    .build()
            )
            else -> songsOf(parentId).map { it.toBrowseItem(parentId) }
        }
    }

    suspend fun songsOf(container: String): List<Song> {
        cache[container]?.let { if (it.isNotEmpty() && !container.startsWith("search:")) return it }
        val songs: List<Song> = withContext(Dispatchers.IO) {
            runCatching {
                when {
                    container == "recent" -> graph.library.recentSongs(40)
                    container == "liked" -> graph.library.library.value.likes
                    container == "downloads" -> graph.playback.downloads.value.values.filter { it.done }.map { it.song }
                    container.startsWith("pl:") -> graph.library.library.value.playlists
                        .firstOrNull { it.id == container.removePrefix("pl:") }?.songs.orEmpty()
                    container.startsWith("chart:") -> graph.api.charts(container.removePrefix("chart:")).songs
                    container.startsWith("mix:") -> graph.mixes.mixes.value
                        .firstOrNull { it.key == container.removePrefix("mix:") }?.songs.orEmpty()
                    container.startsWith("search:") -> graph.api.searchSongs(container.removePrefix("search:")).songs
                    else -> emptyList()
                }
            }.getOrDefault(emptyList())
        }
        cache[container] = songs
        return songs
    }

    suspend fun search(query: String): List<MediaItem> =
        songsOf("search:$query").take(40).map { it.toBrowseItem("search:$query") }

    /** What to put in the queue when a browser asks to play these ids (or a voice query). */
    suspend fun resolve(items: List<MediaItem>, startIndex: Int): Pair<List<Song>, Int>? {
        val first = items.firstOrNull() ?: return null
        val voice = first.requestMetadata.searchQuery
        if (first.mediaId.isEmpty() && voice != null) {
            // "Hey Google, play Ilaiyaraaja on Naada" — or just "play Naada".
            val songs = if (voice.isBlank()) graph.library.recentSongs(40).shuffled()
            else songsOf("search:$voice")
            return if (songs.isEmpty()) null else songs to 0
        }
        if (items.size == 1) {
            val id = first.mediaId
            when {
                id == BRIEFING -> {
                    val key = graph.profiles.state.value.active ?: ""
                    val lang = when (graph.currentLang()) { "telugu" -> "te"; "hindi" -> "hi"; "tamil" -> "ta"; else -> "en" }
                    val songs = withContext(Dispatchers.IO) {
                        runCatching {
                            val ids = graph.podcasts.prefs.value.briefing[key].orEmpty()
                                .ifEmpty { graph.api.briefingSources(lang).defaults }
                            graph.api.briefing(ids).items.filter { it.playable }.map { it.copy(kind = "briefing") }
                        }.getOrDefault(emptyList())
                    }
                    return (songs + graph.library.recentSongs(20).shuffled()).takeIf { it.isNotEmpty() }?.let { it to 0 }
                }
                id.startsWith("c|") -> {
                    val parts = id.split("|", limit = 3)
                    val songs = songsOf(parts[1])
                    val at = songs.indexOfFirst { it.id == parts.getOrNull(2) }.coerceAtLeast(0)
                    return if (songs.isEmpty()) null else songs to at
                }
                isContainer(id) -> {
                    val songs = songsOf(id)
                    return if (songs.isEmpty()) null else songs to 0
                }
            }
        }
        return null   // ordinary items from the phone app: leave them as they are
    }

    private fun isContainer(id: String) = id == "recent" || id == "liked" || id == "downloads" ||
        id.startsWith("pl:") || id.startsWith("chart:") || id.startsWith("mix:")

    private fun Song.toBrowseItem(container: String): MediaItem =
        MediaItem.Builder().setMediaId("c|$container|$id")
            .setMediaMetadata(meta(title, artist, image, playable = true, browsable = false))
            .build()

    private fun folder(id: String, title: String, subtitle: String? = null, art: String? = null, playable: Boolean = false) =
        MediaItem.Builder().setMediaId(id).setMediaMetadata(meta(title, subtitle, art, playable, browsable = true)).build()

    private fun meta(title: String, subtitle: String?, art: String?, playable: Boolean, browsable: Boolean) =
        MediaMetadata.Builder()
            .setTitle(title).setDisplayTitle(title)
            .setSubtitle(subtitle).setArtist(subtitle)
            .setArtworkUri(art?.takeIf { it.isNotBlank() }?.let { Uri.parse(it.replace("http://", "https://")) })
            .setIsPlayable(playable).setIsBrowsable(browsable)
            .setMediaType(if (browsable) MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS else MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(Bundle())
            .build()

    companion object {
        const val ROOT = "root"
        const val FOR_YOU = "foryou"
        const val LIBRARY = "library"
        const val CHARTS = "charts"
        const val NEWS = "news"
        const val BRIEFING = "briefing-now"
        private val LANGS = listOf("telugu" to "Telugu", "hindi" to "Hindi", "tamil" to "Tamil", "english" to "English")
    }
}
