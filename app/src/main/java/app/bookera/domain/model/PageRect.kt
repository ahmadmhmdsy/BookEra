package app.bookera.domain.model

import kotlinx.serialization.Serializable

/** Part of a fixed page. All values are fractions of the page (0..1) from its top left corner. */
@Serializable
data class PageRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    fun contains(x: Float, y: Float): Boolean = x in left..right && y in top..bottom
}
