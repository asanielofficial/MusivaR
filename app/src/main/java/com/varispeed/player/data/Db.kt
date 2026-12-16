package com.varispeed.player.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * Per-song listening data. The `path` column holds the history key (title + artist, see [statsKeyOf]);
 * older installs stored file paths there and are converted by [StatsKeys.migrateLegacy]. [rate] is the saved varispeed rate (null = 1.0). */
@Entity(tableName = "stats")
data class StatsEntity(
    @PrimaryKey val path: String,
    val playCount: Int = 0,
    val lastPlayed: Long = 0L,
    val rate: Double? = null,
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
)

@Entity(tableName = "playlist_items", indices = [Index("playlistId")])
data class PlaylistItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val path: String,
    val position: Int,
)

@Dao
abstract class StatsDao {
    @Query("SELECT * FROM stats")
    abstract fun observeAll(): Flow<List<StatsEntity>>

    @Query("SELECT * FROM stats")
    abstract suspend fun all(): List<StatsEntity>

    @Query("SELECT * FROM stats WHERE path = :path")
    abstract suspend fun get(path: String): StatsEntity?

    @Query("DELETE FROM stats WHERE path = :path")
    abstract suspend fun delete(path: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertIgnore(e: StatsEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsert(e: StatsEntity)

    @Query("UPDATE stats SET playCount = playCount + 1, lastPlayed = :t WHERE path = :path")
    abstract suspend fun bump(path: String, t: Long)

    @Query("UPDATE stats SET rate = :rate WHERE path = :path")
    abstract suspend fun setRate(path: String, rate: Double?)

    @Transaction
    open suspend fun recordPlay(path: String, t: Long) {
        insertIgnore(StatsEntity(path))
        bump(path, t)
    }

    @Transaction
    open suspend fun saveRate(path: String, rate: Double?) {
        insertIgnore(StatsEntity(path))
        setRate(path, rate)
    }
}

@Dao
abstract class PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY name COLLATE NOCASE")
    abstract fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists")
    abstract suspend fun allPlaylists(): List<PlaylistEntity>

    @Query("SELECT * FROM playlist_items")
    abstract fun observeAllItems(): Flow<List<PlaylistItemEntity>>

    @Query("SELECT * FROM playlist_items WHERE playlistId = :id ORDER BY position")
    abstract fun observeItems(id: Long): Flow<List<PlaylistItemEntity>>

    @Query("SELECT * FROM playlist_items WHERE playlistId = :id ORDER BY position")
    abstract suspend fun items(id: Long): List<PlaylistItemEntity>

    @Insert
    abstract suspend fun insertPlaylist(p: PlaylistEntity): Long

    @Insert
    abstract suspend fun insertItem(i: PlaylistItemEntity)

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_items WHERE playlistId = :id")
    abstract suspend fun nextPosition(id: Long): Int

    @Query("UPDATE playlist_items SET path = :new WHERE path = :old")
    abstract suspend fun repath(old: String, new: String)

    @Query("DELETE FROM playlist_items WHERE id = :itemId")
    abstract suspend fun deleteItem(itemId: Long)

    @Query("DELETE FROM playlist_items WHERE playlistId = :id")
    abstract suspend fun deleteItemsOf(id: Long)

    @Query("DELETE FROM playlists WHERE id = :id")
    abstract suspend fun deletePlaylistRow(id: Long)

    @Transaction
    open suspend fun addPath(playlistId: Long, path: String) {
        insertItem(PlaylistItemEntity(playlistId = playlistId, path = path, position = nextPosition(playlistId)))
    }

    @Transaction
    open suspend fun deletePlaylist(id: Long) {
        deleteItemsOf(id)
        deletePlaylistRow(id)
    }
}

@Database(
    entities = [StatsEntity::class, PlaylistEntity::class, PlaylistItemEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun statsDao(): StatsDao
    abstract fun playlistDao(): PlaylistDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "varispeed.db").build()
    }
}
