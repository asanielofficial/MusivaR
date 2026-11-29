package com.varispeed.player.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class Ranked(val title: String, val subtitle: String, val plays: Int, val song: Song? = null)

data class DayCount(val date: LocalDate, val plays: Int)

data class StatsSummary(
    val totalPlays: Int,
    val songsPlayed: Int,
    val songsTotal: Int,
    /** Plays x song length: an estimate, since partial listens count as full plays. */
    val listenedMs: Long,
    val libraryMs: Long,
    val last7: Int,
    val last30: Int,
    val loggedPlays: Int,
    val days: List<DayCount>,
    val topSongs: List<Ranked>,
    val topArtists: List<Ranked>,
    val topAlbums: List<Ranked>,
)

object ListeningStats {

    /**
     * Every artist with at least one play, most played first. [sinceMs] = null counts all time (from the saved
     * play counts); otherwise only plays in the log after that moment are counted.
     */
    fun artistRanking(songs: List<Song>, stats: Map<String, StatsEntity>, log: List<PlayEntry>, sinceMs: Long?): List<Ranked> {
        val unique = songs.distinctBy { it.statsKey }
        val counts = HashMap<String, Int>()
        if (sinceMs == null) {
            for (s in unique) {
                val p = stats[s.statsKey]?.playCount ?: 0
                if (p > 0) counts[s.artist] = (counts[s.artist] ?: 0) + p
            }
        } else {
            val artistOf = unique.associate { it.statsKey to it.artist }
            for (e in log) {
                if (e.at < sinceMs) continue
                val a = artistOf[e.key] ?: continue
                counts[a] = (counts[a] ?: 0) + 1
            }
        }
        return counts.map { (a, n) -> Ranked(a, "", n) }.sortedWith(compareByDescending<Ranked> { it.plays }.thenBy { it.title.lowercase() })
    }


    fun compute(
        songs: List<Song>,
        stats: Map<String, StatsEntity>,
        log: List<PlayEntry>,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
        top: Int = 10,
        dayCount: Int = 14,
    ): StatsSummary {
        // Files that share a title+artist share a history, so count each song once.
        val unique = songs.distinctBy { it.statsKey }
        fun plays(s: Song) = stats[s.statsKey]?.playCount ?: 0
        val played = unique.filter { plays(it) > 0 }

        val topSongs = played
            .sortedWith(compareByDescending<Song> { plays(it) }.thenByDescending { stats[it.statsKey]?.lastPlayed ?: 0L })
            .take(top)
            .map { Ranked(it.title, it.artist, plays(it), it) }

        val topArtists = played.groupBy { it.artist }
            .map { (artist, l) -> Ranked(artist, "${l.size} song${if (l.size == 1) "" else "s"} played", l.sumOf { plays(it) }) }
            .sortedByDescending { it.plays }.take(top)

        val topAlbums = played.groupBy { it.albumId }
            .map { (_, l) -> Ranked(l.first().album, l.first().artist, l.sumOf { plays(it) }) }
            .sortedByDescending { it.plays }.take(top)

        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val perDay = HashMap<LocalDate, Int>()
        for (e in log) {
            val d = Instant.ofEpochMilli(e.at).atZone(zone).toLocalDate()
            perDay[d] = (perDay[d] ?: 0) + 1
        }
        val days = (dayCount - 1 downTo 0).map { back -> today.minusDays(back.toLong()).let { DayCount(it, perDay[it] ?: 0) } }
        val last7 = (0 until 7).sumOf { perDay[today.minusDays(it.toLong())] ?: 0 }
        val last30 = (0 until 30).sumOf { perDay[today.minusDays(it.toLong())] ?: 0 }

        return StatsSummary(
            totalPlays = played.sumOf { plays(it) },
            songsPlayed = played.size,
            songsTotal = unique.size,
            listenedMs = played.sumOf { plays(it).toLong() * it.durationMs },
            libraryMs = unique.sumOf { it.durationMs },
            last7 = last7,
            last30 = last30,
            loggedPlays = log.size,
            days = days,
            topSongs = topSongs,
            topArtists = topArtists,
            topAlbums = topAlbums,
        )
    }
}
