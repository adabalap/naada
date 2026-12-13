package com.adabala.naada.playback

import com.adabala.naada.data.NaadaApi
import com.adabala.naada.data.Song

/**
 * Builds the briefing in your running order. Muted items and muted
 * languages are skipped; sources with nothing fresh today are reported.
 */
class BriefingBuilder(
    private val api: NaadaApi,
    private val podcasts: PodcastProgress,
) {
    data class Result(val items: List<Song>, val skipped: List<String>)

    suspend fun build(profileKey: String, defaults: suspend () -> List<String>): Result {
        var lineup = podcasts.lineup(profileKey)
        if (lineup.isEmpty()) {
            lineup = defaults().map { BriefSegment("source", it) }
            if (lineup.isNotEmpty()) podcasts.setLineup(profileKey, lineup)
        }
        val muted = podcasts.prefs.value.mutedLangs[profileKey].orEmpty().toSet()
        val ids = lineup.filter { !it.muted && it.language !in muted }.map { it.id }
        if (ids.isEmpty()) return Result(emptyList(), emptyList())
        val r = api.briefing(ids)
        val byId = r.items.filter { it.playable }.associateBy { it.sourceId }
        return Result(ids.mapNotNull { byId[it]?.copy(kind = "briefing") }, r.skipped.map { it.name })
    }
}
