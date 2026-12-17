package com.adabala.naada.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.SessionAvailabilityListener
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import com.adabala.naada.data.NaadaApi
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected

/** Google Cast setup: use the standard media receiver (no custom TV app needed). */
class CastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions =
        CastOptions.Builder().setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID).build()
    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

/** True while Naada is playing on a TV or speaker. */
object CastState {
    val device = MutableStateFlow<String?>(null)
    /** Phones without Google Play services can't cast — the button hides itself. */
    fun available(context: Context): Boolean = runCatching { CastContext.getSharedInstance(context); true }.getOrDefault(false)
}

/**
 * Hands playback between the phone (ExoPlayer) and a Cast device. When a Cast
 * session starts, the queue moves to the TV/speaker at the same spot, and the
 * notification, lock screen and app controls follow it; when it ends, the
 * phone picks up where the TV left off (paused).
 */
@OptIn(UnstableApi::class)
class CastBridge(
    context: Context,
    private val local: ExoPlayer,
    private val session: () -> MediaSession?,
    private val api: NaadaApi,
    private val scope: CoroutineScope,
) {
    private val cast: CastPlayer? = runCatching { CastPlayer(CastContext.getSharedInstance(context)) }.getOrNull()

    init {
        cast?.setSessionAvailabilityListener(object : SessionAvailabilityListener {
            override fun onCastSessionAvailable() { toCast() }
            override fun onCastSessionUnavailable() { toPhone() }
        })
        if (cast?.isCastSessionAvailable == true) toCast()
    }

    private fun toCast() {
        val c = cast ?: return
        val items = (0 until local.mediaItemCount).map { local.getMediaItemAt(it) }
        val index = local.currentMediaItemIndex.coerceAtLeast(0)
        val pos = local.currentPosition
        CastState.device.value = runCatching {
            CastContext.getSharedInstance()?.sessionManager?.currentCastSession?.castDevice?.friendlyName
        }.getOrNull() ?: "TV"
        local.pause()
        session()?.player = c
        if (items.isEmpty()) return
        scope.launch {
            // A TV can't read naada:// links: give it the real stream URLs (next 25 songs).
            val window = items.drop(index).take(25)
            val resolved = withContext(Dispatchers.IO) {
                window.mapNotNull { item ->
                    val url = runCatching { api.streamUrlBlocking(item.mediaId) }.getOrNull()
                        ?.replace("http://", "https://")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    item.buildUpon().setUri(url).setMimeType(if (url.contains(".mp3")) MimeTypes.AUDIO_MPEG else MimeTypes.AUDIO_MP4).build()
                }
            }
            if (resolved.isEmpty()) return@launch
            c.setMediaItems(resolved, 0, pos)
            c.prepare()
            c.playWhenReady = true
        }
    }

    private fun toPhone() {
        val c = cast ?: return
        CastState.device.value = null
        val castId = c.currentMediaItem?.mediaId
        val pos = c.currentPosition
        session()?.player = local
        // Line the phone up on the song the TV was playing, paused.
        val idx = (0 until local.mediaItemCount).firstOrNull { local.getMediaItemAt(it).mediaId == castId }
        if (idx != null) local.seekTo(idx, pos)
        local.pause()
    }

    fun release() {
        runCatching { cast?.setSessionAvailabilityListener(null); cast?.release() }
        CastState.device.value = null
    }
}

/** Cast button for the player: pick a TV / speaker, or stop casting. Hidden on phones that can't cast. */
@androidx.compose.runtime.Composable
fun CastButton(tint: androidx.compose.ui.graphics.Color) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val available = androidx.compose.runtime.remember { CastState.available(context) }
    if (!available) return
    val device by CastState.device.collectAsState()
    var confirm by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.material3.IconButton(onClick = {
        if (device != null) confirm = true
        else runCatching {
            val themed = android.view.ContextThemeWrapper(context, androidx.appcompat.R.style.Theme_AppCompat_DayNight_Dialog)
            androidx.mediarouter.app.MediaRouteChooserDialog(themed).apply {
                routeSelector = androidx.mediarouter.media.MediaRouteSelector.Builder()
                    .addControlCategory(CastMediaControlIntent.categoryForCast(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID))
                    .build()
            }.show()
        }.onFailure { com.adabala.naada.ui.toast(context, "Casting isn't available on this phone") }
    }) {
        androidx.compose.material3.Icon(
            if (device != null) androidx.compose.material.icons.Icons.Rounded.CastConnected else androidx.compose.material.icons.Icons.Rounded.Cast,
            if (device != null) "Casting to $device" else "Play on a TV or speaker", tint = tint)
    }
    if (confirm) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirm = false },
        title = { androidx.compose.material3.Text("Playing on ${device ?: "TV"}") },
        text = { androidx.compose.material3.Text("Stop casting? The music moves back to your phone, paused.") },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                runCatching { CastContext.getSharedInstance(context).sessionManager.endCurrentSession(true) }
                confirm = false
            }) { androidx.compose.material3.Text("Stop casting") }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { confirm = false }) { androidx.compose.material3.Text("Keep") } },
    )
}
