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

    /** Characters as PDFium returned them for a real file: left, top, right and bottom in points. */
    private fun fromPdfium(vararg chars: Pair<Char, List<Float>>): PageText {
        val builder = PageTextBuilder(aspectRatio = 595f / 842f)
        chars.forEach { (char, box) ->
            val (left, top, right, bottom) = box
            builder.add(char, PageRect(left / 595f, 1f - top / 842f, right / 595f, 1f - bottom / 842f))
        }
        return builder.build()
    }

    @Test
    fun `the word Allah stored as one shape is read in the right order`() {
        val text = fromPdfium(
            '\u0647' to listOf(291.38f, 620.94f, 295.85f, 603.65f),
            '\u0644' to listOf(295.85f, 620.94f, 300.32f, 603.65f),
            '\u0644' to listOf(300.32f, 620.94f, 304.79f, 603.65f),
            '\u0627' to listOf(304.79f, 620.94f, 309.25f, 603.65f),
            '!' to listOf(286.85f, 615.47f, 288.63f, 603.62f)
        )
        assertEquals("\u0627\u0644\u0644\u0647!", text.text)
        // The whole shape is one letter for the handles.
        assertEquals(4, text.caretAt(292f / 595f, 1f - 610f / 842f))
        assertEquals(1, text.rectsFor(0, 1).size)
        assertEquals(291.38f / 595f, text.rectsFor(0, 1).single().left, 0.0001f)
    }

    @Test
    fun `marks stored in one shape with their letter follow it and do not split the word`() {
        val text = fromPdfium(
            '\u0627' to listOf(417.39f, 738.39f, 418.66f, 726.0f),
            '\u0644' to listOf(409.99f, 738.39f, 414.54f, 725.90f),
            '\u064E' to listOf(399.16f, 732.76f, 404.85f, 725.83f),
            '\u0651' to listOf(393.47f, 732.76f, 399.16f, 725.83f),
            '\u0635' to listOf(404.85f, 732.76f, 410.55f, 725.83f),
            ' ' to listOf(390.38f, 720.99f, 390.38f, 720.99f),
            '\u0652' to listOf(388.40f, 737.56f, 389.93f, 734.32f),
            '\u062D' to listOf(386.87f, 737.56f, 388.40f, 734.32f),
            ' ' to listOf(386.66f, 726.0f, 386.66f, 726.0f),
            '\u0631' to listOf(377.48f, 730.95f, 384.36f, 721.89f),
            '\u0627' to listOf(376.09f, 738.39f, 377.36f, 726.0f),
            '\u0650' to listOf(368.56f, 731.65f, 371.19f, 726.0f),
            '\u0621' to listOf(371.19f, 731.65f, 373.81f, 726.0f),
            ' ' to listOf(366.51f, 726.0f, 366.51f, 726.0f),
            '\u0645' to listOf(353.11f, 731.61f, 361.81f, 725.90f)
        )
        assertEquals(
            "\u0627\u0644\u0635\u064E\u0651\u062D\u0652\u0631\u0627\u0621\u0650 \u0645",
            text.text
        )
    }

    @Test
    fun `words that a file separates only by their place stay apart`() {
        val fatha = '\u064E' to listOf(300f, 712f, 306f, 700f)
        val beh = '\u0628' to listOf(306f, 712f, 312f, 700f)
        // A tight space on the same line.
        assertEquals(
            "\u0628\u064E \u0647",
            fromPdfium(fatha, beh, ' ' to listOf(299f, 700f, 299f, 700f), '\u0647' to listOf(286f, 712f, 296f, 700f)).text
        )
        // The end of a line, with the next line right below, also when only the mark has a place.
        val low = arrayOf(
            '\u0627' to listOf(320f, 712f, 322f, 700f),
            '\u0627' to listOf(316f, 712f, 318f, 700f),
            '\u064E' to listOf(308f, 712f, 310f, 709f),
            '\u0628' to listOf(306f, 712f, 308f, 709f)
        )
        val nextLine = '\u0645' to listOf(300f, 694f, 312f, 682f)
        assertEquals(
            "\u0627\u0627\u0628\u064E \u0645",
            fromPdfium(*low, '\r' to listOf(306f, 700f, 306f, 700f), nextLine).text
        )
        assertEquals(
            "\u0627\u0627\u0628\u064E \u0645",
            fromPdfium(*low, ' ' to listOf(306f, 700f, 306f, 700f), nextLine).text
        )
        // A space that is in the file, beside one that PDFium added.
        assertEquals(
            "\u0627\u0627\u0628\u064E \u0627",
            fromPdfium(
                *low,
                ' ' to listOf(305f, 700f, 305f, 700f),
                ' ' to listOf(303f, 700f, 306f, 700f),
                '\u0627' to listOf(302f, 712f, 303f, 700f)
            ).text
        )
    }

    @Test
    fun `words in small print stay apart below larger text`() {
        val body = Array(40) { i -> '\u0627' to listOf(500f - i * 5, 738.4f, 502f - i * 5, 726f) }
        val footnote = arrayOf(
            '\u0627' to listOf(376f, 108.7f, 377f, 100f),
            '\u0650' to listOf(370f, 103.96f, 371.8f, 100f),
            '\u0621' to listOf(371.8f, 103.96f, 373.6f, 100f),
            ' ' to listOf(369f, 100f, 369f, 100f),
            '\u0645' to listOf(359f, 103.96f, 365.27f, 100f),
            '\u0627' to listOf(357f, 108.7f, 358f, 100f)
        )
        assertEquals("\u0627\u0621\u0650 \u0645\u0627", fromPdfium(*body, *footnote).text.drop(40))
    }

    @Test
    fun `touching letters with a mark each keep their own mark`() {
        val text = fromPdfium(
            '\u064E' to listOf(306f, 712f, 308f, 700f),
            '\u0628' to listOf(304f, 712f, 306f, 700f),
            '\u064E' to listOf(302f, 712f, 304f, 700f),
            '\u0628' to listOf(300f, 712f, 302f, 700f)
        )
        assertEquals("\u0628\u064E\u0628\u064E", text.text)
    }
}
