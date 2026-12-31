package app.bookera.domain.reader

import app.bookera.domain.model.PageRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageSlotsTest {
    @Test
    fun `pages that are not split keep their own numbers`() {
        val slots = PageSlots(totalUnits = 5)
        assertEquals(5, slots.count)
        for (page in 0 until 5) {
            assertEquals(page, slots.indexOf(page, half = 1))
            assertEquals(PageSlot(page, 0), slots.slotAt(page))
        }
        assertEquals(PageRegion.WHOLE, slots.regionOf(PageSlot(2, 0), isRtl = true))
    }

    @Test
    fun `a split page takes two places and every place leads back to it`() {
        val slots = PageSlots(totalUnits = 6, spreads = setOf(4, 1, 2))
        val expected = listOf(0 to 0, 1 to 0, 1 to 1, 2 to 0, 2 to 1, 3 to 0, 4 to 0, 4 to 1, 5 to 0)
        assertEquals(expected.size, slots.count)
        assertEquals(expected, List(slots.count) { slots.slotAt(it).run { unit to half } })
        assertEquals(expected.indices.toList(), expected.map { (unit, half) -> slots.indexOf(unit, half) })
        assertEquals(setOf(0, 8), setOf(slots.indexOf(0, 1), slots.indexOf(5, 1)))
    }

    @Test
    fun `the right half comes first in a book read from right to left`() {
        val slots = PageSlots(2, PageMargins(0.1f, 0.05f, 0.2f, 0.15f), setOf(1))
        val left = PageRegion(0.1f, 0.05f, 0.5f, 0.85f)
        val right = PageRegion(0.5f, 0.05f, 0.8f, 0.85f)
        assertEquals(left, slots.regionOf(PageSlot(1, 0), isRtl = false))
        assertEquals(right, slots.regionOf(PageSlot(1, 1), isRtl = false))
        assertEquals(right, slots.regionOf(PageSlot(1, 0), isRtl = true))
        assertEquals(left, slots.regionOf(PageSlot(1, 1), isRtl = true))
        assertEquals(PageRegion(0.1f, 0.05f, 0.8f, 0.85f), slots.regionOf(PageSlot(0, 0), isRtl = true))
    }

    @Test
    fun `a word is looked for in the half where it stands`() {
        val slots = PageSlots(2, spreads = setOf(1))
        val onTheRight = PageRect(0.7f, 0.1f, 0.8f, 0.2f)
        assertEquals(1, slots.halfShowing(1, onTheRight, isRtl = false))
        assertEquals(0, slots.halfShowing(1, onTheRight, isRtl = true))
        assertEquals(0, slots.halfShowing(0, onTheRight, isRtl = false))
    }

    @Test
    fun `margins always leave some of the page`() {
        assertEquals(PageMargins(0f, 0.4f, 0f, 0.2f), PageMargins(-1f, 0.9f, Float.NaN, 0.2f).coerced())
    }

    @Test
    fun `covers stay whole and only inner pages can be split`() {
        assertFalse(isSpreadCandidate(0, 5))
        assertTrue(isSpreadCandidate(1, 5))
        assertTrue(isSpreadCandidate(3, 5))
        assertFalse(isSpreadCandidate(4, 5))
        assertFalse(isSpreadCandidate(-1, 5))
        assertFalse(isSpreadCandidate(5, 5))

        assertTrue(isSpreadCandidate(1, 3))
        assertFalse(isSpreadCandidate(0, 3))
        assertFalse(isSpreadCandidate(2, 3))

        // A two-page document is all content, with no separate cover.
        assertTrue(isSpreadCandidate(0, 2))
        assertTrue(isSpreadCandidate(1, 2))
        assertFalse(isSpreadCandidate(0, 1))
    }
}
