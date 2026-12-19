package app.bookera.domain.reader

import android.graphics.Bitmap
import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.Locator
import app.bookera.engines.model.BookDocument
import app.bookera.engines.model.BookUnit

interface PagedPageRenderer {
    suspend fun renderPage(index: Int, maxWidthPx: Int): Bitmap?
    suspend fun renderPage(index: Int, maxWidthPx: Int, maxHeightPx: Int): Bitmap? =
        renderPage(index, maxWidthPx)
    suspend fun renderThumbnail(index: Int, maxWidthPx: Int = 140, maxHeightPx: Int = 200): Bitmap? =
        renderPage(index, maxWidthPx, maxHeightPx)
    suspend fun pageAspectRatio(index: Int): Float? = null
}

interface PagedReadingDirectionHint {
    val preferRtlPageOrder: Boolean
}

interface ReflowableBookProvider {
    val bookDocument: BookDocument
    val unitHrefs: List<String>
    suspend fun unitDocument(index: Int): BookUnit
}

data class AnchorLocation(
    val unitIndex: Int,
    val charOffset: Int
)

interface ReflowAnchorProvider {
    fun resolveAnchor(target: String): AnchorLocation?
}

object ReaderTextUtils {

    fun isArabicDiacriticOrTatweel(ch: Char): Boolean {
        val code = ch.code
        return code in 0x064B..0x065F ||
            code == 0x0670 ||
            code in 0x06D6..0x06ED ||
            code == 0x0640
    }

    fun normalizeArabicSearchChar(ch: Char): Char = when (ch) {
        '\u0623', // أ
        '\u0625', // إ
        '\u0622', // آ
        '\u0671'  // ٱ
        -> '\u0627' // ا
        '\u0649' -> '\u064A' // ى -> ي
        '\u0629' -> '\u0647' // ة -> ه
        else -> ch
    }

