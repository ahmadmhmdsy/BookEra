package app.bookera.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import app.bookera.data.local.entity.PageViewEntity

@Dao
interface PageViewDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(pageView: PageViewEntity)

    @Query("SELECT * FROM page_views")
    suspend fun getAll(): List<PageViewEntity>

    @Query("SELECT * FROM page_views WHERE fileHash = :fileHash")
    suspend fun getByFileHash(fileHash: String): PageViewEntity?
}
