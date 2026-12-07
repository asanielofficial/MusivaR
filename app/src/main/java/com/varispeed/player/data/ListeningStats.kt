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

data class YearRecap(
    val year: Int,
    val plays: Int,
    val songsPlayed: Int,
    /** Songs whose first logged play was this year. */
    val newSongs: Int,
    val listenedMs: Long,
    val topSongs: List<Ranked>,
    val topArtists: List<Ranked>,
    val topAlbum: Ranked?,
    val topMonth: Pair<String, Int>?,
    val busiestDay: DayCount?,
    val longestStreak: Int,
)

object ListeningStats {

    /** Years that have at least one logged play, newest first. */
    fun years(log: List<PlayEntry>, zone: ZoneId = ZoneId.systemDefault()): List<Int> =
        log.map { Instant.ofEpochMilli(it.at).atZone(zone).year }.distinct().sortedDescending()

    /** Songs skipped most often (moved past before they counted as played). */
    fun mostSkipped(songs: List<Song>, skips: List<PlayEntry>, top: Int = 10): List<Ranked> {
        val by = songs.distinctBy { it.statsKey }.associateBy { it.statsKey }
        return skips.groupingBy { it.key }.eachCount().entries
            .mapNotNull { (k, n) -> by[k]?.let { Ranked(it.title, it.artist, n, it) } }
            .sortedByDescending { it.plays }.take(top)
    }

    /** A "year in music" summary built from the play log. */
    fun yearRecap(songs: List<Song>, log: List<PlayEntry>, year: Int, zone: ZoneId = ZoneId.systemDefault()): YearRecap {
        val by = songs.distinctBy { it.statsKey }.associateBy { it.statsKey }
        fun yearOf(e: PlayEntry) = Instant.ofEpochMilli(e.at).atZone(zone).year
        val inYear = log.filter { yearOf(it) == year && by.containsKey(it.key) }
        val firstYear = HashMap<String, Int>()
        for (e in log.sortedBy { it.at }) firstYear.putIfAbsent(e.key, yearOf(e))
        val counts = inYear.groupingBy { it.key }.eachCount()
        val topSongs = counts.entries.sortedByDescending { it.value }.take(5).mapNotNull { (k, n) -> by[k]?.let { Ranked(it.title, it.artist, n, it) } }
        val topArtists = inYear.groupingBy { by[it.key]!!.artist }.eachCount().entries.sortedByDescending { it.value }.take(5).map { Ranked(it.key, "", it.value) }
        val topAlbum = inYear.groupingBy { by[it.key]!!.albumId }.eachCount().entries.maxByOrNull { it.value }?.let { (id, n) ->
            by.values.firstOrNull { it.albumId == id }?.let { Ranked(it.album, it.artist, n) }
        }
        val perMonth = inYear.groupingBy { Instant.ofEpochMilli(it.at).atZone(zone).month }.eachCount()
        val topMonth = perMonth.entries.maxByOrNull { it.value }?.let {
            it.key.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault()) to it.value
        }
        val perDay = inYear.groupingBy { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() }.eachCount()
        val busiest = perDay.entries.maxByOrNull { it.value }?.let { DayCount(it.key, it.value) }
        var streak = 0; var best = 0; var prev: LocalDate? = null
        for (d in perDay.keys.sorted()) {
            streak = if (prev != null && prev.plusDays(1) == d) streak + 1 else 1
            best = maxOf(best, streak); prev = d
        }
        return YearRecap(
            year = year, plays = inYear.size, songsPlayed = counts.size,
            newSongs = counts.keys.count { firstYear[it] == year },
            listenedMs = counts.entries.sumOf { (k, n) -> n.toLong() * (by[k]?.durationMs ?: 0L) },
            topSongs = topSongs, topArtists = topArtists, topAlbum = topAlbum,
            topMonth = topMonth, busiestDay = busiest, longestStreak = best,
        )
    }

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
