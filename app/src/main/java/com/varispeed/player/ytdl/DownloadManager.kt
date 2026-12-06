package com.varispeed.player.ytdl

import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.varispeed.player.data.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.varispeed.player.app
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class DlStatus { Queued, Running, Paused, Done, Failed, Cancelled }

class DlJob(val id: Long, val url: String, val title: String, val album: String?, val trackNo: Int?, val sp: SpTrack? = null) {
    /** The YouTube address a Spotify track was matched to. */
    var resolved: String? = null
    var status by mutableStateOf(DlStatus.Queued)
    var progress by mutableFloatStateOf(0f)
    var detail by mutableStateOf("")
    var savedTo by mutableStateOf<String?>(null)
}

/**
 * Download queue. One item at a time (yt-dlp and ffmpeg are heavy). The UI observes the state fields; a foreground
 * service keeps the process alive and shows a notification while anything is queued or running.
 */
class DownloadManager(private val context: Context, private val settings: AppSettings) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val main = Handler(Looper.getMainLooper())
    private var nextId = 1L
    private var worker: Job? = null

    val jobs = mutableStateListOf<DlJob>()

    var lookup by mutableStateOf<Lookup?>(null)
        private set
    var lookingUp by mutableStateOf(false)
        private set
    var lookupError by mutableStateOf<String?>(null)
        private set

    /** A link shared into the app from another app; the downloads screen picks it up. */
    var pendingUrl by mutableStateOf<String?>(null)

    /** Bumped after each saved file so the library can rescan. */
    var libraryVersion by mutableIntStateOf(0)
        private set

    var updateMessage by mutableStateOf<String?>(null)
        private set
    var updating by mutableStateOf(false)
        private set

    val activeCount: Int get() = jobs.count { it.status == DlStatus.Queued || it.status == DlStatus.Running }

    private val queueFile = File(context.filesDir, "dl_queue.json")
    private val io = java.util.concurrent.Executors.newSingleThreadExecutor()

    /** Writes the queue to disk so it survives the app being closed. Cheap enough to call after every change. */
    private fun save() {
        val arr = JSONArray()
        val finished = jobs.filter { it.status == DlStatus.Done }
        val dropDone = finished.take((finished.size - 30).coerceAtLeast(0)).toSet()
        for (j in jobs) {
            if (j.status == DlStatus.Cancelled || j in dropDone) continue
            arr.put(
                JSONObject().put("id", j.id).put("url", j.url).put("title", j.title)
                    .put("album", j.album ?: JSONObject.NULL).put("track", j.trackNo ?: JSONObject.NULL)
                    .put("status", j.status.name).put("resolved", j.resolved ?: JSONObject.NULL)
                    .put("detail", if (j.status == DlStatus.Done || j.status == DlStatus.Failed) j.detail else "")
                    .put("saved", j.savedTo ?: JSONObject.NULL)
                    .put("sp", j.sp?.toJson() ?: JSONObject.NULL),
            )
        }
        val text = JSONObject().put("next", nextId).put("jobs", arr).toString()
        io.execute { runCatching { queueFile.writeText(text) } }
    }

    /** Brings the saved queue back. Anything that was waiting or mid-download returns paused (or queued if auto-resume is on). */
    private fun restore() {
        val root = runCatching { JSONObject(queueFile.readText()) }.getOrNull() ?: return
        nextId = maxOf(nextId, root.optLong("next", 1L))
        val arr = root.optJSONArray("jobs") ?: return
        var waiting = 0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val sp = o.optJSONObject("sp")?.let { runCatching { spTrackFromJson(it) }.getOrNull() }
            val job = DlJob(
                o.optLong("id"), o.optString("url"), o.optString("title"),
                if (o.isNull("album")) null else o.optString("album"),
                if (o.isNull("track")) null else o.optInt("track"), sp,
            )
            if (!o.isNull("resolved")) job.resolved = o.optString("resolved")
            if (!o.isNull("saved")) job.savedTo = o.optString("saved")
            nextId = maxOf(nextId, job.id + 1)
            val st = runCatching { DlStatus.valueOf(o.optString("status")) }.getOrDefault(DlStatus.Failed)
            when (st) {
                DlStatus.Queued, DlStatus.Running, DlStatus.Paused -> {
                    waiting++
                    job.status = if (settings.dlAutoResume) DlStatus.Queued else DlStatus.Paused
                    if (job.status == DlStatus.Paused) job.detail = "Paused (restored after restart)"
                }
                else -> { job.status = st; job.progress = if (st == DlStatus.Done) 1f else 0f; job.detail = o.optString("detail") }
            }
            jobs.add(job)
        }
        if (waiting > 0 && settings.dlAutoResume) ensureWorker()
    }

    init { restore() }

    /** Downloads songs found in the Search tab. Their YouTube address is known, so nothing needs matching. */
    fun enqueueOnline(tracks: List<OnlineTrack>) {
        val sep = settings.artistSeparators.firstOrNull() ?: ';'
        for (t in tracks) {
            if (jobs.any { it.sp?.id == t.id && (it.status == DlStatus.Queued || it.status == DlStatus.Running || it.status == DlStatus.Paused) }) continue
            val job = DlJob(nextId++, t.watchUrl, t.title, null, null, t.toSp(sep))
            job.resolved = t.watchUrl
            jobs.add(job)
        }
        save()
        ensureWorker()
    }

    fun pause(job: DlJob) {
        when (job.status) {
            DlStatus.Queued -> job.status = DlStatus.Paused
            DlStatus.Running -> {
                job.status = DlStatus.Paused
                Ytdl.cancel(job.id) // yt-dlp can't be suspended; it restarts from the beginning on resume
            }
            else -> return
        }
        job.detail = "Paused"
        save()
    }

    fun resume(job: DlJob) {
        if (job.status != DlStatus.Paused) return
        Ytdl.clearCancel(job.id)
        job.progress = 0f
        job.detail = ""
        job.status = DlStatus.Queued
        save()
        ensureWorker()
    }

    fun pauseAll() { jobs.toList().forEach { pause(it) } }

    fun resumeAll() { jobs.toList().forEach { if (it.status == DlStatus.Paused) resume(it) } }

    fun cancelWaiting() {
        jobs.toList().forEach { if (it.status == DlStatus.Queued || it.status == DlStatus.Paused) it.status = DlStatus.Cancelled }
        save()
    }

    fun runningJob(): DlJob? = jobs.firstOrNull { it.status == DlStatus.Running }

    fun lookUp(input: String, source: SearchSource = SearchSource.YouTube, count: Int = 10, newestFirst: Boolean = false) {
        if (input.isBlank() || lookingUp) return
        lookingUp = true
        lookupError = null
        lookup = null
        Ytdl.nightly = settings.ytdlNightly
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    if (Spotify.isSpotify(input)) Spotify.lookup(settings, input)
                    else Ytdl.lookup(context, input, source, count, newestFirst)
                }
            }
            lookingUp = false
            r.onSuccess {
                if (it.entries.isEmpty()) lookupError = "Nothing found." else lookup = it
            }.onFailure { lookupError = friendly(it) }
        }
    }

    fun clearLookup() {
        lookup = null
        lookupError = null
    }

    /** Queues the chosen entries. With [playlistAsAlbum], the playlist title becomes the album and the order the track number. */
    fun enqueue(entries: List<LookupEntry>, playlistAsAlbum: String?) {
        entries.forEachIndexed { i, e ->
            jobs.add(DlJob(nextId++, e.url, e.title, playlistAsAlbum, if (playlistAsAlbum != null) i + 1 else null, e.sp))
        }
        lookup = null
        save()
        ensureWorker()
    }

    fun cancel(job: DlJob) {
        when (job.status) {
            DlStatus.Queued, DlStatus.Paused -> job.status = DlStatus.Cancelled
            DlStatus.Running -> {
                job.status = DlStatus.Cancelled
                Ytdl.cancel(job.id)
            }
            else -> {}
        }
        save()
    }

    /** Uses a YouTube address chosen by hand for a Spotify track, and queues it. */
    fun chooseMatch(job: DlJob, url: String) {
        if (job.status == DlStatus.Running || job.status == DlStatus.Done) return
        Ytdl.clearCancel(job.id)
        job.resolved = url
        job.progress = 0f
        job.detail = ""
        job.status = DlStatus.Queued
        save()
        ensureWorker()
    }

    fun retry(job: DlJob) {
        if (job.status != DlStatus.Failed && job.status != DlStatus.Cancelled) return
        job.progress = 0f
        job.detail = ""
        job.status = DlStatus.Queued
        save()
        ensureWorker()
    }

    fun clearFinished() {
        jobs.removeAll { it.status == DlStatus.Done || it.status == DlStatus.Cancelled }
        save()
    }

    fun updateYtdlp(nightly: Boolean) {
        if (updating) return
        updating = true
        updateMessage = "Updating…"
        scope.launch {
            val msg = withContext(Dispatchers.IO) { runCatching { Ytdl.update(context, nightly) }.getOrElse { friendly(it) } }
            updateMessage = msg
            updating = false
        }
    }

    private fun unmetered(): Boolean = runCatching {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        caps != null && caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }.getOrDefault(true)

    private fun ensureWorker() {
        if (worker?.isActive == true) return
        runCatching { ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java)) }
        Ytdl.nightly = settings.ytdlNightly
        worker = scope.launch {
            while (true) {
                val job = jobs.firstOrNull { it.status == DlStatus.Queued } ?: break
                if (settings.dlWifiOnly && !unmetered()) {
                    job.detail = "Waiting for Wi-Fi"
                    delay(4000)
                    continue
                }
                if (job.detail == "Waiting for Wi-Fi") job.detail = ""
                job.status = DlStatus.Running
                job.detail = "Starting…"
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        var matchNote: String? = null
                        val sp = job.sp
                        val url = job.resolved ?: if (sp != null) {
                            main.post { job.detail = "Finding it on YouTube…" }
                            val (u, n) = SpotifyMatch.find(context, sp, job.id)
                            job.resolved = u
                            matchNote = n
                            u
                        } else job.url
                        if (job.status != DlStatus.Running) error("Stopped")
                        val (file, note) = Ytdl.download(
                            context, settings, url, job.title, job.id, job.album, job.trackNo,
                            { p, d -> main.post { job.progress = p.coerceIn(0f, 1f); if (d.isNotEmpty()) job.detail = d } },
                            sp,
                        )
                        runCatching { context.app.onlineLibrary.markDownloaded(sp?.id, file.absolutePath) }
                        file to listOfNotNull(matchNote, note).joinToString(" ").ifBlank { null }
                    }
                }
                if (job.status == DlStatus.Cancelled) {
                    job.detail = "Cancelled"
                    save()
                    continue
                }
                if (job.status == DlStatus.Paused) {
                    job.detail = "Paused"
                    job.progress = 0f
                    save()
                    continue
                }
                result.onSuccess { (file, note) ->
                    job.status = DlStatus.Done
                    job.progress = 1f
                    job.savedTo = file.absolutePath
                    job.detail = note ?: "Saved to ${file.parent}"
                    MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null) { _, _ ->
                        main.post { libraryVersion++ }
                    }
                    save()
                }.onFailure {
                    job.status = DlStatus.Failed
                    job.detail = friendly(it)
                    save()
                }
            }
        }
    }

    private fun friendly(e: Throwable): String {
        val m = Ytdl.explain(e).ifBlank { e.javaClass.simpleName }
        val hint = when {
            m.contains("Sign in", true) || m.contains("bot", true) -> "\nYouTube is asking for a sign-in; try another link or try again later."
            m.contains("JavaScript runtime", true) -> "\nUpdate yt-dlp in Settings → Downloads."
            m.contains("HTTP Error", true) || m.contains("Unable to extract", true) || m.contains("unavailable", true) ->
                "\nyt-dlp was updated automatically; if it keeps failing, try Settings → Downloads → Update yt-dlp (nightly)."
            m.contains("Unable to resolve host", true) || m.contains("timed out", true) || m.contains("Network is unreachable", true) ->
                "\nCheck the internet connection."
            else -> ""
        }
        return m + hint
    }
}
