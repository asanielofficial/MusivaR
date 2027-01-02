package com.varispeed.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.varispeed.player.audio.VarispeedAudioProcessor
import com.varispeed.player.audio.EffectsParams
import com.varispeed.player.audio.EffectsProcessor
import com.varispeed.player.audio.VarispeedChain
import com.varispeed.player.audio.VarispeedRenderersFactory
import com.varispeed.player.data.AppDatabase
import com.varispeed.player.data.AppSettings
import com.varispeed.player.data.Favorites
import com.varispeed.player.data.PlayLog
import com.varispeed.player.playback.Crossfader
import com.varispeed.player.playback.SleepTimer
import com.varispeed.player.playback.VolumeMixer
import com.varispeed.player.widget.WidgetUpdater
import com.varispeed.player.ytdl.DownloadManager
import com.varispeed.player.playback.PlaybackTracker
import com.varispeed.player.playback.QueueManager
import com.varispeed.player.playback.QueueStore
import com.varispeed.player.ui.ThemeStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

val Context.app: VarispeedApp get() = applicationContext as VarispeedApp

/**
 * Owns the single ExoPlayer instance. The UI and the media session service both use this
 * same in-process player, so a 10,000-song queue never has to cross a binder boundary.
 */
@UnstableApi
class VarispeedApp : Application() {

    val db: AppDatabase by lazy { AppDatabase.create(this) }
    val prefs: SharedPreferences by lazy { getSharedPreferences("varispeed", MODE_PRIVATE) }
    val settings: AppSettings by lazy { AppSettings(prefs) }
    val playLog: PlayLog by lazy { PlayLog(this) }
    /** Songs moved past before they counted as played (a skip). */
    val skipLog: PlayLog by lazy { PlayLog(this, "skips.log") }
    val together: com.varispeed.player.together.Together by lazy { com.varispeed.player.together.Together(this) }
    val updater: com.varispeed.player.data.Updater by lazy { com.varispeed.player.data.Updater(this) }
    val converter: com.varispeed.player.data.Converter by lazy { com.varispeed.player.data.Converter(this) }
    val ruleLists: com.varispeed.player.data.RuleLists by lazy { com.varispeed.player.data.RuleLists(java.io.File(filesDir, "rule_lists.json")) }
    val favorites: Favorites by lazy { Favorites(prefs).also { f -> f.onChange = { runCatching { widgetUpdater.refresh() } } } }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Must first be touched on the main thread. */
    val effects: EffectsParams by lazy { EffectsParams().also { it.load(settings) } }

    val player: ExoPlayer by lazy {
        val chain = VarispeedChain(VarispeedAudioProcessor(), EffectsProcessor(effects))
        ExoPlayer.Builder(this, VarispeedRenderersFactory(this, chain))
            .setMediaSourceFactory(onlineSourceFactory())
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(settings.pauseOnUnplug)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
            .also { com.varispeed.player.playback.Diag.attach(it) }
    }

    val tracker: PlaybackTracker by lazy { PlaybackTracker(player, db.statsDao(), prefs, scope, settings, playLog, skipLog) }

    val scrobbler: com.varispeed.player.scrobble.Scrobbler by lazy {
        com.varispeed.player.scrobble.Scrobbler(settings, java.io.File(filesDir, "scrobbles.jsonl"), scope)
    }

    val discord: com.varispeed.player.discord.DiscordPresence by lazy {
        com.varispeed.player.discord.DiscordPresence(this, player, settings, scope)
    }

    val queueStore: QueueStore by lazy { QueueStore(this, player, prefs, scope) }

    val themeStore: ThemeStore by lazy { ThemeStore(prefs, filesDir) }

    val loudnessScanner: com.varispeed.player.playback.LoudnessScanner by lazy { com.varispeed.player.playback.LoudnessScanner(this, scope) }

    val blockList: com.varispeed.player.data.BlockList by lazy { com.varispeed.player.data.BlockList(this) }

    val replayGain: com.varispeed.player.playback.ReplayGain by lazy { com.varispeed.player.playback.ReplayGain(player, effects, settings, loudnessScanner) }

    val volumeMixer: VolumeMixer by lazy { VolumeMixer(player) }

    val sleepTimer: SleepTimer by lazy { SleepTimer(player, volumeMixer, settings, scope) }

