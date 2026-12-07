package com.varispeed.player.playback

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import com.varispeed.player.audio.EffectsParams
import com.varispeed.player.data.AppSettings
import kotlin.math.log10

/**
 * Volume levelling from ReplayGain tags (track or album gain, in MP3 / FLAC / Ogg / M4A files). The gain is added in the
 * effects stage, so quiet songs are lifted (with the limiter catching peaks) and loud ones turned down.
 */
@UnstableApi
class ReplayGain(
    private val player: Player,
    private val params: EffectsParams,
    private val settings: AppSettings,
    private val scanner: LoudnessScanner? = null,
) : Player.Listener {

    private class Tags(val track: Double?, val album: Double?, val trackPeak: Double?, val albumPeak: Double?)

    private val cache = HashMap<String, Tags>()

    /** What is being applied to the current song right now, in dB, or null when nothing is. */
    var appliedDb by mutableStateOf<Double?>(null)
        private set

    /** True when the current song had no usable tags. */
    var untagged by mutableStateOf(false)
        private set

    init {
        player.addListener(this)
        scanner?.onResult = { path -> if (player.currentMediaItem?.mediaId == path) refresh() }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = refresh()

    override fun onTracksChanged(tracks: Tracks) {
        val id = player.currentMediaItem?.mediaId ?: return
        var t: Double? = null; var a: Double? = null; var tp: Double? = null; var ap: Double? = null
        for (g in tracks.groups) {
            if (g.type != C.TRACK_TYPE_AUDIO) continue
            for (i in 0 until g.length) {
                val md = g.getTrackFormat(i).metadata ?: continue
                for (j in 0 until md.length()) {
                    val (key, value) = keyValue(md.get(j)) ?: continue
                    when (key.uppercase()) {
                        "REPLAYGAIN_TRACK_GAIN" -> t = t ?: parse(value)
                        "REPLAYGAIN_ALBUM_GAIN" -> a = a ?: parse(value)
                        "REPLAYGAIN_TRACK_PEAK" -> tp = tp ?: parse(value)
                        "REPLAYGAIN_ALBUM_PEAK" -> ap = ap ?: parse(value)
                    }
                }
            }
        }
        cache[id] = Tags(t, a, tp, ap)
        refresh()
    }

    private fun keyValue(e: Metadata.Entry): Pair<String, String>? = when (e) {
        is TextInformationFrame -> if (e.id == "TXXX") e.description?.let { d -> e.values.firstOrNull()?.let { d to it } } else null
        is VorbisComment -> e.key to e.value
        is InternalFrame -> e.description to e.text
        else -> null
    }

    private fun parse(v: String): Double? = Regex("""-?\d+(?:[.,]\d+)?""").find(v)?.value?.replace(',', '.')?.toDoubleOrNull()

    /** Recomputes the gain for the current song (also called when the settings change). */
    fun refresh() {
        val mode = settings.rgMode
        val id = player.currentMediaItem?.mediaId
        var tags = id?.let { cache[it] }
        val scan = id?.let { scanner?.get(it) }
        if (tags != null && scan != null && tags.track == null && tags.album == null) tags = Tags(scan.gainDb, null, scan.peak, null)
        if (mode == 0 || id == null) { set(0.0, null, false); return }
        if (tags == null) { set(0.0, null, false); return } // tags not read yet; onTracksChanged will call again
        val useAlbum = mode == 2
        val gain = if (useAlbum) tags.album ?: tags.track else tags.track ?: tags.album
        if (gain == null) {
            val fb = settings.rgFallbackDb.toDouble()
            set(fb, fb, true)
            return
        }
        var db = gain + settings.rgPreampDb
        val peak = if (useAlbum) tags.albumPeak ?: tags.trackPeak else tags.trackPeak ?: tags.albumPeak
        // Without the output limiter, never boost a song past full scale.
        if (db > 0 && peak != null && peak > 0 && settings.outMode == 0) db = minOf(db, -20 * log10(peak))
        set(db, db, false)
    }

    private fun set(db: Double, shown: Double?, none: Boolean) {
        appliedDb = shown
        untagged = none
        params.setReplayGain(db)
    }
}
