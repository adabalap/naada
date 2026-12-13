package com.adabala.naada.playback

import android.content.Context
import com.adabala.naada.data.LibraryRepository
import com.adabala.naada.data.NaadaApi
import com.adabala.naada.data.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.YearMonth

/**
 * Focus sessions: work with music, then a break in silence, round after
 * round. The music fades out at break time and fades back in afterwards.
 * Minutes of focus are counted per month (on this phone).
 */
class FocusController(
    private val context: Context,
    private val api: NaadaApi,
    private val library: LibraryRepository,
    private val player: PlayerController,
    private val scope: CoroutineScope,
) {
    enum class Phase { Off, Focus, Break }

    data class State(
        val phase: Phase = Phase.Off,
        val endsAt: Long = 0,
        val startedAt: Long = 0,
        val workMin: Int = 25,
        val breakMin: Int = 5,
        val round: Int = 0,
        val sound: String = "lofi",
    ) {
        val totalMs: Long get() = (if (phase == Phase.Break) breakMin else workMin) * 60_000L
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var job: Job? = null
    private val prefs = context.getSharedPreferences("focus", Context.MODE_PRIVATE)

    fun minutesThisMonth(): Int = prefs.getInt(YearMonth.now().toString(), 0)

    private fun addMinutes(m: Int) {
        val k = YearMonth.now().toString()
        prefs.edit().putInt(k, prefs.getInt(k, 0) + m).apply()
    }

    private suspend fun music(sound: String): List<Song> = runCatching {
        when (sound) {
            "mine" -> library.library.value.likes.shuffled()
            else -> {
                val q = when (sound) {
                    "carnatic" -> "carnatic instrumental veena flute"
                    "piano" -> "instrumental piano"
                    "rain" -> "rain sounds relaxing instrumental"
                    else -> "lofi instrumental"
                }
                api.searchSongs(q).songs.shuffled()
            }
        }
    }.getOrDefault(emptyList())

    /** Returns an error message, or null when the session has started. */
    suspend fun start(workMin: Int, breakMin: Int, sound: String): String? {
        val songs = music(sound)
        if (songs.isEmpty()) return "Couldn't find music for that sound — try another."
        if (!player.awaitReady()) return "The player isn't ready yet."
        player.setVolume(1f)
        player.play(songs, 0)
        job?.cancel()
        val now = System.currentTimeMillis()
        _state.value = State(Phase.Focus, now + workMin * 60_000L, now, workMin, breakMin, 1, sound)
        job = scope.launch { loop() }
        return null
    }

    private suspend fun loop() {
        while (true) {
            val s = _state.value
            val wait = s.endsAt - System.currentTimeMillis()
            if (wait > 0) delay(wait)
            when (_state.value.phase) {
                Phase.Focus -> {
                    addMinutes(s.workMin)
                    fade(down = true)
                    player.pause()
                    player.setVolume(1f)
                    val now = System.currentTimeMillis()
                    _state.value = s.copy(phase = Phase.Break, endsAt = now + s.breakMin * 60_000L, startedAt = now)
                }
                Phase.Break -> {
                    player.setVolume(0.1f)
                    player.resume()
                    fade(down = false)
                    val now = System.currentTimeMillis()
                    _state.value = s.copy(phase = Phase.Focus, endsAt = now + s.workMin * 60_000L, startedAt = now, round = s.round + 1)
                }
                Phase.Off -> return
            }
        }
    }

    private suspend fun fade(down: Boolean) {
        for (i in 1..10) {
            val v = if (down) 1f - i / 10f else 0.1f + 0.9f * i / 10f
            player.setVolume(v.coerceIn(0f, 1f))
            delay(400)
        }
    }

    fun stop() {
        val s = _state.value
        if (s.phase == Phase.Focus) {
            val done = ((System.currentTimeMillis() - s.startedAt) / 60_000L).toInt()
            if (done > 0) addMinutes(done)
        }
        job?.cancel()
        player.setVolume(1f)
        _state.value = State(workMin = s.workMin, breakMin = s.breakMin, sound = s.sound)
    }

    /** Skip the rest of a break and get back to it. */
    fun skipBreak() {
        val s = _state.value
        if (s.phase != Phase.Break) return
        _state.value = s.copy(endsAt = System.currentTimeMillis())
        job?.cancel()
        job = scope.launch { loop() }
    }
}
