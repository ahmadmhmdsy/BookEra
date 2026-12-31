package app.bookera.domain.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MarginDetectorTest {
    private val paper = 0xFFF0E8D8.toInt()
    private val ink = 0xFF302820.toInt()

    private fun page(content: (x: Int, y: Int) -> Boolean) =
        IntArray(100 * 200) { if (content(it % 100, it / 100)) ink else paper }

    @Test
    fun `the paper around the text is measured and dust is ignored`() {
        val pixels = page { x, y -> (x in 20..89 && y in 30..179 && (x + y) % 3 == 0) || (x == 3 && y == 5) }
        assertEquals(PageMargins(0.2f, 0.15f, 0.1f, 0.1f), MarginDetector.marginsOf(pixels, 100, 200))
    }

    @Test
    fun `a blank page has no margins to offer`() {
        assertNull(MarginDetector.marginsOf(page { _, _ -> false }, 100, 200))
        assertNull(MarginDetector.marginsOf(IntArray(0), 0, 0))
    }

    @Test
    fun `a page filled to the edge has no margins to cut`() {
        assertNull(MarginDetector.marginsOf(page { _, _ -> true }, 100, 200))
    }

    @Test
    fun `the crop never cuts into the page with the smallest margin`() {
        val crop = MarginDetector.combine(
            listOf(
                PageMargins(0.2f, 0.1f, 0.1f, 0.3f),
                PageMargins(0.1f, 0.2f, 0.2f, 0.005f),
                PageMargins(0f, 0f, 0f, 0f)
            )
        )
        assertEquals(0.09f, crop.left, 0.0001f)
        assertEquals(0.09f, crop.top, 0.0001f)
        assertEquals(0.09f, crop.right, 0.0001f)
        assertEquals(0f, crop.bottom, 0f)
    }

    @Test
    fun `pages filled to the edge are not cropped`() {
        assertEquals(PageMargins.NONE, MarginDetector.combine(List(3) { PageMargins.NONE }))
        assertEquals(PageMargins.NONE, MarginDetector.combine(emptyList()))
    }

    @Test
    fun `samples cover the whole book without its covers`() {
        assertEquals(listOf(0), MarginDetector.samplePages(1))
        assertEquals(listOf(0, 1), MarginDetector.samplePages(2))
        assertEquals(listOf(1), MarginDetector.samplePages(3))
        assertEquals(listOf(1, 2, 3), MarginDetector.samplePages(5))
        val many = MarginDetector.samplePages(500)
        assertEquals(12, many.distinct().size)
        assertEquals(1, many.first())
        assertEquals(498, many.last())
        assertEquals(emptyList<Int>(), MarginDetector.samplePages(0))
    }
}
