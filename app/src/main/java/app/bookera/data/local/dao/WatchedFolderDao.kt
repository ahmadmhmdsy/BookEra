package app.bookera.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import app.bookera.data.local.entity.WatchedFolderEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WatchedFolderDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(folder: WatchedFolderEntity)

    @Query("SELECT * FROM watched_folders ORDER BY displayName COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<WatchedFolderEntity>>

    @Query("SELECT * FROM watched_folders ORDER BY displayName COLLATE NOCASE ASC")
    suspend fun getAll(): List<WatchedFolderEntity>

    @Query("SELECT * FROM watched_folders WHERE treeUri = :treeUri")
    suspend fun getByTreeUri(treeUri: String): WatchedFolderEntity?

    @Query("DELETE FROM watched_folders WHERE treeUri = :treeUri")
    suspend fun deleteByTreeUri(treeUri: String)
}
