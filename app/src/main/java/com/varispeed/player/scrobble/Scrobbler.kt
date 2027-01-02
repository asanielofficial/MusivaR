package com.varispeed.player.scrobble

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.varispeed.player.data.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class Track(val artist: String, val title: String, val album: String, val durationSec: Int)

/** A listen waiting to be sent; [lb] and [lf] say which services still need it. */
private class Pending(val track: Track, val at: Long, var lb: Boolean, var lf: Boolean)

private class ServiceError(val code: Int, message: String) : Exception(message)

/**
 * Sends listens to ListenBrainz and Last.fm. Listens are written to a file first and removed once accepted,
 * so nothing is lost while offline.
 */
class Scrobbler(private val settings: AppSettings, private val file: File, private val scope: CoroutineScope) {
    private val lock = Mutex()
    private val queue = ArrayList<Pending>()
    private var loaded = false

    var waiting by mutableIntStateOf(0)
        private set
    var lbError by mutableStateOf("")
        private set
    var lfError by mutableStateOf("")
        private set

    val lbOn get() = settings.lbToken.isNotBlank()
    val lfOn get() = settings.lfSession.isNotBlank()
    val on get() = lbOn || lfOn

    init {
        scope.launch {
            lock.withLock { load() }
            while (true) {
                flush()
                delay(5 * 60_000L)
            }
        }
    }

    fun add(track: Track, startedAtSec: Long) {
        if (!on) return
        scope.launch {
            lock.withLock {
                load()
                queue.add(Pending(track, startedAtSec, lbOn, lfOn))
                while (queue.size > 5000) queue.removeAt(0)
                save()
            }
            flush()
        }
    }

    /** Tells the services what is playing. Not retried: it is only true right now. */
    fun nowPlaying(track: Track) {
        if (!on || settings.offlineMode) return
        scope.launch(Dispatchers.IO) {
            if (lbOn) runCatching { lbSubmit("playing_now", listOf(Pending(track, 0, true, false))) }
            if (lfOn) runCatching {
                val p = mutableMapOf("method" to "track.updateNowPlaying", "artist" to track.artist, "track" to track.title, "sk" to settings.lfSession)
                if (track.album.isNotBlank()) p["album"] = track.album
                if (track.durationSec > 0) p["duration"] = track.durationSec.toString()
                lastFm(p)
            }
        }
    }

    fun sendNow() {
        scope.launch { flush() }
    }

    private suspend fun flush() = lock.withLock {
        load()
        if (settings.offlineMode) return@withLock
        withContext(Dispatchers.IO) {
            if (lbOn) flushListenBrainz()
            if (lfOn) flushLastFm()
        }
        queue.removeAll { !it.lb && !it.lf }
        save()
    }

    private fun flushListenBrainz() {
        while (true) {
            val batch = queue.filter { it.lb }.take(100)
            if (batch.isEmpty()) break
            try {
                lbSubmit("import", batch)
                batch.forEach { it.lb = false }
                lbError = ""
            } catch (e: ServiceError) {
                if (e.code != 400) { lbError = e.message.orEmpty(); return }
                // One listen in the batch is bad: send them one by one and drop the ones refused.
                for (p in batch) {
                    try {
                        lbSubmit("import", listOf(p)); p.lb = false
                    } catch (one: ServiceError) {
                        if (one.code != 400) { lbError = one.message.orEmpty(); return }
                        p.lb = false
                    } catch (io: Exception) {
                        lbError = "Couldn't connect; will try again"; return
                    }
                }
            } catch (e: Exception) {
                lbError = "Couldn't connect; will try again"
                return
            }
        }
    }

    private fun flushLastFm() {
        while (true) {
            val batch = queue.filter { it.lf }.take(50)
            if (batch.isEmpty()) break
            val p = mutableMapOf("method" to "track.scrobble", "sk" to settings.lfSession)
            batch.forEachIndexed { i, s ->
                p["artist[$i]"] = s.track.artist
                p["track[$i]"] = s.track.title
                p["timestamp[$i]"] = s.at.toString()
                if (s.track.album.isNotBlank()) p["album[$i]"] = s.track.album
                if (s.track.durationSec > 0) p["duration[$i]"] = s.track.durationSec.toString()
            }
            try {
                lastFm(p)
                batch.forEach { it.lf = false }
                lfError = ""
            } catch (e: ServiceError) {
                // 6 is "invalid parameters": keeping the batch would block everything behind it.
                if (e.code == 6) batch.forEach { it.lf = false }
                lfError = if (e.code == 9) "Last.fm signed you out. Disconnect and authorize again." else e.message.orEmpty()
                if (e.code != 6) return
            } catch (e: Exception) {
                lfError = "Couldn't connect; will try again"
                return
            }
        }
    }

    // ListenBrainz

