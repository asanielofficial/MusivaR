package com.varispeed.player.ytdl

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.util.UnstableApi
import com.varispeed.player.app
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URLEncoder

enum class OnlineSection(val label: String, val fragment: String) {
    Songs("Songs", "songs"),
    Albums("Albums", "albums"),
    Playlists("Playlists", "playlists"),
    Videos("Videos", "videos"),
}

/** An opened album or playlist. */
class OnlineDetail(val title: String, val url: String, val isAlbum: Boolean) {
    var entries by mutableStateOf<List<LookupEntry>>(emptyList())
    var loading by mutableStateOf(true)
    var error by mutableStateOf<String?>(null)
}

fun isCollection(url: String) = url.contains("/browse/") || url.contains("list=") || url.contains("/playlist") || url.contains("/album/") || url.contains("/sets/")

/** Which result kinds each site's search offers. */
fun sectionsOf(site: SearchSource): List<OnlineSection> = when (site) {
    SearchSource.YouTubeMusic -> listOf(OnlineSection.Songs, OnlineSection.Albums, OnlineSection.Playlists, OnlineSection.Videos)
    SearchSource.YouTube -> listOf(OnlineSection.Songs, OnlineSection.Playlists)
    SearchSource.SoundCloud -> listOf(OnlineSection.Songs)
    SearchSource.Bandcamp -> listOf(OnlineSection.Songs, OnlineSection.Albums)
}

