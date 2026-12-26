package app.bookera.domain.reader

import app.bookera.domain.model.PageRect

/** How much of each side of a page is cut away, as a fraction of its width or height. */
data class PageMargins(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 0f,
    val bottom: Float = 0f
) {
    /** Keeps every side between nothing and [MAX], so that some of the page is always left. */
    fun coerced() = PageMargins(limit(left), limit(top), limit(right), limit(bottom))

    private fun limit(value: Float) = if (value.isNaN()) 0f else value.coerceIn(0f, MAX)

    companion object {
        const val MAX = 0.4f
        val NONE = PageMargins()
    }
}

/** How the pages of one book are shown. */
data class PageView(
    val margins: PageMargins = PageMargins.NONE,
    val splitSpreads: Boolean = false
)

/** The part of a page that is shown, in fractions of the whole page. */
data class PageRegion(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    companion object {
        val WHOLE = PageRegion(0f, 0f, 1f, 1f)
    }
}

/** One place in the row of shown pages. [half] counts in reading order and is 0 for a page that isn't split. */
data class PageSlot(val unit: Int, val half: Int)

/**
 * Whether a page may be shown in two halves. The first and last pages are the covers of a book with
 * more than two pages and stay whole; a two-page document is treated as content throughout.
 */
fun isSpreadCandidate(unit: Int, totalUnits: Int): Boolean {
    if (unit !in 0 until totalUnits) return false
    return totalUnits == 2 || unit in 1 until totalUnits - 1
}

/**
 * The pages of a book in the order they are shown. A page in [spreads] is shown as two halves, so it
 * takes two places; every other page takes one.
 */
data class PageSlots(
    val totalUnits: Int,
    val margins: PageMargins = PageMargins.NONE,
    val spreads: Set<Int> = emptySet()
) {
    private val sortedSpreads = spreads.filter { it in 0 until totalUnits }.sorted().toIntArray()

    val count: Int get() = totalUnits + sortedSpreads.size

    fun isSplit(unit: Int): Boolean = sortedSpreads.binarySearch(unit) >= 0

    fun indexOf(unit: Int, half: Int = 0): Int {
        val found = sortedSpreads.binarySearch(unit)
        return if (found >= 0) unit + found + half.coerceIn(0, 1) else unit + (-found - 1)
    }

    fun slotAt(index: Int): PageSlot {
        // The first half of the k-th spread stands at sortedSpreads[k] + k.
        var low = 0
        var high = sortedSpreads.size
        while (low < high) {
            val middle = (low + high) / 2
            if (sortedSpreads[middle] + middle < index) low = middle + 1 else high = middle
        }
        val isSecondHalf = low > 0 && sortedSpreads[low - 1] + low == index
        return if (isSecondHalf) PageSlot(sortedSpreads[low - 1], 1) else PageSlot(index - low, 0)
    }

    fun regionOf(slot: PageSlot, isRtl: Boolean): PageRegion {
        val whole = PageRegion(margins.left, margins.top, 1f - margins.right, 1f - margins.bottom)
        if (!isSplit(slot.unit)) return whole
        val isRightHalf = (slot.half == 1) != isRtl
        return if (isRightHalf) whole.copy(left = 0.5f) else whole.copy(right = 0.5f)
    }

    /** The half of [unit] where most of [rect] stands. */
    fun halfShowing(unit: Int, rect: PageRect, isRtl: Boolean): Int {
        if (!isSplit(unit)) return 0
        val isRight = (rect.left + rect.right) / 2f >= 0.5f
        return if (isRight != isRtl) 1 else 0
    }
}