    private fun lbSubmit(type: String, batch: List<Pending>) {
        val payload = JSONArray()
        for (p in batch) {
            val meta = JSONObject().put("artist_name", p.track.artist).put("track_name", p.track.title)
            if (p.track.album.isNotBlank()) meta.put("release_name", p.track.album)
            val info = JSONObject().put("media_player", "MusivaR").put("submission_client", "MusivaR")
            if (p.track.durationSec > 0) info.put("duration_ms", p.track.durationSec * 1000L)
            meta.put("additional_info", info)
            val listen = JSONObject().put("track_metadata", meta)
            if (type != "playing_now") listen.put("listened_at", p.at)
            payload.put(listen)
        }
        val body = JSONObject().put("listen_type", type).put("payload", payload).toString()
        val (code, text) = http("https://api.listenbrainz.org/1/submit-listens", body, "application/json", settings.lbToken)
        if (code !in 200..299) {
            throw ServiceError(code, if (code == 401) "ListenBrainz rejected the token" else "ListenBrainz: HTTP $code ${text.take(120)}")
        }
    }

    /** Checks a user token and, if it is good, saves it. Returns null on success or what went wrong. */
    suspend fun connectListenBrainz(token: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val (code, text) = http("https://api.listenbrainz.org/1/validate-token", null, null, token.trim())
            val json = if (code in 200..299) JSONObject(text) else null
            if (json?.optBoolean("valid") == true) {
                settings.lbToken = token.trim()
                settings.lbUser = json.optString("user_name")
                lbError = ""
                null
            } else if (code in 200..299 || code == 401) "That token isn't valid" else "ListenBrainz: HTTP $code"
        }.getOrElse { "Couldn't connect: ${it.message}" }
    }

    fun disconnectListenBrainz() {
        settings.lbToken = ""; settings.lbUser = ""; lbError = ""
        forget { it.lb = false }
    }

    // Last.fm

    /** Step 1 of signing in: returns the page to open, where the user allows access. */
    suspend fun startLastFm(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val token = lastFm(mutableMapOf("method" to "auth.getToken")).getString("token")
            settings.lfPending = token
            "https://www.last.fm/api/auth/?api_key=" + enc(settings.lfKey) + "&token=" + enc(token)
        }
    }

    /** Step 2, after the user has allowed access in the browser. Returns null on success. */
    suspend fun finishLastFm(): String? = withContext(Dispatchers.IO) {
        runCatching {
            val session = lastFm(mutableMapOf("method" to "auth.getSession", "token" to settings.lfPending)).getJSONObject("session")
            settings.lfSession = session.getString("key")
            settings.lfUser = session.optString("name")
            settings.lfPending = ""
            lfError = ""
            null
        }.getOrElse { it.message ?: "Couldn't sign in" }
    }

    fun disconnectLastFm() {
        settings.lfSession = ""; settings.lfUser = ""; settings.lfPending = ""; lfError = ""
        forget { it.lf = false }
    }

    private fun lastFm(params: MutableMap<String, String>): JSONObject {
        params["api_key"] = settings.lfKey.trim()
        params["api_sig"] = ScrobbleRules.signature(params, settings.lfSecret.trim())
        params["format"] = "json"
        val body = params.entries.joinToString("&") { enc(it.key) + "=" + enc(it.value) }
        val (code, text) = http("https://ws.audioscrobbler.com/2.0/", body, "application/x-www-form-urlencoded", null)
        val json = runCatching { JSONObject(text) }.getOrNull()
        if (json != null && json.has("error")) throw ServiceError(json.optInt("error"), "Last.fm: " + json.optString("message"))
        if (code !in 200..299 || json == null) throw ServiceError(0, "Last.fm: HTTP $code")
        return json
    }

    // Shared

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun http(url: String, body: String?, type: String?, token: String?): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", "MusivaR ( https://github.com/asanielofficial/MusivaR )")
            if (token != null) c.setRequestProperty("Authorization", "Token $token")
            if (body != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", type)
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            return code to (stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty())
        } finally {
            c.disconnect()
        }
    }

    private fun forget(change: (Pending) -> Unit) {
        scope.launch {
            lock.withLock {
                load()
                queue.forEach(change)
                queue.removeAll { !it.lb && !it.lf }
                save()
            }
        }
    }

    /** Call with [lock] held. */
    private suspend fun load() {
        if (loaded) return
        val lines = withContext(Dispatchers.IO) { runCatching { file.readLines() }.getOrDefault(emptyList()) }
        for (line in lines) {
            runCatching {
                val j = JSONObject(line)
                queue.add(
                    Pending(
                        Track(j.getString("artist"), j.getString("title"), j.optString("album"), j.optInt("duration")),
                        j.getLong("at"), j.optBoolean("lb"), j.optBoolean("lf"),
                    ),
                )
            }
        }
        loaded = true
        waiting = queue.size
    }

    /** Call with [lock] held. */
    private suspend fun save() {
        val text = queue.joinToString("") {
            JSONObject().put("artist", it.track.artist).put("title", it.track.title).put("album", it.track.album)
                .put("duration", it.track.durationSec).put("at", it.at).put("lb", it.lb).put("lf", it.lf).toString() + "\n"
        }
        withContext(Dispatchers.IO) { runCatching { file.writeText(text) } }
        waiting = queue.size
    }
}
