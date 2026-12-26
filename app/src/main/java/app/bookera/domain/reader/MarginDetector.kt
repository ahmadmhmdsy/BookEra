package app.bookera.domain.reader

import kotlin.math.abs

/** Finds the empty paper around the content of scanned or printed pages. */
object MarginDetector {
    private const val MAX_SAMPLES = 12
    private const val INK_DIFFERENCE = 32
    private const val MIN_INK_SHARE = 0.01f
    private const val PADDING = 0.01f
    private const val FULL_PAGE_MARGIN = 0.01f

    /** Pages worth looking at: spread over the book, without the covers when there are other pages. */
    fun samplePages(totalUnits: Int): List<Int> {
        val pages = if (totalUnits > 2) 1..totalUnits - 2 else 0 until totalUnits
        val count = pages.count()
        if (count <= MAX_SAMPLES) return pages.toList()
        return List(MAX_SAMPLES) { pages.first + it * (count - 1) / (MAX_SAMPLES - 1) }
    }

    /** The empty margins of one page given as ARGB pixels, or null for a blank page. */
    fun marginsOf(pixels: IntArray, width: Int, height: Int): PageMargins? {
        if (width <= 0 || height <= 0) return null
        val light = IntArray(width * height) { brightness(pixels[it]) }
        val paper = paperBrightness(light)
        val inkInRow = IntArray(height)
        val inkInColumn = IntArray(width)
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (abs(light[y * width + x] - paper) > INK_DIFFERENCE) {
                    inkInRow[y]++
                    inkInColumn[x]++
                }
            }
        }
        // A few specks of dust are not content.
        val rowInk = maxOf(2, (width * MIN_INK_SHARE).toInt())
        val columnInk = maxOf(2, (height * MIN_INK_SHARE).toInt())
        val top = inkInRow.indexOfFirst { it >= rowInk }
        val left = inkInColumn.indexOfFirst { it >= columnInk }
        if (top < 0 || left < 0) return null
        return PageMargins(
            left = left.toFloat() / width,
            top = top.toFloat() / height,
            right = (width - 1 - inkInColumn.indexOfLast { it >= columnInk }).toFloat() / width,
            bottom = (height - 1 - inkInRow.indexOfLast { it >= rowInk }).toFloat() / height
        )
    }

    /**
     * One crop that suits all [pages]: the smallest margin of each side, with a little air. Pages
     * filled to the edge, such as pictures, only count when there are no others.
     */
    fun combine(pages: List<PageMargins>): PageMargins {
        val withMargins = pages.filterNot { page ->
            maxOf(page.left, page.top, page.right, page.bottom) < FULL_PAGE_MARGIN
        }
        if (withMargins.isEmpty()) return PageMargins.NONE
        return PageMargins(
            left = withMargins.minOf { it.left } - PADDING,
            top = withMargins.minOf { it.top } - PADDING,
            right = withMargins.minOf { it.right } - PADDING,
            bottom = withMargins.minOf { it.bottom } - PADDING
        ).coerced()
    }

    private fun brightness(argb: Int): Int =
        ((argb shr 16 and 0xFF) * 299 + (argb shr 8 and 0xFF) * 587 + (argb and 0xFF) * 114) / 1000

    /** The most common brightness, in steps of 16 so that uneven paper still counts as one. */
    private fun paperBrightness(light: IntArray): Int {
        val steps = IntArray(16)
        light.forEach { steps[it / 16]++ }
        val common = steps.indices.maxBy { steps[it] }
        var sum = 0L
        light.forEach { if (it / 16 == common) sum += it }
        return (sum / steps[common]).toInt()
    }
}
