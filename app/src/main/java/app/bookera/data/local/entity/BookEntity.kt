package app.bookera.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.bookera.core.contracts.BookFormat
import app.bookera.domain.model.ReadingStatus

@Entity(
    tableName = "books",
    indices = [
        Index(value = ["fileHash"]),
        Index(value = ["readingStatus"]),
        Index(value = ["folderPath"])
    ]
)
data class BookEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val uri: String,
    val treeUri: String? = null,
    val fileHash: String,
    val displayName: String,
    val title: String,
    val author: String? = null,
    val series: String? = null,
    val seriesIndex: Float? = null,
    val language: String? = null,
    val format: BookFormat,
    val coverPath: String? = null,
    val fileSizeBytes: Long = 0L,
    val lastModifiedMs: Long = 0L,
    val folderPath: String? = null,
    val readingStatus: ReadingStatus = ReadingStatus.NONE,
    val isFavorite: Boolean = false,
    val isAvailable: Boolean = true,
    val isInTrash: Boolean = false,
    val addedAt: Long = System.currentTimeMillis(),
    val lastOpenedAt: Long? = null,
    val updatedAt: Long = addedAt
)
