package app.bookera.ui.screens.reader

import android.graphics.Path
import android.graphics.RectF
import android.text.Layout
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.BookAnnotation
import app.bookera.reader.reflow.PageElement
import app.bookera.reader.reflow.ReflowPage
import java.text.BreakIterator
import kotlin.math.abs

data class TextRangeSelection(
    val unitIndex: Int,
    val startOffset: Int,
    val endOffset: Int
) {
    val normalizedStart: Int get() = minOf(startOffset, endOffset)
    val normalizedEnd: Int get() = maxOf(startOffset, endOffset)
    val isValid: Boolean get() = normalizedEnd > normalizedStart
}

data class HighlightRenderRange(
    val annotation: BookAnnotation,
    val startOffset: Int,
    val endOffset: Int,
    val colorKey: AnnotationColorKey,
    val hasNote: Boolean
)

data class SearchRenderRange(
    val matchIndex: Int,
    val startOffset: Int,
    val endOffset: Int,
    val isActive: Boolean
)

data class SelectionHandleGeometry(
    val offset: Int,
    val lineTopY: Float,
    val lineBottomY: Float,
    val anchorX: Float,
    val isStart: Boolean
)

fun AnnotationColorKey.toDisplayColor(): Color = when (this) {
    AnnotationColorKey.YELLOW -> Color(0xFFEBC034)
    AnnotationColorKey.GREEN -> Color(0xFF4CAF50)
    AnnotationColorKey.BLUE -> Color(0xFF42A5F5)
    AnnotationColorKey.PINK -> Color(0xFFEC407A)
    AnnotationColorKey.ORANGE -> Color(0xFFFF7043)
}

fun AnnotationColorKey.toHighlightFillArgb(alpha: Int = 92): Int {
    val base = toDisplayColor().toArgb()
    return android.graphics.Color.argb(
        alpha.coerceIn(0, 255),
        android.graphics.Color.red(base),
        android.graphics.Color.green(base),
        android.graphics.Color.blue(base)
    )
}

object ReflowSelectionHelper {

    fun findUnitOffsetAt(
        page: ReflowPage,
        tapX: Float,
        tapY: Float,
        maxVerticalDistancePx: Float = Float.MAX_VALUE
    ): Int? {
        var bestSlice: PageElement.TextSlice? = null
        var bestVerticalDist = Float.MAX_VALUE

        for (element in page.elements) {
            if (element !is PageElement.TextSlice) continue
            val top = element.topPx
            val bottom = element.topPx + element.heightPx
            val dist = when {
                tapY < top -> top - tapY
                tapY > bottom -> tapY - bottom
                else -> 0f
            }
            if (dist < bestVerticalDist) {
                bestVerticalDist = dist
                bestSlice = element
            }
        }

        val slice = bestSlice ?: return null
        if (bestVerticalDist > maxVerticalDistancePx) return null

        val layout = slice.layout
        val clipTop = layout.getLineTop(slice.firstLine)
        val layoutY = (tapY - slice.topPx + clipTop).toInt()
        val line = layout.getLineForVertical(layoutY).coerceIn(slice.firstLine, slice.lastLine)

        val lineLeft = layout.getLineLeft(line)
        val lineRight = layout.getLineRight(line)
        val localX = tapX - slice.leftPx
        val clampedX = if (lineRight > lineLeft) {
            localX.coerceIn(lineLeft, lineRight - 0.5f)
        } else {
            lineLeft
        }
        val layoutOffset = layout.getOffsetForHorizontal(line, clampedX)
        return (slice.baseCharOffset + layoutOffset).coerceIn(slice.startCharOffset, slice.endCharOffset)
    }

