package app.bookera.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** How the pages of a PDF or comic are cropped and split. Kept when the book leaves the library. */
@Entity(tableName = "page_views")
data class PageViewEntity(
    @PrimaryKey val fileHash: String,
    val marginLeft: Float,
    val marginTop: Float,
    val marginRight: Float,
    val marginBottom: Float,
    val splitSpreads: Boolean,
    val updatedAt: Long
)
