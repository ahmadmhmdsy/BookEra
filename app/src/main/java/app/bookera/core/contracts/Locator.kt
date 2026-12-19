package app.bookera.core.contracts

import kotlinx.serialization.Serializable

@Serializable
data class Locator(
    val fileHash: String,
    val href: String? = null,        // chapter or resource id for reflowable formats
    val page: Int? = null,           // 0-based page for paged formats (PDF, CBZ, DjVu)
    val charOffset: Int? = null,     // offset inside the unit's plain text (reflowable)
    val progression: Double = 0.0,   // 0..1 inside the unit
    val totalProgression: Double = 0.0, // 0..1 inside the whole book
    val textBefore: String? = null,  // ~32 chars before the position or highlight
    val highlight: String? = null,   // highlighted text, if any
    val textAfter: String? = null    // ~32 chars after
)