    fun expandWordRangeAt(text: String, rawOffset: Int): Pair<Int, Int>? {
        if (text.isEmpty()) return null
        var safeOffset = rawOffset.coerceIn(0, text.length - 1)
        if (!isSelectableWordChar(text[safeOffset])) {
            val leftChar = (safeOffset - 1).takeIf { it >= 0 && isSelectableWordChar(text[it]) }
            val rightChar = (safeOffset + 1).takeIf { it < text.length && isSelectableWordChar(text[it]) }
            safeOffset = leftChar ?: rightChar ?: return null
        }

        val iterator = BreakIterator.getWordInstance()
        iterator.setText(text)
        var start = iterator.preceding((safeOffset + 1).coerceAtMost(text.length))
        var end = iterator.following(safeOffset)
        if (start == BreakIterator.DONE) start = 0
        if (end == BreakIterator.DONE) end = text.length

        while (start < end && text[start].isWhitespace()) start++
        while (end > start && text[end - 1].isWhitespace()) end--

        if (end <= start) return null
        return start to end
    }

    private fun isSelectableWordChar(ch: Char): Boolean =
        !ch.isWhitespace() && (Character.isLetterOrDigit(ch) || ch == '_' || ch == '-' || ch == 'ـ')

    fun computeRangeRects(
        page: ReflowPage,
        rangeStart: Int,
        rangeEnd: Int
    ): List<RectF> {
        val normStart = minOf(rangeStart, rangeEnd)
        val normEnd = maxOf(rangeStart, rangeEnd)
        if (normEnd <= normStart) return emptyList()

        val rects = mutableListOf<RectF>()
        val tempPath = Path()
        val tempBounds = RectF()

        for (element in page.elements) {
            if (element !is PageElement.TextSlice) continue
            if (normEnd <= element.startCharOffset || normStart >= element.endCharOffset) continue

            val layout = element.layout
            val text = layout.text
            val textLen = text.length
            if (textLen <= 0) continue

            val localStart = (normStart - element.baseCharOffset).coerceIn(0, textLen)
            val localEnd = (normEnd - element.baseCharOffset).coerceIn(0, textLen)
            if (localEnd <= localStart) continue

            val clipTop = layout.getLineTop(element.firstLine).toFloat()

            for (line in element.firstLine..element.lastLine) {
                val lineStart = layout.getLineStart(line)
                val lineEnd = layout.getLineEnd(line)
                val segStart = maxOf(localStart, lineStart)
                var segEnd = minOf(localEnd, lineEnd)
                while (segEnd > segStart && text[segEnd - 1] == '\n') {
                    segEnd--
                }
                if (segEnd <= segStart) continue

                val lineTopY = element.topPx + layout.getLineTop(line) - clipTop
                val lineBottomY = element.topPx + layout.getLineBottom(line) - clipTop

                tempPath.reset()
                tempBounds.setEmpty()
                runCatching {
                    layout.getSelectionPath(segStart, segEnd, tempPath)
                    tempPath.computeBounds(tempBounds, true)
                }

                val leftEdge: Float
                val rightEdge: Float
                if (!tempBounds.isEmpty && tempBounds.width() > 0.5f) {
                    leftEdge = element.leftPx + tempBounds.left
                    rightEdge = element.leftPx + tempBounds.right
                } else {
                    val lineLeft = layout.getLineLeft(line)
                    val lineRight = layout.getLineRight(line)
                    val x1 = layout.getPrimaryHorizontal(segStart)
                    val x2 = if (segEnd < lineEnd) {
                        layout.getPrimaryHorizontal(segEnd)
                    } else {
                        val isRtlLine = layout.getParagraphDirection(line) == Layout.DIR_RIGHT_TO_LEFT
                        if (isRtlLine) lineLeft else lineRight
                    }
                    leftEdge = element.leftPx + minOf(x1, x2)
                    rightEdge = element.leftPx + maxOf(x1, x2)
                }

                if (rightEdge > leftEdge + 0.5f) {
                    rects.add(
                        RectF(
                            leftEdge - 2f,
                            lineTopY + 1f,
                            rightEdge + 2f,
                            lineBottomY - 1f
                        )
                    )
                }
            }
        }
        return rects
    }

