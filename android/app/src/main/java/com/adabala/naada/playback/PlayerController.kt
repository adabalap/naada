@file:OptIn(UnstableApi::class)

package com.adabala.naada.playback

import android.content.ComponentName
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.adabala.naada.data.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlayerUi(
    val connected: Boolean = false,
    val song: Song? = null,
    val isPlaying: Boolean = false,
    val buffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedMs: Long = 0,
    val queue: List<Song> = emptyList(),
    val index: Int = -1,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val speed: Float = 1f,
    val error: String? = null,
)

/** Sleep timer: either a clock time, or "when this song ends". */
data class SleepTimer(val endsAtMs: Long? = null, val endOfTrack: Boolean = false)

/**
 * The UI's handle on playback. Talks to [PlaybackService] through a
 * MediaController, so the notification, lock screen and app always agree on
 * what is playing — there is exactly one queue, and it lives in the service.
 */
class PlayerController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val graph: PlaybackGraph,
    private val podcasts: PodcastProgress,
) {
    private var controller: MediaController? = null

    /**
     * True while the wake-up routine is ringing: the music then plays on the
     * phone's ALARM volume (like a normal alarm), not the media volume, so a
     * media volume left at zero last night can't make the alarm silent.
     */
    val alarmAudio = MutableStateFlow(false)
    private val _ui = MutableStateFlow(PlayerUi())
    val ui: StateFlow<PlayerUi> = _ui.asStateFlow()

    private val _sleep = MutableStateFlow<SleepTimer?>(null)
    val sleep: StateFlow<SleepTimer?> = _sleep.asStateFlow()
    private var sleepJob: Job? = null
    private var ticker: Job? = null

    fun connect() {
        if (controller != null) return
        scope.launch {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            val c = runCatching {
                MediaController.Builder(context, token)
                    .setListener(object : MediaController.Listener {
                        // The service was stopped (e.g. swiped away while paused). Forget this
                        // controller so the next command reconnects instead of doing nothing.
                        override fun onDisconnected(controller: MediaController) {
                            if (this@PlayerController.controller === controller) {
                                this@PlayerController.controller = null
                                _ui.update { it.copy(connected = false, isPlaying = false, buffering = false) }
                            }
                        }
                    })
                    .buildAsync().await()
            }.getOrNull() ?: return@launch
            controller = c
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = refresh()
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    _ui.update { it.copy(error = "Couldn't play this song") }
                }
            })
            refresh()
            startTicker()
        }
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                val c = controller
                if (c != null && c.isPlaying) {
                    _ui.update {
                        it.copy(positionMs = c.currentPosition, bufferedMs = c.bufferedPosition,
                            durationMs = c.duration.coerceAtLeast(0))
                    }
                    delay(500)
                } else {
                    // Nothing playing: sleep until something does, instead of waking the
                    // phone twice a second for nothing.
                    _ui.first { it.isPlaying }
                }
            }
        }
    }

    private fun refresh() {
        val c = controller ?: return
        val queue = (0 until c.mediaItemCount).mapNotNull { c.getMediaItemAt(it).toSong() }
        _ui.update {
            it.copy(
                connected = true,
                song = c.currentMediaItem?.toSong(),
                isPlaying = c.isPlaying,
                buffering = c.playbackState == Player.STATE_BUFFERING,
                positionMs = c.currentPosition,
                durationMs = c.duration.coerceAtLeast(0),
                bufferedMs = c.bufferedPosition,
                queue = queue,
                index = c.currentMediaItemIndex,
                shuffle = c.shuffleModeEnabled,
                repeatMode = c.repeatMode,
                speed = c.playbackParameters.speed,
                error = if (c.playerError != null) it.error else null,
            )
        }
    }

    /** Connects if needed and waits (up to [timeoutMs]) until commands will be accepted. */
    suspend fun awaitReady(timeoutMs: Long = 10_000): Boolean {
        if (controller?.isConnected == false) controller = null
        connect()
        val deadline = System.currentTimeMillis() + timeoutMs
        while (controller == null && System.currentTimeMillis() < deadline) delay(100)
        return controller != null
    }

    /** Raise the volume gently from near-silent, for the wake-up alarm. */
    fun fadeIn(seconds: Int) {
        val c = controller ?: return
        c.volume = 0.25f
        scope.launch {
            for (i in 1..seconds) {
                delay(1000)
                controller?.volume = (0.25f + 0.75f * i / seconds).coerceAtMost(1f)
            }
        }
    }

    /** The controller, reconnecting first if the service went away. */
    private fun live(): MediaController? {
        val c = controller
        if (c == null || !c.isConnected) { if (c != null) controller = null; connect() }
        return controller?.takeIf { it.isConnected }
    }

    fun pause() { controller?.pause() }
    fun resume() {
        val c = controller ?: return
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
        c.play()
    }
    fun setVolume(v: Float) { controller?.volume = v }

    // ── Commands ───────────────────────────────────────────────────────────
    fun play(songs: List<Song>, startIndex: Int = 0, shuffle: Boolean = false, startPositionMs: Long = 0L) {
        if (songs.isEmpty()) return
        val c = live() ?: run {
            // Service was away: reconnect and play as soon as it's back.
            scope.launch { if (awaitReady(5_000)) play(songs, startIndex, shuffle, startPositionMs) }
            return
        }
        songs.forEach { graph.resolver.prime(it) }
        // Episodes are never shuffled.
        val canShuffle = shuffle && songs.none { it.isPodcast }
        val start = if (canShuffle) songs.indices.random() else startIndex.coerceIn(0, songs.lastIndex)
        c.shuffleModeEnabled = canShuffle
        // Metadata travels inside each MediaItem, so the notification / lock
        // screen show the right episode before playback starts.
        c.setMediaItems(songs.map { it.toMediaItem() }, start, startPositionMs)
        c.prepare()
        c.play()
    }

    /**
     * Play one episode from where you left off. Normally the queue is just
     * this episode (episodes are long — no surprise auto-advance). With
     * "Auto-play next episode" on, the newer episodes follow in order.
     */
    fun playEpisode(episode: Song, showEpisodes: List<Song>) {
        if (!episode.playable) return
        val queue = if (podcasts.prefs.value.autoNext) {
            val idx = showEpisodes.indexOfFirst { it.id == episode.id }
            // Lists are newest-first, so "next" is the one above.
            if (idx >= 0) showEpisodes.subList(0, idx + 1).reversed().filter { it.playable } else listOf(episode)
        } else listOf(episode)
        play(queue, 0, startPositionMs = podcasts.resumePosition(episode.id))
    }

    /** Today's bulletins back to back, then (optionally) your music. */
    fun playBriefing(bulletins: List<Song>, thenMusic: List<Song>) {
        val queue = bulletins.filter { it.playable }.map { it.copy(kind = "briefing") } + thenMusic
        if (queue.isEmpty()) return
        play(queue, 0)
    }

    /** ⟲ 15 s / 30 s ⟳ for podcasts. */
    fun skipBy(deltaMs: Long) {
        val c = controller ?: return
        val dur = c.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        seekTo((c.currentPosition + deltaMs).coerceIn(0, dur))
    }

    fun setPodcastSpeed(speed: Float) {
        podcasts.setSpeed(speed)
        val c = controller ?: return
        if (c.currentMediaItem?.mediaId?.startsWith("pod:") == true) c.playbackParameters = PlaybackParameters(speed.coerceIn(0.75f, 2f))
    }

    fun playNext(song: Song) {
        val c = controller ?: return
        graph.resolver.prime(song)
        if (c.mediaItemCount == 0) return play(listOf(song))
        val at = (c.currentMediaItemIndex + 1).coerceAtMost(c.mediaItemCount)
        c.addMediaItem(at, song.toMediaItem())
        // Shuffling? Make sure it really is next, not somewhere random.
        if (c.shuffleModeEnabled) c.sendCustomCommand(
            androidx.media3.session.SessionCommand(PlaybackService.CMD_NEXT_IN_SHUFFLE, android.os.Bundle.EMPTY),
            android.os.Bundle().apply { putInt("index", at) })
    }

    fun addToQueue(songs: List<Song>) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return play(songs)
        songs.forEach { graph.resolver.prime(it) }
        c.addMediaItems(songs.map { it.toMediaItem() })
    }

    fun togglePlay() {
        val c = live() ?: run { scope.launch { if (awaitReady(5_000)) togglePlay() }; return }
        if (c.isPlaying) c.pause() else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekTo(0, 0)
            c.play()
        }
    }

    fun next() { controller?.seekToNextMediaItem() }

    fun previous() {
        val c = controller ?: return
        if (c.currentPosition > 4000 || !c.hasPreviousMediaItem()) c.seekTo(0) else c.seekToPreviousMediaItem()
    }

    fun seekTo(ms: Long) {
        controller?.seekTo(ms)
        _ui.update { it.copy(positionMs = ms) }
    }

    fun skipTo(index: Int) {
        val c = controller ?: return
        c.seekTo(index, 0)
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
        c.play()
    }

    fun removeAt(index: Int) { controller?.removeMediaItem(index) }
    fun move(from: Int, to: Int) { controller?.moveMediaItem(from, to) }

    fun clearUpcoming() {
        val c = controller ?: return
        val start = c.currentMediaItemIndex + 1
        if (start < c.mediaItemCount) c.removeMediaItems(start, c.mediaItemCount)
    }

    /** Close the player: stop, clear the queue, drop the notification. Returns what to undo. */
    fun dismiss(): SavedQueue? {
        val c = controller ?: return null
        val songs = (0 until c.mediaItemCount).mapNotNull { c.getMediaItemAt(it).toSong() }
        val saved = if (songs.isEmpty()) null else SavedQueue(songs, c.currentMediaItemIndex, c.currentPosition)
        setSleepTimer(null)
        c.stop()
        c.clearMediaItems()
        return saved
    }

    /** Bring back a dismissed queue, paused where it was. */
    fun restore(saved: SavedQueue) {
        val c = controller ?: return
        saved.songs.forEach { graph.resolver.prime(it) }
        c.setMediaItems(saved.songs.map { it.toMediaItem() }, saved.index.coerceIn(0, saved.songs.lastIndex), saved.positionMs)
        c.prepare()
    }

    fun toggleShuffle() {
        val c = controller ?: return
        if (c.currentMediaItem?.mediaId?.startsWith("pod:") == true) return   // never shuffle episodes
        c.shuffleModeEnabled = !c.shuffleModeEnabled
    }

    fun cycleRepeat() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun setSpeed(speed: Float) { controller?.playbackParameters = PlaybackParameters(speed) }

    fun clearError() = _ui.update { it.copy(error = null) }

    // ── Sleep timer ────────────────────────────────────────────────────────
    fun setSleepTimer(minutes: Int?) {
        sleepJob?.cancel()
        if (minutes == null) { _sleep.value = null; return }
        if (minutes == 0) {
            _sleep.value = SleepTimer(endOfTrack = true)
            sleepJob = scope.launch {
                val startId = controller?.currentMediaItem?.mediaId
                while (isActive) {
                    val c = controller ?: break
                    val remaining = c.duration - c.currentPosition
                    if (c.currentMediaItem?.mediaId != startId || (c.duration > 0 && remaining < 600)) {
                        c.pause(); break
                    }
                    delay(300)
                }
                _sleep.value = null
            }
            return
        }
        val end = System.currentTimeMillis() + minutes * 60_000L
        _sleep.value = SleepTimer(endsAtMs = end)
        sleepJob = scope.launch {
            // Fade out over the last 20 seconds instead of cutting off.
            while (isActive && System.currentTimeMillis() < end - 20_000) delay(1000)
            val c = controller
            if (c != null) {
                val startVol = c.volume
                try {
                    for (i in 20 downTo 1) { c.volume = startVol * i / 20f; delay(1000) }
                    c.pause()
                } finally {
                    // Also when the timer is cancelled mid-fade — never leave the music quiet.
                    c.volume = startVol
                }
            }
            _sleep.value = null
        }
    }

    // ── Downloads ──────────────────────────────────────────────────────────
    fun download(songs: List<Song>) {
        songs.forEach { graph.resolver.prime(it) }      // episodes carry their own (stable) URL
        songs.filter { it.playable }.forEach { s ->
            DownloadService.sendAddDownload(context, NaadaDownloadService::class.java, graph.requestFor(s), false)
        }
    }

    fun removeDownload(id: String) {
        DownloadService.sendRemoveDownload(context, NaadaDownloadService::class.java, id, false)
    }
}
