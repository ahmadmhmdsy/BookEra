package app.bookera.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** The reader chosen for a book. Kept when the book leaves the library, like progress and notes. */
@Entity(tableName = "reader_routes")
data class ReaderRouteEntity(
    @PrimaryKey val fileHash: String,
    val engine: String,
    val updatedAt: Long
)
