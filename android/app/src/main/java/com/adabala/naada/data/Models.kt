package com.adabala.naada.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

val NaadaJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
    encodeDefaults = true
}

/** Same shape as norm() in app.py. `url` is a hint only; playback always resolves fresh. */
@Serializable
data class Song(
    val id: String,
    val title: String = "",
    val artist: String = "",
    @SerialName("artist_id") val artistId: String = "",
    val artists: List<ArtistRef> = emptyList(),
    val album: String = "",
    @SerialName("album_id") val albumId: String = "",
    val image: String = "",
    val duration: Int = 0,
    val url: String = "",
    val language: String = "",
    val year: String = "",
    @SerialName("has_lyrics") val hasLyrics: Boolean = false,
    @SerialName("lyrics_id") val lyricsId: String = "",
    val label: String = "",
    val explicit: Boolean = false,
    // Podcast episodes (ids start with "pod:") — see pod.py on the server.
    val kind: String = "",
    val published: Long = 0,
    val description: String = "",
    @SerialName("show_id") val showId: String = "",
    @SerialName("feed_id") val feedId: String = "",
    @SerialName("feed_url") val feedUrl: String = "",
    val playable: Boolean = true,
    val warning: String = "",
    // Daily briefing bulletins
    @SerialName("bitrate_kbps") val bitrateKbps: Int? = null,
    val quality: String = "",
    @SerialName("source_id") val sourceId: String = "",
    // Fresh singles
    val film: String = "",
    @SerialName("pre_release") val preRelease: Boolean = false,
    val released: String = "",
) {
    val isPodcast: Boolean get() = id.startsWith("pod:")

    /**
     * Library copies never carry an expiring Saavn stream URL. Podcast
     * enclosures don't expire, so episodes keep theirs (and stay playable
     * even if the server has forgotten the episode).
     */
    fun forStorage(): Song = if (isPodcast) copy(description = description.take(300)) else copy(url = "")
}

/** A podcast show from search, trending or a pasted feed. */
@Serializable
data class PodShow(
    val id: String = "",
    val title: String = "",
    val author: String = "",
    val image: String = "",
    val language: String = "",
    val description: String = "",
    @SerialName("episode_count") val episodeCount: Int = 0,
    val categories: List<String> = emptyList(),
    @SerialName("feed_id") val feedId: String = "",
    @SerialName("feed_url") val feedUrl: String = "",
    val source: String = "",
)

@Serializable
data class PodShows(
    val shows: List<PodShow> = emptyList(),
    val source: String = "",
    val error: String = "",
)

@Serializable
data class BriefingSource(
    val id: String = "",
    val name: String = "",
    val publisher: String = "",
    val scope: String = "",          // world | national | regional
    val lang: String = "",
    val cadence: String = "",
    val status: String = "",         // ok | stale | unavailable
    @SerialName("latest_at") val latestAt: Long = 0,
    @SerialName("age_hours") val ageHours: Double = 0.0,
    @SerialName("bitrate_kbps") val bitrateKbps: Int? = null,
    val quality: String = "",
    val reason: String = "",
)

@Serializable
data class BriefingSources(val sources: List<BriefingSource> = emptyList(), val defaults: List<String> = emptyList())

@Serializable data class BriefingSkip(val id: String = "", val name: String = "", val reason: String = "")

@Serializable
data class BriefingResponse(
    val items: List<Song> = emptyList(),
    val skipped: List<BriefingSkip> = emptyList(),
    @SerialName("total_seconds") val totalSeconds: Int = 0,
)

@Serializable
data class PodEpisodes(
    val show: PodShow? = null,
    val episodes: List<Song> = emptyList(),
    val unplayable: Int = 0,
)

@Serializable
data class Album(
    val id: String = "",
    val title: String = "",
    val artist: String = "",
    val image: String = "",
    val year: String = "",
    val language: String = "",
    val songs: List<Song> = emptyList(),
)

@Serializable
data class Artist(
    val id: String = "",
    val name: String = "",
    val image: String = "",
    val role: String = "",
    val songs: List<Song> = emptyList(),
    val albums: List<Album> = emptyList(),
)

@Serializable
data class PlaylistRef(
    val id: String = "",
    val title: String = "",
    val image: String = "",
    val count: String = "",
    val songs: List<Song> = emptyList(),
)

@Serializable
data class HomeShelves(
    val trending: List<Song> = emptyList(),
    @SerialName("new_albums") val newAlbums: List<Album> = emptyList(),
    val playlists: List<PlaylistRef> = emptyList(),
)

@Serializable data class SongList(val songs: List<Song> = emptyList(), val title: String = "")
@Serializable data class AlbumList(val albums: List<Album> = emptyList())
@Serializable data class PlaylistList(val playlists: List<PlaylistRef> = emptyList())
@Serializable data class ArtistList(val artists: List<Artist> = emptyList())

