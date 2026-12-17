package com.adabala.naada.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate
import java.time.ZoneId
import java.util.Calendar

/** Song ids played in the last [days] days — "fewer repeats" keeps these out of fresh suggestions. */
fun recentlyHeard(lib: LibraryData, days: Int): Set<String> {
    val since = System.currentTimeMillis() / 1000.0 - days * 86_400
    return lib.history.filter { it.playedAt >= since }.map { it.song.id }.toSet()
}

/** A playlist Naada builds for one person from their own listening. */
data class Mix(val key: String, val title: String, val subtitle: String, val songs: List<Song>) {
    val images get() = songs.map { it.image }.filter { it.isNotBlank() }.distinct().take(4)
}

/**
 * "Made for you": rebuilt once a day per profile from that person's plays.
 *  - On repeat: what you've played most
 *  - <Artist> mix: your favourite artists + similar songs (via song radio)
 *  - Your mornings / evenings: what you play at this time of day
 */
class MixRepository(private val library: LibraryRepository, private val api: NaadaApi) {
    private val _mixes = MutableStateFlow<List<Mix>>(emptyList())
    val mixes: StateFlow<List<Mix>> = _mixes.asStateFlow()
    private var builtFor = ""

    fun mix(key: String): Mix? = _mixes.value.firstOrNull { it.key == key }

    suspend fun refresh(profileKey: String, lang: String, force: Boolean = false) {
        val stamp = "$profileKey|${LocalDate.now()}|$lang"
        if (!force && stamp == builtFor && _mixes.value.isNotEmpty()) return
        val history = library.library.value.history.filter { !it.song.isPodcast }
        if (history.size < 5) { _mixes.value = emptyList(); builtFor = stamp; return }
        val out = mutableListOf<Mix>()

        val counts = history.groupingBy { it.song.id }.eachCount()
        val byId = history.associate { it.song.id to it.song }
        val repeat = counts.entries.filter { it.value >= 2 }.sortedByDescending { it.value }.mapNotNull { byId[it.key] }.take(25)
        if (repeat.size >= 4) out += Mix("repeat", "On repeat", "The songs you keep coming back to", repeat)

        val zone = ZoneId.systemDefault()
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val (slot, range) = when (hour) {
            in 4..11 -> "mornings" to 4..11
            in 12..16 -> "afternoons" to 12..16
            else -> "evenings" to (17..27)
        }
        val atThisTime = history.filter {
            val h = java.time.Instant.ofEpochSecond(it.playedAt.toLong()).atZone(zone).hour
            h in range || (h + 24) in range
        }.map { it.song }.distinctBy { it.id }.take(30)
        if (atThisTime.size >= 5) out += Mix("time", "Your $slot", "What you usually play around now", atThisTime.shuffled())

        val artistCounts = history.mapNotNull { it.song.artist.split(",").firstOrNull()?.trim()?.takeIf { a -> a.isNotEmpty() } }
            .groupingBy { it }.eachCount()
        val topArtists = artistCounts.entries.sortedByDescending { it.value }.take(3).map { it.key }
        val artistMixes = coroutineScope {
            topArtists.map { artist ->
                async {
                    val mine = history.map { it.song }.filter { it.artist.startsWith(artist) }.distinctBy { it.id }
                    val seed = mine.firstOrNull() ?: return@async null
                    val heardLately = recentlyHeard(library.library.value, 3)
                    val similar = runCatching { api.radio(seed.id, lang).songs }.getOrDefault(emptyList())
                        .let { all -> all.filter { it.id !in heardLately }.takeIf { it.size >= 5 } ?: all }
                    val songs = (mine.take(10) + similar).distinctBy { it.id }.take(30)
                    if (songs.size < 5) null
                    else Mix("artist:$artist", "$artist mix", "${mine.size} of yours + similar songs", songs.shuffled())
                }
            }.awaitAll().filterNotNull()
        }
        out += artistMixes
        _mixes.value = out
        builtFor = stamp
    }
}
