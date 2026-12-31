package app.bookera.reader.reflow

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.os.Build
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.SpannedString
import android.text.StaticLayout
import android.text.TextDirectionHeuristic
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.SuperscriptSpan
import android.text.style.UnderlineSpan
import androidx.core.content.res.ResourcesCompat
import app.bookera.domain.model.ReaderAlignment
import app.bookera.domain.model.ReaderFont
import app.bookera.domain.model.ReaderFontWeight
import app.bookera.engines.common.WeightedLruCache
import app.bookera.engines.model.BlockAlignment
import app.bookera.engines.model.BlockDirection
import app.bookera.engines.model.BookBlock
import app.bookera.engines.model.BookModelText
import app.bookera.engines.model.BookUnit
import app.bookera.engines.model.TextSpan
import app.bookera.R
import java.security.MessageDigest
import java.util.IdentityHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ReflowSettings(
    val viewportWidthPx: Int,
    val viewportHeightPx: Int,
    val marginHorizontalPx: Int,
    val marginVerticalPx: Int,
    val fontKey: String,
    val typeface: Typeface,
    val textSizePx: Float,
    val fontWeight: ReaderFontWeight = ReaderFontWeight.REGULAR,
    val lineSpacingMultiplier: Float = 1.45f,
    val paragraphIndentEm: Float = 0f,
    val paragraphSpacingEm: Float = 0.65f,
    val alignment: ReaderAlignment = ReaderAlignment.START,
    val hyphenation: Boolean = true,
    val textColor: Int = Color.BLACK,
    val mutedColor: Int = Color.DKGRAY,
    val linkColor: Int = Color.BLUE
) {
    val contentWidthPx: Int
        get() = (viewportWidthPx - (marginHorizontalPx * 2)).coerceAtLeast(64)

    val contentHeightPx: Int
        get() = (viewportHeightPx - (marginVerticalPx * 2)).coerceAtLeast(64)

    fun settingsHash(): String {
        val raw = buildString {
            append(viewportWidthPx).append('|')
            append(viewportHeightPx).append('|')
            append(marginHorizontalPx).append('|')
            append(marginVerticalPx).append('|')
            append(fontKey).append('|')
            append((textSizePx * 100f).toInt()).append('|')
            append(fontWeight.storageKey).append('|')
            append((lineSpacingMultiplier * 100f).toInt()).append('|')
            append((paragraphIndentEm * 100f).toInt()).append('|')
            append((paragraphSpacingEm * 100f).toInt()).append('|')
            append(alignment.storageKey).append('|')
            append(hyphenation).append('|')
            append(textColor).append('|')
            append(mutedColor).append('|')
            append(linkColor)
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString(separator = "") { b -> "%02x".format(b) }.take(16)
    }
}

sealed interface PageElement {
    val topPx: Float
    val heightPx: Float

    data class TextSlice(
        val layout: StaticLayout,
        val firstLine: Int,
        val lastLine: Int,
        override val topPx: Float,
        val leftPx: Float,
        override val heightPx: Float,
        val baseCharOffset: Int,
        val startCharOffset: Int,
        val endCharOffset: Int
    ) : PageElement

    data class ImageElement(
        val bitmap: Bitmap?,
        val alt: String?,
        val fallbackLayout: StaticLayout?,
        override val topPx: Float,
        val leftPx: Float,
        val widthPx: Float,
        override val heightPx: Float,
        val charOffset: Int
    ) : PageElement

    data class SeparatorElement(
        override val topPx: Float,
        val leftPx: Float,
        val widthPx: Float,
        override val heightPx: Float,
        val color: Int,
        val charOffset: Int
    ) : PageElement
}

data class ReflowPage(
    val pageIndex: Int,
    val startCharOffset: Int,
    val endCharOffset: Int,
    val elements: List<PageElement>
)

data class BookSpanTarget(
    val linkTarget: String? = null,
    val footnoteRefId: String? = null
)

object ReflowPageHitTester {
    fun findInteractiveTargetAt(
        page: ReflowPage,
        tapX: Float,
        tapY: Float,
        hitSlopPx: Float = 24f
    ): BookSpanTarget? {
        for (element in page.elements) {
            if (element !is PageElement.TextSlice) continue
            if (tapY < element.topPx - hitSlopPx || tapY > element.topPx + element.heightPx + hitSlopPx) {
                continue
            }

            val layout = element.layout
            val spanned = layout.text as? Spanned ?: continue
            val clipTop = layout.getLineTop(element.firstLine)
            val layoutY = (tapY - element.topPx + clipTop).toInt()
            val line = layout.getLineForVertical(layoutY).coerceIn(element.firstLine, element.lastLine)

            val lineTopInCanvas = element.topPx + layout.getLineTop(line) - clipTop
            val lineBottomInCanvas = element.topPx + layout.getLineBottom(line) - clipTop
            if (tapY < lineTopInCanvas - hitSlopPx || tapY > lineBottomInCanvas + hitSlopPx) {
                continue
            }

            val localX = tapX - element.leftPx
            val lineLeft = layout.getLineLeft(line)
            val lineRight = layout.getLineRight(line)
            if (localX < lineLeft - hitSlopPx || localX > lineRight + hitSlopPx) {
                continue
            }

            val lineStart = layout.getLineStart(line)
            val lineEnd = layout.getLineEnd(line)
            val lineSpans = spanned.getSpans(lineStart, lineEnd, BookSpanTarget::class.java)
            if (lineSpans.isEmpty()) continue

            val clampedX = localX.coerceIn(lineLeft, (lineRight - 0.5f).coerceAtLeast(lineLeft))
            val charOffset = layout.getOffsetForHorizontal(line, clampedX)
            val directHits = spanned.getSpans(
                (charOffset - 1).coerceAtLeast(lineStart),
                (charOffset + 1).coerceAtMost(lineEnd),
                BookSpanTarget::class.java
            )
            if (directHits.isNotEmpty()) {
                // Verify touch is genuinely near the directly hit span, not an adjacent whitespace gap
                for (direct in directHits) {
                    val sStart = spanned.getSpanStart(direct).coerceIn(lineStart, lineEnd)
                    val sEnd = spanned.getSpanEnd(direct).coerceIn(lineStart, lineEnd)
                    if (sEnd <= sStart) continue
                    val x1 = layout.getPrimaryHorizontal(sStart)
                    val x2 = if (sEnd < lineEnd) layout.getPrimaryHorizontal(sEnd) else lineRight
                    val minX = minOf(x1, x2)
                    val maxX = maxOf(x1, x2)
                    if (localX in (minX - hitSlopPx)..(maxX + hitSlopPx)) {
                        return directHits.firstOrNull { it.footnoteRefId != null } ?: direct
                    }
                }
            }

            var bestTarget: BookSpanTarget? = null
            var bestDistance = Float.MAX_VALUE
            for (candidate in lineSpans) {
                val sStart = spanned.getSpanStart(candidate).coerceIn(lineStart, lineEnd)
                val sEnd = spanned.getSpanEnd(candidate).coerceIn(lineStart, lineEnd)
                if (sEnd <= sStart) continue
                val x1 = layout.getPrimaryHorizontal(sStart)
                val x2 = if (sEnd < lineEnd) layout.getPrimaryHorizontal(sEnd) else lineRight
                val minX = minOf(x1, x2)
                val maxX = maxOf(x1, x2)
                if (localX in (minX - hitSlopPx)..(maxX + hitSlopPx)) {
                    val dist = when {
                        localX < minX -> minX - localX
                        localX > maxX -> localX - maxX
                        else -> 0f
                    }
                    val biased = if (candidate.footnoteRefId != null) dist - 2f else dist
                    if (biased < bestDistance) {
                        bestDistance = biased
                        bestTarget = candidate
                    }
                }
            }
            if (bestTarget != null) return bestTarget
        }
        return null
    }
}

data class PaginatedUnit(
    val unitId: String,
    val settingsHash: String,
    val plainText: String,
    val spanned: SpannedString,
    val pages: List<ReflowPage>,
    val totalHeightPx: Float
) {
    val pageCount: Int get() = pages.size.coerceAtLeast(1)

    fun pageForCharOffset(charOffset: Int): Int {
        if (pages.isEmpty()) return 0
        val clamped = charOffset.coerceIn(0, plainText.length)
        for (i in pages.indices) {
            val page = pages[i]
            val isLast = i == pages.lastIndex
            if (clamped >= page.startCharOffset && (clamped < page.endCharOffset || isLast)) {
                return i
            }
            if (i == 0 && clamped == 0 && page.startCharOffset == 0 && page.endCharOffset == 0) {
                return 0
            }
        }
        // Fallback for offsets in inter-block separators ("\n\n") between pages
        var best = 0
        for (i in pages.indices) {
            if (pages[i].startCharOffset <= clamped) {
                best = i
            } else {
                break
            }
        }
        return best
    }

    fun charOffsetForPage(pageIndex: Int): Int {
        if (pages.isEmpty()) return 0
        return pages[pageIndex.coerceIn(0, pages.lastIndex)].startCharOffset
    }
}

object ReaderFontResolver {
    fun resolveCustomTypeface(filePath: String?): Typeface? {
        if (filePath.isNullOrBlank()) return null
        val file = java.io.File(filePath)
        if (!file.isFile) return null
        return runCatching { Typeface.createFromFile(file) }.getOrNull()
    }

    fun resolveTypeface(
        context: Context,
        font: ReaderFont,
        customFontPath: String? = null
    ): Typeface {
        resolveCustomTypeface(customFontPath)?.let { return it }
        val resId = when (font) {
            ReaderFont.LITERATA -> R.font.literata
            ReaderFont.SOURCE_SERIF_4 -> R.font.source_serif_4
            ReaderFont.PLUS_JAKARTA_SANS -> R.font.plus_jakarta_sans
            ReaderFont.JETBRAINS_MONO -> R.font.jetbrains_mono
            ReaderFont.OPEN_DYSLEXIC -> R.font.opendyslexic
            ReaderFont.NOTO_NASKH_ARABIC -> R.font.noto_naskh_arabic
            ReaderFont.IBM_PLEX_SANS_ARABIC -> R.font.ibm_plex_sans_arabic
        }
        val fallback = when (font) {
            ReaderFont.JETBRAINS_MONO -> Typeface.MONOSPACE
            ReaderFont.PLUS_JAKARTA_SANS, ReaderFont.IBM_PLEX_SANS_ARABIC -> Typeface.SANS_SERIF
            else -> Typeface.SERIF
        }
        return runCatching { ResourcesCompat.getFont(context, resId) }.getOrNull() ?: fallback
    }
}

class ReflowPaginator(
    maxCachedUnits: Int = 24,
    maxCachedBitmapBytes: Long = 64L * 1024L * 1024L
) {
    private data class CacheKey(
        val unitId: String,
        val textLength: Int,
        val settingsHash: String
    )

    /** Laid out chapters hold their decoded pictures, which weigh far more than the text. */
    private val pageCache = WeightedLruCache<CacheKey, PaginatedUnit>(
        maxEntries = maxCachedUnits,
        maxWeight = maxCachedBitmapBytes,
        weightOf = ::bitmapBytes
    )

    fun clearCache() {
        pageCache.clear()
    }

    fun cachedEntryCount(): Int = pageCache.size

    fun isCached(unit: BookUnit, settings: ReflowSettings): Boolean {
        val text = unit.toPlainText()
        val key = CacheKey(unit.id, text.length, settings.settingsHash())
        return key in pageCache
    }

    fun toSpanned(unit: BookUnit, settings: ReflowSettings): SpannedString {
        val builder = SpannableStringBuilder()
        var first = true
        for (block in unit.blocks) {
            val blockSpanned = buildBlockSpanned(block, settings)
            if (blockSpanned.isEmpty()) continue
            if (!first) {
                builder.append("\n\n")
            }
            first = false
            builder.append(blockSpanned)
        }
        return SpannedString(builder)
    }

    suspend fun paginate(
        unit: BookUnit,
        settings: ReflowSettings
    ): PaginatedUnit = withContext(Dispatchers.Default) {
        val (plainText, blockRanges) = BookModelText.unitBlockRanges(unit)
        val settingsHash = settings.settingsHash()
        val cacheKey = CacheKey(unit.id, plainText.length, settingsHash)

        pageCache[cacheKey]?.let { return@withContext it }

        val fullSpanned = toSpanned(unit, settings)
        val pages = buildPages(
            unit = unit,
            plainText = plainText,
            blockRanges = blockRanges,
            settings = settings
        )

        val totalHeightPx = pages.sumOf { page ->
            val maxBottom = page.elements.maxOfOrNull { it.topPx + it.heightPx } ?: 0f
            maxBottom.toDouble()
        }.toFloat()

        val result = PaginatedUnit(
            unitId = unit.id,
            settingsHash = settingsHash,
            plainText = plainText,
            spanned = fullSpanned,
            pages = pages,
            totalHeightPx = totalHeightPx
        )

        pageCache[cacheKey] = result
        result
    }

    suspend fun pageForCharOffset(
        unit: BookUnit,
        settings: ReflowSettings,
        charOffset: Int
    ): Int = paginate(unit, settings).pageForCharOffset(charOffset)

    suspend fun charOffsetForPage(
        unit: BookUnit,
        settings: ReflowSettings,
        pageIndex: Int
    ): Int = paginate(unit, settings).charOffsetForPage(pageIndex)

    private fun buildPages(
        unit: BookUnit,
        plainText: String,
        blockRanges: List<app.bookera.engines.model.BlockTextRange>,
        settings: ReflowSettings
    ): List<ReflowPage> {
        val contentWidth = settings.contentWidthPx
        val contentHeight = settings.contentHeightPx.toFloat()
        val leftPx = settings.marginHorizontalPx.toFloat()
        val topMarginPx = settings.marginVerticalPx.toFloat()
        val paragraphGapPx = if (settings.paragraphSpacingEm <= 0f) {
            0f
        } else {
            (settings.textSizePx * settings.paragraphSpacingEm).coerceAtLeast(2f)
        }

        val pages = mutableListOf<ReflowPage>()
        // The engine shares one array between the uses of an image in a chapter, so share its bitmap too.
        val bitmaps = IdentityHashMap<ByteArray, Bitmap?>()
        var currentElements = mutableListOf<PageElement>()
        var currentY = topMarginPx
        var pageStartChar = 0
        var pageEndChar = 0
        var hasPageStart = false

        fun commitPage(forceEmpty: Boolean = false) {
            if (currentElements.isEmpty() && !forceEmpty) return
            val idx = pages.size
            val resolvedStart = if (hasPageStart) pageStartChar else 0
            val resolvedEnd = maxOf(resolvedStart, pageEndChar)
            pages.add(
                ReflowPage(
                    pageIndex = idx,
                    startCharOffset = resolvedStart,
                    endCharOffset = resolvedEnd,
                    elements = currentElements.toList()
                )
            )
            currentElements = mutableListOf()
            currentY = topMarginPx
            hasPageStart = false
        }

        fun recordCharRange(start: Int, end: Int) {
            if (!hasPageStart) {
                pageStartChar = start
                hasPageStart = true
            } else if (start < pageStartChar) {
                pageStartChar = start
            }
            if (end > pageEndChar) {
                pageEndChar = end
            }
        }

        val maxBottom = topMarginPx + contentHeight

        unit.blocks.forEachIndexed { index, block ->
            val range = blockRanges.getOrNull(index)
            val baseOffset = range?.startOffset ?: 0

            when (block) {
                is BookBlock.Image -> {
                    val bitmap = block.bytes?.let { bytes ->
                        bitmaps.getOrPut(bytes) {
                            decodeBitmapForViewport(bytes, contentWidth, contentHeight.toInt())
                        }
                    }
                    if (bitmap != null && bitmap.width > 0 && bitmap.height > 0) {
                        val maxImgHeight = (contentHeight * 0.96f).coerceAtLeast(64f)
                        val fitScale = minOf(
                            contentWidth.toFloat() / bitmap.width.toFloat(),
                            maxImgHeight / bitmap.height.toFloat()
                        )
                        val scale = if (bitmap.width < 64 && bitmap.height < 64) {
                            minOf(fitScale, 2f)
                        } else {
                            fitScale
                        }
                        val drawWidth = (bitmap.width * scale).coerceAtLeast(1f)
                        val drawHeight = (bitmap.height * scale).coerceAtLeast(1f)

                        if (currentElements.isNotEmpty() && currentY + drawHeight > maxBottom) {
                            commitPage()
                        }
                        val imgLeft = leftPx + ((contentWidth - drawWidth) / 2f).coerceAtLeast(0f)
                        currentElements.add(
                            PageElement.ImageElement(
                                bitmap = bitmap,
                                alt = block.alt,
                                fallbackLayout = null,
                                topPx = currentY,
                                leftPx = imgLeft,
                                widthPx = drawWidth,
                                heightPx = drawHeight,
                                charOffset = baseOffset
                            )
                        )
                        recordCharRange(baseOffset, range?.endOffset ?: baseOffset)
                        currentY += drawHeight + paragraphGapPx
                    } else if (!block.alt.isNullOrBlank()) {
                        val spanned = buildBlockSpanned(block, settings)
                        val paint = createTextPaint(settings, textSizePx = settings.textSizePx * 0.9f, color = settings.mutedColor)
                        val layout = buildStaticLayout(
                            spanned = spanned,
                            paint = paint,
                            widthPx = contentWidth,
                            alignment = BlockAlignment.CENTER,
                            dir = BlockDirection.AUTO,
                            settings = settings
                        )
                        val h = layout.height.toFloat()
                        if (currentElements.isNotEmpty() && currentY + h > maxBottom) {
                            commitPage()
                        }
                        currentElements.add(
                            PageElement.TextSlice(
                                layout = layout,
                                firstLine = 0,
                                lastLine = (layout.lineCount - 1).coerceAtLeast(0),
                                topPx = currentY,
                                leftPx = leftPx,
                                heightPx = h,
                                baseCharOffset = baseOffset,
                                startCharOffset = baseOffset,
                                endCharOffset = range?.endOffset ?: baseOffset
                            )
                        )
                        recordCharRange(baseOffset, range?.endOffset ?: baseOffset)
                        currentY += h + paragraphGapPx
                    }
                }

                BookBlock.Separator -> {
                    val sepHeight = (settings.textSizePx * 0.9f).coerceAtLeast(14f)
                    if (currentElements.isNotEmpty() && currentY + sepHeight > maxBottom) {
                        commitPage()
                    }
                    val ruleWidth = (contentWidth * 0.45f).coerceAtLeast(48f)
                    val ruleLeft = leftPx + (contentWidth - ruleWidth) / 2f
                    currentElements.add(
                        PageElement.SeparatorElement(
                            topPx = currentY,
                            leftPx = ruleLeft,
                            widthPx = ruleWidth,
                            heightPx = sepHeight,
                            color = settings.mutedColor,
                            charOffset = baseOffset
                        )
                    )
                    recordCharRange(baseOffset, range?.endOffset ?: baseOffset)
                    currentY += sepHeight + paragraphGapPx * 0.5f
                }

                is BookBlock.Heading,
                is BookBlock.Paragraph,
                is BookBlock.Table,
                is BookBlock.Footnote -> {
                    val spanned = buildBlockSpanned(block, settings)
                    if (spanned.isEmpty()) return@forEachIndexed

                    val (textSizePx, color, blockAlign, blockDir, extraTopGap) = when (block) {
                        is BookBlock.Heading -> BlockPaintConfig(
                            textSizePx = settings.textSizePx * headingScale(block.level),
                            color = settings.textColor,
                            alignment = block.alignment,
                            dir = block.dir,
                            extraTopGap = if (currentElements.isNotEmpty()) paragraphGapPx * 0.5f else 0f
                        )
                        is BookBlock.Paragraph -> BlockPaintConfig(
                            textSizePx = settings.textSizePx,
                            color = settings.textColor,
                            alignment = block.alignment,
                            dir = block.dir,
                            extraTopGap = 0f
                        )
                        is BookBlock.Table -> BlockPaintConfig(
                            textSizePx = settings.textSizePx * 0.92f,
                            color = settings.textColor,
                            alignment = BlockAlignment.START,
                            dir = BlockDirection.AUTO,
                            extraTopGap = 0f
                        )
                        is BookBlock.Footnote -> BlockPaintConfig(
                            textSizePx = settings.textSizePx * 0.88f,
                            color = settings.mutedColor,
                            alignment = BlockAlignment.START,
                            dir = BlockDirection.AUTO,
                            extraTopGap = paragraphGapPx * 0.25f
                        )
                    }

                    if (currentElements.isNotEmpty() && currentY + extraTopGap < maxBottom) {
                        currentY += extraTopGap
                    }

                    val paint = createTextPaint(
                        settings = settings,
                        textSizePx = textSizePx,
                        color = color,
                        isBoldDefault = block is BookBlock.Heading
                    )
                    val layout = buildStaticLayout(
                        spanned = spanned,
                        paint = paint,
                        widthPx = contentWidth,
                        alignment = blockAlign,
                        dir = blockDir,
                        settings = settings
                    )

                    val totalLines = layout.lineCount
                    if (totalLines <= 0) return@forEachIndexed

                    var lineStartIdx = 0
                    while (lineStartIdx < totalLines) {
                        var lineEndIdx = lineStartIdx
                        var sliceHeight = 0f

                        while (lineEndIdx < totalLines) {
                            val lineBottom = layout.getLineBottom(lineEndIdx).toFloat()
                            val sliceTop = layout.getLineTop(lineStartIdx).toFloat()
                            val candidateHeight = lineBottom - sliceTop
                            if (currentY + candidateHeight <= maxBottom) {
                                sliceHeight = candidateHeight
                                lineEndIdx++
                            } else {
                                break
                            }
                        }

                        if (lineEndIdx == lineStartIdx) {
                            // Doesn't fit on current page: if page already has content, flush it and retry on fresh page
                            if (currentElements.isNotEmpty()) {
                                commitPage()
                                continue
                            } else {
                                // Single tall line on an empty page: take at least 1 line so we always progress
                                val sliceTop = layout.getLineTop(lineStartIdx).toFloat()
                                val lineBottom = layout.getLineBottom(lineStartIdx).toFloat()
                                sliceHeight = (lineBottom - sliceTop).coerceAtLeast(1f)
                                lineEndIdx = lineStartIdx + 1
                            }
                        }

                        val lastLine = lineEndIdx - 1
                        val sliceStartChar = baseOffset + layout.getLineStart(lineStartIdx)
                        val sliceEndChar = baseOffset + layout.getLineEnd(lastLine)
                        currentElements.add(
                            PageElement.TextSlice(
                                layout = layout,
                                firstLine = lineStartIdx,
                                lastLine = lastLine,
                                topPx = currentY,
                                leftPx = leftPx,
                                heightPx = sliceHeight,
                                baseCharOffset = baseOffset,
                                startCharOffset = sliceStartChar,
                                endCharOffset = sliceEndChar
                            )
                        )
                        recordCharRange(sliceStartChar, sliceEndChar)
                        currentY += sliceHeight

                        lineStartIdx = lineEndIdx
                        if (lineStartIdx < totalLines) {
                            commitPage()
                        }
                    }

                    currentY += paragraphGapPx
                }
            }
        }

        if (pages.isEmpty() || currentElements.isNotEmpty()) {
            commitPage(forceEmpty = pages.isEmpty())
        }

        // Ensure last page ends cleanly at plainText.length
        if (pages.isNotEmpty()) {
            val last = pages.last()
            if (last.endCharOffset < plainText.length) {
                pages[pages.lastIndex] = last.copy(endCharOffset = plainText.length)
            }
        }

        return pages
    }

    private data class BlockPaintConfig(
        val textSizePx: Float,
        val color: Int,
        val alignment: BlockAlignment,
        val dir: BlockDirection,
        val extraTopGap: Float
    )

    private fun headingScale(level: Int): Float = when (level) {
        1 -> 1.38f
        2 -> 1.24f
        3 -> 1.14f
        else -> 1.06f
    }

    internal fun buildBlockSpanned(block: BookBlock, settings: ReflowSettings): SpannedString {
        val sb = SpannableStringBuilder()
        when (block) {
            is BookBlock.Heading -> appendSpans(sb, block.spans, settings, forceBold = true)
            is BookBlock.Paragraph -> {
                appendSpans(sb, block.spans, settings, forceBold = false)
                if (sb.isNotEmpty() &&
                    settings.paragraphIndentEm > 0f &&
                    block.alignment != BlockAlignment.CENTER
                ) {
                    val indentPx = (settings.textSizePx * settings.paragraphIndentEm)
                        .toInt()
                        .coerceAtLeast(1)
                    sb.setSpan(
                        LeadingMarginSpan.Standard(indentPx, 0),
                        0,
                        sb.length,
                        Spanned.SPAN_INCLUSIVE_EXCLUSIVE
                    )
                }
            }
            is BookBlock.Image -> {
                val alt = block.alt?.trim().orEmpty()
                if (alt.isNotEmpty()) {
                    sb.append("[$alt]")
                }
            }
            is BookBlock.Table -> {
                val nonEmptyRows = block.rows.filter { row -> row.cells.any { it.toPlainText().isNotBlank() } }
                nonEmptyRows.forEachIndexed { rIdx, row ->
                    if (rIdx > 0) sb.append('\n')
                    row.cells.forEachIndexed { cIdx, cell ->
                        if (cIdx > 0) sb.append(" | ")
                        val trimmedSpans = trimCellSpans(cell.spans)
                        appendSpans(sb, trimmedSpans, settings, forceBold = row.isHeader)
                    }
                }
            }
            is BookBlock.Footnote -> {
                val inner = block.blocks
                    .map { BookModelText.blockToPlainText(it).trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString("\n")
                if (inner.isNotEmpty()) {
                    val prefixStart = sb.length
                    sb.append("[${block.id}] ")
                    sb.setSpan(
                        StyleSpan(Typeface.BOLD),
                        prefixStart,
                        sb.length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    sb.setSpan(
                        ForegroundColorSpan(settings.linkColor),
                        prefixStart,
                        sb.length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    sb.append(inner)
                }
            }
            BookBlock.Separator -> sb.append("---")
        }
        return SpannedString(sb)
    }

    private fun trimCellSpans(spans: List<TextSpan>): List<TextSpan> {
        val full = spans.joinToString("") { it.text }
        if (full.trim() == full) return spans
        return listOf(
            TextSpan(
                text = full.trim(),
                bold = spans.any { it.bold },
                italic = spans.any { it.italic },
                underline = spans.any { it.underline }
            )
        )
    }

    private fun appendSpans(
        sb: SpannableStringBuilder,
        spans: List<TextSpan>,
        settings: ReflowSettings,
        forceBold: Boolean
    ) {
        for (span in spans) {
            if (span.text.isEmpty()) continue
            val start = sb.length
            sb.append(span.text)
            val end = sb.length

            val isBold = forceBold || span.bold
            when {
                isBold && span.italic -> sb.setSpan(
                    StyleSpan(Typeface.BOLD_ITALIC),
                    start,
                    end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                isBold -> sb.setSpan(
                    StyleSpan(Typeface.BOLD),
                    start,
                    end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                span.italic -> sb.setSpan(
                    StyleSpan(Typeface.ITALIC),
                    start,
                    end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }

            if (span.underline || span.linkTarget != null) {
                sb.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (span.linkTarget != null || span.footnoteRefId != null) {
                sb.setSpan(
                    ForegroundColorSpan(settings.linkColor),
                    start,
                    end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                sb.setSpan(
                    BookSpanTarget(
                        linkTarget = span.linkTarget,
                        footnoteRefId = span.footnoteRefId
                    ),
                    start,
                    end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            if (span.footnoteRefId != null) {
                sb.setSpan(RelativeSizeSpan(0.78f), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(SuperscriptSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }

    private fun bitmapBytes(unit: PaginatedUnit): Long {
        val counted = IdentityHashMap<Bitmap, Unit>()
        return unit.pages.sumOf { page ->
            page.elements.sumOf { element ->
                val bitmap = (element as? PageElement.ImageElement)?.bitmap
                if (bitmap != null && counted.put(bitmap, Unit) == null) bitmap.allocationByteCount.toLong() else 0L
            }
        }
    }

    private fun decodeBitmapForViewport(
        bytes: ByteArray,
        reqWidth: Int,
        reqHeight: Int
    ): Bitmap? = runCatching {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
        var inSampleSize = 1
        val safeW = reqWidth.coerceAtLeast(64)
        val safeH = reqHeight.coerceAtLeast(64)
        if (boundsOpts.outHeight > safeH || boundsOpts.outWidth > safeW) {
            val halfH = boundsOpts.outHeight / 2
            val halfW = boundsOpts.outWidth / 2
            while ((halfH / inSampleSize) >= safeH && (halfW / inSampleSize) >= safeW) {
                inSampleSize *= 2
            }
        }
        val decodeOpts = BitmapFactory.Options().apply { this.inSampleSize = inSampleSize }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
    }.getOrNull()

    internal fun createTextPaint(
        settings: ReflowSettings,
        textSizePx: Float = settings.textSizePx,
        color: Int = settings.textColor,
        isBoldDefault: Boolean = false
    ): TextPaint {
        val resolvedTypeface = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val weight = if (isBoldDefault) {
                maxOf(700, settings.fontWeight.numericWeight)
            } else {
                settings.fontWeight.numericWeight
            }
            if (weight == 400) {
                settings.typeface
            } else {
                Typeface.create(settings.typeface, weight, false)
            }
        } else {
            if (isBoldDefault || settings.fontWeight == ReaderFontWeight.BOLD) {
                Typeface.create(settings.typeface, Typeface.BOLD)
            } else {
                settings.typeface
            }
        }
        return TextPaint(TextPaint.ANTI_ALIAS_FLAG or TextPaint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = resolvedTypeface
            textSize = textSizePx
            this.color = color
            // Critical: Arabic text must NEVER be letter-spaced; enforce 0f globally on TextPaint.
            letterSpacing = 0f
        }
    }

    internal fun buildStaticLayout(
        spanned: CharSequence,
        paint: TextPaint,
        widthPx: Int,
        alignment: BlockAlignment,
        dir: BlockDirection,
        settings: ReflowSettings
    ): StaticLayout {
        val hasArabic = containsArabic(spanned)
        // Ensure paint never carries letter spacing on Arabic text runs
        if (hasArabic || paint.letterSpacing != 0f) {
            paint.letterSpacing = 0f
        }

        val effectiveAlign = resolveLayoutAlignment(alignment, settings.alignment)
        val directionHeuristic = resolveDirectionHeuristic(dir)
        val allowHyphenation = settings.hyphenation && !hasArabic

        val builder = StaticLayout.Builder.obtain(
            spanned,
            0,
            spanned.length,
            paint,
            widthPx.coerceAtLeast(32)
        )
            .setAlignment(effectiveAlign)
            .setLineSpacing(0f, settings.lineSpacingMultiplier.coerceIn(1.0f, 2.8f))
            .setIncludePad(false)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setBreakStrategy(LineBreaker.BREAK_STRATEGY_HIGH_QUALITY)
                } else {
                    setLegacyBreakStrategy(this)
                }
            }
            .setHyphenationFrequency(
                if (allowHyphenation) {
                    Layout.HYPHENATION_FREQUENCY_NORMAL
                } else {
                    Layout.HYPHENATION_FREQUENCY_NONE
                }
            )
            .setTextDirection(directionHeuristic)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val useJustify = alignment == BlockAlignment.JUSTIFY ||
                (alignment == BlockAlignment.START && settings.alignment == ReaderAlignment.JUSTIFY)
            builder.setJustificationMode(
                if (useJustify) {
                    Layout.JUSTIFICATION_MODE_INTER_WORD
                } else {
                    Layout.JUSTIFICATION_MODE_NONE
                }
            )
        }

        return builder.build()
    }

    internal fun resolveDirectionHeuristic(dir: BlockDirection): TextDirectionHeuristic = when (dir) {
        BlockDirection.RTL -> TextDirectionHeuristics.RTL
        BlockDirection.LTR -> TextDirectionHeuristics.LTR
        BlockDirection.AUTO -> TextDirectionHeuristics.FIRSTSTRONG_LTR
    }

    private fun resolveLayoutAlignment(
        blockAlign: BlockAlignment,
        userAlign: ReaderAlignment
    ): Layout.Alignment = when (blockAlign) {
        BlockAlignment.CENTER -> Layout.Alignment.ALIGN_CENTER
        BlockAlignment.END -> Layout.Alignment.ALIGN_OPPOSITE
        BlockAlignment.JUSTIFY -> Layout.Alignment.ALIGN_NORMAL
        BlockAlignment.START -> when (userAlign) {
            ReaderAlignment.CENTER -> Layout.Alignment.ALIGN_CENTER
            ReaderAlignment.START, ReaderAlignment.JUSTIFY -> Layout.Alignment.ALIGN_NORMAL
        }
    }

    internal fun containsArabic(text: CharSequence): Boolean {
        for (i in 0 until text.length) {
            val code = text[i].code
            if (code in 0x0600..0x06FF ||
                code in 0x0750..0x077F ||
                code in 0x08A0..0x08FF ||
                code in 0xFB50..0xFDFF ||
                code in 0xFE70..0xFEFF
            ) {
                return true
            }
        }
        return false
    }

    @SuppressLint("WrongConstant")
    private fun setLegacyBreakStrategy(builder: StaticLayout.Builder) {
        builder.setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
    }
}
