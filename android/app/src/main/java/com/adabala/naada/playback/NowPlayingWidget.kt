package com.adabala.naada.playback

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.widget.RemoteViews
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Scale
import coil.transform.RoundedCornersTransformation
import com.adabala.naada.NaadaApp
import com.adabala.naada.R
import com.adabala.naada.ui.MainActivity
import kotlinx.coroutines.launch

/** Home-screen "now playing" widget with previous / play-pause / next. */
class NowPlayingWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        WidgetState.render(context, manager, ids)
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != ACTION_PLAY && action != ACTION_NEXT && action != ACTION_PREV) {
            super.onReceive(context, intent); return
        }
        val app = context.applicationContext as NaadaApp
        val pending = goAsync()
        app.graph.scope.launch {
            try {
                val p = app.graph.player
                if (p.awaitReady()) when (action) {
                    ACTION_PLAY -> p.togglePlay()
                    ACTION_NEXT -> p.next()
                    ACTION_PREV -> p.previous()
                }
            } finally { pending.finish() }
        }
    }

    companion object {
        const val ACTION_PLAY = "com.adabala.naada.widget.PLAY"
        const val ACTION_NEXT = "com.adabala.naada.widget.NEXT"
        const val ACTION_PREV = "com.adabala.naada.widget.PREV"
    }
}

/** What the widget shows; updated by [PlaybackService] whenever the song or play state changes. */
object WidgetState {
    private var title = "Naada"
    private var artist = "Tap to start listening"
    private var playing = false
    private var art: Bitmap? = null
    private var artUrl = ""

    private fun ids(context: Context): IntArray =
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, NowPlayingWidget::class.java))

    /** Called from the service. Cheap when nothing changed; art loads in the background. */
    fun update(context: Context, newTitle: String?, newArtist: String?, image: String?, isPlaying: Boolean) {
        val ids = ids(context)
        if (ids.isEmpty()) return
        title = newTitle?.takeIf { it.isNotBlank() } ?: "Naada"
        artist = newArtist?.takeIf { it.isNotBlank() } ?: "Tap to start listening"
        playing = isPlaying
        val url = image.orEmpty()
        render(context, AppWidgetManager.getInstance(context), ids)
        if (url != artUrl) {
            artUrl = url
            art = null
            if (url.isBlank()) return
            val app = context.applicationContext as NaadaApp
            app.graph.scope.launch {
                val req = ImageRequest.Builder(context).data(url).size(192).scale(Scale.FILL)
                    .transformations(RoundedCornersTransformation(28f)).allowHardware(false).build()
                val bmp = (context.imageLoader.execute(req).drawable as? BitmapDrawable)?.bitmap
                if (bmp != null && artUrl == url) {
                    art = bmp
                    render(context, AppWidgetManager.getInstance(context), ids(context))
                }
            }
        }
    }

    fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return
        val v = RemoteViews(context.packageName, R.layout.widget_player)
        v.setTextViewText(R.id.widget_title, title)
        v.setTextViewText(R.id.widget_artist, artist)
        v.setImageViewResource(R.id.widget_play, if (playing) R.drawable.ic_w_pause else R.drawable.ic_w_play)
        art?.let { v.setImageViewBitmap(R.id.widget_art, it) } ?: v.setImageViewResource(R.id.widget_art, R.mipmap.ic_launcher)
        v.setOnClickPendingIntent(R.id.widget_play, broadcast(context, NowPlayingWidget.ACTION_PLAY, 1))
        v.setOnClickPendingIntent(R.id.widget_next, broadcast(context, NowPlayingWidget.ACTION_NEXT, 2))
        v.setOnClickPendingIntent(R.id.widget_prev, broadcast(context, NowPlayingWidget.ACTION_PREV, 3))
        val open = PendingIntent.getActivity(
            context, 4,
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        v.setOnClickPendingIntent(R.id.widget_root, open)
        manager.updateAppWidget(ids, v)
    }

    private fun broadcast(context: Context, action: String, req: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, req, Intent(context, NowPlayingWidget::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
}