    fun stripArabicDiacritics(text: String): String {
        if (text.isEmpty()) return text
        val sb = StringBuilder(text.length)
        for (ch in text) {
            if (!isArabicDiacriticOrTatweel(ch)) {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun normalizeArabicForSearch(text: String): String {
        if (text.isEmpty()) return text
        val sb = StringBuilder(text.length)
        for (ch in text) {
            if (!isArabicDiacriticOrTatweel(ch)) {
                sb.append(normalizeArabicSearchChar(ch))
            }
        }
        return sb.toString()
    }

    fun containsPredominantlyArabic(text: String): Boolean {
        var arabicCount = 0
        var latinCount = 0
        val sampleLimit = minOf(text.length, 4000)
        for (i in 0 until sampleLimit) {
            val ch = text[i]
            when (ch.code) {
                in 0x0600..0x06FF -> arabicCount++
                in 0x0041..0x005A, in 0x0061..0x007A -> latinCount++
            }
        }
        return arabicCount > 0 && arabicCount >= latinCount
    }

    suspend fun searchUnits(
        fileHash: String,
        unitsCount: Int,
        layoutKind: LayoutKind,
        unitHref: (Int) -> String?,
        unitTextProvider: suspend (Int) -> String,
        query: String,
        maxMatches: Int = 100
    ): List<Locator> {
        val trimmedQuery = query.trim()
        if (trimmedQuery.isEmpty() || unitsCount <= 0) return emptyList()
        val normalizedQuery = normalizeArabicForSearch(trimmedQuery).lowercase()
        if (normalizedQuery.isEmpty()) return emptyList()

        val results = mutableListOf<Locator>()
        for (unitIndex in 0 until unitsCount) {
            val rawText = unitTextProvider(unitIndex)
            if (rawText.isEmpty()) continue

            val (normalizedText, rawIndexMap) = normalizeWithIndexMap(rawText)
            val lowerNormalized = normalizedText.lowercase()
            var searchFrom = 0
            while (searchFrom < lowerNormalized.length && results.size < maxMatches) {
                val matchIdx = lowerNormalized.indexOf(normalizedQuery, searchFrom)
                if (matchIdx < 0) break

                val rawStart = rawIndexMap.getOrElse(matchIdx) { 0 }
                val normEnd = (matchIdx + normalizedQuery.length).coerceAtMost(rawIndexMap.size)
                val rawEnd = if (normEnd < rawIndexMap.size) {
                    rawIndexMap[normEnd]
                } else {
                    rawText.length
                }

                val beforeStart = (rawStart - 32).coerceAtLeast(0)
                val afterEnd = (rawEnd + 32).coerceAtMost(rawText.length)
                val unitProg = if (rawText.isNotEmpty()) {
                    (rawStart.toDouble() / rawText.length.toDouble()).coerceIn(0.0, 1.0)
                } else {
                    0.0
                }
                val totalProg = ((unitIndex.toDouble() + unitProg) / unitsCount.toDouble()).coerceIn(0.0, 1.0)

                results.add(
                    Locator(
                        fileHash = fileHash,
                        href = if (layoutKind == LayoutKind.REFLOWABLE) unitHref(unitIndex) else null,
                        page = if (layoutKind == LayoutKind.PAGED) unitIndex else null,
                        charOffset = if (layoutKind == LayoutKind.REFLOWABLE) rawStart else null,
                        progression = unitProg,
                        totalProgression = totalProg,
                        textBefore = rawText.substring(beforeStart, rawStart),
                        highlight = rawText.substring(rawStart, rawEnd.coerceAtLeast(rawStart)),
                        textAfter = rawText.substring(rawEnd.coerceAtLeast(rawStart), afterEnd)
                    )
                )
                searchFrom = matchIdx + normalizedQuery.length.coerceAtLeast(1)
            }
            if (results.size >= maxMatches) break
        }
        return results
    }

    fun resolveLocator(
        locator: Locator,
        unitsCount: Int,
        layoutKind: LayoutKind,
        hrefToIndex: (String) -> Int?,
        unitTextProvider: (Int) -> String
    ): Locator {
        if (unitsCount <= 0) return locator
        if (layoutKind == LayoutKind.PAGED) {
            val safePage = (locator.page ?: 0).coerceIn(0, unitsCount - 1)
            val totalProg = if (unitsCount > 1) {
                safePage.toDouble() / (unitsCount - 1).toDouble()
            } else {
                0.0
            }
            return locator.copy(page = safePage, totalProgression = totalProg)
        }

        val unitIndex = locator.href?.let(hrefToIndex)?.coerceIn(0, unitsCount - 1)
            ?: ((locator.totalProgression * (unitsCount - 1)).toInt()).coerceIn(0, unitsCount - 1)
        val unitText = unitTextProvider(unitIndex)
        val targetHighlight = locator.highlight?.takeIf { it.isNotEmpty() }
        val rawOffset = (locator.charOffset ?: 0).coerceIn(0, unitText.length)

        val resolvedOffset = when {
            targetHighlight != null && unitText.isNotEmpty() -> {
                resolveHighlightOffset(
                    unitText = unitText,
                    storedOffset = rawOffset,
                    before = locator.textBefore.orEmpty(),
                    highlight = targetHighlight,
                    after = locator.textAfter.orEmpty()
                )
            }
            unitText.isNotEmpty() -> {
                val after = locator.textAfter?.takeIf { it.isNotEmpty() }
                val before = locator.textBefore?.takeIf { it.isNotEmpty() }
                if (after != null && unitText.startsWith(after, startIndex = rawOffset)) {
                    rawOffset
                } else if (before != null && after != null) {
                    val combined = before + after
                    val match = findClosestOccurrence(unitText, combined, rawOffset - before.length, 0, unitText.length)
                    if (match >= 0) {
                        match + before.length
                    } else {
                        val afterMatch = findClosestOccurrence(unitText, after, rawOffset, 0, unitText.length)
                        if (afterMatch >= 0) afterMatch else rawOffset
                    }
                } else if (after != null) {
                    val afterMatch = findClosestOccurrence(unitText, after, rawOffset, 0, unitText.length)
                    if (afterMatch >= 0) afterMatch else rawOffset
                } else {
                    rawOffset
                }
            }
            else -> 0
        }
        val prog = if (unitText.isNotEmpty()) {
            (resolvedOffset.toDouble() / unitText.length.toDouble()).coerceIn(0.0, 1.0)
        } else {
            0.0
        }
        val totalProg = ((unitIndex.toDouble() + prog) / unitsCount.toDouble()).coerceIn(0.0, 1.0)
        return locator.copy(
            href = locator.href,
            charOffset = resolvedOffset,
            progression = prog,
            totalProgression = totalProg
        )
    }

    fun isHighlightAnchored(unitText: String, locator: Locator): Boolean {
        val highlight = locator.highlight?.takeIf { it.isNotEmpty() } ?: return false
        val offset = locator.charOffset ?: return false
        if (offset < 0 || offset + highlight.length > unitText.length) return false
        return unitText.startsWith(highlight, startIndex = offset)
    }

    private fun resolveHighlightOffset(
        unitText: String,
        storedOffset: Int,
        before: String,
        highlight: String,
        after: String,
        nearbyRadius: Int = 2000
    ): Int {
        // 1. Try stored charOffset directly
        if (storedOffset in 0..unitText.length && unitText.startsWith(highlight, startIndex = storedOffset)) {
            return storedOffset
        }

        val fullContext = before + highlight + after
        val contextShift = before.length

        // 2. Search for textBefore + highlight + textAfter nearby
        val nearStart = (storedOffset - contextShift - nearbyRadius).coerceAtLeast(0)
        val nearEnd = (storedOffset - contextShift + fullContext.length + nearbyRadius)
            .coerceAtMost(unitText.length)
        val nearbyMatch = findClosestOccurrence(
            haystack = unitText,
            needle = fullContext,
            targetStartIndex = (storedOffset - contextShift).coerceAtLeast(0),
            rangeStart = nearStart,
            rangeEnd = nearEnd
        )
        if (nearbyMatch >= 0) {
            return nearbyMatch + contextShift
        }

        // 3. Search for textBefore + highlight + textAfter in the whole unit
        val wholeUnitMatch = findClosestOccurrence(
            haystack = unitText,
            needle = fullContext,
            targetStartIndex = (storedOffset - contextShift).coerceAtLeast(0),
            rangeStart = 0,
            rangeEnd = unitText.length
        )
        if (wholeUnitMatch >= 0) {
            return wholeUnitMatch + contextShift
        }

        // 4. Not found -> preserve storedOffset so caller can detect mismatch and mark orphaned
        return storedOffset.coerceIn(0, unitText.length)
    }

    private fun findClosestOccurrence(
        haystack: String,
        needle: String,
        targetStartIndex: Int,
        rangeStart: Int,
        rangeEnd: Int
    ): Int {
        if (needle.isEmpty() || rangeStart >= rangeEnd) return -1
        val safeStart = rangeStart.coerceIn(0, haystack.length)
        val safeEnd = rangeEnd.coerceIn(safeStart, haystack.length)
        var bestIdx = -1
        var bestDistance = Int.MAX_VALUE
        var searchFrom = safeStart
        while (searchFrom <= safeEnd - needle.length) {
            val idx = haystack.indexOf(needle, startIndex = searchFrom)
            if (idx < 0 || idx + needle.length > safeEnd) break
            val dist = kotlin.math.abs(idx - targetStartIndex)
            if (dist < bestDistance) {
                bestDistance = dist
                bestIdx = idx
            }
            searchFrom = idx + 1
        }
        return bestIdx
    }

    private fun normalizeWithIndexMap(text: String): Pair<String, IntArray> {
        val sb = StringBuilder(text.length)
        val indices = IntArray(text.length)
        var outLen = 0
        for (i in text.indices) {
            val ch = text[i]
            if (!isArabicDiacriticOrTatweel(ch)) {
                sb.append(normalizeArabicSearchChar(ch))
                indices[outLen++] = i
            }
        }
        return sb.toString() to indices.copyOf(outLen)
    }
}
