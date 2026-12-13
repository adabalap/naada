package com.adabala.naada.playback

import android.content.Context
import com.adabala.naada.data.NaadaJson
import com.adabala.naada.data.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import java.io.File

/** Where you are in one episode. */
@Serializable
data class EpisodeProgress(
    val song: Song,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val finished: Boolean = false,
    val updatedAt: Long = 0,
) {
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val remainingMs: Long get() = (durationMs - positionMs).coerceAtLeast(0)
}

@Serializable
data class PodcastPrefs(
    val speed: Float = 1f,            // podcasts only; music always plays at 1×
    val autoNext: Boolean = false,    // opt-in: carry on to the next episode
    val briefing: Map<String, List<String>> = emptyMap(),   // profile → chosen news sources, in order
    val briefingThenMusic: Boolean = true,
    /** profile → the briefing's running order: bulletins, topics, earthquakes. */
    val lineup: Map<String, List<BriefSegment>> = emptyMap(),
    /** profile → language codes to skip (te, hi, ta, en). */
    val mutedLangs: Map<String, List<String>> = emptyMap(),
    /** "topic:<q>" / "quakes" → when you last heard it (epoch seconds), so only new items play. */
    val heard: Map<String, Long> = emptyMap(),
    val quakeAlerts: Boolean = false,
    val quakeMin: Double = 6.0,
    val quakeNear: String = "India, Nepal, Pakistan, Bangladesh, Myanmar, Sri Lanka",
)

/** One item in the briefing's running order. kind: source | topic | quakes */
@Serializable
data class BriefSegment(
    val kind: String,
    val id: String,
    val label: String = "",
    val lang: String = "",
    val muted: Boolean = false,
) {
    val key: String get() = "$kind:$id"
    /** Language for "mute Tamil" etc. Older saved sources have none, so read it off the id. */
    val language: String get() = lang.ifBlank {
        when {
            kind != "source" -> "en"
            id.endsWith("-te") -> "te"; id.endsWith("-ta") -> "ta"
            id.endsWith("-hi") || "hindi" in id || "aajtak" in id -> "hi"
            else -> "en"
        }
    }
}

@Serializable
private data class PodcastState(
    val episodes: Map<String, EpisodeProgress> = emptyMap(),
    val prefs: PodcastPrefs = PodcastPrefs(),
)

/**
 * Per-episode resume positions and podcast preferences, kept on this phone.
 * Written by the playback service (so it works with the app closed) and read
 * by the UI.
 */
class PodcastProgress(context: Context) {
    private val file = File(context.filesDir, "podcasts.json")
    private val lock = Any()
    private var state = load()

    private val _episodes = MutableStateFlow(state.episodes)
    val episodes: StateFlow<Map<String, EpisodeProgress>> = _episodes.asStateFlow()
    private val _prefs = MutableStateFlow(state.prefs)
    val prefs: StateFlow<PodcastPrefs> = _prefs.asStateFlow()

    private fun load(): PodcastState = runCatching {
        if (file.exists()) NaadaJson.decodeFromString(PodcastState.serializer(), file.readText()) else PodcastState()
    }.getOrElse { PodcastState() }

    private fun save() {
        runCatching {
            val tmp = File(file.parentFile, "podcasts.json.tmp")
            tmp.writeText(NaadaJson.encodeToString(PodcastState.serializer(), state))
            tmp.renameTo(file)
        }
    }

    private fun edit(f: (PodcastState) -> PodcastState) = synchronized(lock) {
        state = f(state)
        // Keep the 300 most recent episodes.
        if (state.episodes.size > 300) {
            state = state.copy(episodes = state.episodes.values.sortedByDescending { it.updatedAt }
                .take(300).associateBy { it.song.id })
        }
        save()
        _episodes.value = state.episodes
        _prefs.value = state.prefs
    }

    fun get(id: String): EpisodeProgress? = _episodes.value[id]

    /** Where to start this episode: the saved spot, or 0 if finished/never played. */
    fun resumePosition(id: String): Long {
        val p = get(id) ?: return 0
        return if (p.finished || p.positionMs < 5_000) 0 else (p.positionMs - 3_000).coerceAtLeast(0)  // a little context
    }

    fun update(song: Song, positionMs: Long, durationMs: Long) {
        if (!song.isPodcast || durationMs <= 0) return
        // Within the last 30 s (or 98%) counts as finished.
        val finished = positionMs >= durationMs - 30_000 || positionMs >= durationMs * 0.98
        edit { s ->
            s.copy(episodes = s.episodes + (song.id to EpisodeProgress(
                song.forStorage(), positionMs.coerceAtLeast(0), durationMs, finished, System.currentTimeMillis()
            )))
        }
    }

    fun markFinished(song: Song, finished: Boolean) = edit { s ->
        val cur = s.episodes[song.id]
        val dur = cur?.durationMs ?: song.duration * 1000L
        s.copy(episodes = s.episodes + (song.id to EpisodeProgress(
            song.forStorage(), if (finished) dur else 0, dur, finished, System.currentTimeMillis()
        )))
    }

    /** Episodes you've started but not finished, most recent first. */
    fun inProgress(): List<EpisodeProgress> =
        _episodes.value.values.filter { !it.finished && it.positionMs > 5_000 && !it.song.id.startsWith("pod:tts:") }.sortedByDescending { it.updatedAt }

    fun setSpeed(speed: Float) = edit { it.copy(prefs = it.prefs.copy(speed = speed.coerceIn(0.75f, 2f))) }
    fun setBriefing(profileKey: String, ids: List<String>) =
        edit { it.copy(prefs = it.prefs.copy(briefing = it.prefs.briefing + (profileKey to ids))) }
    fun setBriefingThenMusic(on: Boolean) = edit { it.copy(prefs = it.prefs.copy(briefingThenMusic = on)) }

    fun setAutoNext(on: Boolean) = edit { it.copy(prefs = it.prefs.copy(autoNext = on)) }

    /** The running order for a profile (migrating an older list of source ids). */
    fun lineup(profileKey: String): List<BriefSegment> {
        val p = prefs.value
        return p.lineup[profileKey] ?: p.briefing[profileKey].orEmpty().map { BriefSegment("source", it) }
    }
    fun setLineup(profileKey: String, segs: List<BriefSegment>) = edit {
        it.copy(prefs = it.prefs.copy(
            lineup = it.prefs.lineup + (profileKey to segs),
            briefing = it.prefs.briefing + (profileKey to segs.filter { s -> s.kind == "source" }.map { s -> s.id }),
        ))
    }
    fun setMutedLangs(profileKey: String, langs: List<String>) =
        edit { it.copy(prefs = it.prefs.copy(mutedLangs = it.prefs.mutedLangs + (profileKey to langs))) }
    fun markHeard(keys: Collection<String>, at: Long = System.currentTimeMillis() / 1000) =
        edit { it.copy(prefs = it.prefs.copy(heard = it.prefs.heard + keys.associateWith { at })) }
    fun setQuakeAlerts(on: Boolean, min: Double? = null, near: String? = null) = edit {
        it.copy(prefs = it.prefs.copy(quakeAlerts = on, quakeMin = min ?: it.prefs.quakeMin, quakeNear = near ?: it.prefs.quakeNear))
    }
}
