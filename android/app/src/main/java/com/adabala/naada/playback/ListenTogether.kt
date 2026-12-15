package com.adabala.naada.playback

import com.adabala.naada.data.ApiException
import com.adabala.naada.data.ListenSession
import com.adabala.naada.data.ListenUpdate
import com.adabala.naada.data.NaadaApi
import com.adabala.naada.data.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Listen together: the host's phone publishes what it's playing every few
 * seconds; listeners poll and keep their own player within ~2 s of it.
 * Each phone streams on its own, so it works across cities and networks.
 */
class ListenTogether(
    private val api: NaadaApi,
    private val player: PlayerController,
    private val scope: CoroutineScope,
) {
    sealed interface Mode {
        data object Off : Mode
        data class Hosting(val session: ListenSession) : Mode
        data class Listening(val session: ListenSession, val inSync: Boolean = true) : Mode
    }

    private val _mode = MutableStateFlow<Mode>(Mode.Off)
    val mode: StateFlow<Mode> = _mode.asStateFlow()

    /** One-line notices for the UI ("Priya joined", "Ravi suggested …"). */
    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private var loop: Job? = null

    private fun snapshot(handled: List<Long> = emptyList()): ListenUpdate? {
        val ui = player.ui.value
        if (ui.queue.isEmpty() || ui.index !in ui.queue.indices) return null
        // Podcasts and news are personal; share music only.
        if (ui.queue[ui.index].isPodcast) return null
        return ListenUpdate(ui.queue, ui.index, ui.positionMs, ui.isPlaying, handled)
    }

    /** Start sharing what's playing now. Returns an error message, or null on success. */
    suspend fun host(): String? {
        val start = snapshot() ?: return "Play some music first, then start a session."
        val s = runCatching { api.listenStart(start) }.getOrElse { return it.message ?: "Couldn't start the session" }
        _mode.value = Mode.Hosting(s)
        loop?.cancel()
        loop = scope.launch { hostLoop(s.code) }
        return null
    }

    private suspend fun hostLoop(code: String) {
        var known = emptySet<String>()
        var handled = emptyList<Long>()
        while (scope.isActive && _mode.value is Mode.Hosting) {
            delay(4000)
            val upd = snapshot(handled) ?: continue
            val s = runCatching { api.listenUpdate(code, upd) }.getOrElse { e ->
                if (e is ApiException && (e.code == 410 || e.code == 404)) { stop(silent = true); return }
                null
            } ?: continue
            handled = emptyList()
            // New listeners → a friendly notice.
            val ids = s.listeners.map { it.id }.toSet()
            (s.listeners.filter { it.id !in known }).forEach { _events.tryEmit("${it.name} is listening along") }
            known = ids
            // Suggestions from listeners go to the end of the queue.
            if (s.suggestions.isNotEmpty()) {
                player.addToQueue(s.suggestions.map { it.song })
                s.suggestions.forEach { _events.tryEmit("${it.by.ifBlank { "Someone" }} added “${it.song.title}”") }
                handled = s.suggestions.map { it.id }
            }
            if (_mode.value is Mode.Hosting) _mode.value = Mode.Hosting(s)
        }
    }

    /** Join someone's session by code. Returns an error message, or null on success. */
    suspend fun join(code: String): String? {
        val clean = code.trim().uppercase().filter { it.isLetterOrDigit() }
        if (clean.length != 6) return "Codes are 6 letters and numbers."
        val s = runCatching { api.listenGet(clean) }.getOrElse { e ->
            return if (e is ApiException && e.code == 404) "No session with that code." else (e.message ?: "Couldn't join")
        }
        if (s.isHost) return "That's your own session."
        if (s.ended) return "${s.host.name} has ended that session."
        if (!player.awaitReady()) return "The player isn't ready yet — try again."
        _mode.value = Mode.Listening(s)
        follow(s, force = true)
        loop?.cancel()
        loop = scope.launch { listenLoop(clean) }
        return null
    }

    private suspend fun listenLoop(code: String) {
        var failures = 0
        while (scope.isActive && _mode.value is Mode.Listening) {
            delay(3000)
            val s = runCatching { api.listenGet(code) }.getOrNull()
            if (s == null) {
                if (++failures >= 10) { _events.tryEmit("Lost the connection to the session"); stop(silent = true) }
                continue
            }
            failures = 0
            if (s.ended) {
                _events.tryEmit("${s.host.name} ended the session")
                _mode.value = Mode.Off
                return
            }
            val inSync = follow(s, force = false)
            if (_mode.value is Mode.Listening) _mode.value = Mode.Listening(s, inSync)
        }
    }

    /** Bring the local player in line with the host. Returns whether we were already in sync. */
    private fun follow(s: ListenSession, force: Boolean): Boolean {
        val st = s.state
        val target: Song = st.queue.getOrNull(st.index) ?: return true
        val elapsed = if (st.playing) ((s.serverTime - s.stateAt) * 1000).toLong().coerceAtLeast(0) else 0L
        val expected = st.positionMs + elapsed
        val ui = player.ui.value
        val local = ui.queue.getOrNull(ui.index)
        var inSync = true
        when {
            force || local == null -> { player.play(st.queue, st.index, startPositionMs = expected); inSync = false }
            local.id != target.id -> {
                val at = ui.queue.indexOfFirst { it.id == target.id }
                // Same queue → just jump; otherwise take the host's queue.
                if (at >= 0 && ui.queue.size == st.queue.size) { player.skipTo(at); player.seekTo(expected) }
                else player.play(st.queue, st.index, startPositionMs = expected)
                inSync = false
            }
            // While loading, the position stands still; seeking again would restart the
            // load and a slow connection would never catch up.
            ui.buffering -> inSync = false
            abs(ui.positionMs - expected) > 2500 -> { player.seekTo(expected); inSync = false }
        }
        if (st.playing != player.ui.value.isPlaying && !ui.buffering) {
            if (st.playing) player.resume() else player.pause()
        }
        return inSync
    }

    fun suggest(song: Song, onDone: (String) -> Unit) {
        val m = _mode.value as? Mode.Listening ?: return onDone("Join a session first")
        scope.launch {
            val r = runCatching { api.listenSuggest(m.session.code, song) }
            onDone(if (r.isSuccess) "Sent to ${m.session.host.name}" else "Couldn't send the suggestion")
        }
    }

    fun stop(silent: Boolean = false) {
        val m = _mode.value
        _mode.value = Mode.Off
        loop?.cancel()
        val code = when (m) { is Mode.Hosting -> m.session.code; is Mode.Listening -> m.session.code; else -> return }
        scope.launch { api.listenEnd(code) }
        if (!silent && m is Mode.Hosting) _events.tryEmit("Session ended")
    }
}
