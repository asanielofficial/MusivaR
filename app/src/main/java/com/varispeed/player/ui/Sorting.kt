package com.varispeed.player.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.varispeed.player.app
import com.varispeed.player.data.Song
import com.varispeed.player.data.StatsEntity
import java.io.File

/** Things a list can be sorted by. Each tab offers the ones that make sense for it. */
enum class SortField(val label: String, val ascDefault: Boolean) {
    Name("Name", true), Title("Title", true), Path("File name", true),
    Artist("Artist", true), Album("Album", true), Year("Year", false),
    Added("Date added", false), Created("Date created", false), Length("Length", false), Tracks("Number of songs", false),
    MostPlayed("Most played", false), LastPlayed("Last played", false), Size("File size", false), Format("Format", true),
}

data class Sort(val field: SortField, val asc: Boolean)

val SONG_FIELDS = listOf(
    SortField.Title, SortField.Artist, SortField.Album, SortField.Year, SortField.Added, SortField.Length,
    SortField.MostPlayed, SortField.LastPlayed, SortField.Size, SortField.Format,
)
val ALBUM_FIELDS = listOf(SortField.Name, SortField.Artist, SortField.Year, SortField.Added, SortField.Length, SortField.Tracks, SortField.MostPlayed, SortField.LastPlayed)
val ARTIST_FIELDS = listOf(SortField.Name, SortField.Added, SortField.Length, SortField.Tracks, SortField.MostPlayed, SortField.LastPlayed)
val GENRE_FIELDS = listOf(SortField.Name, SortField.Added, SortField.Length, SortField.Tracks, SortField.MostPlayed, SortField.LastPlayed)
val FOLDER_FIELDS = listOf(
    SortField.Path, SortField.Artist, SortField.Album, SortField.Year, SortField.Added, SortField.Length, SortField.Tracks,
    SortField.MostPlayed, SortField.LastPlayed, SortField.Size, SortField.Format,
)
val PLAYLIST_FIELDS = listOf(SortField.Name, SortField.Created, SortField.Tracks, SortField.Length)
val DETAIL_FIELDS = listOf(SortField.Title, SortField.Artist, SortField.Album, SortField.Year, SortField.Added, SortField.Length, SortField.MostPlayed, SortField.LastPlayed)

/** A sort that is remembered per tab. */
class SortHolder(initial: Sort, private val save: (Sort) -> Unit) {
    var value by mutableStateOf(initial)
        private set
    fun set(v: Sort) { value = v; save(v) }
}

/** [default] is used the first time; after that the tab's last choice. */
@Composable
fun rememberSort(tab: String, default: Sort): SortHolder {
    val s = LocalContext.current.app.settings
    return remember(tab) {
        val saved = s.sortPref(tab)?.split(':')
        val f = saved?.getOrNull(0)?.let { n -> SortField.entries.firstOrNull { it.name == n } }
        SortHolder(if (f != null) Sort(f, saved.getOrNull(1) != "0") else default) { v -> s.setSortPref(tab, "${v.field.name}:${if (v.asc) 1 else 0}") }
    }
}

/** A button showing the current sort with an arrow; its menu lists [fields], and choosing the active one again flips the direction. */
@Composable
fun SortButton(sort: Sort, fields: List<SortField>, modifier: Modifier = Modifier, label: String? = null, onDefault: (() -> Unit)? = null, onChange: (Sort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        AppButton(onClick = { open = true }) { Text(label ?: "${sort.field.label} ${if (sort.asc) "↑" else "↓"}", maxLines = 1) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (onDefault != null) DropdownMenuItem(text = { Text("Default order") }, onClick = { open = false; onDefault() })
            fields.forEach { f ->
                val active = f == sort.field
                DropdownMenuItem(
                    text = { Text(if (active) "${f.label} ${if (sort.asc) "↑ (tap for ↓)" else "↓ (tap for ↑)"}" else f.label) },
                    onClick = { open = false; onChange(if (active) sort.copy(asc = !sort.asc) else Sort(f, f.ascDefault)) },
                )
            }
        }
    }
}

@Suppress("UNCHECKED_CAST")
private fun cmp(a: Comparable<*>?, b: Comparable<*>?, asc: Boolean): Int {
    if (a == null && b == null) return 0
    if (a == null) return 1 // unknown values always go last
    if (b == null) return -1
    val c = (a as Comparable<Any>).compareTo(b as Any)
    return if (asc) c else -c
}

private val songTie = compareBy<Song>({ it.artist.lowercase() }, { it.album.lowercase() }, { it.disc }, { it.trackNo }, { it.title.lowercase() })

fun sortSongs(list: List<Song>, sort: Sort, stats: Map<String, StatsEntity>): List<Song> {
    val f = sort.field
    fun key(x: Song): Comparable<*>? = when (f) {
        SortField.Title, SortField.Name -> x.title.lowercase()
        SortField.Path -> x.path.lowercase()
        SortField.Artist -> x.artist.lowercase().ifBlank { null }
        SortField.Album -> x.album.lowercase().ifBlank { null }
        SortField.Year -> x.year.takeIf { it > 0 }
        SortField.Added, SortField.Created -> x.dateAdded.takeIf { it > 0 }
        SortField.Length -> x.durationMs.takeIf { it > 0 }
        SortField.Tracks -> x.trackNo.takeIf { it > 0 }
        SortField.MostPlayed -> stats[x.statsKey]?.playCount ?: 0
        SortField.LastPlayed -> stats[x.statsKey]?.lastPlayed?.takeIf { it > 0 }
        SortField.Size -> if (x.isOnline) null else File(x.path).length().takeIf { it > 0 }
        SortField.Format -> if (x.isOnline) null else x.path.substringAfterLast('.', "").lowercase().ifEmpty { null }
    }
    val keyed = list.map { it to key(it) }
    return keyed.sortedWith { a, b ->
        val c = cmp(a.second, b.second, sort.asc)
        if (c != 0) c else songTie.compare(a.first, b.first)
    }.map { it.first }
}

