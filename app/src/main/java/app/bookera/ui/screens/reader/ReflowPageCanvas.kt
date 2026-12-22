package app.bookera.ui.screens.reader

import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.bookera.reader.reflow.PageElement
import app.bookera.reader.reflow.ReflowPage
import app.bookera.ui.theme.ReaderColorTokens
import kotlin.math.roundToInt

@Composable
internal fun ReflowPageCanvas(
    page: ReflowPage,
    colorTokens: ReaderColorTokens,
    highlights: List<HighlightRenderRange>,
    searchMatches: List<SearchRenderRange>,
    activeSelection: TextRangeSelection?,
    spokenSentenceRange: TextRangeSelection?,
    translateX: Float,
    verticalOriginOffsetPx: Float = 0f,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val cornerRadiusPx = with(density) { 4.dp.toPx() }
    val handleRadiusPx = with(density) { 7.dp.toPx() }
    val handleStrokePx = with(density) { 2.2.dp.toPx() }

    val linePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 2f
        }
    }
    val highlightPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val noteUnderlinePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val searchPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val spokenPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val spokenUnderlinePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val selectionPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val handlePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }

    val accentArgb = colorTokens.accent.toArgb()
    val selectionFillArgb = android.graphics.Color.argb(
        84,
        android.graphics.Color.red(accentArgb),
        android.graphics.Color.green(accentArgb),
        android.graphics.Color.blue(accentArgb)
    )
    val spokenFillArgb = android.graphics.Color.argb(
        56,
        android.graphics.Color.red(accentArgb),
        android.graphics.Color.green(accentArgb),
        android.graphics.Color.blue(accentArgb)
    )
    val spokenLineArgb = android.graphics.Color.argb(
        175,
        android.graphics.Color.red(accentArgb),
        android.graphics.Color.green(accentArgb),
        android.graphics.Color.blue(accentArgb)
    )
    val inactiveSearchArgb = android.graphics.Color.argb(95, 255, 213, 79)
    val activeSearchArgb = android.graphics.Color.argb(175, 255, 138, 0)

    Canvas(modifier = modifier.background(colorTokens.background)) {
        drawIntoCanvas { canvas ->
            val nativeCanvas = canvas.nativeCanvas
            nativeCanvas.save()
            if (translateX != 0f || verticalOriginOffsetPx != 0f) {
                nativeCanvas.translate(translateX, -verticalOriginOffsetPx)
            }

            // 1. Draw rounded-rectangle highlights behind text
            for (highlight in highlights) {
                if (highlight.endOffset <= page.startCharOffset ||
                    highlight.startOffset >= page.endCharOffset
                ) continue
                highlightPaint.color = highlight.colorKey.toHighlightFillArgb(alpha = 94)
                val rects = ReflowSelectionHelper.computeRangeRects(
                    page = page,
                    rangeStart = highlight.startOffset,
                    rangeEnd = highlight.endOffset
                )
                for (rect in rects) {
                    nativeCanvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, highlightPaint)
                    if (highlight.hasNote) {
                        val baseColor = highlight.colorKey.toDisplayColor().toArgb()
                        noteUnderlinePaint.color = baseColor
                        noteUnderlinePaint.strokeWidth = 3f
                        nativeCanvas.drawLine(
                            rect.left + cornerRadiusPx * 0.5f,
                            rect.bottom,
                            rect.right - cornerRadiusPx * 0.5f,
                            rect.bottom,
                            noteUnderlinePaint
                        )
                    }
                }
            }

            // 2. Draw search match highlights behind text
            for (match in searchMatches) {
                if (match.endOffset <= page.startCharOffset ||
                    match.startOffset >= page.endCharOffset
                ) continue
                searchPaint.color = if (match.isActive) activeSearchArgb else inactiveSearchArgb
                val rects = ReflowSelectionHelper.computeRangeRects(
                    page = page,
                    rangeStart = match.startOffset,
                    rangeEnd = match.endOffset
                )
                for (rect in rects) {
                    nativeCanvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, searchPaint)
                }
            }

            // 3. Draw spoken sentence highlight behind text
            if (spokenSentenceRange != null &&
                spokenSentenceRange.isValid &&
                spokenSentenceRange.normalizedEnd > page.startCharOffset &&
                spokenSentenceRange.normalizedStart < page.endCharOffset
            ) {
                spokenPaint.color = spokenFillArgb
                spokenUnderlinePaint.color = spokenLineArgb
                spokenUnderlinePaint.strokeWidth = 2.5f
                val rects = ReflowSelectionHelper.computeRangeRects(
                    page = page,
                    rangeStart = spokenSentenceRange.normalizedStart,
                    rangeEnd = spokenSentenceRange.normalizedEnd
                )
                for (rect in rects) {
                    nativeCanvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, spokenPaint)
                    nativeCanvas.drawLine(
                        rect.left + cornerRadiusPx * 0.5f,
                        rect.bottom,
                        rect.right - cornerRadiusPx * 0.5f,
                        rect.bottom,
                        spokenUnderlinePaint
                    )
                }
            }

            // 4. Draw active selection highlight behind text
            if (activeSelection != null && activeSelection.isValid) {
                selectionPaint.color = selectionFillArgb
                val rects = ReflowSelectionHelper.computeRangeRects(
                    page = page,
                    rangeStart = activeSelection.normalizedStart,
                    rangeEnd = activeSelection.normalizedEnd
                )
                for (rect in rects) {
                    nativeCanvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, selectionPaint)
                }
            }

            // 4. Draw text & page elements on top
            for (element in page.elements) {
                when (element) {
                    is PageElement.TextSlice -> {
                        val layout = element.layout
                        val clipTop = layout.getLineTop(element.firstLine).toFloat()
                        val clipBottom = layout.getLineBottom(element.lastLine).toFloat()
                        nativeCanvas.save()
                        nativeCanvas.translate(element.leftPx, element.topPx - clipTop)
                        nativeCanvas.clipRect(0f, clipTop, layout.width.toFloat(), clipBottom)
                        layout.draw(nativeCanvas)
                        nativeCanvas.restore()
                    }
                    is PageElement.ImageElement -> {
                        val bmp = element.bitmap
                        if (bmp != null) {
                            drawImage(
                                image = bmp.asImageBitmap(),
                                dstOffset = IntOffset(element.leftPx.roundToInt(), element.topPx.roundToInt()),
                                dstSize = IntSize(
                                    element.widthPx.roundToInt().coerceAtLeast(1),
                                    element.heightPx.roundToInt().coerceAtLeast(1)
                                )
                            )
                        } else if (element.fallbackLayout != null) {
                            nativeCanvas.save()
                            nativeCanvas.translate(element.leftPx, element.topPx)
                            element.fallbackLayout.draw(nativeCanvas)
                            nativeCanvas.restore()
                        }
                    }
                    is PageElement.SeparatorElement -> {
                        linePaint.color = element.color
                        val y = element.topPx + element.heightPx / 2f
                        nativeCanvas.drawRoundRect(
                            RectF(element.leftPx, y - 1f, element.leftPx + element.widthPx, y + 1f),
                            2f,
                            2f,
                            linePaint
                        )
                    }
                }
            }

            // 5. Draw selection drag handles on top of text
            if (activeSelection != null && activeSelection.isValid) {
                val (startHandle, endHandle) = ReflowSelectionHelper.computeSelectionHandles(
                    page = page,
                    rangeStart = activeSelection.normalizedStart,
                    rangeEnd = activeSelection.normalizedEnd
                )
                handlePaint.color = accentArgb
                handlePaint.strokeWidth = handleStrokePx
                startHandle?.let { h ->
                    nativeCanvas.drawLine(h.anchorX, h.lineTopY, h.anchorX, h.lineBottomY, handlePaint)
                    nativeCanvas.drawCircle(
                        h.anchorX,
                        h.lineTopY - handleRadiusPx * 0.75f,
                        handleRadiusPx,
                        handlePaint
                    )
                }
                endHandle?.let { h ->
                    nativeCanvas.drawLine(h.anchorX, h.lineTopY, h.anchorX, h.lineBottomY, handlePaint)
                    nativeCanvas.drawCircle(
                        h.anchorX,
                        h.lineBottomY + handleRadiusPx * 0.75f,
                        handleRadiusPx,
                        handlePaint
                    )
                }
            }

            nativeCanvas.restore()
        }
    }
}
