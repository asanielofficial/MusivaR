package com.varispeed.player.data

/** Things the Tidy screen can help fix. */
enum class Issue(val label: String, val short: String) {
    NoCover("No cover", "cover"),
    NoAlbum("No album", "album"),
    NoArtist("No artist", "artist"),
    NoAlbumArtist("No album artist", "album artist"),
    NoYear("No year", "year"),
    NoGenre("No genre", "genre"),
    Duplicate("Duplicates", "duplicate"),
}

private fun hasNoAlbum(album: String) = album.isBlank() || album == "Unknown album"

/** What one file's tags are missing. Covers and duplicates depend on other things and are added by [tidyGroups]. */
fun tagIssues(s: Song): Set<Issue> = buildSet {
    if (hasNoAlbum(s.album)) add(Issue.NoAlbum)
    if (s.artist.isBlank() || s.artist == "Unknown artist") add(Issue.NoArtist)
    if (s.albumArtist.isBlank()) add(Issue.NoAlbumArtist)
    if (s.year == 0) add(Issue.NoYear)
    if (s.genre.isBlank()) add(Issue.NoGenre)
}

/** An album, or a single song that has no album, with the problems of each of its songs. */
class TidyGroup(
    val key: String,
    val title: String,
    val artist: String,
    val songs: List<Song>,
    val songIssues: Map<String, Set<Issue>>,
    /** True for a song without an album, which is fixed on its own. */
    val loose: Boolean,
    /** True when these are the copies of one song, listed together to compare. */
    val copies: Boolean = false,
) {
    fun count(issue: Issue) = songs.count { issue in songIssues[it.path].orEmpty() }
    val issues: List<Issue> = Issue.entries.filter { count(it) > 0 }
}

/** [noCover] holds the [coverKey]s of groups found to have no picture. */
fun coverKey(s: Song): String = if (hasNoAlbum(s.album)) "s" + s.path else "a" + s.albumId

fun tidyGroups(songs: List<Song>, noCover: Set<String> = emptySet()): List<TidyGroup> {
    val duplicates = songs.groupBy { it.statsKey }.values.filter { it.size > 1 }.flatten().mapTo(HashSet()) { it.path }
    return songs.groupBy { coverKey(it) }.map { (key, list) ->
        val sorted = list.sortedWith(compareBy({ it.disc }, { it.trackNo }, { it.path }))
        val first = sorted[0]
        val loose = hasNoAlbum(first.album)
        val issues = sorted.associate { s ->
            s.path to buildSet {
                addAll(tagIssues(s))
                if (key in noCover) add(Issue.NoCover)
                if (s.path in duplicates) add(Issue.Duplicate)
            }
        }
        val artist = sorted.map { it.albumArtist }.firstOrNull { it.isNotBlank() }
            ?: sorted.map { it.artist }.distinct().let { if (it.size == 1) it[0] else "Various artists" }
        TidyGroup(key, if (loose) first.title else first.album, artist, sorted, issues, loose)
    }.sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() }))
}

/**
 * Without a search, only groups that have something to fix are listed. With a search, anything whose album, artist, song
 * title or file name matches is listed, so a particular album can be fixed even when nothing is missing from it.
 */
fun filterTidy(groups: List<TidyGroup>, issue: Issue?, query: String): List<TidyGroup> {
    val tokens = queryTokens(query)
    // Copies of a song are often in different albums, so duplicates are regrouped to sit side by side.
    val listed = if (issue == Issue.Duplicate) copyGroups(groups) else groups
    return listed.filter { g ->
        (if (issue != null) issue in g.issues else tokens.isNotEmpty() || g.issues.isNotEmpty()) &&
            (tokens.isEmpty() || matchesAll(
                normalizeForSearch(g.title + " " + g.artist + " " + g.songs.joinToString(" ") { it.title + " " + it.artist + " " + it.path.substringAfterLast('/') }),
                tokens,
            ))
    }
}

private fun copyGroups(groups: List<TidyGroup>): List<TidyGroup> {
    val issues = HashMap<String, Set<Issue>>()
    groups.forEach { issues.putAll(it.songIssues) }
    return groups.flatMap { it.songs }.filter { Issue.Duplicate in issues[it.path].orEmpty() }
        .groupBy { it.statsKey }
        .map { (key, list) ->
            val sorted = list.sortedBy { it.path }
            TidyGroup("d$key", sorted[0].title, sorted[0].artist, sorted, sorted.associate { it.path to issues[it.path].orEmpty() }, loose = false, copies = true)
        }
        .sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() }))
}
