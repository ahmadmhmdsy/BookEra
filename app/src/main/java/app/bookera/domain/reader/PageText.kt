package app.bookera.domain.reader

import app.bookera.domain.model.PageRect
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.hypot

/** Optional capability for paged books whose pages contain real text. */
interface PageTextProvider {
    /** Null when the page does not exist, cannot be read or has no text (a scan). */
    suspend fun pageText(index: Int): PageText?
}

/**
 * The text of one page with the place of every character. [boxes] holds left, top, right and bottom
 * for each character as fractions of the page; spaces have no box (NaN).
 */
class PageText internal constructor(
    val text: String,
    private val boxes: FloatArray,
    /** Page width divided by its height, to compare horizontal and vertical distances. */
    private val aspectRatio: Float
) {
    init {
        require(boxes.size == text.length * 4) { "Every character needs a box" }
    }

    /** A usual character height on this page, so that small marks still belong to their line. */
    private val lineHeight: Float by lazy {
        usualHeight(text.indices.filter(::hasBox).map { bottom(it) - top(it) })
    }

    /** One rectangle per line, or more where the range is not continuous (mixed directions). */
    fun rectsFor(start: Int, end: Int): List<PageRect> {
        val result = mutableListOf<PageRect>()
        for (i in start.coerceAtLeast(0) until end.coerceAtMost(text.length)) {
            if (!hasBox(i)) continue
            val last = result.lastOrNull()
            if (last != null && continues(last, i)) {
                result[result.lastIndex] = PageRect(
                    left = minOf(last.left, left(i)),
                    top = minOf(last.top, top(i)),
                    right = maxOf(last.right, right(i)),
                    bottom = maxOf(last.bottom, bottom(i))
                )
            } else {
                result += PageRect(left(i), top(i), right(i), bottom(i))
            }
        }
        return result
    }

    private fun continues(rect: PageRect, i: Int): Boolean {
        val height = maxOf(lineHeight, rect.bottom - rect.top, bottom(i) - top(i))
        val centerDistance = abs((rect.top + rect.bottom) / 2f - (top(i) + bottom(i)) / 2f)
        val gap = maxOf(left(i) - rect.right, rect.left - right(i), 0f) * aspectRatio
        return centerDistance < height * 0.6f && gap <= height * 1.5f
    }

    /** The character under or right next to a point, or null when the point is on empty paper. */
    fun charAt(x: Float, y: Float): Int? =
        nearestChar(x, y)?.takeIf { distance(it, x, y) <= lineHeight }

    /** The place between two characters nearest to a point, for moving a selection handle. */
    fun caretAt(x: Float, y: Float): Int? {
        val letter = letterAround(nearestChar(x, y) ?: return null)
        val i = letter.first
        val inRightHalf = x > (left(i) + right(i)) / 2f
        return if (inRightHalf != isRtl(i)) letter.last + 1 else i
    }

    /** Where the selection handles of a range stand: a line as high as the character beside it. */
    fun handleLine(start: Int, end: Int, atStart: Boolean): PageRect? {
        val range = start.coerceAtLeast(0) until end.coerceAtMost(text.length)
        val edge = (if (atStart) range.firstOrNull(::hasBox) else range.lastOrNull(::hasBox)) ?: return null
        val i = letterAround(edge).first
        val x = if (atStart != isRtl(i)) left(i) else right(i)
        return PageRect(x, top(i), x, bottom(i))
    }

    /** A letter with its vowel marks, or all letters that share one shape (a ligature). No caret goes inside. */
    private fun letterAround(i: Int): IntRange {
        var first = i
        while (first > 0 && belongsToPrevious(first)) first--
        var last = i
        while (last < text.lastIndex && belongsToPrevious(last + 1)) last++
        return first..last
    }

    private fun belongsToPrevious(i: Int): Boolean = hasBox(i) && hasBox(i - 1) &&
        (isMark(i) || (0 until 4).all { boxes[i * 4 + it] == boxes[(i - 1) * 4 + it] })

    private fun isMark(i: Int) = Character.getType(text[i]) == Character.NON_SPACING_MARK.toInt()

    private fun nearestChar(x: Float, y: Float): Int? {
        var nearest: Int? = null
        var nearestDistance = Float.MAX_VALUE
        for (i in text.indices) {
            if (!hasBox(i)) continue
            val distance = distance(i, x, y)
            if (distance < nearestDistance) {
                nearest = i
                nearestDistance = distance
            }
        }
        return nearest
    }

    /** In page heights. Vertical distance counts double: beside a line is nearer than below it. */
    private fun distance(i: Int, x: Float, y: Float): Float {
        val dx = maxOf(left(i) - x, x - right(i), 0f) * aspectRatio
        val dy = maxOf(top(i) - y, y - bottom(i), 0f) * 2f
        return hypot(dx, dy)
    }

    /** Punctuation has no direction of its own and follows the letters around it; numbers run left to right. */
    private fun isRtl(i: Int): Boolean =
        if (text[i].isDigit()) {
            false
        } else {
            letterDirection(i)
                ?: (i - 1 downTo 0).firstNotNullOfOrNull(::letterDirection)
                ?: (i + 1..text.lastIndex).firstNotNullOfOrNull(::letterDirection)
                ?: false
        }

    /** True for right to left, null for a character that is not a letter. */
    private fun letterDirection(i: Int): Boolean? = when (Character.getDirectionality(text[i])) {
        Character.DIRECTIONALITY_RIGHT_TO_LEFT,
        Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> true
        Character.DIRECTIONALITY_LEFT_TO_RIGHT -> false
        else -> null
    }

    private fun hasBox(i: Int) = !boxes[i * 4].isNaN()
    private fun left(i: Int) = boxes[i * 4]
    private fun top(i: Int) = boxes[i * 4 + 1]
    private fun right(i: Int) = boxes[i * 4 + 2]
    private fun bottom(i: Int) = boxes[i * 4 + 3]
}

