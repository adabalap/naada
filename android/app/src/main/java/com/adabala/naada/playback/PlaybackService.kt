@file:OptIn(UnstableApi::class)

package com.adabala.naada.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.LibraryResult
import kotlinx.coroutines.guava.future
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.adabala.naada.NaadaApp
import com.adabala.naada.R
import com.adabala.naada.ui.MainActivity
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * The native foreground service that keeps music alive with the screen off,
 * owns the notification / lock-screen / Bluetooth controls, and survives the
 * UI being swiped away.
 */
class PlaybackService : MediaLibraryService() {

    private var session: MediaLibrarySession? = null
    private var castBridge: CastBridge? = null
    private val browser by lazy { AutoBrowser(app.graph) }
    private lateinit var player: ExoPlayer
    private val app get() = application as NaadaApp
    private val likeCommand = SessionCommand(CMD_LIKE, Bundle.EMPTY)
    private val nextInShuffle = SessionCommand(CMD_NEXT_IN_SHUFFLE, Bundle.EMPTY)

    /**
     * With shuffle on, ExoPlayer drops newly added songs at random spots in the
     * shuffle, so "Play next" wouldn't play next. Move the song at [index] to
     * right after the current one in the shuffle order.
     */
    private fun placeNextInShuffle(index: Int) {
        val tl = player.currentTimeline
        if (!player.shuffleModeEnabled || tl.isEmpty || index !in 0 until tl.windowCount) return
        val order = mutableListOf<Int>()
        var i = tl.getFirstWindowIndex(true)
        while (i != C.INDEX_UNSET && order.size < tl.windowCount) {
            order += i
            i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, true)
        }
        if (order.size != tl.windowCount) return
        order.remove(index)
        val at = order.indexOf(player.currentMediaItemIndex)
        order.add(if (at < 0) 0 else at + 1, index)
        player.setShuffleOrder(androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder(order.toIntArray(), System.nanoTime()))
    }
    private val retried = HashSet<String>()
    private val evenVolume = EvenVolumeProcessor()
    private var fadeInUntilMs = 0L        // fade the song in when it started on its own

    /** Every 200 ms while playing: fade out the last seconds, fade in after an automatic change. */
    private val fadeTick = object : Runnable {
        override fun run() {
            if (!::player.isInitialized) return
            val s = app.graph.settings.state.value
            val song = player.currentMediaItem?.toSong()
            val target = if (app.graph.player.alarmAudio.value || !s.fadeSongs || song == null || song.isPodcast || song.kind == "briefing" ||
                player.repeatMode == Player.REPEAT_MODE_ONE) 1f else {
                val dur = player.duration
                val pos = player.currentPosition
                val outF = if (dur > FADE_MS * 3 && player.hasNextMediaItem()) ((dur - pos).toFloat() / FADE_MS).coerceIn(0.08f, 1f) else 1f
                val inF = if (pos < fadeInUntilMs) (pos.toFloat() / fadeInUntilMs).coerceIn(0.08f, 1f) else 1f
                minOf(outF, inF)
            }
            evenVolume.fadeTarget = target
            if (player.isPlaying) handler.postDelayed(this, 200)
        }
    }
    private var lastRecordedId: String? = null
    private var waitingForNetwork = false
    private var netCallback: android.net.ConnectivityManager.NetworkCallback? = null

    /** When the connection comes back after a network error, carry on playing. */
    private fun watchNetwork() {
        val cb = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) {
                handler.post {
                    if (waitingForNetwork && ::player.isInitialized && player.playerError != null) {
                        waitingForNetwork = false
                        player.prepare()
                        player.play()
                    }
                }
            }
        }
        runCatching { getSystemService(android.net.ConnectivityManager::class.java).registerDefaultNetworkCallback(cb) }
            .onSuccess { netCallback = cb }
    }
    private val scope = MainScope()
    private val handler = Handler(Looper.getMainLooper())

    /** While an episode plays, save where we are every 5 s (works with the app closed). */
    private val progressTick = object : Runnable {
        override fun run() {
            saveEpisodeProgress()
            if (player.isPlaying) handler.postDelayed(this, 5_000)
        }
    }

    private fun saveEpisodeProgress() {
        if (!::player.isInitialized) return
        val song = player.currentMediaItem?.toSong() ?: return
        if (song.isPodcast && player.duration > 0) {
            app.graph.podcasts.update(song, player.currentPosition, player.duration)
        }
    }

    /**
     * Podcasts and music behave differently:
     *  - episodes play at your podcast speed (0.75×–2×), music always at 1×
     *  - an episode resumes where you left off
     *  - an episode pauses when it ends instead of rolling into the next item,
     *    unless "Auto-play next episode" is on
     */
    private fun applyItemPolicy(seekToResume: Boolean) {
        val song = player.currentMediaItem?.toSong() ?: return
        val prefs = app.graph.podcasts.prefs.value
        if (song.isPodcast) {
            if (player.playbackParameters.speed != prefs.speed) player.setPlaybackSpeed(prefs.speed)
            player.skipSilenceEnabled = app.graph.settings.state.value.skipSilence
            // A daily briefing flows bulletin → bulletin → music on its own.
            val briefing = song.kind == "briefing"
            player.pauseAtEndOfMediaItems = !briefing && !prefs.autoNext
            if (seekToResume && !briefing) {
                val resume = app.graph.podcasts.resumePosition(song.id)
                if (resume > 0 && player.currentPosition < 2_000) player.seekTo(resume)
            }
        } else {
            if (player.playbackParameters.speed != 1f) player.setPlaybackSpeed(1f)
            player.pauseAtEndOfMediaItems = false
            player.skipSilenceEnabled = false
        }
    }

    override fun onCreate() {
        super.onCreate()
        val graph = app.graph

        // Our audio step (even volume + fades) sits in front of the speaker.
        val renderers = object : androidx.media3.exoplayer.DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean,
            ): androidx.media3.exoplayer.audio.AudioSink =
                androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf<AudioProcessor>(evenVolume))
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
        }
        scope.launch { graph.settings.state.collect { evenVolume.evenVolume = it.evenVolume } }
        scope.launch {
            graph.settings.state.map { it.eq }.distinctUntilChanged().collect { if (::player.isInitialized) applyEq() }
        }

        player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(graph.playback.playbackFactory))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)      // pause when headphones unplug
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        player.addListener(PlayerEvents())
        // Wake-up routine: switch to the alarm volume while it's ringing.
        scope.launch {
            graph.player.alarmAudio.collect { alarm ->
                if (alarm) { evenVolume.fadeTarget = 1f; player.volume = player.volume.coerceAtLeast(0.25f) }
                // An alarm rings on the phone's own speaker, even if Bluetooth buds, a watch or
                // a car is connected — otherwise the sound can go to a device you're not wearing.
                val speaker = if (alarm) runCatching {
                    getSystemService(android.media.AudioManager::class.java)
                        .getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)
                        .firstOrNull { it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                }.getOrNull() else null
                runCatching { player.setPreferredAudioDevice(speaker) }
                // ExoPlayer only manages audio focus for media audio — asking it to for alarm
                // audio throws (that was the crash). An alarm doesn't need to wait for focus anyway.
                runCatching {
                    player.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(if (alarm) C.USAGE_ALARM else C.USAGE_MEDIA)
                            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                            .build(),
                        /* handleAudioFocus = */ !alarm
                    )
                }.onFailure { android.util.Log.w("Naada", "audio attributes", it) }
            }
        }

        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        session = MediaLibrarySession.Builder(this, player, SessionCallback())
            .setSessionActivity(openApp)
            .build()
        castBridge = runCatching { CastBridge(this, player, { session }, graph.api, scope) }.getOrNull()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply {
                setSmallIcon(R.drawable.ic_stat_naada)
            }
        )

        restoreQueue()
        watchNetwork()

        // Changing podcast speed / auto-next in the app applies immediately.
        scope.launch {
            graph.podcasts.prefs.collect { applyItemPolicy(seekToResume = false) }
        }

        // Liking from the app updates the heart in the notification too.
        scope.launch {
            graph.library.library.distinctUntilChangedBy { lib -> lib.likes.map { it.id } }
                .collect { updateLikeButton() }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping the app away while paused ends the service; while playing, music continues.
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(progressTick)
        handler.removeCallbacks(fadeTick)
        handler.removeCallbacks(reportRunnable)
        runCatching { eq?.release() }
        castBridge?.release()
        saveEpisodeProgress()
        scope.cancel()
        saveQueue()
        runCatching { netCallback?.let { getSystemService(android.net.ConnectivityManager::class.java).unregisterNetworkCallback(it) } }
        // Release the phone's player itself — while casting, the session holds the Cast player instead.
        player.release()
        session?.release()
        session = null
        super.onDestroy()
    }

    // ── Queue persistence ──────────────────────────────────────────────────
    private fun saveQueue() {
        if (!::player.isInitialized) return
        val songs = (0 until player.mediaItemCount).mapNotNull { player.getMediaItemAt(it).toSong() }
        app.graph.queueStore.save(songs, player.currentMediaItemIndex, player.currentPosition)
    }

    private fun restoreQueue() {
        val saved = app.graph.queueStore.load() ?: return
        if (saved.songs.isEmpty()) return
        player.setMediaItems(
            saved.songs.map { it.toMediaItem() },
            saved.index.coerceIn(0, saved.songs.lastIndex),
            saved.positionMs
        )
        lastRecordedId = saved.songs.getOrNull(saved.index)?.id
    }

    // ── Like button in the notification ────────────────────────────────────
    private fun updateLikeButton() {
        val id = player.currentMediaItem?.mediaId ?: return
        val liked = app.graph.library.isLiked(id)
        val button = CommandButton.Builder()
            .setDisplayName(if (liked) "Unlike" else "Like")
            .setIconResId(if (liked) R.drawable.ic_heart_filled else R.drawable.ic_heart)
            .setSessionCommand(likeCommand)
            .build()
        session?.setCustomLayout(ImmutableList.of(button))
    }

    /**
     * Autoplay: when the last song in the queue starts, quietly add similar
     * songs (song radio) so the music doesn't stop. Never for podcasts or
     * briefings, and not when repeat is on.
     */
    private var autoplayFor: String? = null

    // ── Sound presets (equaliser) ───────────────────────────────────────────
    private var eq: android.media.audiofx.Equalizer? = null
    private var eqSession = -1

    /** Shapes the sound per the chosen preset, using the phone's own equaliser. */
    private fun applyEq() {
        val preset = app.graph.settings.state.value.eq
        val session = player.audioSessionId
        runCatching {
            if (preset == "normal" || session == C.AUDIO_SESSION_ID_UNSET) {
                eq?.enabled = false
                return
            }
            if (eq == null || eqSession != session) {
                eq?.release()
                eq = android.media.audiofx.Equalizer(0, session)
                eqSession = session
            }
            val e = eq ?: return
            val (minL, maxL) = e.bandLevelRange.let { it[0].toInt() to it[1].toInt() }
            for (b in 0 until e.numberOfBands) {
                val hz = e.getCenterFreq(b.toShort()) / 1000
                val mb = eqGain(preset, hz).coerceIn(minL, maxL)
                e.setBandLevel(b.toShort(), mb.toShort())
            }
            e.enabled = true
        }.onFailure { android.util.Log.w("Naada", "equaliser", it) }
    }

    /** Gain in millibels for a band centred at [hz], per preset. */
    private fun eqGain(preset: String, hz: Int): Int = when (preset) {
        "bass" -> when { hz <= 100 -> 700; hz <= 250 -> 450; hz <= 600 -> 150; else -> 0 }
        "vocal" -> when { hz <= 150 -> -300; hz <= 600 -> 0; hz <= 4000 -> 450; else -> 200 }
        "devotional" -> when { hz <= 100 -> 100; hz <= 600 -> 350; hz <= 2500 -> 150; hz <= 6000 -> 0; else -> -250 }
        "night" -> when { hz <= 150 -> -500; hz <= 600 -> -150; hz <= 4000 -> 0; else -> -400 }
        else -> 0
    }

    // ── Family: tell the server what's playing (if sharing is on) ───────────
    private var reportedKey = ""
    private val reportRunnable = Runnable {
        val g = app.graph
        val song = player.currentMediaItem?.toSong()?.takeIf { it.kind != "briefing" }
        val share = g.settings.state.value.shareListening && g.profiles.state.value.current != null
        val playing = player.isPlaying
        val key = if (!share || song == null) "off" else "${song.id}|$playing"
        if (key == reportedKey) return@Runnable
        reportedKey = key
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { g.api.putNowPlaying(if (key == "off") null else song, playing) }
        }
    }
    /** Debounced: a burst of skips sends one update. */
    private fun reportNowPlaying() {
        handler.removeCallbacks(reportRunnable)
        handler.postDelayed(reportRunnable, 4_000)
    }

    private fun maybeAutoplay() {
        val graph = app.graph
        if (!graph.settings.state.value.autoplay) return
        if (player.repeatMode != Player.REPEAT_MODE_OFF) return
        // "Last song" in play order — with shuffle on that isn't the last item in the list.
        if (player.hasNextMediaItem()) return
        val song = player.currentMediaItem?.toSong() ?: return
        if (song.isPodcast || song.kind == "briefing" || autoplayFor == song.id) return
        autoplayFor = song.id
        scope.launch {
            val lang = song.language.ifEmpty { graph.currentLang() }
            val have = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }.toSet()
            val more = runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { graph.api.radio(song.id, lang).songs }
            }.getOrDefault(emptyList()).filter { it.id !in have }
                .let { all ->
                    // Fewer repeats: skip songs you've heard in the last 3 days, unless that leaves too few.
                    if (!graph.settings.state.value.fewerRepeats) all
                    else { val heard = com.adabala.naada.data.recentlyHeard(graph.library.library.value, 3)
                        all.filter { it.id !in heard }.takeIf { it.size >= 5 } ?: all }
                }.take(15)
            if (more.isNotEmpty()) {
                more.forEach { graph.playback.resolver.prime(it) }
                player.addMediaItems(more.map { it.toMediaItem() })
            }
        }
    }

    private inner class SessionCallback : MediaLibrarySession.Callback {
        // ── Browsing (Android Auto, Assistant, Bluetooth head units) ──────
        override fun onGetLibraryRoot(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(LibraryResult.ofItem(this@PlaybackService.browser.root(), params))

        override fun onGetChildren(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String,
            page: Int, pageSize: Int, params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            val all = this@PlaybackService.browser.children(parentId)
            val from = (page * pageSize).coerceAtMost(all.size)
            LibraryResult.ofItemList(ImmutableList.copyOf(all.subList(from, (from + pageSize).coerceAtMost(all.size))), params)
        }

        override fun onGetItem(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
            val item = this@PlaybackService.browser.children(AutoBrowser.ROOT).firstOrNull { it.mediaId == mediaId }
                ?: MediaItem.Builder().setMediaId(mediaId).build()
            LibraryResult.ofItem(item, null)
        }

        override fun onSearch(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, params: LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> {
            scope.launch {
                val n = this@PlaybackService.browser.search(query).size
                session.notifySearchResultChanged(browser, query, n, params)
            }
            return Futures.immediateFuture(LibraryResult.ofVoid())
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String,
            page: Int, pageSize: Int, params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            val all = this@PlaybackService.browser.search(query)
            val from = (page * pageSize).coerceAtMost(all.size)
            LibraryResult.ofItemList(ImmutableList.copyOf(all.subList(from, (from + pageSize).coerceAtMost(all.size))), params)
        }

        /** A browser picked a song/collection, or a voice search: build the real queue. */
        override fun onSetMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            val resolved = this@PlaybackService.browser.resolve(mediaItems, startIndex)
            if (resolved != null) {
                val (songs, at) = resolved
                songs.forEach { app.graph.playback.resolver.prime(it) }
                MediaSession.MediaItemsWithStartPosition(songs.map { it.toMediaItem() }, at, 0L)
            } else {
                MediaSession.MediaItemsWithStartPosition(mediaItems.map { it.withPlaybackUri() }, startIndex, startPositionMs)
            }
        }

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(likeCommand)
                .add(nextInShuffle)
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands)
                .build()
        }

        override fun onPostConnect(session: MediaSession, controller: MediaSession.ControllerInfo) {
            updateLikeButton()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == CMD_NEXT_IN_SHUFFLE) {
                placeNextInShuffle(args.getInt("index", -1))
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (customCommand.customAction == CMD_LIKE) {
                player.currentMediaItem?.toSong()?.let { app.graph.library.toggleLike(it) }
                updateLikeButton()
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(mediaItems.map { it.withPlaybackUri() }.toMutableList())

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val saved = app.graph.queueStore.load()
            val result = if (saved == null || saved.songs.isEmpty()) {
                MediaSession.MediaItemsWithStartPosition(emptyList(), 0, 0)
            } else {
                MediaSession.MediaItemsWithStartPosition(
                    saved.songs.map { it.toMediaItem() }, saved.index, saved.positionMs
                )
            }
            return Futures.immediateFuture(result)
        }
    }

    private fun pushWidget() {
        val song = player.currentMediaItem?.toSong()
        runCatching { WidgetState.update(this, song?.title, song?.artist, song?.image, player.isPlaying) }
    }

    private inner class PlayerEvents : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            reportNowPlaying()
            fadeInUntilMs = if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) FADE_MS else 0L
            evenVolume.fadeTarget = if (fadeInUntilMs > 0 && app.graph.settings.state.value.fadeSongs) 0.08f else 1f
            applyItemPolicy(seekToResume = true)
            maybeAutoplay()
            updateLikeButton()
            saveQueue()
            pushWidget()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            // An episode that rolled over to the next item (auto-next on) was finished.
            if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                oldPosition.mediaItem?.toSong()?.takeIf { it.isPodcast }?.let { app.graph.podcasts.markFinished(it, true) }
            }
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) saveQueue()
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) { applyEq() }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            reportNowPlaying()
            handler.removeCallbacks(progressTick)
            pushWidget()
            // Played fine, so a later failure of this song (an expired URL hours from now)
            // deserves its own retry instead of being skipped.
            if (isPlaying) player.currentMediaItem?.mediaId?.let { retried.remove(it) }
            handler.removeCallbacks(fadeTick)
            if (isPlaying) handler.post(fadeTick)
            if (isPlaying) {
                val item = player.currentMediaItem ?: return
                if (item.mediaId != lastRecordedId) {
                    lastRecordedId = item.mediaId
                    // Listening history is for music; episodes have their own progress.
                    item.toSong()?.takeIf { !it.isPodcast }?.let { app.graph.library.recordPlay(it) }
                }
                if (item.mediaId.startsWith("pod:")) handler.postDelayed(progressTick, 5_000)
            } else {
                saveEpisodeProgress()
                saveQueue()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                player.currentMediaItem?.mediaId?.let { retried.remove(it) }
            }
            if (playbackState == Player.STATE_ENDED) {
                player.currentMediaItem?.toSong()?.takeIf { it.isPodcast }?.let { app.graph.podcasts.markFinished(it, true) }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val id = player.currentMediaItem?.mediaId ?: return
            app.graph.playback.resolver.invalidate(id)
            // No internet: don't race through the whole queue skipping every song.
            // Stay on this one; it starts again by itself when the connection returns.
            if (error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT) {
                waitingForNetwork = true
                return
            }
            if (retried.add(id)) {
                // Most failures are an expired or rejected CDN URL: resolve again once.
                player.prepare()
                player.play()
            } else if (player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
                player.play()
            }
        }
    }

    companion object {
        const val CMD_LIKE = "naada.LIKE"
        const val CMD_NEXT_IN_SHUFFLE = "naada.NEXT_IN_SHUFFLE"
        private const val FADE_MS = 3_000L
    }
}
