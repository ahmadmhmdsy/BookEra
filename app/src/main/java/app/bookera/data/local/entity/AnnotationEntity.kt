package app.bookera.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.bookera.core.contracts.Locator
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.AnnotationKind
import app.bookera.domain.model.PageRect

@Entity(
    tableName = "annotations",
    indices = [
        Index(value = ["fileHash"])
    ]
)
data class AnnotationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val fileHash: String,
    val kind: AnnotationKind,
    val locatorJson: Locator,
    val endLocatorJson: Locator? = null,
    val quotedText: String? = null,
    val noteText: String? = null,
    val colorKey: AnnotationColorKey,
    val bookTitleSnapshot: String,
    val isOrphaned: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    /** Null for books without fixed pages. */
    val rects: List<PageRect>? = null
)
