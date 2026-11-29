package com.varispeed.player.data

import kotlin.math.abs

/** Lists built from play history. They update themselves as you listen. */
enum class SmartKind(val label: String, val blurb: String) {
    Favorites("Favorites", "Songs you have hearted"),
    MostPlayed("Most played", "Your top songs by play count"),
    RecentlyPlayed("Recently played", "Latest first"),
    NeverPlayed("Never played", "Songs with no counted plays yet"),
    SavedSpeed("Saved speed", "Songs that remember a varispeed setting"),
    RecentlyAdded("Recently added", "Newest files first"),
    Duplicates("Duplicates", "Songs with the same title and artist, listed with their file paths"),
}

fun smartList(kind: SmartKind, songs: List<Song>, stats: Map<String, StatsEntity>, favorites: Set<String> = emptySet(), limit: Int = 300): List<Song> {
    fun st(s: Song) = stats[s.statsKey]
    return when (kind) {
        SmartKind.Favorites -> songs.filter { it.statsKey in favorites }
            .sortedWith(compareBy({ it.artist.lowercase() }, { it.album.lowercase() }, { it.trackNo }))
        SmartKind.Duplicates -> songs.groupBy { it.statsKey }.values.filter { it.size > 1 }
            .sortedBy { it[0].artist.lowercase() + "\u0001" + it[0].title.lowercase() }
            .flatMap { g -> g.sortedBy { it.path } }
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
