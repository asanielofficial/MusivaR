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
