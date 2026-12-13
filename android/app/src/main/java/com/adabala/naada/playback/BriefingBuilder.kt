package com.adabala.naada.playback

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import com.adabala.naada.NaadaApp
import com.adabala.naada.R
import com.adabala.naada.data.NaadaApi
import com.adabala.naada.data.Song
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/** Turns text into a short audio file with the phone's own voice (Indian English when available). */
class Speaker(private val context: Context) {
    private var tts: TextToSpeech? = null
    private var ready: CompletableDeferred<Boolean>? = null
    private val lock = Mutex()

    private fun start(): CompletableDeferred<Boolean> {
        ready?.let { return it }
        val d = CompletableDeferred<Boolean>()
        ready = d
        tts = TextToSpeech(context.applicationContext) { status ->
            val t = tts
            if (status == TextToSpeech.SUCCESS && t != null) {
                val r = t.setLanguage(Locale("en", "IN"))
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) t.setLanguage(Locale.UK)
                t.setSpeechRate(0.95f)
                d.complete(true)
            } else d.complete(false)
        }
        return d
    }

    /** Returns the audio file, or null if speech isn't available on this phone. */
    suspend fun toFile(text: String, name: String): File? = lock.withLock {
        val ok = withTimeoutOrNull(8_000) { start().await() } ?: false
        val t = tts ?: return@withLock null
        if (!ok) return@withLock null
        val dir = File(context.cacheDir, "tts").apply { mkdirs() }
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 2 * 86_400_000L }?.forEach { it.delete() }
        val file = File(dir, "$name.wav")
        withTimeoutOrNull(30_000) {
            suspendCancellableCoroutine { cont ->
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { if (id == name && cont.isActive) cont.resume(file.takeIf { it.length() > 1000 }) }
                    @Deprecated("old api") override fun onError(id: String?) { if (id == name && cont.isActive) cont.resume(null) }
                    override fun onError(id: String?, errorCode: Int) { if (id == name && cont.isActive) cont.resume(null) }
                })
                if (t.synthesizeToFile(text, Bundle(), file, name) != TextToSpeech.SUCCESS && cont.isActive) cont.resume(null)
            }
        }
    }
}

/**
 * Builds the briefing in your running order: bulletins as published, and for
 * topics / earthquakes a short spoken update — only what's new since you last
 * heard it. Muted items and muted languages are skipped.
 */
class BriefingBuilder(
    private val api: NaadaApi,
    private val podcasts: PodcastProgress,
    private val speaker: Speaker,
) {
    data class Result(val items: List<Song>, val skipped: List<String>, val heardKeys: List<String>)

    suspend fun build(profileKey: String, defaults: suspend () -> List<String>): Result = coroutineScope {
        var lineup = podcasts.lineup(profileKey)
        if (lineup.isEmpty()) {
            lineup = defaults().map { BriefSegment("source", it) }
            if (lineup.isNotEmpty()) podcasts.setLineup(profileKey, lineup)
        }
        val prefs = podcasts.prefs.value
        val mutedLangs = prefs.mutedLangs[profileKey].orEmpty().toSet()
        val active = lineup.filter { !it.muted && it.language !in mutedLangs }
        val skipped = mutableListOf<String>()

        val bulletins = async {
            val ids = active.filter { it.kind == "source" }.map { it.id }
            if (ids.isEmpty()) emptyMap() else runCatching { api.briefing(ids) }.getOrNull()?.let { r ->
                r.skipped.forEach { skipped += it.name }
                r.items.filter { it.playable }.associateBy { it.sourceId }
            } ?: emptyMap()
        }
        val spoken = active.filter { it.kind != "source" }.map { seg ->
            async {
                val since = prefs.heard[seg.key] ?: 0L
                val script = runCatching {
                    when (seg.kind) {
                        "topic" -> api.briefingTopic(seg.id, since).script
                        "quakes" -> api.briefingQuakes(prefs.quakeMin, prefs.quakeNear, since).script
                        else -> ""
                    }
                }.getOrDefault("")
                seg.key to script
            }
        }.awaitAll().toMap()

        val bmap = bulletins.await()
        val out = mutableListOf<Song>()
        val heard = mutableListOf<String>()
        val stamp = System.currentTimeMillis() / 1000
        for (seg in active) {
            when (seg.kind) {
                "source" -> bmap[seg.id]?.let { out += it.copy(kind = "briefing") }
                else -> {
                    val script = spoken[seg.key].orEmpty()
                    if (script.isBlank()) { skipped += seg.label.ifBlank { seg.id }; continue }
                    val name = "t${seg.key.hashCode().toUInt()}_$stamp"
                    val file = speaker.toFile(script, name)
                    if (file == null) { skipped += seg.label.ifBlank { seg.id }; continue }
                    heard += seg.key
                    out += Song(
                        id = "pod:tts:$name",
                        title = if (seg.kind == "quakes") "Earthquakes" else seg.label.ifBlank { seg.id },
                        artist = "Your topics · latest headlines",
                        url = Uri.fromFile(file).toString(),
                        kind = "briefing",
                        playable = true,
                        description = script,
                    )
                }
            }
        }
        Result(out, skipped, heard)
    }
}

