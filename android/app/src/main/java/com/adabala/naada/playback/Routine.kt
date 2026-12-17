package com.adabala.naada.playback

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.adabala.naada.NaadaApp
import com.adabala.naada.R
import com.adabala.naada.data.NaadaJson
import com.adabala.naada.data.Song
import com.adabala.naada.ui.AlarmActivity
import com.adabala.naada.ui.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

/** A wake-up routine: what to play, when. */
@Serializable
data class Routine(
    val enabled: Boolean = false,
    val hour: Int = 6,
    val minute: Int = 0,
    val days: Set<Int> = setOf(1, 2, 3, 4, 5),     // ISO: 1 = Monday … 7 = Sunday
    val start: String = "devotional",              // devotional | liked | playlist:<id> | song | none
    val startSong: Song? = null,                   // for start = "song": the one you picked
    val briefing: Boolean = true,
    val music: Boolean = true,
    val fadeIn: Boolean = true,
)

class RoutineStore(private val context: Context) {
    private val file = File(context.filesDir, "routine.json")
    private val _routine = MutableStateFlow(load())
    val routine: StateFlow<Routine> = _routine.asStateFlow()

    private fun load(): Routine = runCatching {
        if (file.exists()) NaadaJson.decodeFromString(Routine.serializer(), file.readText()) else Routine()
    }.getOrElse { Routine() }

    fun save(r: Routine) {
        _routine.value = r
        runCatching { file.writeText(NaadaJson.encodeToString(Routine.serializer(), r)) }
        AlarmScheduler.schedule(context, r)
    }
}

object AlarmScheduler {
    private const val REQ_ALARM = 4101
    private const val REQ_SNOOZE = 4102
    const val ACTION_ALARM = "com.adabala.naada.ALARM"
    const val CHANNEL = "naada_alarm"
    const val NOTIF_ID = 4100

    fun canSchedule(context: Context): Boolean {
        val am = context.getSystemService(AlarmManager::class.java)
        return Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
    }

    fun nextTrigger(r: Routine, now: LocalDateTime = LocalDateTime.now()): LocalDateTime? {
        if (!r.enabled || r.days.isEmpty()) return null
        for (d in 0..7) {
            val day = now.toLocalDate().plusDays(d.toLong())
            val at = day.atTime(r.hour, r.minute)
            if (at.isAfter(now) && day.dayOfWeek.value in r.days) return at
        }
        return null
    }

    private fun operation(context: Context, snooze: Boolean): PendingIntent =
        PendingIntent.getBroadcast(
            context, if (snooze) REQ_SNOOZE else REQ_ALARM,
            Intent(context, AlarmReceiver::class.java).setAction(ACTION_ALARM).putExtra("snooze", snooze),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun showIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(context, 4103, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    fun schedule(context: Context, r: Routine) {
        val am = context.getSystemService(AlarmManager::class.java)
        am.cancel(operation(context, false))
        val at = nextTrigger(r) ?: return
        if (!canSchedule(context)) return
        val ms = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        am.setAlarmClock(AlarmManager.AlarmClockInfo(ms, showIntent(context)), operation(context, false))
    }

    fun snooze(context: Context, minutes: Int = 10) {
        val am = context.getSystemService(AlarmManager::class.java)
        if (!canSchedule(context)) return
        val ms = System.currentTimeMillis() + minutes * 60_000L
        am.setAlarmClock(AlarmManager.AlarmClockInfo(ms, showIntent(context)), operation(context, true))
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Wake-up routine", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Your morning alarm"
                    setSound(null, null)       // the music is the alarm
                }
            )
        }
    }
}

