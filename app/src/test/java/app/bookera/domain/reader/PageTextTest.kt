package app.bookera.domain.reader

import app.bookera.domain.model.PageRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageTextTest {

    /** Every character is 0.05 wide and 0.04 high. Arabic lines run from the right edge to the left. */
    private fun page(vararg lines: String, rtl: Boolean = false): PageText {
        val builder = PageTextBuilder(aspectRatio = 1f)
        lines.forEachIndexed { row, line ->
            val top = 0.1f * row + 0.1f
            line.forEachIndexed { i, char ->
                val left = if (rtl) 0.95f - 0.05f * i else 0.05f * i
                builder.add(char, if (char == ' ') null else PageRect(left, top, left + 0.05f, top + 0.04f))
            }
            builder.add('\r', null)
            builder.add('\n', null)
        }
        return builder.build()
    }

    @Test
    fun `text is cleaned while every letter keeps its place`() {
        val builder = PageTextBuilder(aspectRatio = 1f)
        val box = PageRect(0.1f, 0.1f, 0.2f, 0.2f)
        // A word split over two lines, a Latin ligature and the joined Arabic lam-alef.
        "exam\u0002\r\nple  \uFB01n \uFEFB".forEach { builder.add(it, box) }
        val text = builder.build()
        assertEquals("example fin لا", text.text)
        assertEquals(listOf(box), text.rectsFor(0, text.text.length))
        assertTrue(PageTextBuilder(1f).build().text.isEmpty())
    }

    @Test
    fun `a range gets one rectangle per line`() {
        val rects = page("one two", "three").rectsFor(4, 13)
        assertEquals(2, rects.size)
        assertEquals(0.2f, rects[0].left, 0.001f)
        assertEquals(0.35f, rects[0].right, 0.001f)
        assertEquals(0.0f, rects[1].left, 0.001f)
        assertEquals(0.25f, rects[1].right, 0.001f)
        assertEquals(emptyList<PageRect>(), page("one").rectsFor(2, 2))
        assertEquals(1, page("one").rectsFor(-5, 99).size)
    }

    @Test
    fun `a touch finds the letter under it and nothing on empty paper`() {
        val text = page("one two", "three")
        assertEquals(4, text.charAt(0.21f, 0.12f))
        assertEquals(8, text.charAt(0.01f, 0.22f))
        assertNull(text.charAt(0.9f, 0.9f))
        assertNull(PageTextBuilder(1f).build().charAt(0.5f, 0.5f))
    }

    @Test
    fun `handles follow the reading direction`() {
        val latin = page("one two")
        assertEquals(4, latin.caretAt(0.21f, 0.12f))
        assertEquals(5, latin.caretAt(0.24f, 0.12f))
        assertEquals(0.2f, checkNotNull(latin.handleLine(4, 7, atStart = true)).left, 0.001f)
        assertEquals(0.35f, checkNotNull(latin.handleLine(4, 7, atStart = false)).left, 0.001f)

        val arabic = page("كتاب جديد", rtl = true)
        // The first letter fills 0.95..1.0, and its start is on the right.
        assertEquals(0, arabic.caretAt(0.99f, 0.12f))
        assertEquals(1, arabic.caretAt(0.96f, 0.12f))
        assertEquals(1.0f, checkNotNull(arabic.handleLine(0, 4, atStart = true)).left, 0.001f)
        assertEquals(0.8f, checkNotNull(arabic.handleLine(0, 4, atStart = false)).left, 0.001f)
    }

    @Test
    fun `a handle never stops inside a ligature or between a letter and its marks`() {
        // Right to left: alef, lam-alef as one shape, a space, then beh with a tanwin above it.
        val builder = PageTextBuilder(aspectRatio = 1f)
        builder.add('\u0627', PageRect(0.90f, 0.1f, 0.95f, 0.14f))
        builder.add('\uFEFB', PageRect(0.80f, 0.1f, 0.90f, 0.14f))
        builder.add(' ', null)
        builder.add('\u0628', PageRect(0.60f, 0.1f, 0.70f, 0.14f))
        builder.add('\u064C', PageRect(0.64f, 0.08f, 0.66f, 0.09f))
        builder.add('.', PageRect(0.57f, 0.13f, 0.58f, 0.14f))
        val text = builder.build()
        assertEquals("\u0627\u0644\u0627 \u0628\u064C.", text.text)

        assertEquals(1, text.caretAt(0.89f, 0.12f))
        assertEquals(3, text.caretAt(0.81f, 0.12f))
        assertEquals(4, text.caretAt(0.69f, 0.12f))
        assertEquals(6, text.caretAt(0.61f, 0.12f))
        assertEquals(6, text.caretAt(0.645f, 0.085f))

        val afterMark = checkNotNull(text.handleLine(4, 6, atStart = false))
        assertEquals(0.60f, afterMark.left, 0.001f)
        assertEquals(0.14f, afterMark.bottom, 0.001f)
        // The full stop ends a right-to-left sentence, so its end is on the left.
        assertEquals(0.57f, checkNotNull(text.handleLine(4, 7, atStart = false)).left, 0.001f)
    }
}
