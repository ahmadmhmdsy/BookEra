package app.bookera.domain.reader

import android.graphics.Bitmap
import app.bookera.core.contracts.BookSource
import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.Locator
import app.bookera.core.contracts.OpenedDocument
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

/**
 * Optional capability for engines whose books can be locked. Opening a locked book through the
 * frozen [app.bookera.core.contracts.DocumentEngine] contract fails with
 * [app.bookera.engines.common.BookPasswordException]; callers then ask the user and come here.
 */
interface PasswordAwareEngine {
    suspend fun open(source: BookSource, password: String): OpenedDocument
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

data class TextSearchOptions(
    val matchTypedTashkeel: Boolean = false
)

/**
 * Optional capability for reflowable documents whose search can honour the user's
 * typed Arabic tashkeel. The frozen [app.bookera.core.contracts.DocumentEngine] search
 * contract stays diacritic-insensitive; callers that want the narrower mode use this
 * side interface.
 */
interface SearchOptionsAware {
    suspend fun search(query: String, options: TextSearchOptions): List<Locator>
}

object ReaderTextUtils {

    fun isArabicTashkeelMark(ch: Char): Boolean {
        val code = ch.code
        return code in 0x064B..0x065F ||
            code == 0x0670 ||
            code in 0x06D6..0x06ED
    }

    fun isArabicDiacriticOrTatweel(ch: Char): Boolean =
        isArabicTashkeelMark(ch) || ch.code == 0x0640

    fun containsArabicTashkeel(text: String): Boolean = text.any(::isArabicTashkeelMark)

    fun containsArabicScript(text: String): Boolean = text.any { it.code in 0x0600..0x06FF }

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
        options: TextSearchOptions = TextSearchOptions(),
        maxMatches: Int = 100
    ): List<Locator> {
        val trimmedQuery = query.trim()
        if (trimmedQuery.isEmpty() || unitsCount <= 0) return emptyList()

        // Default search keeps the historical broad behaviour exactly. Only when the
        // user turns the toggle on and actually types tashkeel do we require those marks.
        if (!options.matchTypedTashkeel || !containsArabicTashkeel(trimmedQuery)) {
            return searchUnitsBroad(
                fileHash = fileHash,
                unitsCount = unitsCount,
                layoutKind = layoutKind,
                unitHref = unitHref,
                unitTextProvider = unitTextProvider,
                trimmedQuery = trimmedQuery,
                maxMatches = maxMatches
            )
        }
        return searchUnitsMatchingTypedTashkeel(
            fileHash = fileHash,
            unitsCount = unitsCount,
            layoutKind = layoutKind,
            unitHref = unitHref,
            unitTextProvider = unitTextProvider,
            trimmedQuery = trimmedQuery,
            maxMatches = maxMatches
        )
    }

