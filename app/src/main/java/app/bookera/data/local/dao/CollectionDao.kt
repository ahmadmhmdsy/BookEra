package app.bookera.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import app.bookera.data.local.entity.BookCollectionCrossRef
import app.bookera.data.local.entity.CollectionEntity
import kotlinx.coroutines.flow.Flow

data class CollectionWithCountRow(
    val id: Long,
    val name: String,
    val createdAt: Long,
    val bookCount: Int
)

@Dao
interface CollectionDao {
    @Query(
        """
        SELECT c.id, c.name, c.createdAt, COUNT(DISTINCT bc.fileHash) AS bookCount
        FROM collections c
        LEFT JOIN book_collection_cross_ref bc ON c.id = bc.collectionId
        GROUP BY c.id
        ORDER BY c.name COLLATE NOCASE ASC
        """
    )
    fun observeAll(): Flow<List<CollectionWithCountRow>>

    @Query("SELECT * FROM collections ORDER BY id ASC")
    suspend fun getAllCollections(): List<CollectionEntity>

    @Query("SELECT * FROM book_collection_cross_ref")
    suspend fun getAllCrossRefs(): List<BookCollectionCrossRef>

    @Query("SELECT collectionId FROM book_collection_cross_ref WHERE fileHash = :fileHash")
    fun observeCollectionIdsForBook(fileHash: String): Flow<List<Long>>

    @Query("SELECT collectionId FROM book_collection_cross_ref WHERE fileHash = :fileHash")
    suspend fun getCollectionIdsForBook(fileHash: String): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(collection: CollectionEntity): Long

    @Update
    suspend fun update(collection: CollectionEntity)

    @Query("UPDATE collections SET name = :name WHERE id = :collectionId")
    suspend fun rename(collectionId: Long, name: String)

    @Query("DELETE FROM collections WHERE id = :collectionId")
    suspend fun deleteById(collectionId: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addBookToCollection(crossRef: BookCollectionCrossRef)

    @Query("DELETE FROM book_collection_cross_ref WHERE collectionId = :collectionId AND fileHash = :fileHash")
    suspend fun removeBookFromCollection(collectionId: Long, fileHash: String)
}
