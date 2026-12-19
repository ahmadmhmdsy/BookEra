package app.bookera.data.local.entity

import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "book_collection_cross_ref",
    primaryKeys = ["collectionId", "fileHash"],
    indices = [
        Index(value = ["fileHash"])
    ]
)
data class BookCollectionCrossRef(
    val collectionId: Long,
    val fileHash: String
)