@Serializable
data class Lyrics(
    val lyrics: String = "",
    val synced: String = "",
    val source: String = "",
    val copyright: String = "",
)

@Serializable data class AiText(val text: String = "", val error: String = "")
@Serializable data class TriviaCard(val question: String = "", val answer: String = "", val song: String = "")
@Serializable data class TriviaResponse(val cards: List<TriviaCard> = emptyList(), val error: String = "")

@Serializable
data class MoodResponse(
    val title: String = "",
    val description: String = "",
    val songs: List<Song> = emptyList(),
    val error: String = "",
)

@Serializable
data class StreamResponse(val id: String = "", val url: String = "")

@Serializable
data class ServerInfo(
    val app: String = "",
    @SerialName("api_version") val apiVersion: Int = 0,
    @SerialName("server_version") val serverVersion: String = "",
    @SerialName("ai_enabled") val aiEnabled: Boolean = false,
)

// ── Library ────────────────────────────────────────────────────────────────

@Serializable
data class UserPlaylist(
    val id: String,
    val name: String,
    @SerialName("updated_at") val updatedAt: Double = 0.0,
    val songs: List<Song> = emptyList(),
)

@Serializable
data class HistoryItem(
    val song: Song,
    @SerialName("played_at") val playedAt: Double,
)

/** A song placed in a folder; `from` is the playlist it was moved out of. */
@Serializable
data class FolderSong(val song: Song, val from: String? = null)

/** Groups playlists (by id) and loose songs. Deleting it puts everything back. */
@Serializable
data class Folder(
    val id: String,
    val name: String,
    @SerialName("playlist_ids") val playlistIds: List<String> = emptyList(),
    val songs: List<FolderSong> = emptyList(),
    @SerialName("updated_at") val updatedAt: Double = 0.0,
)

@Serializable
data class LibraryData(
    val rev: Long = 0,
    val likes: List<Song> = emptyList(),
    val playlists: List<UserPlaylist> = emptyList(),
    val history: List<HistoryItem> = emptyList(),
    val folders: List<Folder> = emptyList(),
    val follows: List<FollowedArtist> = emptyList(),
    val unchanged: Boolean = false,
)

@Serializable data class ArtistRef(val id: String = "", val name: String = "")
@Serializable data class FollowedArtist(val id: String = "", val name: String = "", val image: String = "")

@Serializable
data class FollowedReleases(
    val songs: List<Song> = emptyList(),
    val albums: List<FreshAlbum> = emptyList(),
    val building: Boolean = false,
)

// ── Family ──────────────────────────────────────────────────────────────────
@Serializable
data class FamilyNow(val song: Song, val at: Double = 0.0, val playing: Boolean = false)

@Serializable
data class FamilyPerson(
    val id: String,
    val name: String,
    val color: String = "",
    @SerialName("is_admin") val isAdmin: Boolean = false,
    val now: FamilyNow? = null,
    val me: Boolean = false,
)

@Serializable
data class FamilySong(
    val id: String,
    val title: String = "",
    val artist: String = "",
    val image: String = "",
    val album: String = "",
    val language: String = "",
    val duration: Int = 0,
    @SerialName("added_by") val addedBy: String = "",
) {
    fun toSong() = Song(id = id, title = title, artist = artist, image = image, album = album, language = language, duration = duration)
}

@Serializable
data class FamilyPlaylist(val songs: List<FamilySong> = emptyList(), val updated: Double = 0.0)

@Serializable
data class FamilyInfo(val people: List<FamilyPerson> = emptyList(), val playlist: FamilyPlaylist = FamilyPlaylist())

@Serializable
data class NowPlayingBody(val song: Song? = null, val playing: Boolean = false)

@Serializable
data class SongsBody(val songs: List<Song>)

// ── "What's this song?" ─────────────────────────────────────────────────────
@Serializable
data class IdentifyGuess(
    val title: String = "",
    val artist: String = "",
    @SerialName("film_or_album") val album: String = "",
    val language: String = "",
    val confidence: String = "",
    @SerialName("lyrics_heard") val lyricsHeard: String = "",
    @SerialName("lyrics_roman") val lyricsRoman: String = "",
    val engine: String = "",
)

@Serializable
data class IdentifyResult(val guess: IdentifyGuess? = null, val matches: List<Song> = emptyList(), val error: String = "")

@Serializable
data class SharedPlaylist(
    val id: String = "",
    val name: String = "",
    val songs: List<Song> = emptyList(),
)

@Serializable data class ShareResponse(val id: String = "", val url: String = "")

@Serializable data class RevResponse(val rev: Long = 0, val id: String = "")
@Serializable data class RepairArtResponse(val fixed: Int = 0, val checked: Int = 0)

/** A change made while offline (or not yet confirmed by the server). */
@Serializable
data class PendingOp(
    val kind: String,                 // like | unlike | pl_upsert | pl_delete | history
    val id: String = "",
    val song: Song? = null,
    val name: String? = null,
    val songs: List<Song>? = null,
    val items: List<HistoryItem>? = null,
)

