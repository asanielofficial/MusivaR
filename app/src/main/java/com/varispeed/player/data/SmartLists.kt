package com.varispeed.player.data

import kotlin.math.abs

/** Lists built from play history. They update themselves as you listen. */
enum class SmartKind(val label: String, val blurb: String) {
    MostPlayed("Most played", "Your top songs by play count"),
    RecentlyPlayed("Recently played", "Latest first"),
    NeverPlayed("Never played", "Songs with no counted plays yet"),
    SavedSpeed("Saved speed", "Songs that remember a varispeed setting"),
    RecentlyAdded("Recently added", "Newest files first"),
}

fun smartList(kind: SmartKind, songs: List<Song>, stats: Map<String, StatsEntity>, limit: Int = 300): List<Song> {
    fun st(s: Song) = stats[s.statsKey]
    return when (kind) {
        SmartKind.MostPlayed -> songs.filter { (st(it)?.playCount ?: 0) > 0 }.distinctBy { it.statsKey }
            .sortedWith(compareByDescending<Song> { st(it)?.playCount ?: 0 }.thenByDescending { st(it)?.lastPlayed ?: 0L })
            .take(limit)
        SmartKind.RecentlyPlayed -> songs.filter { (st(it)?.lastPlayed ?: 0L) > 0L }.distinctBy { it.statsKey }
            .sortedByDescending { st(it)?.lastPlayed ?: 0L }.take(limit)
        SmartKind.NeverPlayed -> songs.filter { (st(it)?.playCount ?: 0) == 0 }
            .sortedWith(compareBy({ it.artist.lowercase() }, { it.album.lowercase() }, { it.trackNo }))
        SmartKind.SavedSpeed -> songs.filter { val r = st(it)?.rate; r != null && abs(r - 1.0) > 0.0005 }
            .sortedBy { st(it)?.rate ?: 1.0 }
        SmartKind.RecentlyAdded -> songs.sortedByDescending { it.dateAdded }.take(limit)
    }
}