/** Optional: a notification when a significant earthquake happens (checked about every 30 min). */
object QuakeWatch {
    private const val CHANNEL = "naada_alerts"
    private const val REQ = 4201

    private fun intent(context: Context) = PendingIntent.getBroadcast(
        context, REQ, Intent(context, QuakeReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    fun schedule(context: Context, on: Boolean) {
        val am = context.getSystemService(AlarmManager::class.java)
        am.cancel(intent(context))
        if (on) am.setInexactRepeating(
            AlarmManager.ELAPSED_REALTIME, android.os.SystemClock.elapsedRealtime() + 60_000,
            AlarmManager.INTERVAL_HALF_HOUR, intent(context)
        )
    }

    fun notify(context: Context, title: String, body: String, url: String, id: Int) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Earthquake alerts", NotificationManager.IMPORTANCE_HIGH)
        )
        val open = PendingIntent.getActivity(
            context, id, Intent(Intent.ACTION_VIEW, Uri.parse(url)), PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_naada)
            .setContentTitle(title).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open).setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        runCatching { nm.notify(id, n) }
    }
}

class QuakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as NaadaApp
        val g = app.graph
        val prefs = g.podcasts.prefs.value
        if (!prefs.quakeAlerts) { QuakeWatch.schedule(context, false); return }
        val pending = goAsync()
        g.scope.launch {
            try {
                val sp = context.getSharedPreferences("quake_watch", Context.MODE_PRIVATE)
                val seen = sp.getStringSet("seen", emptySet()).orEmpty()
                val since = (System.currentTimeMillis() / 1000) - 3 * 3600
                val r = g.api.briefingQuakes(prefs.quakeMin, prefs.quakeNear, since)
                val fresh = r.items.filter { it.id !in seen }
                fresh.forEach { q ->
                    val whenText = java.time.Instant.ofEpochSecond(q.time).atZone(java.time.ZoneId.systemDefault())
                        .toLocalTime().withNano(0).withSecond(0)
                    QuakeWatch.notify(
                        context, "Earthquake · magnitude ${q.mag}",
                        "${q.place} at $whenText" + (if (q.tsunami) " · tsunami message issued" else "") + " (USGS)",
                        q.url.ifBlank { "https://earthquake.usgs.gov/earthquakes/map/" }, q.id.hashCode()
                    )
                }
                if (fresh.isNotEmpty()) sp.edit().putStringSet("seen", (seen + fresh.map { it.id }).toList().takeLast(200).toSet()).apply()
            } catch (_: Exception) {
            } finally { pending.finish() }
        }
    }
}
