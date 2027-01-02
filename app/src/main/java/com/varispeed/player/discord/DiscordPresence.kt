package com.varispeed.player.discord

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Player
import com.varispeed.player.data.AppSettings
import com.varispeed.player.online.MusicBrainz
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

private const val DISCORD = "com.discord"
private const val APPLICATION_ID = 1588791967200845847L
private const val MIN_GAP_MS = 4_000L
private const val RETRY_MS = 30_000L
private const val REFRESH_MS = 120_000L

/**
 * The SDK only uses its "activity" as a context for talking to the Discord app, and presence has to keep working
 * when no screen of ours exists, so it gets one that stands on the application context.
 */
private class ServiceContext(app: Context) : Activity() {
    init {
        attachBaseContext(app)
    }
}

/** Shows the playing song on the user's Discord profile, through the Discord app on this phone. */
class DiscordPresence(
    private val app: Application,
    private val player: Player,
    private val settings: AppSettings,
    private val scope: CoroutineScope,
) {
    private class Shown(val id: String, val startMs: Long, val rate: Float, val image: String)

    val bundled: Boolean by lazy { DiscordBridge.load() }

    var status by mutableStateOf("")
        private set

    private var context: Activity? = null
    private var started = false
    private var shown: Shown? = null
    private var sentAt = 0L
    private val covers = HashMap<String, String>()

    /** Call once, on the main thread. */
    fun run() {
        scope.launch {
            while (true) {
                runCatching { tick() }.onFailure { status = "Discord: ${it.message ?: it.javaClass.simpleName}" }
                delay(if (started && player.isPlaying) 500 else 2000)
            }
        }
    }

    private fun discordVersion(): String? =
        runCatching { app.packageManager.getPackageInfo(DISCORD, 0).versionName }.getOrNull()

    private fun offersPresence(): Boolean =
        app.packageManager.resolveService(Intent("com.discord.socialsdk.rpc.IDiscordRpcService").setPackage(DISCORD), 0) != null

    private fun discordProblem(): String? = when {
        discordVersion() == null -> "The Discord app isn't installed on this phone."
        !offersPresence() -> "This Discord app doesn't accept presence from other apps. Update Discord."
        else -> null
    }

    /** Everything that helps find out why nothing shows, as text the user can copy. */
    suspend fun report(): String {
        val head = buildString {
            appendLine("MusivaR " + runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull())
            appendLine("Android ${Build.VERSION.RELEASE}")
            appendLine("Discord app: ${discordVersion() ?: "not installed"}")
            appendLine("Presence service found: ${offersPresence()}")
            appendLine("SDK included: $bundled, started: $started")
            appendLine("Switch on: ${settings.discordOn}, offline mode: ${settings.offlineMode}, playing: ${player.isPlaying}")
            appendLine("Status: ${status.ifEmpty { "none" }}")
            if (started) {
                appendLine("Last update: " + listOf("none", "waiting for Discord", "accepted", "refused").getOrElse(DiscordBridge.state()) { "?" })
                val error = DiscordBridge.error().toString(Charsets.UTF_8)
                if (error.isNotEmpty()) appendLine("Error: $error")
                appendLine("--- SDK ---")
                appendLine(DiscordBridge.log().toString(Charsets.UTF_8).trim())
            }
        }
        // An app may read its own log lines; the Java half of the SDK writes there.
        val system = withContext(Dispatchers.IO) {
            runCatching {
                Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-t", "1500")).inputStream.bufferedReader().useLines { lines ->
                    lines.filter { it.contains("discord", ignoreCase = true) }.toList().takeLast(40)
                }
            }.getOrDefault(emptyList())
        }
        return head + "--- Android log ---\n" + system.joinToString("\n")
    }

    private fun start(): Boolean {
        if (started) return true
        if (!bundled) return false
        val ctx = ServiceContext(app)
        Class.forName("com.discord.socialsdk.DiscordSocialSdkInit")
            .getMethod("setEngineActivity", Activity::class.java)
            .invoke(null, ctx)
        context = ctx
        DiscordBridge.start(APPLICATION_ID)
        started = true
        return true
    }

    private fun tick() {
        val wanted = settings.discordOn && !settings.offlineMode
        val item = player.currentMediaItem
        if (!wanted || !player.isPlaying || item == null) {
            if (started) {
                if (shown != null) {
                    DiscordBridge.clear()
                    shown = null
                }
                DiscordBridge.runCallbacks()
            }
            status = ""
            return
        }
        val problem = discordProblem()
        if (problem != null) {
            status = problem
            return
        }
        if (!start()) return
        DiscordBridge.runCallbacks()

        val meta = item.mediaMetadata
        val title = meta.title?.toString().orEmpty()
        val artist = meta.artist?.toString().orEmpty()
        val album = meta.albumTitle?.toString().orEmpty().takeIf { it != "Unknown album" }.orEmpty()
        val rate = player.playbackParameters.speed
        val now = System.currentTimeMillis()
        // Times are in real seconds, so a song sped up or slowed down still counts down correctly.
        val startMs = now - (player.currentPosition / rate).toLong()
        val duration = player.duration
        val endMs = if (duration > 0) startMs + (duration / rate).toLong() else 0L
        val image = cover(artist, album)

        val last = shown
        val state = DiscordBridge.state()
        val changed = last == null || last.id != item.mediaId || abs(last.startMs - startMs) > 3000 ||
            last.rate != rate || last.image != image
        val due = (state == 3 && now - sentAt > RETRY_MS) || now - sentAt > REFRESH_MS
        status = when (state) {
            2 -> "Showing on Discord"
            3 -> "Discord didn't accept it: " + DiscordBridge.error().toString(Charsets.UTF_8) + ". Is the Discord app open and signed in?"
            else -> "Connecting to Discord…"
        }
        if ((!changed && !due) || now - sentAt < MIN_GAP_MS) return

        val speed = if (abs(rate - 1f) > 0.005f) "%.2f× speed".format(rate) else ""
        val caption = listOf(album, speed).filter { it.isNotBlank() }.joinToString(" · ")
        DiscordBridge.update(
            field(title.ifBlank { "Unknown title" }),
            field(artist.ifBlank { "Unknown artist" }),
            image.toByteArray(),
            if (caption.isBlank()) ByteArray(0) else field(caption),
            startMs,
            endMs,
        )
        shown = Shown(item.mediaId, startMs, rate, image)
        sentAt = now
    }

    /** Discord wants 2 to 128 characters. */
    private fun field(s: String): ByteArray {
        var out = s.take(128)
        if (out.isNotEmpty() && out.last().isHighSurrogate()) out = out.dropLast(1)
        return out.padEnd(2).toByteArray(Charsets.UTF_8)
    }

    /** The Cover Art Archive address for the album, looked up once. Discord can't see pictures that are only on the phone. */
    private fun cover(artist: String, album: String): String {
        if (!settings.discordArt || album.isBlank() || artist.isBlank()) return ""
        val key = "$artist\u0001$album"
        covers[key]?.let { return it }
        covers[key] = ""
        scope.launch {
            val url = withContext(Dispatchers.IO) {
                runCatching {
                    MusicBrainz.search(album, artist).filter { it.score >= 90 }.take(3)
                        .firstOrNull { MusicBrainz.cover(it.id) != null }
                        ?.let { "https://coverartarchive.org/release/${it.id}/front-500" }
                }.getOrNull()
            }
            if (url != null) covers[key] = url
        }
        return ""
    }
}