/** State and actions of the Search tab: search YouTube Music, stream, save to the library, download. */
@UnstableApi
class OnlineSearch(private val ctx: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val app get() = ctx.app

    var query by mutableStateOf("")
    var section by mutableStateOf(OnlineSection.Songs)
    var site by mutableStateOf(SearchSource.entries.getOrElse(app.prefs.getInt("online_site", SearchSource.YouTubeMusic.ordinal)) { SearchSource.YouTubeMusic })
        private set

    fun pickSite(s: SearchSource) {
        if (s == site) return
        site = s
        app.prefs.edit().putInt("online_site", s.ordinal).apply()
        if (section !in sectionsOf(s)) section = OnlineSection.Songs
        showSaved = false; showImport = false
        results = emptyList(); error = null; searched = ""
        if (query.isNotBlank()) search()
    }
    var showSaved by mutableStateOf(false)
    var showImport by mutableStateOf(false)
    var savedGroup by mutableStateOf("")
    var results by mutableStateOf<List<LookupEntry>>(emptyList())
    var searched by mutableStateOf("") // the query + section the results belong to
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var limit by mutableIntStateOf(25)
    var detail by mutableStateOf<OnlineDetail?>(null)
    private var searchJob: Job? = null

    /** Latest searches, newest first, kept across restarts. */
    var recents by mutableStateOf(
        app.prefs.getString("online_recent", "").orEmpty().split('\n').filter { it.isNotBlank() },
    )
        private set

    private fun remember(q: String) {
        recents = (listOf(q) + recents.filter { !it.equals(q, true) }).take(12)
        app.prefs.edit().putString("online_recent", recents.joinToString("\n")).apply()
    }

    fun clearRecents() {
        recents = emptyList()
        app.prefs.edit().remove("online_recent").apply()
    }

    fun searchFor(q: String) { query = q; search() }

    /** Saved songs: play them in order or shuffled, or download the ones that are still streaming only. */
    fun playSavedShuffled(list: List<OnlineTrack>) {
        if (list.isEmpty()) return
        app.player.shuffleModeEnabled = true
        play(list, list.indices.random())
    }

    fun downloadMissing(list: List<OnlineTrack>) = downloadTracks(list.filter { it.localPath == null })

    private fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()

    fun search(more: Boolean = false) {
        val q = query.trim()
        if (q.isEmpty()) return
        if (more) limit = (limit * 2).coerceAtMost(200) else limit = 25
        showSaved = false
        detail = null
        error = null
        loading = true
        if (!more) remember(q)
        searchJob?.cancel()
        val sec = section
        val lim = limit
        val st = site
        searchJob = scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val enc = URLEncoder.encode(q, "UTF-8")
                    when (st) {
                        SearchSource.YouTubeMusic -> Ytdl.lookup(ctx, "https://music.youtube.com/search?q=$enc#${sec.fragment}", SearchSource.YouTube, lim)
                        SearchSource.YouTube ->
                            if (sec == OnlineSection.Playlists) Ytdl.lookup(ctx, "https://www.youtube.com/results?search_query=$enc&sp=EgIQAw%3D%3D", SearchSource.YouTube, lim)
                            else Ytdl.lookup(ctx, q, SearchSource.YouTube, lim)
                        SearchSource.SoundCloud -> Ytdl.lookup(ctx, q, SearchSource.SoundCloud, lim)
                        SearchSource.Bandcamp -> Ytdl.lookup(ctx, q, SearchSource.Bandcamp, lim, bandcampKind = if (sec == OnlineSection.Albums) "a" else "t")
                    }
                }
            }
            loading = false
            r.onSuccess { results = it.entries; searched = "$q|${st.name}|${sec.name}"; if (it.entries.isEmpty()) error = "Nothing found." }
                .onFailure { error = Ytdl.explain(it).lines().lastOrNull().orEmpty().ifBlank { "Search failed" } }
        }
    }

    fun open(e: LookupEntry) {
        val d = OnlineDetail(e.title, e.url, isAlbumUrl(e.url) || section == OnlineSection.Albums)
        detail = d
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Ytdl.lookup(ctx, e.url, SearchSource.YouTube, 1000) } }
            d.loading = false
            r.onSuccess { d.entries = it.entries; if (it.entries.isEmpty()) d.error = "Empty." }
                .onFailure { d.error = Ytdl.explain(it).lines().lastOrNull().orEmpty().ifBlank { "Couldn't open this" } }
        }
    }

    fun closeDetail() { detail = null }

    private fun isAlbumUrl(u: String) = u.contains("/browse/") || u.contains("/album/")

    private fun trackOf(e: LookupEntry, album: String = "", no: Int = 0): OnlineTrack? {
        val id = Stream.idOf(e.url) ?: return null
        if (e.thumb.isNotBlank() && id.startsWith("http")) Stream.thumbs[id] = e.thumb
        return OnlineTrack(id, e.title, e.uploader.removeSuffix(" - Topic").trim(), album, e.durationSec, "", "", no)
    }

    private fun tracksOf(entries: List<LookupEntry>, album: String): List<OnlineTrack> =
        entries.mapIndexedNotNull { i, e -> trackOf(e, album, if (album.isNotEmpty()) i + 1 else 0) }

    /** Entries of a collection result (album or playlist), fetched when needed. */
    private suspend fun expand(e: LookupEntry): Pair<List<LookupEntry>, String> {
        detail?.takeIf { it.url == e.url && !it.loading && it.entries.isNotEmpty() }?.let { return it.entries to (if (it.isAlbum) it.title else "") }
        val l = withContext(Dispatchers.IO) { Ytdl.lookup(ctx, e.url, SearchSource.YouTube, 1000) }
        return l.entries to (if (isAlbumUrl(e.url) || section == OnlineSection.Albums) e.title else "")
    }

    private fun play(tracks: List<OnlineTrack>, start: Int) {
        if (tracks.isEmpty()) return
        scope.launch {
            toast("Starting…")
            // The first song is looked up now so the player shows its real artist and art; the rest fill in as they are saved or played.
            val first = tracks[start.coerceIn(0, tracks.size - 1)]
            val full = withContext(Dispatchers.IO) { runCatching { Stream.resolve(ctx, first.id).track }.getOrNull() }
            val merged = tracks.toMutableList()
            if (full != null) merged[start.coerceIn(0, tracks.size - 1)] = first.copy(
                title = full.title.ifBlank { first.title }, artist = full.artist.ifBlank { first.artist },
                album = first.album.ifBlank { full.album }, thumb = full.thumb, year = full.year,
            ) else toast("Couldn't reach this song; trying anyway")
            val items = merged.map { t -> (app.onlineLibrary.find(t.id)?.takeIf { it.localPath != null } ?: t).toMediaItem() }
            app.startPlayback(items, start)
        }
    }

    fun playEntry(list: List<LookupEntry>, index: Int) {
        val tracks = list.mapNotNull { trackOf(it) }
        val id = list.getOrNull(index)?.let { Stream.idOf(it.url) }
        val at = tracks.indexOfFirst { it.id == id }
        if (at >= 0) play(tracks, at)
    }

    fun playCollection(e: LookupEntry) {
        scope.launch {
            runCatching { expand(e) }.onSuccess { (entries, album) -> play(tracksOf(entries, album), 0) }.onFailure { toast("Couldn't open this") }
        }
    }

    private fun queue(t: OnlineTrack, next: Boolean) {
        val p = app.player
        val item = (app.onlineLibrary.find(t.id)?.takeIf { it.localPath != null } ?: t).toMediaItem()
        val empty = p.mediaItemCount == 0
        com.varispeed.player.playback.QueueOps.insert(p, listOf(item), next)
        if (!empty) toast(if (next) "Plays next" else "Added to queue")
    }

    fun queueEntry(e: LookupEntry, next: Boolean) { trackOf(e)?.let { queue(it, next) } }

    fun queueSaved(t: OnlineTrack, next: Boolean) = queue(t, next)

    /** Several songs at once, keeping their order. */
    fun queueTracks(list: List<OnlineTrack>, next: Boolean) {
        if (list.isEmpty()) return
        val p = app.player
        val empty = p.mediaItemCount == 0
        val items = list.map { t -> (app.onlineLibrary.find(t.id)?.takeIf { it.localPath != null } ?: t).toMediaItem() }
        com.varispeed.player.playback.QueueOps.insert(p, items, next)
        if (!empty) toast(if (next) "${list.size} play next" else "Added ${list.size} to queue")
    }

    fun queueEntries(entries: List<LookupEntry>, next: Boolean) = queueTracks(entries.mapNotNull { trackOf(it) }, next)

    fun downloadSavedMany(list: List<OnlineTrack>) = downloadTracks(list)

    fun tracksOfEntries(entries: List<LookupEntry>): List<OnlineTrack> = entries.mapNotNull { trackOf(it) }

    fun playSaved(list: List<OnlineTrack>, index: Int) = play(list, index)

    fun addEntry(e: LookupEntry) {
        val t = trackOf(e) ?: return
        if (app.onlineLibrary.add(listOf(t)) > 0) toast("Added to library")
        scope.launch { withContext(Dispatchers.IO) { runCatching { Stream.resolve(ctx, t.id) } } } // fills in artist, album and cover
    }

    fun addMany(entries: List<LookupEntry>, album: String) {
        val n = app.onlineLibrary.add(tracksOf(entries, album))
        toast(if (n > 0) "Added $n song${if (n == 1) "" else "s"} to library" else "Already in library")
    }

    fun addCollection(e: LookupEntry) {
        scope.launch {
            runCatching { expand(e) }.onSuccess { (entries, album) -> addMany(entries, album) }.onFailure { toast("Couldn't open this") }
        }
    }

    private fun downloadTracks(tracks: List<OnlineTrack>) {
        if (tracks.isEmpty()) return
        app.onlineLibrary.add(tracks)
        app.downloads.enqueueOnline(tracks.map { app.onlineLibrary.find(it.id) ?: it })
        toast("Queued ${tracks.size} download${if (tracks.size == 1) "" else "s"}")
    }

    fun downloadEntry(e: LookupEntry) { trackOf(e)?.let { downloadTracks(listOf(it)) } }

    fun downloadMany(entries: List<LookupEntry>, album: String) = downloadTracks(tracksOf(entries, album))

    fun downloadCollection(e: LookupEntry) {
        scope.launch {
            runCatching { expand(e) }.onSuccess { (entries, album) -> downloadMany(entries, album) }.onFailure { toast("Couldn't open this") }
        }
    }

    fun downloadSaved(t: OnlineTrack) = downloadTracks(listOf(t))
}
