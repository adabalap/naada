package com.adabala.naada.data

import android.content.Context
import android.net.ConnectivityManager
import com.adabala.naada.AppGraph
import com.adabala.naada.data.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Smart downloads: keeps your liked songs, this week's Naada Top 50 and your
 * daily mixes saved on the phone — only on Wi-Fi, and within the space you
 * allow. Songs it added and that have dropped off those lists are removed
 * again; songs you downloaded yourself are never touched.
 */
class SmartDownloads(private val context: Context, private val graph: AppGraph) {
    private val prefs = context.getSharedPreferences("smart_downloads", Context.MODE_PRIVATE)
    private val _status = MutableStateFlow(prefs.getString("status", "") ?: "")
    val status: StateFlow<String> = _status.asStateFlow()

    private fun onWifi(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        return cm.activeNetwork != null && !cm.isActiveNetworkMetered
    }

    private fun setStatus(s: String) { _status.value = s; prefs.edit().putString("status", s).apply() }

    fun run(force: Boolean = false) {
        val s = graph.settings.state.value
        if (!s.smartDownloads) return
        if (!force && System.currentTimeMillis() - prefs.getLong("last", 0) < 6 * 3_600_000L) return
        graph.scope.launch {
            if (!onWifi()) { setStatus("Waiting for Wi-Fi"); return@launch }
            val lang = graph.currentLang()
            val top = runCatching { graph.api.hits(lang).items.map { it.song } }.getOrDefault(emptyList())
                .ifEmpty { runCatching { graph.api.charts(lang).songs }.getOrDefault(emptyList()) }
            runCatching { graph.mixes.refresh(graph.profiles.state.value.active ?: "", lang) }
            val mixes = graph.mixes.mixes.value.flatMap { it.songs }
            val budget = (s.smartLimitGb * 1024L / AVG_MB).toInt()
            val wanted = (graph.library.library.value.likes + top + mixes)
                .filter { !it.isPodcast }.distinctBy { it.id }.take(budget)
            val wantedIds = wanted.map { it.id }.toSet()
            val have = graph.playback.downloads.value
            val mine = prefs.getStringSet("ids", emptySet()).orEmpty()

            // Failed earlier (no signal, expired link)? Try again.
            val add = wanted.filter { have[it.id]?.let { d -> !d.done && !d.active } ?: true }
            if (add.isNotEmpty()) graph.player.download(add)
            val drop = mine.filter { it !in wantedIds }
            drop.forEach { graph.player.removeDownload(it) }
            val kept = (mine.filter { it in wantedIds } + add.map { it.id }).toSet()
            prefs.edit().putStringSet("ids", kept).putLong("last", System.currentTimeMillis()).apply()
            setStatus("${kept.size} songs kept ready" + if (add.isNotEmpty()) " · ${add.size} downloading" else "")
        }
    }

    companion object { private const val AVG_MB = 8L }   // a 4-minute song at high quality
}