    private suspend fun searchUnitsBroad(
        fileHash: String,
        unitsCount: Int,
        layoutKind: LayoutKind,
        unitHref: (Int) -> String?,
        unitTextProvider: suspend (Int) -> String,
        trimmedQuery: String,
        maxMatches: Int
    ): List<Locator> {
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
                results.add(
                    buildSearchLocator(
                        fileHash = fileHash,
                        unitIndex = unitIndex,
                        unitsCount = unitsCount,
                        layoutKind = layoutKind,
                        href = if (layoutKind == LayoutKind.REFLOWABLE) unitHref(unitIndex) else null,
                        rawText = rawText,
                        rawStart = rawStart,
                        rawEnd = rawEnd
                    )
                )
                searchFrom = matchIdx + normalizedQuery.length.coerceAtLeast(1)
            }
            if (results.size >= maxMatches) break
        }
        return results
    }

    /**
     * Tashkeel-aware mode: letters and tatweel behave as in default search, and every
     * tashkeel mark typed in the query must be present on its base letter in the text.
     * Marks that were not typed are wildcards, so a fully vowelled query still matches
     * a text word with an extra case ending (e.g. `كُتُب` matches `كُتُبٌ`), while typing
     * that ending (e.g. `كُتُبٌ`) requires it. This is a letter/mark filter, not a
     * whole-word match: `كَتَبَ` still matches inside `وَكَتَبَ` and `كَتَبَتْ`.
     */
    private suspend fun searchUnitsMatchingTypedTashkeel(
        fileHash: String,
        unitsCount: Int,
        layoutKind: LayoutKind,
        unitHref: (Int) -> String?,
        unitTextProvider: suspend (Int) -> String,
        trimmedQuery: String,
        maxMatches: Int
    ): List<Locator> {
        val queryClusters = buildSearchClusters(trimmedQuery)
        if (queryClusters.isEmpty()) return emptyList()

        val results = mutableListOf<Locator>()
        for (unitIndex in 0 until unitsCount) {
            val rawText = unitTextProvider(unitIndex)
            if (rawText.isEmpty()) continue
            val textClusters = buildSearchClusters(rawText)
            var startCluster = 0
            while (
                startCluster + queryClusters.size <= textClusters.size &&
                results.size < maxMatches
            ) {
                if (clustersMatchAt(queryClusters, textClusters, startCluster)) {
                    val rawStart = textClusters[startCluster].rawStart
                    val rawEnd = textClusters[startCluster + queryClusters.lastIndex].rawEnd
                    results.add(
                        buildSearchLocator(
                            fileHash = fileHash,
                            unitIndex = unitIndex,
                            unitsCount = unitsCount,
                            layoutKind = layoutKind,
                            href = if (layoutKind == LayoutKind.REFLOWABLE) unitHref(unitIndex) else null,
                            rawText = rawText,
                            rawStart = rawStart,
                            rawEnd = rawEnd
                        )
                    )
                    startCluster += queryClusters.size
                } else {
                    startCluster++
                }
            }
            if (results.size >= maxMatches) break
        }
        return results
    }

    /**
     * Finds every non-overlapping match of [query] in [text], returning raw offsets as
     * half-open ranges (`until`) in the same convention as Readium's search algorithms.
     *
     * The broad mode reuses the reader's Arabic normalization (tashkeel, tatweel and the
     * alef/ya/ta-marbuta folds) and is case-insensitive by default. When [matchTypedTashkeel]
     * is true and the query carries tashkeel, marks typed in the query become required while
     * untyped marks stay optional, exactly like the built-in reader's search.
     */
    fun findSearchRanges(
        query: String,
        text: String,
        matchTypedTashkeel: Boolean = false,
        caseSensitive: Boolean = false,
        limit: Int = Int.MAX_VALUE
    ): List<IntRange> {
        val trimmedQuery = query.trim()
        if (trimmedQuery.isEmpty() || text.isEmpty() || limit <= 0) return emptyList()

        if (matchTypedTashkeel && containsArabicTashkeel(trimmedQuery)) {
            val queryClusters = buildSearchClusters(trimmedQuery, caseSensitive)
            if (queryClusters.isEmpty()) return emptyList()
            val textClusters = buildSearchClusters(text, caseSensitive)
            val ranges = mutableListOf<IntRange>()
            var startCluster = 0
            while (
                startCluster + queryClusters.size <= textClusters.size &&
                ranges.size < limit
            ) {
                if (clustersMatchAt(queryClusters, textClusters, startCluster)) {
                    val rawStart = textClusters[startCluster].rawStart
                    val rawEnd = textClusters[startCluster + queryClusters.lastIndex].rawEnd
                    ranges.add(rawStart until rawEnd)
                    startCluster += queryClusters.size
                } else {
                    startCluster++
                }
            }
            return ranges
        }

        val normalizedQuery = normalizeArabicForSearch(trimmedQuery).let {
            if (caseSensitive) it else it.lowercase()
        }
        if (normalizedQuery.isEmpty()) return emptyList()
        val (normalizedText, rawIndexMap) = normalizeWithIndexMap(text)
        val haystack = if (caseSensitive) normalizedText else normalizedText.lowercase()
        val ranges = mutableListOf<IntRange>()
        var searchFrom = 0
        while (searchFrom < haystack.length && ranges.size < limit) {
            val matchIdx = haystack.indexOf(normalizedQuery, searchFrom)
            if (matchIdx < 0) break
            val rawStart = rawIndexMap.getOrElse(matchIdx) { 0 }
            val normEnd = (matchIdx + normalizedQuery.length).coerceAtMost(rawIndexMap.size)
            val rawEnd = if (normEnd < rawIndexMap.size) rawIndexMap[normEnd] else text.length
            if (rawEnd > rawStart) ranges.add(rawStart until rawEnd)
            searchFrom = matchIdx + normalizedQuery.length.coerceAtLeast(1)
        }
        return ranges
    }

    private fun buildSearchLocator(
        fileHash: String,
        unitIndex: Int,
        unitsCount: Int,
        layoutKind: LayoutKind,
        href: String?,
        rawText: String,
        rawStart: Int,
        rawEnd: Int
    ): Locator {
        val safeStart = rawStart.coerceIn(0, rawText.length)
        val safeEnd = rawEnd.coerceIn(safeStart, rawText.length)
        val beforeStart = (safeStart - 32).coerceAtLeast(0)
        val afterEnd = (safeEnd + 32).coerceAtMost(rawText.length)
        val unitProg = if (rawText.isNotEmpty()) {
            (safeStart.toDouble() / rawText.length.toDouble()).coerceIn(0.0, 1.0)
        } else {
            0.0
        }
        val totalProg = ((unitIndex.toDouble() + unitProg) / unitsCount.toDouble()).coerceIn(0.0, 1.0)
        return Locator(
            fileHash = fileHash,
            href = href,
            page = if (layoutKind == LayoutKind.PAGED) unitIndex else null,
            charOffset = safeStart,
            progression = unitProg,
            totalProgression = totalProg,
            textBefore = rawText.substring(beforeStart, safeStart),
            highlight = rawText.substring(safeStart, safeEnd),
            textAfter = rawText.substring(safeEnd, afterEnd)
        )
    }

    private data class SearchCluster(
        val base: Char,
        val marks: MutableList<Char>,
        val rawStart: Int,
        var rawEnd: Int
    )

    private fun buildSearchClusters(text: String, caseSensitive: Boolean = false): List<SearchCluster> {
        val clusters = mutableListOf<SearchCluster>()
        for (index in text.indices) {
            val ch = text[index]
            if (ch.code == 0x0640) {
                // Tatweel is elongation, not a letter or a tashkeel mark; keep it
                // inside the match span but skip it when comparing.
                if (clusters.isNotEmpty()) clusters[clusters.lastIndex].rawEnd = index + 1
                continue
            }
            if (isArabicTashkeelMark(ch)) {
                if (clusters.isNotEmpty()) {
                    clusters[clusters.lastIndex].marks.add(ch)
                    clusters[clusters.lastIndex].rawEnd = index + 1
                }
                continue
            }
            clusters.add(
                SearchCluster(
                    base = normalizeArabicSearchChar(ch).let {
                        if (caseSensitive) it else it.lowercaseChar()
                    },
                    marks = mutableListOf(),
                    rawStart = index,
                    rawEnd = index + 1
                )
            )
        }
        return clusters
    }

    private fun clustersMatchAt(
        query: List<SearchCluster>,
        text: List<SearchCluster>,
        start: Int
    ): Boolean {
        for (offset in query.indices) {
            val required = query[offset]
            val actual = text[start + offset]
            if (required.base != actual.base) return false
            if (!hasRequiredMarks(required.marks, actual.marks)) return false
        }
        return true
    }

    private fun hasRequiredMarks(required: List<Char>, actual: List<Char>): Boolean {
        if (required.isEmpty()) return true
        if (actual.isEmpty()) return false
        // Arabic marks are few per letter; count occurrences so duplicated query marks
        // cannot be satisfied by a single text mark. Extra untyped marks are allowed.
        for (mark in required) {
            var needed = 0
            var available = 0
            for (candidate in required) if (candidate == mark) needed++
            for (candidate in actual) if (candidate == mark) available++
            if (available < needed) return false
        }
        return true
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
