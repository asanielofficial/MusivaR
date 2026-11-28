package com.varispeed.player.data

import androidx.room.withTransaction

/** Moves listening history between keys: the one-time path→title+artist conversion and tag-edit carry-over. */
object StatsKeys {

    /** Counts add up, last-played takes the later one, a saved rate on either side is kept. */
    private fun merge(key: String, existing: StatsEntity?, incoming: StatsEntity): StatsEntity =
        if (existing == null) incoming.copy(path = key) else StatsEntity(
            path = key,
            playCount = existing.playCount + incoming.playCount,
            lastPlayed = maxOf(existing.lastPlayed, incoming.lastPlayed),
            rate = existing.rate ?: incoming.rate,
        )

    /** Converts rows still keyed by file path (from earlier versions). Rows for files no longer in the library stay as they are. */
    suspend fun migrateLegacy(db: AppDatabase, songs: List<Song>) {
        val dao = db.statsDao()
        val legacy = dao.all().filter { !isStatsKey(it.path) }
        if (legacy.isEmpty() || songs.isEmpty()) return
        val byPath = songs.associateBy { it.path }
        db.withTransaction {
            for (row in legacy) {
                val key = byPath[row.path]?.statsKey ?: continue
                dao.upsert(merge(key, dao.get(key), row))
                dao.delete(row.path)
            }
        }
    }

    /** After a title/artist edit: history follows the song. [move] = false copies instead (another file still uses the old key). */
    suspend fun carryOver(db: AppDatabase, from: String, to: String, move: Boolean) {
        if (from == to) return
        val dao = db.statsDao()
        db.withTransaction {
            val row = dao.get(from) ?: return@withTransaction
            dao.upsert(merge(to, dao.get(to), row))
            if (move) dao.delete(from)
        }
    }
}