@Serializable
data class LocalLibrary(
    val data: LibraryData = LibraryData(),
    val pending: List<PendingOp> = emptyList(),
)


// ── Updates, lyrics meaning, monthly recap ────────────────────────────────

@Serializable
data class AppRelease(
    @SerialName("version_name") val versionName: String = "",
    @SerialName("version_code") val versionCode: Int = 0,
    @SerialName("apk_url") val apkUrl: String = "",
    val size: Long = 0,
    val notes: String = "",
    val error: String = "",
)

@Serializable data class Meanings(val meanings: List<String> = emptyList(), val error: String = "")

@Serializable data class SongPlays(val song: Song, val plays: Int = 0)
@Serializable data class NamePlays(val name: String = "", val plays: Int = 0)
@Serializable data class LangPlays(val language: String = "", val plays: Int = 0)

@Serializable
data class MonthStats(
    val month: String = "",
    val plays: Int = 0,
    val minutes: Int = 0,
    @SerialName("unique_songs") val uniqueSongs: Int = 0,
    @SerialName("days_active") val daysActive: Int = 0,
    @SerialName("longest_streak") val longestStreak: Int = 0,
    @SerialName("busiest_hour") val busiestHour: Int? = null,
    @SerialName("top_songs") val topSongs: List<SongPlays> = emptyList(),
    @SerialName("top_artists") val topArtists: List<NamePlays> = emptyList(),
    val languages: List<LangPlays> = emptyList(),
)

// ── Listen together ─────────────────────────────────────────────────────────
@Serializable
data class ListenState(
    val queue: List<Song> = emptyList(),
    val index: Int = 0,
    @SerialName("position_ms") val positionMs: Long = 0,
    val playing: Boolean = true,
)

@Serializable data class ListenUser(val id: String = "", val name: String = "", val color: String = "")

@Serializable data class ListenSuggestion(val id: Long = 0, val by: String = "", val song: Song = Song(id = ""))

@Serializable
data class ListenSession(
    val code: String = "",
    val ended: Boolean = false,
    val host: ListenUser = ListenUser(),
    @SerialName("is_host") val isHost: Boolean = false,
    val state: ListenState = ListenState(),
    @SerialName("state_at") val stateAt: Double = 0.0,
    @SerialName("server_time") val serverTime: Double = 0.0,
    val listeners: List<ListenUser> = emptyList(),
    val url: String = "",
    val suggestions: List<ListenSuggestion> = emptyList(),
)

@Serializable
data class ListenUpdate(
    val queue: List<Song>,
    val index: Int,
    @SerialName("position_ms") val positionMs: Long,
    val playing: Boolean,
    @SerialName("handled_suggestions") val handledSuggestions: List<Long> = emptyList(),
)

@Serializable data class SuggestBody(val song: Song)


// ── Naada Hits: combined language charts + fresh singles ───────────────────
@Serializable data class HitYoutube(val prev: Int? = null, val weeks: Int? = null, val views: Long? = null)

@Serializable
data class HitItem(
    val song: Song = Song(id = ""),
    val rank: Int = 0,
    val ranks: Map<String, Int> = emptyMap(),
    val score: Double = 0.0,
    val last: Int? = null,
    /** Places climbed since a week ago, or "new". */
    val movement: kotlinx.serialization.json.JsonElement? = null,
    @SerialName("days_on_chart") val daysOnChart: Int = 0,
    val youtube: HitYoutube? = null,
) {
    val isNew: Boolean get() = (movement as? kotlinx.serialization.json.JsonPrimitive)?.content == "new"
    val moved: Int? get() = (movement as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
}

@Serializable data class HitMiss(val title: String = "", val artist: String = "", val source: String = "", val rank: Int = 0)
@Serializable data class HitSource(val id: String = "", val name: String = "", val entries: Int = 0, val ok: Boolean = true)

@Serializable
data class HitsChart(
    val lang: String = "",
    val title: String = "",
    @SerialName("updated_at") val updatedAt: Double = 0.0,
    val building: Boolean = false,
    val message: String = "",
    val sources: List<HitSource> = emptyList(),
    val items: List<HitItem> = emptyList(),
    val rising: List<HitItem> = emptyList(),
    @SerialName("not_on_saavn") val notOnSaavn: List<HitMiss> = emptyList(),
    @SerialName("match_rate") val matchRate: Double? = null,
)

@Serializable data class FreshAlbum(val id: String = "", val title: String = "", val songs: Int = 0,
                                    val image: String = "", val artist: String = "", val released: String = "")

@Serializable
data class FreshReleases(
    val lang: String = "",
    val singles: List<Song> = emptyList(),
    val albums: List<FreshAlbum> = emptyList(),
    val coming: List<HitMiss> = emptyList(),
)