    fun computeSelectionHandles(
        page: ReflowPage,
        rangeStart: Int,
        rangeEnd: Int
    ): Pair<SelectionHandleGeometry?, SelectionHandleGeometry?> {
        val normStart = minOf(rangeStart, rangeEnd)
        val normEnd = maxOf(rangeStart, rangeEnd)
        if (normEnd <= normStart) return null to null

        val startHandle = handleAtOffset(page, normStart, isStart = true)
        val endHandle = handleAtOffset(page, normEnd, isStart = false)
        return startHandle to endHandle
    }

    private fun handleAtOffset(
        page: ReflowPage,
        unitOffset: Int,
        isStart: Boolean
    ): SelectionHandleGeometry? {
        for (element in page.elements) {
            if (element !is PageElement.TextSlice) continue
            val inSlice = if (isStart) {
                unitOffset >= element.startCharOffset && unitOffset < element.endCharOffset
            } else {
                unitOffset > element.startCharOffset && unitOffset <= element.endCharOffset
            }
            if (!inSlice) continue

            val layout = element.layout
            val textLen = layout.text.length
            val localOffset = (unitOffset - element.baseCharOffset).coerceIn(0, textLen)
            val line = if (!isStart && localOffset > 0 && layout.getOffsetForHorizontal(0, 0f) >= 0) {
                val probe = (localOffset - 1).coerceIn(0, (textLen - 1).coerceAtLeast(0))
                val prevLine = layout.getLineForOffset(probe)
                if (prevLine in element.firstLine..element.lastLine && localOffset == layout.getLineEnd(prevLine)) {
                    prevLine
                } else {
                    layout.getLineForOffset(localOffset).coerceIn(element.firstLine, element.lastLine)
                }
            } else {
                layout.getLineForOffset(localOffset).coerceIn(element.firstLine, element.lastLine)
            }

            val clipTop = layout.getLineTop(element.firstLine).toFloat()
            val lineTopY = element.topPx + layout.getLineTop(line) - clipTop
            val lineBottomY = element.topPx + layout.getLineBottom(line) - clipTop
            val lineEnd = layout.getLineEnd(line)
            val localX = if (localOffset >= lineEnd) {
                val isRtlLine = layout.getParagraphDirection(line) == Layout.DIR_RIGHT_TO_LEFT
                if (isRtlLine) layout.getLineLeft(line) else layout.getLineRight(line)
            } else {
                layout.getPrimaryHorizontal(localOffset)
            }

            return SelectionHandleGeometry(
                offset = unitOffset,
                lineTopY = lineTopY,
                lineBottomY = lineBottomY,
                anchorX = element.leftPx + localX,
                isStart = isStart
            )
        }
        return null
    }

    fun findAnnotationAt(
        page: ReflowPage,
        highlights: List<HighlightRenderRange>,
        tapX: Float,
        tapY: Float,
        slopPx: Float = 8f
    ): BookAnnotation? {
        if (highlights.isEmpty()) return null
        for (item in highlights) {
            val rects = computeRangeRects(page, item.startOffset, item.endOffset)
            val hit = rects.any { rect ->
                tapX >= rect.left - slopPx &&
                    tapX <= rect.right + slopPx &&
                    tapY >= rect.top - slopPx &&
                    tapY <= rect.bottom + slopPx
            }
            if (hit) return item.annotation
        }
        return null
    }

    fun isNearHandle(
        handle: SelectionHandleGeometry?,
        tapX: Float,
        tapY: Float,
        hitRadiusPx: Float
    ): Boolean {
        if (handle == null) return false
        val handleCenterY = if (handle.isStart) {
            handle.lineTopY - hitRadiusPx * 0.25f
        } else {
            handle.lineBottomY + hitRadiusPx * 0.25f
        }
        val dx = tapX - handle.anchorX
        val dy = tapY - handleCenterY
        if ((dx * dx + dy * dy) <= hitRadiusPx * hitRadiusPx) return true
        // Also cover the stem/line vertical span
        return abs(tapX - handle.anchorX) <= hitRadiusPx * 0.7f &&
            tapY >= handle.lineTopY - hitRadiusPx &&
            tapY <= handle.lineBottomY + hitRadiusPx
    }
}