/** A sortable value for a whole group of songs (an album, an artist, a folder...). */
fun groupKey(f: SortField, name: String, songs: List<Song>, stats: Map<String, StatsEntity>): Comparable<*>? = when (f) {
    SortField.Name, SortField.Title, SortField.Path, SortField.Album, SortField.Format, SortField.Size -> name.lowercase()
    SortField.Artist -> songs.firstOrNull { it.albumArtist.isNotBlank() }?.albumArtist?.lowercase() ?: songs.firstOrNull()?.artist?.lowercase()?.ifBlank { null }
    SortField.Year -> songs.maxOfOrNull { it.year }?.takeIf { it > 0 }
    SortField.Added, SortField.Created -> songs.maxOfOrNull { it.dateAdded }?.takeIf { it > 0 }
    SortField.Length -> songs.sumOf { it.durationMs }.takeIf { it > 0 }
    SortField.Tracks -> songs.size
    SortField.MostPlayed -> songs.sumOf { stats[it.statsKey]?.playCount ?: 0 }
    SortField.LastPlayed -> songs.maxOfOrNull { stats[it.statsKey]?.lastPlayed ?: 0L }?.takeIf { it > 0 }
}

fun <T> sortByGroup(list: List<T>, sort: Sort, name: (T) -> String, songs: (T) -> List<Song>, stats: Map<String, StatsEntity>): List<T> {
    val keyed = list.map { it to groupKey(sort.field, name(it), songs(it), stats) }
    return keyed.sortedWith { a, b ->
        val c = cmp(a.second, b.second, sort.asc)
        if (c != 0) c else name(a.first).lowercase().compareTo(name(b.first).lowercase())
    }.map { it.first }
}


private fun date(sec: Long) = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(sec * 1000))
private fun dateTime(ms: Long) = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(ms))
private fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
private fun bytes(n: Long): String = when {
    n >= 1 shl 20 -> "%.1f MB".format(n / 1048576.0)
    n >= 1 shl 10 -> "%d KB".format(n / 1024)
    else -> "$n B"
}

/** The line shown under a song while the list is sorted by [f], or null when the field is already visible (title, artist, album). */
fun songInfo(s: Song, f: SortField, stats: Map<String, StatsEntity>): String? = when (f) {
    SortField.Added, SortField.Created -> if (s.dateAdded > 0) "Added ${date(s.dateAdded)}" else "Date added unknown"
    SortField.Length -> if (s.durationMs > 0) "Length ${clock(s.durationMs)}" else null
    SortField.Year -> if (s.year > 0) "Year ${s.year}" else "Year not tagged"
    SortField.MostPlayed -> (stats[s.statsKey]?.playCount ?: 0).let { if (it == 0) "Never played" else "Played $it×" }
    SortField.LastPlayed -> stats[s.statsKey]?.lastPlayed?.takeIf { it > 0 }?.let { "Last played ${dateTime(it)}" } ?: "Never played"
    SortField.Size -> if (s.isOnline) "Online, not a file" else File(s.path).length().takeIf { it > 0 }?.let { "Size ${bytes(it)}" }
    SortField.Format -> if (s.isOnline) "Online" else s.path.substringAfterLast('.', "").uppercase().ifEmpty { null }?.let { "Format $it" }
    SortField.Tracks -> if (s.trackNo > 0) "Track ${s.trackNo}" else null
    else -> null
}

/** The line shown under an album, artist, folder or playlist while the list is sorted by [f]. */
fun groupInfo(songs: List<Song>, f: SortField, stats: Map<String, StatsEntity>): String? = when (f) {
    SortField.Year -> songs.maxOfOrNull { it.year }?.takeIf { it > 0 }?.let { "Year $it" } ?: "Year not tagged"
    SortField.Added -> songs.maxOfOrNull { it.dateAdded }?.takeIf { it > 0 }?.let { "Newest added ${date(it)}" }
    SortField.Length -> "Total ${clock(songs.sumOf { it.durationMs })}"
    SortField.Tracks -> "${songs.size} ${if (songs.size == 1) "song" else "songs"}"
    SortField.MostPlayed -> songs.sumOf { stats[it.statsKey]?.playCount ?: 0 }.let { if (it == 0) "Never played" else "Played $it× in total" }
    SortField.LastPlayed -> songs.maxOfOrNull { stats[it.statsKey]?.lastPlayed ?: 0L }?.takeIf { it > 0 }?.let { "Last played ${dateTime(it)}" } ?: "Never played"
    else -> null
}

/** The small accent-coloured line for the sort info. */
@Composable
fun InfoLine(text: String?) {
    if (text != null) Text(text, maxLines = 1, style = androidx.compose.material3.MaterialTheme.typography.labelSmall, color = LocalLuna.current.let { if (it.enabled) it.p.selection else androidx.compose.material3.MaterialTheme.colorScheme.primary })
}