private fun usualHeight(heights: List<Float>): Float =
    if (heights.isEmpty()) 0f else heights.sorted()[heights.size * 3 / 4]

/** Collects the characters of a page in reading order and cleans them for search and copying. */
class PageTextBuilder(private val aspectRatio: Float) {
    private val text = StringBuilder()
    private val boxes = ArrayList<PageRect?>()
    private var joinNextLine = false

    /** Spaces that are not in the file: PDFium adds them, without a width, where it sees a wide gap. */
    private val guessedSpaces = mutableSetOf<Int>()

    fun add(char: Char, box: PageRect?) {
        when {
            // PDFium marks a hyphen that only splits a word at the end of a line.
            char == '\u0002' || char == '\uFFFE' -> joinNextLine = true
            char.isWhitespace() || char == '\u00A0' -> {
                if (!joinNextLine && text.isNotEmpty() && text.last() != ' ') {
                    if (char == ' ' && box != null && box.right - box.left < SAME_PLACE) guessedSpaces += text.length
                    append(' ', null)
                } else if (!joinNextLine && (box == null || box.right - box.left >= SAME_PLACE)) {
                    // A real space beside a guessed one.
                    guessedSpaces -= text.lastIndex
                }
            }
            char.isISOControl() || char == '\uFFFF' -> Unit
            else -> {
                joinNextLine = false
                if (isPresentationForm(char)) {
                    Normalizer.normalize(char.toString(), Normalizer.Form.NFKC)
                        .filterNot { it.isWhitespace() }
                        .forEach { append(it, box) }
                } else {
                    append(char, box)
                }
            }
        }
    }

    fun build(): PageText {
        joinSplitShapes()
        val flat = FloatArray(boxes.size * 4) { Float.NaN }
        boxes.forEachIndexed { i, box ->
            if (box != null) {
                flat[i * 4] = box.left
                flat[i * 4 + 1] = box.top
                flat[i * 4 + 2] = box.right
                flat[i * 4 + 3] = box.bottom
            }
        }
        return PageText(text.toString(), flat, aspectRatio)
    }

    private fun append(char: Char, box: PageRect?) {
        text.append(char)
        boxes += box
    }

