package app.bookera.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import app.bookera.core.contracts.Locator

@Entity(tableName = "reading_progress")
data class ReadingProgressEntity(
    @PrimaryKey val fileHash: String,
    val locatorJson: Locator,
    val totalProgression: Double,
    val updatedAt: Long
)
