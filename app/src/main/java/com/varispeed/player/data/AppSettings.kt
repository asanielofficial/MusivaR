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

private class PrefString(private val prefs: SharedPreferences, private val key: String, def: String) :
    ReadWriteProperty<Any?, String> {
    private val state = mutableStateOf(prefs.getString(key, def) ?: def)
    override fun getValue(thisRef: Any?, property: KProperty<*>) = state.value
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: String) {
        state.value = value
        prefs.edit().putString(key, value).apply()
    }
}

/** User options. Every property is Compose state and is saved the moment it changes. */
class AppSettings(private val prefs: SharedPreferences) {
    /** Hides everything that needs the internet: saved online songs, the Search tab, download and lyrics-download buttons. */
    var offlineMode by PrefBool(prefs, "s_offline", false)

    /** Remembered sort for a tab as "Field:1" (ascending) or "Field:0". */
    fun sortPref(tab: String): String? = prefs.getString("sort_$tab", null)
    fun setSortPref(tab: String, value: String) { prefs.edit().putString("sort_$tab", value).apply() }

    /** Album art in song / album / artist lists. */
    var showArt by PrefBool(prefs, "s_art", true)

    /** The "12×" play count and saved-speed note on the right of song rows. */
    var showPlayCounts by PrefBool(prefs, "s_counts", true)

    /** Cover thumbnail size in lists, in dp. */
    var artSize by PrefInt(prefs, "s_art_size", 48)

    /** Order of the bottom tabs as comma-separated tab numbers (0 Songs … 6 Search), and the ones switched off. */
    var tabOrder by PrefString(prefs, "s_tab_order", "0,1,2,3,4,5,6")
    var tabHidden by PrefString(prefs, "s_tab_hidden", "")

    /** What starting a playlist, album or song does while a queue is active: 0 opens a new queue (the old one stays), 1 replaces the queue, 2 asks. */
    var newQueueMode by PrefInt(prefs, "s_new_queue", 0)

    /** Home-screen widgets: how opaque the card is (0-100) and its corner radius in dp (-1 = the theme's own). */
    var widgetOpacity by PrefInt(prefs, "w_opacity", 100)
    var widgetRadius by PrefInt(prefs, "w_radius", -1)

    /** File converter: delete the originals after converting (the dialog's checkbox starts from this). */
    var convReplace by PrefBool(prefs, "conv_replace", true)

    /** In-app updater: quiet check on start, GitHub repo, optional read-only token (needed while the repo is private), and a skipped build number. */
    /** Listen together: the name others see, and how far behind this phone's sound arrives (Bluetooth). */
    var ltName by PrefString(prefs, "lt_name", "")
    var ltDelayMs by PrefInt(prefs, "lt_delay", 0)
    /** Discord Rich Presence. */
    var discordOn by PrefBool(prefs, "discord_on", false)
    var discordArt by PrefBool(prefs, "discord_art", true)
    /** Scrobbling: ListenBrainz user token; Last.fm API account, session and the token awaiting approval. */
    var lbToken by PrefString(prefs, "lb_token", "")
    var lbUser by PrefString(prefs, "lb_user", "")
    var lfKey by PrefString(prefs, "lf_key", "")
    var lfSecret by PrefString(prefs, "lf_secret", "")
    var lfPending by PrefString(prefs, "lf_pending", "")
    var lfSession by PrefString(prefs, "lf_session", "")
    var lfUser by PrefString(prefs, "lf_user", "")
    var updAuto by PrefBool(prefs, "upd_auto", true)
    var updRepo by PrefString(prefs, "upd_repo", "asanielofficial/MusivaR")
    var updToken by PrefString(prefs, "upd_token", "")
    var updSkip by PrefInt(prefs, "upd_skip", 0)
    var convFormat by PrefInt(prefs, "conv_format", 0)
    var convPreset by PrefInt(prefs, "conv_preset", 1)

    /** Now Playing: tapping the time counters switches the right one between total and time left. */
    var timeRemaining by PrefBool(prefs, "np_time_left", false)

    /** Row spacing in lists: 0 compact, 1 normal, 2 roomy. */
    var rowDensity by PrefInt(prefs, "s_density", 1)

