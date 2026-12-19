package app.bookera.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import app.bookera.data.local.entity.ReadingProgressEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ReadingProgressDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(progress: ReadingProgressEntity)

    @Query("SELECT * FROM reading_progress")
    suspend fun getAllProgress(): List<ReadingProgressEntity>

    @Query("SELECT * FROM reading_progress WHERE fileHash = :fileHash")
    suspend fun getByFileHash(fileHash: String): ReadingProgressEntity?

    @Query("SELECT * FROM reading_progress WHERE fileHash = :fileHash")
    fun observeByFileHash(fileHash: String): Flow<ReadingProgressEntity?>

    @Query("DELETE FROM reading_progress WHERE fileHash = :fileHash")
    suspend fun deleteByFileHash(fileHash: String)
}
