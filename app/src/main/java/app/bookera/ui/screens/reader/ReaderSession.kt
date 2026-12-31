package app.bookera.ui.screens.reader

import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.Locator
import app.bookera.core.contracts.OpenedDocument
import app.bookera.domain.model.LibraryBook
import app.bookera.domain.reader.PageSlots
import app.bookera.domain.reader.PageView
import app.bookera.domain.reader.ReflowableBookProvider
import app.bookera.domain.reader.isSpreadCandidate
import app.bookera.engines.model.BookUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * What the reader's collaborators share: the open book, the loaded chapter and the screen state,
 * plus the position lookups that need only those.
 */
internal class ReaderSession(
    val fileHash: String,
    val scope: CoroutineScope
) {

    val uiState = MutableStateFlow(ReaderUiState())

    var openedDocument: OpenedDocument? = null
    var activeBook: LibraryBook? = null
    var currentUnitModel: BookUnit? = null
    var currentUnitPlainText: String = ""
    var currentUnitHref: String? = null
    var unitCharLengths: IntArray = IntArray(0)
    var totalBookCharLength: Long = 0L
    var viewportMetrics = ViewportMetrics()
    /** Crop and split, loaded from storage when the book opens and changed from page view settings. */
    var pageView: PageView = PageView()
    /** Pages known to be wider than tall. Only inner pages become spreads, and only when split is on. */
    val widePages = mutableSetOf<Int>()

    fun buildCurrentLocator(ready: ReaderContentState.Ready): Locator? {
        val book = activeBook ?: return null
        val doc = openedDocument ?: return null
        if (doc.layoutKind == LayoutKind.PAGED) {
            val totalProg = if (doc.units > 1) {
                (ready.currentUnitIndex.toDouble() / (doc.units - 1).toDouble()).coerceIn(0.0, 1.0)
            } else {
                1.0
            }
            return Locator(
                fileHash = book.fileHash,
                page = ready.currentUnitIndex,
                // The second half of a split page is told apart from the first by its progression.
                progression = if (ready.currentHalf == 1) 0.5 else 0.0,
                totalProgression = totalProg
            )
        }

        val unitHref = tocHrefForUnit(doc, ready.currentUnitIndex)
        val unitMatchesLoaded = !ready.isLoadingUnit || currentUnitHref == unitHref
        val text = if (unitMatchesLoaded) currentUnitPlainText else ""
        val charOffset = if (text.isNotEmpty()) {
            ready.currentCharOffset.coerceIn(0, text.length)
        } else {
            ready.currentCharOffset.coerceAtLeast(0)
        }
        val beforeStart = (charOffset - 32).coerceAtLeast(0)
        val afterEnd = (charOffset + 32).coerceAtMost(text.length)
        val textBefore = if (text.isNotEmpty()) text.substring(beforeStart, charOffset) else null
        val textAfter = if (text.isNotEmpty()) text.substring(charOffset, afterEnd) else null
        val unitProg = if (text.isNotEmpty()) {
            (charOffset.toDouble() / text.length.toDouble()).coerceIn(0.0, 1.0)
        } else {
            0.0
        }
        val totalProg = computeTotalProgression(ready.currentUnitIndex, unitProg)
        val href = if (unitMatchesLoaded) (currentUnitHref ?: unitHref) else unitHref

        return Locator(
            fileHash = book.fileHash,
            href = href,
            charOffset = charOffset,
            progression = unitProg,
            totalProgression = totalProg,
            textBefore = textBefore,
            textAfter = textAfter
        )
    }

    /** The half a saved locator points at; only paged locators have no character offset. */
    fun halfIn(locator: Locator?): Int {
        if (locator == null || locator.charOffset != null) return 0
        return if (locator.progression >= 0.5) 1 else 0
    }

    /** The pages of the open book in reading order, with the crop and split in effect. */
    fun pageSlotsFor(totalUnits: Int): PageSlots = PageSlots(
        totalUnits = totalUnits,
        margins = pageView.margins,
        spreads = if (pageView.splitSpreads) {
            widePages.filterTo(HashSet()) { isSpreadCandidate(it, totalUnits) }
        } else {
            emptySet()
        }
    )

    fun computeTotalProgression(unitIndex: Int, unitProgression: Double): Double {
        val doc = openedDocument ?: return unitProgression.coerceIn(0.0, 1.0)
        if (doc.units <= 0) return 0.0
        if (totalBookCharLength > 0L && unitCharLengths.size == doc.units) {
            var charsBefore = 0L
            for (i in 0 until unitIndex.coerceIn(0, unitCharLengths.size)) {
                charsBefore += unitCharLengths[i]
            }
            val currentUnitLen = unitCharLengths.getOrElse(unitIndex) { 0 }
            val currentChars = charsBefore + (currentUnitLen * unitProgression).toLong()
            return (currentChars.toDouble() / totalBookCharLength.toDouble()).coerceIn(0.0, 1.0)
        }
        return ((unitIndex.toDouble() + unitProgression) / doc.units.toDouble()).coerceIn(0.0, 1.0)
    }

    fun resolveUnitIndex(doc: OpenedDocument, locator: Locator?): Int {
        if (locator == null || doc.units <= 1) return 0
        if (doc.layoutKind == LayoutKind.PAGED) {
            return (locator.page ?: (locator.totalProgression * (doc.units - 1)).roundToInt())
                .coerceIn(0, doc.units - 1)
        }
        val href = locator.href
        if (!href.isNullOrBlank()) {
            val provider = doc as? ReflowableBookProvider
            if (provider != null) {
                val unitIdx = provider.unitHrefs.indexOf(href)
                if (unitIdx >= 0) return unitIdx
            }
            val tocIdx = doc.toc.indexOfFirst { it.locator.href == href }
            if (tocIdx >= 0) {
                val tocProg = doc.toc[tocIdx].locator.totalProgression
                return (tocProg * (doc.units - 1)).roundToInt().coerceIn(0, doc.units - 1)
            }
            val resolved = runCatching { doc.resolve(locator) }.getOrNull()
            if (resolved != null && resolved.totalProgression > 0.0) {
                return (resolved.totalProgression * (doc.units - 1)).roundToInt().coerceIn(0, doc.units - 1)
            }
        }
        if (totalBookCharLength > 0L && unitCharLengths.size == doc.units) {
            val targetGlobalOffset = (totalBookCharLength * locator.totalProgression.coerceIn(0.0, 1.0)).toLong()
            var accumulated = 0L
            for (i in unitCharLengths.indices) {
                val len = unitCharLengths[i]
                if (accumulated + len >= targetGlobalOffset || i == unitCharLengths.lastIndex) {
                    return i
                }
                accumulated += len
            }
        }
        return (locator.totalProgression * (doc.units - 1)).roundToInt().coerceIn(0, doc.units - 1)
    }

    fun tocTitleForUnit(doc: OpenedDocument, unitIndex: Int): String? {
        if (doc.toc.isEmpty() || doc.units <= 0) return null
        if (doc.layoutKind == LayoutKind.PAGED) {
            // A contents entry covers every page up to the next entry.
            return doc.toc.filter { (it.locator.page ?: Int.MAX_VALUE) <= unitIndex }
                .maxByOrNull { it.locator.page ?: 0 }
                ?.title
        }
        val targetProg = if (doc.units > 1) {
            unitIndex.toDouble() / (doc.units - 1).toDouble()
        } else {
            0.0
        }
        return doc.toc.minByOrNull { kotlin.math.abs(it.locator.totalProgression - targetProg) }?.title
    }

    fun tocHrefForUnit(doc: OpenedDocument, unitIndex: Int): String? {
        val provider = doc as? ReflowableBookProvider
        if (provider != null) {
            provider.unitHrefs.getOrNull(unitIndex)?.let { return it }
        }
        if (doc.toc.isEmpty() || doc.units <= 0) return null
        val targetProg = if (doc.units > 1) {
            unitIndex.toDouble() / (doc.units - 1).toDouble()
        } else {
            0.0
        }
        return doc.toc.minByOrNull { kotlin.math.abs(it.locator.totalProgression - targetProg) }?.locator?.href
    }
}