    /**
     * One Arabic shape can stand for several characters: a letter with its marks, or the whole word
     * الله. PDFium cuts the place of such a shape into equal slices and can return the characters in
     * the wrong order. Letters are put back from right to left, and marks behind their letter.
     */
    private fun joinSplitShapes() {
        val wrongSpaces = mutableListOf<Int>()
        var start = 0
        while (start < text.length) {
            var end = start + 1
            while (end < text.length && isSliceBeside(start, end)) end++
            val found = (start until end).mapNotNull { i -> boxes[i]?.let { text[i] to it } }
            val slices = inReadingOrder(found)
            if (slices != found) {
                val shape = PageRect(
                    left = slices.minOf { it.second.left },
                    top = slices.first().second.top,
                    right = slices.maxOf { it.second.right },
                    bottom = slices.first().second.bottom
                )
                slices.forEachIndexed { i, (char, _) ->
                    text.setCharAt(start + i, char)
                    boxes[start + i] = shape
                }
                val lineHeight = lineHeightAround(start, shape)
                if (slices.any { isMark(it.first) } && shape.bottom - shape.top < lineHeight * MARK_HEIGHT) {
                    if (isWrongSpace(start - 1, lineHeight)) wrongSpaces += start - 1
                    if (isWrongSpace(end, lineHeight)) wrongSpaces += end
                }
            }
            start = end
        }
        wrongSpaces.distinct().sortedDescending().forEach {
            text.deleteCharAt(it)
            boxes.removeAt(it)
        }
    }

    /** Letters on the same line only: a footnote is smaller than the rest of its page. */
    private fun lineHeightAround(index: Int, shape: PageRect): Float {
        val reach = shape.bottom - shape.top
        val nearby = (index - NEARBY_CHARS).coerceAtLeast(0)..(index + NEARBY_CHARS).coerceAtMost(boxes.lastIndex)
        return usualHeight(
            nearby.mapNotNull { boxes[it] }
                .filter { it.bottom > shape.top - reach && it.top < shape.bottom + reach }
                .map { it.bottom - it.top }
        )
    }

    private fun inReadingOrder(slices: List<Pair<Char, PageRect>>): List<Pair<Char, PageRect>> {
        val sorted = slices.sortedByDescending { it.second.left }
        if (sorted.isEmpty() || !isMark(sorted.first().first)) return sorted
        val ordered = mutableListOf<Pair<Char, PageRect>>()
        val marks = mutableListOf<Pair<Char, PageRect>>()
        sorted.forEach { slice ->
            if (isMark(slice.first)) {
                marks += slice
            } else {
                ordered += slice
                ordered += marks
                marks.clear()
            }
        }
        return ordered + marks
    }

    /** Whether the character at [end] is a slice of the same shape as those from [start] on. */
    private fun isSliceBeside(start: Int, end: Int): Boolean {
        if (!isArabic(text[start]) || !isArabic(text[end])) return false
        val box = boxes[end] ?: return false
        return (start until end).any { other ->
            val slice = boxes[other] ?: return false
            same(slice.top, box.top) && same(slice.bottom, box.bottom) &&
                same(slice.right - slice.left, box.right - box.left) &&
                (same(slice.right, box.left) || same(slice.left, box.right))
        }
    }

    /**
     * Some files give a letter only the small place of its mark. The gap beside it then looks wide
     * enough for a space, although it is narrower than the letter and a space together.
     */
    private fun isWrongSpace(space: Int, lineHeight: Float): Boolean {
        if (space !in guessedSpaces) return false
        val before = boxes.getOrNull(space - 1) ?: return false
        val after = boxes.getOrNull(space + 1) ?: return false
        val sameLine = maxOf(before.top - after.bottom, after.top - before.bottom) < lineHeight * LINE_GAP
        val gap = maxOf(before.left - after.right, after.left - before.right) * aspectRatio
        return sameLine && gap < lineHeight * NARROW_GAP
    }

    private fun same(a: Float, b: Float) = abs(a - b) < SAME_PLACE

    private fun isArabic(char: Char) = char in '\u0600'..'\u06FF' && (char.isLetter() || isMark(char))

    private fun isMark(char: Char) = Character.getType(char) == Character.NON_SPACING_MARK.toInt()

    /** Letter shapes some PDFs store instead of letters: Latin ligatures and joined Arabic forms. */
    private fun isPresentationForm(char: Char): Boolean =
        char in '\uFB00'..'\uFDFF' || char in '\uFE70'..'\uFEFC'

    private companion object {
        /** Fractions of the page: less than half a point on a usual page. */
        const val SAME_PLACE = 0.0003f

        const val NEARBY_CHARS = 40

        /** These are in usual letter heights. A shape this low is only the place of a mark. */
        const val MARK_HEIGHT = 0.4f
        const val NARROW_GAP = 0.4f
        const val LINE_GAP = 0.5f
    }
}
