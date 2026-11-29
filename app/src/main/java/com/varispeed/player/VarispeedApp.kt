package com.varispeed.player

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.varispeed.player.audio.VarispeedAudioProcessor
import com.varispeed.player.audio.VarispeedChain
import com.varispeed.player.audio.VarispeedRenderersFactory
import com.varispeed.player.data.AppDatabase
import com.varispeed.player.data.AppSettings
import com.varispeed.player.data.PlayLog
import com.varispeed.player.playback.SleepTimer
import com.varispeed.player.playback.PlaybackTracker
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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Must first be touched on the main thread. */
    val player: ExoPlayer by lazy {
        val chain = VarispeedChain(VarispeedAudioProcessor())
        ExoPlayer.Builder(this, VarispeedRenderersFactory(this, chain))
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
    }

    val tracker: PlaybackTracker by lazy { PlaybackTracker(player, db.statsDao(), prefs, scope, settings, playLog) }

    val queueStore: QueueStore by lazy { QueueStore(this, player, prefs, scope) }

    val themeStore: ThemeStore by lazy { ThemeStore(prefs) }

    val sleepTimer: SleepTimer by lazy { SleepTimer(player, settings, scope) }
}
