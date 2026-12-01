package com.varispeed.player.data

import kotlin.math.abs

/** Lists built from play history. They update themselves as you listen. */
enum class SmartKind(val label: String, val blurb: String) {
    Favorites("Favorites", "Songs you have hearted"),
    DailyMix("Daily mix", "A fresh mix each day: favorites, familiar songs you haven't heard lately, and a few you've never played"),
    Rediscover("Rediscover", "Songs you played a lot, but not in the last 3 months"),
    MostPlayed("Most played", "Your top songs by play count"),
    RecentlyPlayed("Recently played", "Latest first"),
    NeverPlayed("Never played", "Songs with no counted plays yet"),
    SavedSpeed("Saved speed", "Songs that remember a varispeed setting"),
    RecentlyAdded("Recently added", "Newest files first"),
    Duplicates("Duplicates", "Songs with the same title and artist, listed with their file paths"),
    NoAlbum("No album", "Songs with no album tag"),
    NoArtist("No artist", "Songs with no artist tag"),
    NoAlbumArtist("No album artist", "Songs with no album artist tag"),
    NoYear("No year", "Songs with no year tag"),
    NoGenre("No genre", "Songs with no genre tag"),
}

/** Lists that point out missing tags; shown under Playlists > Tidy. */
val TIDY_KINDS = setOf(SmartKind.Duplicates, SmartKind.NoAlbum, SmartKind.NoArtist, SmartKind.NoAlbumArtist, SmartKind.NoYear, SmartKind.NoGenre)

private const val DAY_MS = 86_400_000L

/** Picks up to [n] items at random without repeats; heavier [weight] means more likely (Efraimidis-Spirakis). */
private fun <T> sample(items: List<T>, n: Int, rnd: java.util.Random, weight: (T) -> Double): List<T> =
    items.map { it to Math.pow(rnd.nextDouble().coerceAtLeast(1e-9), 1.0 / weight(it).coerceAtLeast(0.01)) }
        .sortedByDescending { it.second }.take(n).map { it.first }

/** A mix that stays the same for a day: about 40% favorites and most played, 40% familiar songs not heard for 2 weeks, 20% never played. */
private fun dailyMix(songs: List<Song>, stats: Map<String, StatsEntity>, favorites: Set<String>, now: Long, total: Int): List<Song> {
    val rnd = java.util.Random(now / DAY_MS)
    val unique = songs.distinctBy { it.statsKey }
    fun pc(s: Song) = stats[s.statsKey]?.playCount ?: 0
    fun lp(s: Song) = stats[s.statsKey]?.lastPlayed ?: 0L
    val picked = LinkedHashSet<Song>()
    picked += sample(unique.filter { it.statsKey in favorites || pc(it) >= 5 }, total * 4 / 10, rnd) { 1.0 + pc(it) + (if (it.statsKey in favorites) 5 else 0) }
    picked += sample(unique.filter { it !in picked && pc(it) >= 2 && lp(it) < now - 14 * DAY_MS }, total * 4 / 10, rnd) { 1.0 + pc(it) }
    picked += sample(unique.filter { it !in picked && pc(it) == 0 }, total * 2 / 10, rnd) { 1.0 }
    if (picked.size < total) picked += sample(unique.filter { it !in picked }, total - picked.size, rnd) { 1.0 + pc(it) }
    return picked.toMutableList().also { it.shuffle(rnd) }
}

/** Albums that have a name but are missing a year, genre or album artist, as one flat list (kept in album order). */
fun incompleteAlbumSongs(songs: List<Song>): List<Song> =
    songs.groupBy { it.albumId }.values
        .filter { g -> g[0].album.isNotBlank() && g[0].album != "Unknown album" && g.any { it.year == 0 || it.genre.isBlank() || it.albumArtist.isBlank() } }
        .sortedBy { it[0].album.lowercase() }
        .flatten()

/**
 * Songs to follow [seed]: same artist, genre, album artist and era score higher, favorites and often played songs get a boost,
 * and a little randomness keeps repeated asks from returning the same list.
 */
fun similarTo(seed: Song, songs: List<Song>, stats: Map<String, StatsEntity>, favorites: Set<String>, n: Int = 40): List<Song> {
    val rnd = java.util.Random()
    fun pc(s: Song) = stats[s.statsKey]?.playCount ?: 0
    return songs.asSequence()
        .filter { it.statsKey != seed.statsKey }
        .map { c ->
            var score = 0.0
            if (c.artist.equals(seed.artist, true)) score += 3.0
            if (seed.albumArtist.isNotBlank() && c.albumArtist.equals(seed.albumArtist, true)) score += 1.0
            if (seed.genre.isNotBlank() && c.genre.equals(seed.genre, true)) score += 2.0
            if (seed.year > 0 && c.year > 0 && abs(c.year / 10 - seed.year / 10) == 0) score += 0.5
            if (c.albumId == seed.albumId) score += 0.5
            c to score
        }
        .filter { it.second >= 1.0 }
        .map { (c, base) ->
            val s = base + Math.log(1.0 + pc(c)) * 0.4 + (if (c.statsKey in favorites) 1.0 else 0.0) + rnd.nextDouble() * 1.5
            c to s
        }
        .sortedByDescending { it.second }
        .distinctBy { it.first.statsKey }
        .take(n).map { it.first }.toList()
}

fun smartList(kind: SmartKind, songs: List<Song>, stats: Map<String, StatsEntity>, favorites: Set<String> = emptySet(), limit: Int = 300, now: Long = System.currentTimeMillis()): List<Song> {
    fun st(s: Song) = stats[s.statsKey]
    return when (kind) {
        SmartKind.Favorites -> songs.filter { it.statsKey in favorites }
            .sortedWith(compareBy({ it.artist.lowercase() }, { it.album.lowercase() }, { it.trackNo }))
        SmartKind.Duplicates -> songs.groupBy { it.statsKey }.values.filter { it.size > 1 }
            .sortedBy { it[0].artist.lowercase() + "\u0001" + it[0].title.lowercase() }
            .flatMap { g -> g.sortedBy { it.path } }
        SmartKind.DailyMix -> dailyMix(songs, stats, favorites, now, 100)
        SmartKind.Rediscover -> songs.filter { (st(it)?.playCount ?: 0) >= 3 && (st(it)?.lastPlayed ?: 0L) in 1 until now - 90 * DAY_MS }.distinctBy { it.statsKey }
            .sortedWith(compareByDescending<Song> { st(it)?.playCount ?: 0 }.thenBy { st(it)?.lastPlayed ?: 0L }).take(limit)
        SmartKind.NoAlbum -> tidy(songs) { it.album.isBlank() || it.album == "Unknown album" }
        SmartKind.NoArtist -> tidy(songs) { it.artist.isBlank() || it.artist == "Unknown artist" }
        SmartKind.NoAlbumArtist -> tidy(songs) { it.albumArtist.isBlank() }
        SmartKind.NoYear -> tidy(songs) { it.year == 0 }
        SmartKind.NoGenre -> tidy(songs) { it.genre.isBlank() }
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

private fun tidy(songs: List<Song>, missing: (Song) -> Boolean): List<Song> =
    songs.filter(missing).sortedWith(compareBy({ it.artist.lowercase() }, { it.album.lowercase() }, { it.disc }, { it.trackNo }))