/** Fires at alarm time: shows the alarm screen and starts the routine. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as NaadaApp
        val pending = goAsync()
        AlarmScheduler.ensureChannel(context)
        val full = PendingIntent.getActivity(
            context, 4104, Intent(context, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(context, AlarmScheduler.CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_naada)
            .setContentTitle("Good morning")
            .setContentText("Your Naada wake-up routine is playing")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setFullScreenIntent(full, true)
            .setContentIntent(full)
            .setAutoCancel(true)
            // Stop / snooze straight from the notification when the phone was already unlocked.
            .addAction(0, "Stop", AlarmActionReceiver.intent(context, AlarmActionReceiver.STOP))
            .addAction(0, "Snooze 10 min", AlarmActionReceiver.intent(context, AlarmActionReceiver.SNOOZE))
            .build()
        runCatching { context.getSystemService(NotificationManager::class.java).notify(AlarmScheduler.NOTIF_ID, n) }
        app.graph.scope.launch {
            try {
                RoutineRunner.start(app)
            } finally {
                // Book the next one (a snooze doesn't change the schedule).
                AlarmScheduler.schedule(context, app.graph.routine.routine.value)
                pending.finish()
            }
        }
    }
}

/** Stop and Snooze buttons on the wake-up notification. */
class AlarmActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val g = (context.applicationContext as NaadaApp).graph
        g.player.pause()
        g.player.alarmAudio.value = false
        if (intent.action == SNOOZE) AlarmScheduler.snooze(context, 10)
        runCatching { context.getSystemService(NotificationManager::class.java).cancel(AlarmScheduler.NOTIF_ID) }
    }
    companion object {
        const val STOP = "naada.alarm.STOP"
        const val SNOOZE = "naada.alarm.SNOOZE"
        fun intent(context: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
            context, action.hashCode(), Intent(context, AlarmActionReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}

/** Alarms are cleared on reboot; book the next one again. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as NaadaApp
        AlarmScheduler.schedule(context, app.graph.routine.routine.value)
    }
}

/** Builds and plays the routine: devotional/playlist → briefing → music. */
object RoutineRunner {
    /** What the last run did, step by step — shown on the wake-up screen if it gets stuck. */
    val log = kotlinx.coroutines.flow.MutableStateFlow<List<String>>(emptyList())
    private fun note(s: String) {
        val t = java.time.LocalTime.now().withNano(0)
        log.value = (log.value + "$t $s").takeLast(14)
        android.util.Log.i("NaadaRoutine", s)
    }
    @Volatile private var running = false

    suspend fun start(app: NaadaApp, from: String = "alarm") {
        if (running) { note("already starting ($from)"); return }
        running = true
        try { run(app, from) } catch (e: Throwable) {
            note("FAILED: ${e.javaClass.simpleName}: ${e.message?.take(120)}")
        } finally { running = false }
    }

    private suspend fun run(app: NaadaApp, from: String) {
        val g = app.graph
        val r = g.routine.routine.value
        note("start from $from · opening=${r.start}${r.startSong?.let { " (" + it.title + ")" } ?: ""}")
        g.player.connect()
        if (!g.player.awaitReady(15_000)) { note("player didn't connect in 15 s"); return }
        note("player connected")
        // 1) Get sound going within seconds: play the opening right away.
        //    (Before, the whole queue — including the news briefing — was built first,
        //    which could take long enough that nothing played at all.)
        val opening: List<Song> = when {
            r.start == "devotional" -> kotlinx.coroutines.withTimeoutOrNull(8_000) {
                runCatching { g.api.searchSongs("Venkateswara Suprabhatam").songs.take(1) }.getOrNull()
            }.orEmpty()
            r.start == "liked" -> g.library.library.value.likes.shuffled().take(5)
            r.start == "song" -> listOfNotNull(r.startSong)
            r.start.startsWith("playlist:") -> g.library.playlist(r.start.removePrefix("playlist:"))?.songs?.shuffled()?.take(5).orEmpty()
            else -> emptyList()
        }
        val music = if (r.music) g.library.recentSongs(25).shuffled() else emptyList()
        // No internet at wake-up? Fall back to songs saved on the phone.
        val offline = g.playback.downloads.value.keys
        val first = opening.ifEmpty { music.take(1) }
            .ifEmpty { g.library.library.value.likes.filter { it.id in offline }.shuffled().take(10) }
            .ifEmpty { g.library.library.value.likes.shuffled().take(5) }
        if (first.isEmpty()) { note("nothing to play: no opening, recent or liked songs"); return }
        g.player.alarmAudio.value = true
        if (r.fadeIn) g.player.fadeIn(30) else g.player.setVolume(1f)
        g.player.play(first, 0)
        note("play: ${first.first().title} (+${first.size - 1})")
        // Confirm it really took.
        kotlinx.coroutines.delay(1500)
        val ui = g.player.ui.value
        note("now: song=${ui.song?.title ?: "none"} playing=${ui.isPlaying} buffering=${ui.buffering} error=${ui.error ?: "none"}")

        // 2) Then add the news briefing and your music behind it, without holding up the alarm.
        val news: List<Song> = if (!r.briefing) emptyList() else kotlinx.coroutines.withTimeoutOrNull(25_000) {
            runCatching { g.buildBriefing().items }.getOrNull()
        }.orEmpty()
        val rest = (news + music).filter { s -> first.none { it.id == s.id } }.distinctBy { it.id }
        if (rest.isNotEmpty()) g.player.addToQueue(rest)
    }
}

/** Helper for the UI: the next alarm as a friendly string. */
fun describeNext(r: Routine): String {
    val at = AlarmScheduler.nextTrigger(r) ?: return "Off"
    val today = LocalDateTime.now().toLocalDate()
    val day = when (at.toLocalDate()) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        else -> at.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault())
    }
    return "$day at %d:%02d %s".format(if (at.hour % 12 == 0) 12 else at.hour % 12, at.minute, if (at.hour < 12) "AM" else "PM")
}
