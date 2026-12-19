package app.bookera.data.local.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import app.bookera.data.local.entity.AnnotationEntity
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.AnnotationKind
import kotlinx.coroutines.flow.Flow

@Dao
interface AnnotationDao {
    @Query(
        """
        SELECT * FROM annotations
        WHERE (:fileHash IS NULL OR fileHash = :fileHash)
          AND (:colorKey IS NULL OR colorKey = :colorKey)
          AND (:kind IS NULL OR kind = :kind)
        ORDER BY
          CASE WHEN :fileHash IS NULL THEN LOWER(bookTitleSnapshot) ELSE '' END ASC,
          CASE WHEN :fileHash IS NULL THEN fileHash ELSE '' END ASC,
          createdAt DESC,
          id DESC
        """
    )
    fun pagingAnnotations(
        fileHash: String?,
        colorKey: AnnotationColorKey?,
        kind: AnnotationKind?
    ): PagingSource<Int, AnnotationEntity>

    @Query(
        """
        SELECT * FROM annotations
        WHERE (:colorKey IS NULL OR colorKey = :colorKey)
          AND (:kind IS NULL OR kind = :kind)
        ORDER BY LOWER(bookTitleSnapshot) ASC, fileHash ASC, createdAt DESC, id DESC
        """
    )
    suspend fun getAllFiltered(
        colorKey: AnnotationColorKey?,
        kind: AnnotationKind?
    ): List<AnnotationEntity>

    @Query("SELECT * FROM annotations ORDER BY id ASC")
    suspend fun getAll(): List<AnnotationEntity>

    @Query("SELECT * FROM annotations WHERE fileHash = :fileHash ORDER BY createdAt DESC, id DESC")
    fun observeByFileHash(fileHash: String): Flow<List<AnnotationEntity>>

    @Query("SELECT * FROM annotations WHERE fileHash = :fileHash ORDER BY createdAt DESC, id DESC")
    suspend fun getListByFileHash(fileHash: String): List<AnnotationEntity>

    @Query("SELECT * FROM annotations WHERE id = :id")
    suspend fun getById(id: Long): AnnotationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(annotation: AnnotationEntity): Long

    @Update
    suspend fun update(annotation: AnnotationEntity)

    @Query("DELETE FROM annotations WHERE id = :id")
    suspend fun deleteById(id: Long)
}