    /** Now Playing: cover size in percent of the free space, and which parts show. */
    var npCoverPercent by PrefInt(prefs, "np_cover", 100)
    var npShowEffects by PrefBool(prefs, "np_effects", true)
    var npShowShuffleRepeat by PrefBool(prefs, "np_shufrep", true)
    var npShowLyricsButton by PrefBool(prefs, "np_lyrics_btn", true)
    var npShowSleepButton by PrefBool(prefs, "np_sleep_btn", true)
    var npShowSeekTimes by PrefBool(prefs, "np_times", true)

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

    /** Input gain (dB) before the equalizer; output stage after the effects (0 off, 1 limiter, 2 hard clip). */
    var inGainDb by PrefInt(prefs, "fx_in_gain", 0)
    /** ReplayGain: 0 off, 1 track gain, 2 album gain; pre-amp and the gain for untagged songs, in dB. */
    var rgMode by PrefInt(prefs, "fx_rg_mode", 0)
    var rgPreampDb by PrefInt(prefs, "fx_rg_preamp", 0)
    var rgFallbackDb by PrefInt(prefs, "fx_rg_fallback", 0)
    var outMode by PrefInt(prefs, "fx_out_mode", 0)
    var ceilingDb by PrefInt(prefs, "fx_ceiling", -1)
    var limRelease by PrefInt(prefs, "fx_lim_release", 150)

    /** Each song remembers its own varispeed setting instead of one global setting. */
    var perSongRate by PrefBool(prefs, "per_song_rate", false)

    /** Online tag matching: source 0 MusicBrainz / 1 Discogs, and the user's personal Discogs token (discogs.com/settings/developers). */
    var matchSource by PrefInt(prefs, "match_source", 0)
    var discogsToken by PrefString(prefs, "discogs_token", "")

    /** Characters that separate several artists in one tag, e.g. ";" or ";/". */
    var artistSeparators by PrefString(prefs, "artist_seps", ";")

    /** Downloads (yt-dlp): format 0 opus / 1 mp3 / 2 flac, MP3 quality 0 best / 1 192k / 2 128k, folder (blank = Music/MusivaR). */
    var dlFormat by PrefInt(prefs, "dl_format", 0)
    var dlSource by PrefInt(prefs, "dl_source", 0)   // SearchSource ordinal
    var dlCount by PrefInt(prefs, "dl_count", 10)    // search results to fetch
    var dlSort by PrefInt(prefs, "dl_sort", 0)       // 0 relevance, 1 title, 2 uploader, 3 shortest, 4 longest, 5 most viewed
    var dlNewest by PrefBool(prefs, "dl_newest", false)
    var dlMp3Quality by PrefInt(prefs, "dl_mp3q", 0)
    var dlDir by PrefString(prefs, "dl_dir", "")
    var dlCover by PrefBool(prefs, "dl_cover", true)
    var dlSquare by PrefBool(prefs, "dl_square", true)
    /** Optional Spotify Web API keys (developer.spotify.com/dashboard); without them Spotify links are read from the public page. */
    var spotifyClientId by PrefString(prefs, "sp_client_id", "")
    var spotifyClientSecret by PrefString(prefs, "sp_client_secret", "")
    /** Sort downloads into Artist/Album folders, and resume the saved queue on app start instead of leaving it paused. */
    /** Download lyrics from LRCLIB automatically when the lyrics view opens on a song without any. */
    /** Swipe the cover in Now Playing: left for next, right for previous. */
    var swipeSkip by PrefBool(prefs, "swipe_skip", true)
    var lyricsAuto by PrefBool(prefs, "lyrics_auto", false)
    /** Hold downloads until the phone is on an unmetered (Wi-Fi) connection. */
    var dlWifiOnly by PrefBool(prefs, "dl_wifi_only", false)
    var dlOrganize by PrefBool(prefs, "dl_organize", true)
    var dlAutoResume by PrefBool(prefs, "dl_auto_resume", false)
    var ytdlNightly by PrefBool(prefs, "ytdl_nightly", false)

    /** Minutes the sleep timer dialog starts with. */
    var sleepMinutes by PrefInt(prefs, "s_sleep_min", 30)
}
