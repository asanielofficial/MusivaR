package com.varispeed.player.widget

import android.content.Context
import com.varispeed.player.app
import java.util.Calendar

/** Numbers for the Stats widget, from the play log. Cached for a minute so redraws don't re-read the file. */
internal class StatsData(
    val today: Int, val week: Int,
    val topArtist: String, val topArtistPlays: Int, val topSong: String, val topSongPlays: Int,
)

internal object WidgetStats {
    private var cached: StatsData? = null
    private var at = 0L

    private fun pretty(s: String) = s.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

    fun get(ctx: Context): StatsData {
        val now = System.currentTimeMillis()
        cached?.let { if (now - at < 60_000) return it }
        val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val dayStart = cal.timeInMillis
        val weekStart = now - 7L * 86_400_000L
        var today = 0
        var week = 0
        val songs = HashMap<String, Int>()
        val artists = HashMap<String, Int>()
        for (e in runCatching { ctx.app.playLog.readAll() }.getOrDefault(emptyList())) {
            if (e.at >= dayStart) today++
            if (e.at >= weekStart) {
                week++
                songs[e.key] = (songs[e.key] ?: 0) + 1
                val artist = e.key.substringAfter('\u0001', "")
                if (artist.isNotBlank()) artists[artist] = (artists[artist] ?: 0) + 1
            }
        }
        val s = songs.maxByOrNull { it.value }
        val a = artists.maxByOrNull { it.value }
        val d = StatsData(
            today, week,
            a?.let { pretty(it.key) } ?: "", a?.value ?: 0,
            s?.let { pretty(it.key.substringBefore('\u0001')) } ?: "", s?.value ?: 0,
        )
        cached = d; at = now
        return d
    }

    fun invalidate() { cached = null }
}
