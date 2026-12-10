package com.varispeed.player.data

import android.content.ContentResolver
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/**
 * JSON export/import of play counts, saved rates and playlists, so listening data survives
 * reinstalls and phone changes.
 */
object Backup {

    suspend fun export(resolver: ContentResolver, uri: Uri, db: AppDatabase, log: PlayLog, favorites: Favorites? = null) {
        val root = JSONObject()
        root.put("version", 2) // 2: stats are keyed by title+artist ("key"); v1 used file paths

        val stats = JSONArray()
        for (s in db.statsDao().all()) {
            stats.put(
                JSONObject()
                    .put("key", s.path)
                    .put("playCount", s.playCount)
                    .put("lastPlayed", s.lastPlayed)
                    .put("rate", s.rate ?: JSONObject.NULL)
            )
        }
        root.put("stats", stats)

        val playlists = JSONArray()
        for (p in db.playlistDao().allPlaylists()) {
            val paths = JSONArray()
            db.playlistDao().items(p.id).forEach { paths.put(it.path) }
            playlists.put(JSONObject().put("name", p.name).put("paths", paths))
        }
        root.put("playlists", playlists)

        // Every counted play with its time, for the stats screen.
        val plays = JSONArray()
        for (e in log.readAll()) plays.put(JSONArray().put(e.at).put(e.key))
        root.put("plays", plays)

        root.put("favorites", JSONArray().also { a -> favorites?.keys?.forEach { a.put(it) } })

        resolver.openOutputStream(uri, "wt")?.use { it.write(root.toString(1).toByteArray()) }
            ?: error("Could not open the destination file")
    }

    /** Merges a backup into the database. Counts take the higher value, existing playlists are left alone. */
    suspend fun import(resolver: ContentResolver, uri: Uri, db: AppDatabase, songs: List<Song>, log: PlayLog, favorites: Favorites? = null): Pair<Int, Int> {
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Could not open the backup file")
        // A Musicolet backup (.zip) is converted on the spot.
        val root = if (MusicoletImport.looksLikeZip(bytes)) MusicoletImport.convert(bytes, java.io.File(System.getProperty("java.io.tmpdir") ?: "/data/local/tmp"))
        else JSONObject(bytes.decodeToString())

        var statCount = 0
        val byPath = songs.associateBy { it.path }
        val stats = root.optJSONArray("stats") ?: JSONArray()
        for (i in 0 until stats.length()) {
            val o = stats.getJSONObject(i)
            // v2 backups carry the history key; v1 backups carry file paths, which we translate via the library.
            val path = when {
                o.has("key") -> o.getString("key")
                o.has("title") -> statsKeyOf(o.getString("title"), o.optString("artist", "Unknown artist")) // e.g. converted Musicolet history
                else -> byPath[o.getString("path")]?.statsKey ?: continue
            }
            val incoming = StatsEntity(
                path = path,
                playCount = o.optInt("playCount", 0),
                lastPlayed = o.optLong("lastPlayed", 0L),
                rate = if (o.isNull("rate")) null else o.getDouble("rate"),
            )
            val existing = db.statsDao().get(path)
            val merged = if (existing == null) incoming else StatsEntity(
                path = path,
                playCount = maxOf(existing.playCount, incoming.playCount),
                lastPlayed = maxOf(existing.lastPlayed, incoming.lastPlayed),
                rate = incoming.rate ?: existing.rate,
            )
            db.statsDao().upsert(merged)
            statCount++
        }

        var playlistCount = 0
        val existingNames = db.playlistDao().allPlaylists().map { it.name.lowercase() }.toMutableSet()
        val playlists = root.optJSONArray("playlists") ?: JSONArray()
        for (i in 0 until playlists.length()) {
            val o = playlists.getJSONObject(i)
            val name = o.getString("name")
            if (name.lowercase() in existingNames) continue
            val id = db.playlistDao().insertPlaylist(PlaylistEntity(name = name))
            val paths = o.getJSONArray("paths")
            for (j in 0 until paths.length()) db.playlistDao().addPath(id, paths.getString(j))
            existingNames.add(name.lowercase())
            playlistCount++
        }
        val playArr = root.optJSONArray("plays")
        if (playArr != null) {
            val entries = ArrayList<PlayEntry>(playArr.length())
            for (i in 0 until playArr.length()) {
                val a = playArr.optJSONArray(i) ?: continue
                entries.add(PlayEntry(a.getLong(0), a.getString(1)))
            }
            log.merge(entries)
        }
        val favArr = root.optJSONArray("favorites")
        if (favArr != null && favorites != null) {
            favorites.merge(List(favArr.length()) { favArr.getString(it) }.filter { isStatsKey(it) })
        }
        val favSongs = root.optJSONArray("favoriteSongs")
        if (favSongs != null && favorites != null) {
            favorites.merge(List(favSongs.length()) { i -> favSongs.getJSONArray(i).let { statsKeyOf(it.getString(0), it.getString(1)) } })
        }
        return statCount to playlistCount
    }
}
