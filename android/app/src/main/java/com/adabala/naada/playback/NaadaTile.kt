package com.adabala.naada.playback

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.adabala.naada.NaadaApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Quick Settings tile: play / pause Naada from the pull-down panel. */
class NaadaTile : TileService() {
    private var watch: Job? = null
    private val graph get() = (application as NaadaApp).graph

    override fun onStartListening() {
        super.onStartListening()
        watch?.cancel()
        watch = graph.scope.launch {
            graph.player.ui.map { it.isPlaying to it.song?.title }.distinctUntilChanged().collectLatest { (playing, title) ->
                val t = qsTile ?: return@collectLatest
                t.state = if (playing) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                t.label = "Naada"
                if (android.os.Build.VERSION.SDK_INT >= 29) t.subtitle = title ?: "Tap to play"
                t.updateTile()
            }
        }
    }

    override fun onStopListening() {
        watch?.cancel()
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        graph.scope.launch {
            val p = graph.player
            if (!p.awaitReady()) return@launch
            if (p.ui.value.song == null) {
                val recent = graph.library.recentSongs(30)
                if (recent.isNotEmpty()) p.play(recent.shuffled(), 0)
            } else p.togglePlay()
        }
    }
}