    val crossfader: Crossfader by lazy {
        Crossfader(
            main = player, mixer = volumeMixer, settings = settings, scope = scope,
            sleepWaitsForSongEnd = { sleepTimer.endOfSong || together.isGuest },
            newPlayer = {
                val chain = VarispeedChain(VarispeedAudioProcessor(), EffectsProcessor(effects))
                ExoPlayer.Builder(this, VarispeedRenderersFactory(this, chain))
                    .setMediaSourceFactory(onlineSourceFactory())
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(C.USAGE_MEDIA)
                            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                            .build(),
                        /* handleAudioFocus = */ false,
                    )
                    .build()
            },
        )
    }

    val queues: QueueManager by lazy { QueueManager(this, player) }

    /** Something waiting for the "new queue / replace" answer (setting: ask each time). */
    class PendingStart(val items: List<androidx.media3.common.MediaItem>, val index: Int)
    var pendingStart by androidx.compose.runtime.mutableStateOf<PendingStart?>(null)

    /**
     * Starts [items] playing at [index], following the "when a queue is active" setting. Starting the very list that is already
     * in the queue just jumps to the song.
     */
    fun startPlayback(items: List<androidx.media3.common.MediaItem>, index: Int) {
        if (items.isEmpty()) return
        val at = index.coerceIn(0, items.size - 1)
        if (together.isGuest) return together.onGuestPlay(items, at)
        val same = player.mediaItemCount == items.size && items.indices.all { player.getMediaItemAt(it).mediaId == items[it].mediaId }
        if (same) {
            player.seekTo(at, 0L); player.prepare(); player.play(); return
        }
        val active = player.mediaItemCount > 0
        when {
            active && settings.newQueueMode == 2 -> pendingStart = PendingStart(items, at)
            else -> beginPlayback(items, at, fresh = active && settings.newQueueMode == 0)
        }
    }

    fun beginPlayback(items: List<androidx.media3.common.MediaItem>, index: Int, fresh: Boolean) {
        if (together.isGuest) return together.onGuestPlay(items, index)
        if (fresh) queues.create("", auto = true)
        player.setMediaItems(items, index, 0L)
        player.prepare()
        player.play()
    }

    /** Opens local files as usual and "ytm:" items by looking up their stream address first. */
    private fun onlineSourceFactory() = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
        androidx.media3.datasource.ResolvingDataSource.Factory(
            androidx.media3.datasource.DefaultDataSource.Factory(this),
            com.varispeed.player.ytdl.OnlineResolver(this),
        ),
    )

    val onlineLibrary: com.varispeed.player.ytdl.OnlineLibrary by lazy { com.varispeed.player.ytdl.OnlineLibrary(this) }
    val onlineSearch: com.varispeed.player.ytdl.OnlineSearch by lazy { com.varispeed.player.ytdl.OnlineSearch(this) }

    val onlineImport: com.varispeed.player.ytdl.OnlineImport by lazy { com.varispeed.player.ytdl.OnlineImport(this) }

    val downloads: DownloadManager by lazy { DownloadManager(this, settings) }

    /** Set by a widget button: "now", "shuffle", "daily" or "favorites". The main screen acts on it and clears it. */
    /** Folder to reveal in the Files tab (set by the song Info dialog). */
    /** Bumped after file operations so folder views re-read the disk. */
    var fileTick by androidx.compose.runtime.mutableIntStateOf(0)

    var pendingLocate by androidx.compose.runtime.mutableStateOf<String?>(null)

    var pendingLaunch by androidx.compose.runtime.mutableStateOf<String?>(null)

    val widgetUpdater: WidgetUpdater by lazy { WidgetUpdater(this, player) }

    override fun onCreate() {
        super.onCreate()
        crossfader.start()
        discord.run()
        com.varispeed.player.scrobble.ScrobbleListener(player, scrobbler, settings, scope)
        com.varispeed.player.playback.SilenceWatchdog(player, effects, volumeMixer, scope).start()
        replayGain.refresh()
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                // Blocked songs are skipped when the queue reaches them (not when the queue was just replaced).
                if (reason == androidx.media3.common.Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) return
                if (blockList.isBlocked(mediaItem) && player.hasNextMediaItem()) player.seekToNextMediaItem()
            }
        })
        com.varispeed.player.ytdl.Stream.onResolved = { t -> android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { onlineLibrary.update(t) } } }
        widgetUpdater.start()
    }
}
