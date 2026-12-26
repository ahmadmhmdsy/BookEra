package app.bookera.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import app.bookera.data.local.entity.ReaderRouteEntity

@Dao
interface ReaderRouteDao {
    @Query("SELECT * FROM reader_routes WHERE fileHash = :fileHash")
    suspend fun getByFileHash(fileHash: String): ReaderRouteEntity?

    @Query("SELECT * FROM reader_routes")
    suspend fun getAll(): List<ReaderRouteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(route: ReaderRouteEntity)
}
