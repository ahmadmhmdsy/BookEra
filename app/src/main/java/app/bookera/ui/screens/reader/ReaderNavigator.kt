package app.bookera.ui.screens.reader

import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.Locator
import app.bookera.core.contracts.OpenedDocument
import app.bookera.core.contracts.TocEntry
import app.bookera.domain.reader.ReflowAnchorProvider
import app.bookera.domain.reader.ReflowableBookProvider
import app.bookera.engines.model.BookBlock
import app.bookera.engines.model.BookModelText
import app.bookera.engines.model.BookUnit
import app.bookera.reader.reflow.BookSpanTarget
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Moves through the book: page turns, chapters, contents, links, footnotes and the way back. */
internal class ReaderNavigator(
    private val session: ReaderSession,
    private val loader: ReaderDocumentLoader,
    private val anchors: ReaderAnchors,
    private val progress: ReaderProgressSaver,
    private val backChipDurationMs: Long
) {

    private var backChipHideJob: Job? = null
    private val pageHistory = ArrayDeque<Locator>()

    // Page turns are ignored while a chapter loads: until then its page count is a placeholder, or
    // belongs to the previous chapter, and a turn would skip a whole chapter.
    fun nextPage() {
        val doc = session.openedDocument ?: return
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
        if (ready.layoutKind == LayoutKind.PAGED) {
            val slots = session.pageSlotsFor(doc.units)
            val slot = slots.indexOf(ready.currentUnitIndex, ready.currentHalf)
            if (slot + 1 < slots.count) {
                val next = slots.slotAt(slot + 1)
                openPagedPlace(doc, ready, next.unit, next.half, scheduleSave = true)
            }
            return
        }
        if (ready.isLoadingUnit) return
        val paginated = ready.paginatedUnit
        if (paginated != null && ready.currentPageInUnit + 1 < paginated.pageCount) {
            goToPageInUnit(ready.currentPageInUnit + 1)
        } else if (ready.currentUnitIndex + 1 < doc.units && !loader.isRecountingPages()) {
            session.scope.launch {
                loader.loadUnit(
                    doc = doc,
                    unitIndex = ready.currentUnitIndex + 1,
                    targetCharOffset = 0,
                    landOnLastPage = false,
                    scheduleSave = true
                )
            }
        }
    }

    fun previousPage() {
        val doc = session.openedDocument ?: return
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
        if (ready.layoutKind == LayoutKind.PAGED) {
            val slots = session.pageSlotsFor(doc.units)
            val slot = slots.indexOf(ready.currentUnitIndex, ready.currentHalf)
            if (slot > 0) {
                val previous = slots.slotAt(slot - 1)
                openPagedPlace(doc, ready, previous.unit, previous.half, scheduleSave = true)
            }
            return
        }
        if (ready.isLoadingUnit) return
        val paginated = ready.paginatedUnit
        if (paginated != null && ready.currentPageInUnit > 0) {
            goToPageInUnit(ready.currentPageInUnit - 1)
        } else if (ready.currentUnitIndex > 0 && !loader.isRecountingPages()) {
            session.scope.launch {
                loader.loadUnit(
                    doc = doc,
                    unitIndex = ready.currentUnitIndex - 1,
                    targetCharOffset = 0,
                    landOnLastPage = true,
                    scheduleSave = true
                )
            }
        }
    }

    fun goToPageInUnit(pageIndex: Int) {
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
        val paginated = ready.paginatedUnit ?: return
        val clampedPage = pageIndex.coerceIn(0, paginated.pageCount - 1)
        val charOffset = paginated.charOffsetForPage(clampedPage)
        val unitLen = session.currentUnitPlainText.length
        val unitProg = if (unitLen > 0) (charOffset.toDouble() / unitLen.toDouble()).coerceIn(0.0, 1.0) else 0.0
        val totalProg = session.computeTotalProgression(ready.currentUnitIndex, unitProg)

        val updatedReady = ready.copy(
            currentPageInUnit = clampedPage,
            totalPagesInUnit = paginated.pageCount,
            currentCharOffset = charOffset,
            totalProgression = totalProg
        )
        session.uiState.update { state ->
            state.copy(
                contentState = updatedReady,
                isCurrentPositionBookmarked = anchors.isBookmarkedOnCurrentPage(updatedReady, state.bookmarks)
            )
        }
        progress.scheduleProgressSave()
    }

    fun onContinuousScrollCharOffsetChanged(charOffset: Int) {
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
        val paginated = ready.paginatedUnit ?: return
        val clamped = charOffset.coerceIn(0, session.currentUnitPlainText.length)
        if (clamped == ready.currentCharOffset) return

        val pageIdx = paginated.pageForCharOffset(clamped)
        val unitLen = session.currentUnitPlainText.length
        val unitProg = if (unitLen > 0) (clamped.toDouble() / unitLen.toDouble()).coerceIn(0.0, 1.0) else 0.0
        val totalProg = session.computeTotalProgression(ready.currentUnitIndex, unitProg)

        val updatedReady = ready.copy(
            currentPageInUnit = pageIdx,
            totalPagesInUnit = paginated.pageCount,
            currentCharOffset = clamped,
            totalProgression = totalProg
        )
        session.uiState.update { state ->
            state.copy(
                contentState = updatedReady,
                isCurrentPositionBookmarked = anchors.isBookmarkedOnCurrentPage(updatedReady, state.bookmarks)
            )
        }
        progress.scheduleProgressSave()
    }

    fun scrubToBookProgress(fraction: Float) {
        val doc = session.openedDocument ?: return
        val clamped = fraction.coerceIn(0f, 1f).toDouble()
        if (doc.layoutKind == LayoutKind.PAGED) {
            val targetPage = ((doc.units - 1) * clamped).roundToInt().coerceIn(0, doc.units - 1)
            selectUnit(targetPage)
            return
        }

        if (session.totalBookCharLength > 0 && session.unitCharLengths.size == doc.units) {
            val targetGlobalOffset = (session.totalBookCharLength * clamped).toLong()
            var accumulated = 0L
            var targetUnit = 0
            var targetLocalOffset = 0
            for (i in session.unitCharLengths.indices) {
                val len = session.unitCharLengths[i]
                if (accumulated + len >= targetGlobalOffset || i == session.unitCharLengths.lastIndex) {
                    targetUnit = i
                    targetLocalOffset = (targetGlobalOffset - accumulated).toInt().coerceIn(0, len)
                    break
                }
                accumulated += len
            }
            val currentReady = session.uiState.value.contentState as? ReaderContentState.Ready
            if (currentReady != null && currentReady.currentUnitIndex == targetUnit && currentReady.paginatedUnit != null) {
                val pageIdx = currentReady.paginatedUnit.pageForCharOffset(targetLocalOffset)
                goToPageInUnit(pageIdx)
            } else {
                session.scope.launch {
                    loader.loadUnit(
                        doc = doc,
                        unitIndex = targetUnit,
                        targetCharOffset = targetLocalOffset,
                        landOnLastPage = false,
                        scheduleSave = true
                    )
                }
            }
        } else {
            val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
            val paginated = ready.paginatedUnit ?: return
            val targetPage = ((paginated.pageCount - 1) * clamped).roundToInt()
                .coerceIn(0, paginated.pageCount - 1)
            goToPageInUnit(targetPage)
        }
    }

    fun selectUnit(index: Int, targetCharOffset: Int = 0, targetHalf: Int = 0) {
        val doc = session.openedDocument ?: return
        val clamped = index.coerceIn(0, doc.units - 1)
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready
        if (doc.layoutKind == LayoutKind.PAGED && ready != null && ready.currentUnitIndex == clamped) {
            val slots = session.pageSlotsFor(doc.units)
            val target = if (slots.isSplit(clamped)) targetHalf.coerceIn(0, 1) else 0
            if (target != ready.currentHalf) {
                showPagedPlace(doc, ready, clamped, target, scheduleSave = true)
            } else {
                loader.pages.requestPagedPageIfNeeded(clamped, prefetchNeighbors = true)
            }
            return
        }
        session.scope.launch {
            loader.loadUnit(
                doc = doc,
                unitIndex = clamped,
                targetCharOffset = targetCharOffset,
                landOnLastPage = false,
                scheduleSave = true,
                targetHalf = targetHalf
            )
        }
    }

    fun onPagedPageSelected(pageIndex: Int, half: Int = 0) {
        val doc = session.openedDocument ?: return
        if (doc.layoutKind != LayoutKind.PAGED) return
        selectUnit(pageIndex.coerceIn(0, doc.units - 1), targetHalf = half)
    }

    fun onPagedContinuousPageChanged(pageIndex: Int, half: Int = 0) {
        val doc = session.openedDocument ?: return
        if (doc.layoutKind != LayoutKind.PAGED) return
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
        val slots = session.pageSlotsFor(doc.units)
        val clamped = pageIndex.coerceIn(0, doc.units - 1)
        val targetHalf = if (slots.isSplit(clamped)) half.coerceIn(0, 1) else 0
        if (clamped == ready.currentUnitIndex && targetHalf == ready.currentHalf) return
        showPagedPlace(doc, ready, clamped, targetHalf, scheduleSave = true)
    }

    /** Opens a place of a paged book: another half of the shown page, or a page (with its half). */
    private fun openPagedPlace(
        doc: OpenedDocument,
        ready: ReaderContentState.Ready,
        unitIndex: Int,
        half: Int,
        scheduleSave: Boolean
    ) {
        if (unitIndex == ready.currentUnitIndex) {
            showPagedPlace(doc, ready, unitIndex, half, scheduleSave)
        } else {
            session.scope.launch {
                loader.loadUnit(
                    doc = doc,
                    unitIndex = unitIndex.coerceIn(0, doc.units - 1),
                    targetCharOffset = 0,
                    landOnLastPage = false,
                    scheduleSave = scheduleSave,
                    targetHalf = half
                )
            }
        }
    }

    /**
     * Shows a page or another half of the page on screen without reading the file again, and lets
     * the page be drawn at the new target size when needed. A half turn is a new position.
     */
    private fun showPagedPlace(
        doc: OpenedDocument,
        ready: ReaderContentState.Ready,
        unitIndex: Int,
        half: Int,
        scheduleSave: Boolean
    ) {
        val slots = session.pageSlotsFor(doc.units)
        val normalizedHalf = if (slots.isSplit(unitIndex)) half.coerceIn(0, 1) else 0
        val sameUnit = ready.currentUnitIndex == unitIndex
        val activeBitmap = loader.pages.pagedBitmapLru[unitIndex]
            ?: if (sameUnit) ready.pageBitmap else null
        val totalProg = if (doc.units > 1) {
            (unitIndex.toDouble() / (doc.units - 1).toDouble()).coerceIn(0.0, 1.0)
        } else {
            1.0
        }
        val updatedReady = ready.copy(
            currentUnitIndex = unitIndex,
            currentPageInUnit = 0,
            totalPagesInUnit = 1,
            currentCharOffset = 0,
            totalProgression = totalProg,
            unitTitle = session.tocTitleForUnit(doc, unitIndex),
            pageBitmap = activeBitmap,
            pagedBitmaps = loader.pages.pagedBitmapLru.toMap(),
            pagedAspectRatios = loader.pages.pagedAspectRatios.toMap(),
            pagedThumbnails = loader.pages.pagedThumbnailLru.toMap(),
            pagedTexts = loader.pages.pagedTextLru.toMap(),
            pageView = session.pageView,
            pageSlots = slots,
            currentHalf = normalizedHalf,
            isLoadingUnit = if (sameUnit) ready.isLoadingUnit && activeBitmap == null else false
        )
        session.uiState.update { state ->
            val current = state.contentState as? ReaderContentState.Ready
            if (current == null || current.currentUnitIndex != ready.currentUnitIndex) state
            else state.copy(
                contentState = updatedReady,
                isCurrentPositionBookmarked = anchors.isBookmarkedOnCurrentPage(updatedReady, state.bookmarks)
            )
        }
        loader.pages.requestPagedPageIfNeeded(unitIndex, prefetchNeighbors = true)
        if (scheduleSave) progress.scheduleProgressSave()
    }

    fun previousUnit() {
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
        if (ready.currentUnitIndex > 0) {
            selectUnit(ready.currentUnitIndex - 1)
        }
    }

    fun nextUnit() {
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
        if (ready.currentUnitIndex < ready.totalUnits - 1) {
            selectUnit(ready.currentUnitIndex + 1)
        }
    }

    fun selectTocEntry(entry: TocEntry) {
        navigateWithHistory(entry.locator)
    }

    fun onInteractiveSpanTap(target: BookSpanTarget) {
        val linkTarget = target.linkTarget?.trim()
        // Books often put web citations in <sup>, which the parsers also mark as a footnote.
        val isWebLink = linkTarget != null && isExternalLink(linkTarget)
        if (!isWebLink && !target.footnoteRefId.isNullOrBlank()) {
            openFootnoteSheet(target.footnoteRefId)
            return
        }
        if (!linkTarget.isNullOrBlank()) {
            followLink(linkTarget)
        }
    }

    fun dismissFootnote() {
        session.uiState.update { it.copy(activeFootnote = null) }
    }

    fun dismissExternalLink() {
        session.uiState.update { it.copy(pendingExternalLink = null) }
    }

    fun goToFootnote() {
        val active = session.uiState.value.activeFootnote ?: return
        val targetLocator = active.targetLocator ?: return
        session.uiState.update { it.copy(activeFootnote = null) }
        navigateWithHistory(targetLocator)
    }

    private fun isExternalLink(link: String): Boolean =
        EXTERNAL_LINK_PREFIXES.any { link.startsWith(it, ignoreCase = true) }

    fun followLink(linkTarget: String) {
        val doc = session.openedDocument ?: return
        val trimmed = linkTarget.trim()
        if (trimmed.isEmpty()) return
        if (isExternalLink(trimmed)) {
            session.uiState.update { it.copy(pendingExternalLink = trimmed) }
            return
        }

        val anchorProvider = doc as? ReflowAnchorProvider
        val resolvedAnchor = anchorProvider?.resolveAnchor(trimmed)
        if (resolvedAnchor != null) {
            val href = session.tocHrefForUnit(doc, resolvedAnchor.unitIndex)
            val destination = Locator(
                fileHash = session.activeBook?.fileHash ?: session.fileHash,
                href = href,
                charOffset = resolvedAnchor.charOffset,
                progression = 0.0,
                totalProgression = session.computeTotalProgression(resolvedAnchor.unitIndex, 0.0)
            )
            navigateWithHistory(destination)
            return
        }

        val provider = doc as? ReflowableBookProvider
        if (provider != null) {
            val hrefPart = trimmed.substringBefore('#').trim()
            if (hrefPart.isNotEmpty()) {
                val matchedIdx = provider.unitHrefs.indexOfFirst { unitHref ->
                    unitHref == hrefPart || unitHref.endsWith("/$hrefPart")
                }
                if (matchedIdx >= 0) {
                    val destination = Locator(
                        fileHash = session.activeBook?.fileHash ?: session.fileHash,
                        href = provider.unitHrefs[matchedIdx],
                        charOffset = 0,
                        progression = 0.0,
                        totalProgression = session.computeTotalProgression(matchedIdx, 0.0)
                    )
                    navigateWithHistory(destination)
                }
            }
        }
    }

    fun navigateBackInHistory(): Boolean {
        val doc = session.openedDocument ?: return false
        val previous = pageHistory.removeLastOrNull() ?: return false
        backChipHideJob?.cancel()
        backChipHideJob = null
        session.uiState.update {
            it.copy(
                canNavigateBackInHistory = pageHistory.isNotEmpty(),
                isBackChipVisible = false
            )
        }
        val unitIdx = session.resolveUnitIndex(doc, previous)
        val charOffset = previous.charOffset ?: 0
        jumpToUnitAndOffset(
            doc = doc,
            unitIndex = unitIdx,
            targetCharOffset = charOffset,
            scheduleSave = true,
            targetHalf = session.halfIn(previous)
        )
        return true
    }

    private fun openFootnoteSheet(footnoteId: String) {
        val doc = session.openedDocument ?: return
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready
        val bookFileHash = session.activeBook?.fileHash ?: session.fileHash
        val activeFormat = session.activeBook?.format
        val currentUnitSnapshot = session.currentUnitModel

        var foundUnitIndex: Int? = null
        var foundBlockIndex: Int? = null
        var foundUnit: BookUnit? = null
        var foundFootnote: BookBlock.Footnote? = null

        if (currentUnitSnapshot != null && ready != null) {
            val idx = currentUnitSnapshot.blocks.indexOfFirst {
                it is BookBlock.Footnote && it.id == footnoteId
            }
            if (idx >= 0) {
                foundUnitIndex = ready.currentUnitIndex
                foundBlockIndex = idx
                foundUnit = currentUnitSnapshot
                foundFootnote = currentUnitSnapshot.blocks[idx] as BookBlock.Footnote
            }
        }

        val provider = doc as? ReflowableBookProvider
        if (foundFootnote == null && provider != null && activeFormat != BookFormat.EPUB) {
            val unitsList = provider.bookDocument.units
            for (uIdx in unitsList.indices) {
                val u = unitsList[uIdx]
                val bIdx = u.blocks.indexOfFirst {
                    it is BookBlock.Footnote && it.id == footnoteId
                }
                if (bIdx >= 0) {
                    foundUnitIndex = uIdx
                    foundBlockIndex = bIdx
                    foundUnit = u
                    foundFootnote = u.blocks[bIdx] as BookBlock.Footnote
                    break
                }
            }
        }

        val noteText = if (foundFootnote != null) {
            foundFootnote.blocks
                .map { BookModelText.blockToPlainText(it).trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n\n")
                .ifBlank { "[$footnoteId]" }
        } else {
            "[$footnoteId]"
        }

        val targetLocator = when {
            foundUnitIndex != null && foundUnit != null && foundBlockIndex != null -> {
                val (unitText, ranges) = BookModelText.unitBlockRanges(foundUnit)
                val offset = ranges.getOrNull(foundBlockIndex)?.startOffset
                    ?.coerceIn(0, unitText.length) ?: 0
                val unitProg = if (unitText.isNotEmpty()) {
                    (offset.toDouble() / unitText.length.toDouble()).coerceIn(0.0, 1.0)
                } else {
                    0.0
                }
                Locator(
                    fileHash = bookFileHash,
                    href = foundUnit.href,
                    charOffset = offset,
                    progression = unitProg,
                    totalProgression = session.computeTotalProgression(foundUnitIndex, unitProg)
                )
            }
            doc is ReflowAnchorProvider -> {
                val anchor = doc.resolveAnchor("#$footnoteId") ?: doc.resolveAnchor(footnoteId)
                anchor?.let {
                    Locator(
                        fileHash = bookFileHash,
                        href = session.tocHrefForUnit(doc, it.unitIndex),
                        charOffset = it.charOffset,
                        progression = 0.0,
                        totalProgression = session.computeTotalProgression(it.unitIndex, 0.0)
                    )
                }
            }
            else -> null
        }

        session.uiState.update {
            it.copy(
                activeFootnote = ActiveFootnote(
                    id = footnoteId,
                    text = noteText,
                    targetLocator = targetLocator
                )
            )
        }
    }

    fun navigateWithHistory(destination: Locator, targetHalf: Int? = null) {
        val doc = session.openedDocument ?: return
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready
        val prevLocator = ready?.let { session.buildCurrentLocator(it) }
        val targetUnitIdx = session.resolveUnitIndex(doc, destination)
        val targetOffset = destination.charOffset ?: 0
        val isPaged = doc.layoutKind == LayoutKind.PAGED
        val desiredHalf = if (isPaged) {
            (targetHalf ?: session.halfIn(destination)).coerceIn(0, 1)
        } else {
            0
        }

        // In a paged book both halves of a split page count as places; in a reflowable one a page
        // shown whole makes a place on the same page no journey.
        val movesInUnit = ready != null && if (isPaged) {
            desiredHalf != ready.currentHalf
        } else {
            targetOffset != ready.currentCharOffset
        }
        if (prevLocator != null && (targetUnitIdx != ready.currentUnitIndex || movesInUnit)) {
            pushHistoryAndShowBackChip(prevLocator)
        }

        jumpToUnitAndOffset(
            doc = doc,
            unitIndex = targetUnitIdx,
            targetCharOffset = targetOffset,
            scheduleSave = true,
            targetHalf = desiredHalf
        )
    }

    private fun pushHistoryAndShowBackChip(previousLocator: Locator) {
        if (pageHistory.lastOrNull() != previousLocator) {
            pageHistory.addLast(previousLocator)
        }
        backChipHideJob?.cancel()
        session.uiState.update {
            it.copy(
                canNavigateBackInHistory = pageHistory.isNotEmpty(),
                isBackChipVisible = true
            )
        }
        backChipHideJob = session.scope.launch {
            delay(backChipDurationMs)
            session.uiState.update { it.copy(isBackChipVisible = false) }
        }
    }

    fun jumpToUnitAndOffset(
        doc: OpenedDocument,
        unitIndex: Int,
        targetCharOffset: Int,
        scheduleSave: Boolean,
        targetHalf: Int = 0
    ) {
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready
        val clampedUnit = unitIndex.coerceIn(0, (doc.units - 1).coerceAtLeast(0))
        if (ready != null && clampedUnit == ready.currentUnitIndex && doc.layoutKind == LayoutKind.PAGED) {
            showPagedPlace(doc, ready, clampedUnit, targetHalf, scheduleSave)
            return
        }
        if (ready != null &&
            clampedUnit == ready.currentUnitIndex &&
            doc.layoutKind == LayoutKind.REFLOWABLE &&
            ready.paginatedUnit != null
        ) {
            val clampedOffset = targetCharOffset.coerceIn(0, session.currentUnitPlainText.length)
            val targetPage = ready.paginatedUnit.pageForCharOffset(clampedOffset)
            val unitLen = session.currentUnitPlainText.length
            val unitProg = if (unitLen > 0) (clampedOffset.toDouble() / unitLen.toDouble()).coerceIn(0.0, 1.0) else 0.0
            val totalProg = session.computeTotalProgression(clampedUnit, unitProg)
            val updatedReady = ready.copy(
                currentPageInUnit = targetPage,
                totalPagesInUnit = ready.paginatedUnit.pageCount,
                currentCharOffset = clampedOffset,
                totalProgression = totalProg
            )
            session.uiState.update { state ->
                state.copy(
                    contentState = updatedReady,
                    isCurrentPositionBookmarked = anchors.isBookmarkedOnCurrentPage(updatedReady, state.bookmarks)
                )
            }
            if (scheduleSave) {
                progress.scheduleProgressSave()
            }
        } else {
            session.scope.launch {
                loader.loadUnit(
                    doc = doc,
                    unitIndex = clampedUnit,
                    targetCharOffset = targetCharOffset,
                    landOnLastPage = false,
                    scheduleSave = scheduleSave,
                    targetHalf = targetHalf
                )
            }
        }
    }

    fun cancelBackChip() {
        backChipHideJob?.cancel()
    }
}

private val EXTERNAL_LINK_PREFIXES = listOf("http://", "https://", "mailto:", "tel:")
