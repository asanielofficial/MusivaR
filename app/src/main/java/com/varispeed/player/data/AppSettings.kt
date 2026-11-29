package com.varispeed.player.data

import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

private class PrefBool(private val prefs: SharedPreferences, private val key: String, def: Boolean) :
    ReadWriteProperty<Any?, Boolean> {
    private val state = mutableStateOf(prefs.getBoolean(key, def))
    override fun getValue(thisRef: Any?, property: KProperty<*>) = state.value
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) {
        state.value = value
        prefs.edit().putBoolean(key, value).apply()
    }
}

private class PrefInt(private val prefs: SharedPreferences, private val key: String, def: Int) :
    ReadWriteProperty<Any?, Int> {
    private val state = mutableStateOf(prefs.getInt(key, def))
    override fun getValue(thisRef: Any?, property: KProperty<*>) = state.value
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) {
        state.value = value
        prefs.edit().putInt(key, value).apply()
    }
}

/** User options. Every property is Compose state and is saved the moment it changes. */
class AppSettings(prefs: SharedPreferences) {
    /** Album art in song / album / artist lists. */
    var showArt by PrefBool(prefs, "s_art", true)

    /** The "12×" play count and saved-speed note on the right of song rows. */
    var showPlayCounts by PrefBool(prefs, "s_counts", true)

    /** Cover thumbnail size in lists, in dp. */
    var artSize by PrefInt(prefs, "s_art_size", 48)

    /** The small now-playing strip above the tab bar. */
    var showMiniPlayer by PrefBool(prefs, "s_mini", true)

    /** Which tab opens at launch (0 = Songs … 4 = Playlists). */
    var startTab by PrefInt(prefs, "s_start_tab", 0)

    /** Bring the queue back, paused, when the app starts. */
    var resumeQueue by PrefBool(prefs, "s_resume", true)

    /** Pause when headphones are unplugged / Bluetooth disconnects. */
    var pauseOnUnplug by PrefBool(prefs, "s_noisy", true)

    /** A play is counted after this many seconds of listening (or half the song, if shorter). */
    var countAfterSeconds by PrefInt(prefs, "s_count_after", 30)

    /** Sleep timer: ramp the volume down instead of stopping abruptly. */
    var sleepFade by PrefBool(prefs, "s_sleep_fade", true)
    var sleepFadeSeconds by PrefInt(prefs, "s_sleep_fade_s", 10)

    /** Crossfade length between songs in seconds; 0 = off (plain gapless). */
    var crossfadeSeconds by PrefInt(prefs, "s_crossfade", 0)

    /** Equalizer (five bands, dB), bass shelf and reverb. Percent values are 0..100. */
    var eqOn by PrefBool(prefs, "fx_eq_on", false)
    var eq0 by PrefInt(prefs, "fx_eq0", 0)
    var eq1 by PrefInt(prefs, "fx_eq1", 0)
    var eq2 by PrefInt(prefs, "fx_eq2", 0)
    var eq3 by PrefInt(prefs, "fx_eq3", 0)
    var eq4 by PrefInt(prefs, "fx_eq4", 0)
    var bassDb by PrefInt(prefs, "fx_bass", 0)
    var reverbOn by PrefBool(prefs, "fx_rev_on", false)
    var revMix by PrefInt(prefs, "fx_rev_mix", 20)
    var revSize by PrefInt(prefs, "fx_rev_size", 50)
    var revDecay by PrefInt(prefs, "fx_rev_decay", 50)
    var revDamp by PrefInt(prefs, "fx_rev_damp", 50)
    var revPre by PrefInt(prefs, "fx_rev_pre", 10)

    /** Minutes the sleep timer dialog starts with. */
    var sleepMinutes by PrefInt(prefs, "s_sleep_min", 30)
}
