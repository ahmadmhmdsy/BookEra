package app.bookera.ui.screens.reader

import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.BookSource
import app.bookera.core.contracts.EngineRegistry
import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.Locator
import app.bookera.core.contracts.OpenedDocument
import app.bookera.core.contracts.SpeechController
import app.bookera.data.repository.LibraryRepository
import app.bookera.data.repository.SettingsRepository
import app.bookera.data.scan.isComingSoon
import app.bookera.domain.model.AppSettings
import app.bookera.domain.model.ImportedFont
import app.bookera.domain.model.LibraryBook
import app.bookera.domain.model.PageTurnDirection
import app.bookera.domain.model.ReaderFont
import app.bookera.domain.reader.PageTextProvider
import app.bookera.domain.reader.PageView
import app.bookera.domain.reader.PagedPageRenderer
import app.bookera.domain.reader.PagedReadingDirectionHint
import app.bookera.domain.reader.PasswordAwareEngine
import app.bookera.domain.reader.ReaderTextUtils
import app.bookera.domain.reader.ReflowableBookProvider
import app.bookera.engines.common.BookCorruptedException
import app.bookera.engines.common.BookFileUnavailableException
import app.bookera.engines.common.BookPasswordException
import app.bookera.engines.common.BookTooLargeException
import app.bookera.engines.model.BookBlock
import app.bookera.engines.model.BookUnit
import app.bookera.reader.reflow.PaginatedUnit
import app.bookera.reader.reflow.ReflowPaginator
import app.bookera.reader.reflow.ReflowSettings
import app.bookera.ui.theme.toTokens
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** Opens and closes the book, loads its chapters and lays them out for the current settings. */
internal class ReaderDocumentLoader(
    private val session: ReaderSession,
    private val initialLocatorJson: String?,
    private val transientBook: LibraryBook?,
    private val libraryRepository: LibraryRepository,
    private val engineRegistry: EngineRegistry,
    private val settingsRepository: SettingsRepository,
    private val speechController: SpeechController,
    private val paginator: ReflowPaginator,
    private val typefaceProvider: (ReaderFont) -> Typeface,
    private val customTypefaceProvider: (ImportedFont) -> Typeface?,
    private val sourceAccessibilityChecker: (BookSource) -> Boolean,
    private val anchors: ReaderAnchors,
    private val progress: ReaderProgressSaver
) {

    val pages = ReaderPagedCache(session) { err ->
        handleDocumentReadFailure(err, wasAlreadyOpen = true)
    }

    private var hasExplicitViewport = false
    private var repaginateJob: Job? = null
    private var paginationGeneration: Long = 0L
    private var spreadScanJob: Job? = null

    /** [password] is used for this attempt only and is not kept. */
    fun observeAndOpenBook(password: String? = null) {
        session.scope.launch {
            session.uiState.update { it.copy(contentState = ReaderContentState.Loading) }

            val book = if (transientBook != null) {
                transientBook
            } else {
                val matchingBooks = libraryRepository.observeBooksByFileHash(session.fileHash).first()
                matchingBooks.firstOrNull { it.isAvailable } ?: matchingBooks.firstOrNull()
            }
            if (book == null) {
                session.uiState.update {
                    it.copy(contentState = ReaderContentState.Error(null, ReaderErrorKind.BOOK_NOT_FOUND))
                }
                return@launch
            }

            session.activeBook = book
            val currentSettings = settingsRepository.settings.first()
            session.uiState.update {
                it.copy(
                    bookTitle = book.title,
                    bookAuthor = book.author,
                    bookLanguage = book.language,
                    format = book.format,
                    settings = currentSettings
                )
            }

            if (book.format.isComingSoon()) {
                session.uiState.update {
                    it.copy(contentState = ReaderContentState.ComingSoon(book.format))
                }
                return@launch
            }

            val engine = engineRegistry.engineFor(book.format)
            if (engine == null) {
                session.uiState.update {
                    it.copy(contentState = ReaderContentState.ComingSoon(book.format))
                }
                return@launch
            }

            val source = BookSource(
                uri = book.uri,
                fileHash = book.fileHash,
                format = book.format,
                displayName = book.displayName
            )

            val isAccessible = withContext(Dispatchers.IO) {
                sourceAccessibilityChecker(source)
            }
            if (!isAccessible) {
                if (book.isAvailable) {
                    libraryRepository.markBookUnavailable(book.id)
                }
                session.uiState.update {
                    it.copy(
                        contentState = ReaderContentState.Error(
                            message = null,
                            kind = ReaderErrorKind.FILE_UNAVAILABLE
                        )
                    )
                }
                return@launch
            }

            var lateDocument: OpenedDocument? = null
            val openResult = runCatching {
                withContext(Dispatchers.IO) {
                    val opened = if (password != null && engine is PasswordAwareEngine) {
                        engine.open(source, password)
                    } else {
                        engine.open(source)
                    }
                    opened.also { lateDocument = it }
                }
            }

            val doc = openResult.getOrElse { err ->
                // The reader was left while the book was still opening.
                lateDocument?.let { late -> runCatching { late.close() } }
                handleDocumentReadFailure(err, wasAlreadyOpen = false)
                return@launch
            }

            session.openedDocument?.let { previous -> runCatching { previous.close() } }
            session.openedDocument = doc
            spreadScanJob?.cancel()
            spreadScanJob = null
            session.widePages.clear()
            paginator.clearCache()
            pages.clearPagedCaches()

            if (doc.units <= 0) {
                session.uiState.update {
                    it.copy(contentState = ReaderContentState.Error(null, ReaderErrorKind.EMPTY_CONTENT))
                }
                return@launch
            }

            // Crop and split are remembered per book, also after it left the library and came back.
            session.pageView = runCatching { libraryRepository.getPageView(book.fileHash) }
                .getOrDefault(PageView())

            // Compute unit character lengths for accurate book-wide totalProgression on IO/Default
            if (doc.layoutKind == LayoutKind.REFLOWABLE) {
                val (lengths, total, detectedBookLang) = withContext(Dispatchers.IO) {
                    val computed = IntArray(doc.units)
                    var sum = 0L
                    var lang: String? = null
                    val provider = doc as? ReflowableBookProvider
                    if (provider != null && book.format != BookFormat.EPUB) {
                        val bookDoc = provider.bookDocument
                        for (i in 0 until doc.units) {
                            val len = bookDoc.units.getOrNull(i)?.toPlainText()?.length ?: 0
                            computed[i] = len
                            sum += len
                        }
                        lang = bookDoc.language?.takeIf { it.isNotBlank() }
                    } else {
                        for (i in 0 until doc.units) {
                            val len = runCatching { doc.unitText(i).length }.getOrDefault(0)
                            computed[i] = len
                            sum += len
                        }
                    }
                    Triple(computed, sum, lang)
                }
                session.unitCharLengths = lengths
                session.totalBookCharLength = total
                if (detectedBookLang != null && session.uiState.value.bookLanguage.isNullOrBlank()) {
                    session.uiState.update { it.copy(bookLanguage = detectedBookLang) }
                }
            }

            if (transientBook == null) {
                libraryRepository.markBookOpened(book.id)
            }

            if (doc.layoutKind == LayoutKind.REFLOWABLE) {
                session.scope.launch(Dispatchers.IO) {
                    anchors.reanchorBookAnnotations(doc, book.fileHash)
                }
            }

            val savedLocator = parseInitialLocator()
                ?: libraryRepository.getReadingProgress(book.fileHash)?.locator
            val startIndex = session.resolveUnitIndex(doc, savedLocator)
            val resolvedLocator = if (savedLocator != null && doc.layoutKind == LayoutKind.REFLOWABLE) {
                withContext(Dispatchers.IO) {
                    runCatching { doc.unitText(startIndex) }
                    runCatching { doc.resolve(savedLocator) }.getOrDefault(savedLocator)
                }
            } else {
                savedLocator
            }

            loadUnit(
                doc = doc,
                unitIndex = startIndex,
                targetCharOffset = resolvedLocator?.charOffset ?: 0,
                landOnLastPage = false,
                scheduleSave = false,
                targetHalf = session.halfIn(resolvedLocator)
            )
            if (session.pageView.splitSpreads) {
                refreshSpreadScan()
            }
        }
    }

    fun verifySourceWhileOpen() {
        val book = session.activeBook ?: return
        if (session.uiState.value.contentState !is ReaderContentState.Ready) return
        session.scope.launch {
            val accessible = withContext(Dispatchers.IO) {
                sourceAccessibilityChecker(
                    BookSource(
                        uri = book.uri,
                        fileHash = book.fileHash,
                        format = book.format,
                        displayName = book.displayName
                    )
                )
            }
            if (!accessible) {
                handleDocumentReadFailure(
                    BookFileUnavailableException("Book file disappeared while open: ${book.displayName}"),
                    wasAlreadyOpen = true
                )
            }
        }
    }

    private suspend fun handleDocumentReadFailure(err: Throwable, wasAlreadyOpen: Boolean) {
        speechController.stop()
        spreadScanJob?.cancel()
        spreadScanJob = null
        session.openedDocument?.let { doc -> runCatching { doc.close() } }
        session.openedDocument = null
        session.currentUnitModel = null
        pages.clearPagedCaches()

        val errorKind = when (err) {
            is BookFileUnavailableException -> {
                if (transientBook == null) {
                    session.activeBook?.id?.let { id ->
                        runCatching { libraryRepository.markBookUnavailable(id) }
                    }
                }
                if (wasAlreadyOpen) ReaderErrorKind.FILE_DISAPPEARED else ReaderErrorKind.FILE_UNAVAILABLE
            }
            is BookPasswordException ->
                if (err.wrongPassword) ReaderErrorKind.PASSWORD_WRONG else ReaderErrorKind.PASSWORD_NEEDED
            is BookTooLargeException -> ReaderErrorKind.TOO_LARGE
            is BookCorruptedException,
            is java.util.zip.ZipException,
            is org.xmlpull.v1.XmlPullParserException -> ReaderErrorKind.CORRUPTED_FILE
            else -> ReaderErrorKind.UNKNOWN
        }
        session.uiState.update {
            it.copy(
                contentState = ReaderContentState.Error(
                    message = err.message,
                    kind = errorKind
                )
            )
        }
    }

    fun updateViewport(widthPx: Int, heightPx: Int, density: Float, scaledDensity: Float) {
        if (widthPx <= 0 || heightPx <= 0) return
        val next = ViewportMetrics(widthPx, heightPx, density, scaledDensity)
        if (hasExplicitViewport && next == session.viewportMetrics) return
        session.viewportMetrics = next
        hasExplicitViewport = true
        val doc = session.openedDocument ?: return
        if (doc.layoutKind == LayoutKind.REFLOWABLE && session.currentUnitModel != null) {
            repaginatePreservingCharOffset()
        } else if (doc.layoutKind == LayoutKind.PAGED) {
            val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
            pages.ensureViewportCurrent()
            pages.requestPagedPageIfNeeded(ready.currentUnitIndex, prefetchNeighbors = true)
        }
    }

    /** True while the chapter's pages are recounted, so its first and last page aren't known yet. */
    fun isRecountingPages(): Boolean = repaginateJob?.isActive == true

    suspend fun loadUnit(
        doc: OpenedDocument,
        unitIndex: Int,
        targetCharOffset: Int,
        landOnLastPage: Boolean,
        scheduleSave: Boolean,
        autoAdvanceSpeech: Boolean = false,
        /** 1 to land on the second half of a split page. */
        targetHalf: Int = 0
    ) {
        if (!autoAdvanceSpeech &&
            session.uiState.value.speechSessionState.isActive &&
            session.uiState.value.speechSessionState.unitIndex != unitIndex
        ) {
            speechController.stop()
        }
        val existingReady = session.uiState.value.contentState as? ReaderContentState.Ready
        val settings = session.uiState.value.settings
        if (doc.layoutKind == LayoutKind.PAGED) {
            loadPagedUnit(doc, unitIndex, targetHalf, existingReady, settings, scheduleSave)
            return
        }
        session.uiState.update {
            it.copy(
                contentState = ReaderContentState.Ready(
                    layoutKind = doc.layoutKind,
                    currentUnitIndex = unitIndex,
                    totalUnits = doc.units,
                    toc = doc.toc,
                    unitTitle = session.tocTitleForUnit(doc, unitIndex),
                    currentPageInUnit = existingReady?.currentPageInUnit ?: 0,
                    totalPagesInUnit = existingReady?.totalPagesInUnit ?: 1,
                    currentCharOffset = targetCharOffset,
                    totalProgression = existingReady?.totalProgression ?: 0.0,
                    isRtlContent = existingReady?.isRtlContent ?: false,
                    isRtlPageTurn = existingReady?.isRtlPageTurn ?: false,
                    paginatedUnit = existingReady?.paginatedUnit,
                    // Never the previous page's picture: it would show under the new page's number.
                    pageBitmap = pages.pagedBitmapLru[unitIndex],
                    pagedBitmaps = pages.pagedBitmapLru.toMap(),
                    pagedAspectRatios = pages.pagedAspectRatios.toMap(),
                    pagedThumbnails = pages.pagedThumbnailLru.toMap(),
                    pagedTexts = pages.pagedTextLru.toMap(),
                    isLoadingUnit = true,
                    canSearch = canSearch(doc)
                )
            )
        }

        val provider = doc as? ReflowableBookProvider
        val unitModel = try {
            if (provider != null) {
                provider.unitDocument(unitIndex)
            } else {
                val raw = withContext(Dispatchers.IO) { doc.unitText(unitIndex) }
                BookUnit(
                    id = "unit_$unitIndex",
                    href = session.tocHrefForUnit(doc, unitIndex) ?: "unit_$unitIndex",
                    title = session.tocTitleForUnit(doc, unitIndex),
                    blocks = raw.split(Regex("""\n{2,}""")).map { it.trim() }.filter { it.isNotEmpty() }
                        .map { app.bookera.engines.model.BookBlock.Paragraph(listOf(app.bookera.engines.model.TextSpan(it))) }
                )
            }
        } catch (err: Throwable) {
            handleDocumentReadFailure(err, wasAlreadyOpen = true)
            return
        }

        session.currentUnitModel = unitModel
        session.currentUnitPlainText = unitModel.toPlainText()
        session.currentUnitHref = unitModel.href.takeIf { it.isNotBlank() } ?: session.tocHrefForUnit(doc, unitIndex)

        val isRtlContent = isUnitOrBookRtl(unitModel, session.currentUnitPlainText)
        session.uiState.update { it.copy(isCurrentBookArabic = isRtlContent) }

        repaginateJob?.cancel()
        val generation = ++paginationGeneration
        // Viewport and settings changes don't repaginate while a unit loads, so lay out again here until
        // the result matches the latest ones.
        var layoutMetrics: ViewportMetrics
        var layoutSettings: AppSettings
        var paginated: PaginatedUnit
        do {
            layoutMetrics = session.viewportMetrics
            layoutSettings = session.uiState.value.settings
            paginated = paginator.paginate(
                unitModel,
                buildReflowSettings(layoutSettings, layoutMetrics, isRtlContent)
            )
            if (generation != paginationGeneration) return
        } while (session.viewportMetrics != layoutMetrics || session.uiState.value.settings != layoutSettings)
        val isRtlTurn = resolvePageTurnRtl(layoutSettings.pageTurnDirection, isRtlContent)

        val resolvedPageIndex = if (landOnLastPage) {
            (paginated.pageCount - 1).coerceAtLeast(0)
        } else {
            paginated.pageForCharOffset(targetCharOffset)
        }
        val resolvedCharOffset = if (landOnLastPage) {
            paginated.charOffsetForPage(resolvedPageIndex)
        } else {
            targetCharOffset.coerceIn(0, session.currentUnitPlainText.length)
        }

        val unitProg = if (session.currentUnitPlainText.isNotEmpty()) {
            (resolvedCharOffset.toDouble() / session.currentUnitPlainText.length.toDouble()).coerceIn(0.0, 1.0)
        } else {
            0.0
        }
        val totalProg = session.computeTotalProgression(unitIndex, unitProg)

        val ready = ReaderContentState.Ready(
            layoutKind = LayoutKind.REFLOWABLE,
            currentUnitIndex = unitIndex,
            totalUnits = doc.units,
            toc = doc.toc,
            unitTitle = unitModel.title?.takeIf { it.isNotBlank() } ?: session.tocTitleForUnit(doc, unitIndex),
            currentPageInUnit = resolvedPageIndex,
            totalPagesInUnit = paginated.pageCount,
            currentCharOffset = resolvedCharOffset,
            totalProgression = totalProg,
            isRtlContent = isRtlContent,
            isRtlPageTurn = isRtlTurn,
            paginatedUnit = paginated,
            pageBitmap = null,
            isLoadingUnit = false
        )

        session.uiState.update { state ->
            state.copy(
                contentState = ready,
                activeSelection = null,
                selectedText = "",
                showNoteDialogForSelection = false,
                currentUnitHighlights = anchors.computeHighlightsForUnit(ready, state.quotesAndNotes),
                currentUnitSearchMatches = anchors.computeSearchMatchesForUnit(
                    ready = ready,
                    results = state.searchResults,
                    activeIndex = state.activeSearchResultIndex
                ),
                isCurrentPositionBookmarked = anchors.isBookmarkedOnCurrentPage(ready, state.bookmarks)
            )
        }

        if (scheduleSave) {
            progress.scheduleProgressSave()
        }
    }

    private suspend fun loadPagedUnit(
        doc: OpenedDocument,
        unitIndex: Int,
        targetHalf: Int,
        existingReady: ReaderContentState.Ready?,
        settings: AppSettings,
        scheduleSave: Boolean
    ) {
        val renderer = doc as? PagedPageRenderer
        pages.ensureViewportCurrent()
        val isRtlTurn = resolvePagedPageTurnRtl(settings.pageTurnDirection, doc)
        // The shape decides whether this page is two halves and therefore how large to draw it.
        if (renderer != null && session.pageView.splitSpreads) {
            pages.ensureAspectRatio(renderer, unitIndex)
        }
        var slots = session.pageSlotsFor(doc.units)
        var half = if (slots.isSplit(unitIndex)) targetHalf.coerceIn(0, 1) else 0
        val target = pages.targetFor(unitIndex)
        val cachedBitmap = pages.cachedPageFor(unitIndex, target)

        session.uiState.update { state ->
            state.copy(
                contentState = ReaderContentState.Ready(
                    layoutKind = LayoutKind.PAGED,
                    currentUnitIndex = unitIndex,
                    totalUnits = doc.units,
                    toc = doc.toc,
                    unitTitle = session.tocTitleForUnit(doc, unitIndex),
                    currentPageInUnit = 0,
                    totalPagesInUnit = 1,
                    currentCharOffset = 0,
                    totalProgression = existingReady?.totalProgression ?: 0.0,
                    isRtlContent = false,
                    isRtlPageTurn = isRtlTurn,
                    paginatedUnit = null,
                    // Never the previous page's picture: it would show under the new page's number.
                    pageBitmap = cachedBitmap,
                    pagedBitmaps = pages.pagedBitmapLru.toMap(),
                    pagedAspectRatios = pages.pagedAspectRatios.toMap(),
                    pagedThumbnails = pages.pagedThumbnailLru.toMap(),
                    pagedTexts = pages.pagedTextLru.toMap(),
                    isLoadingUnit = true,
                    canSearch = canSearch(doc),
                    pageView = session.pageView,
                    pageSlots = slots,
                    currentHalf = half
                )
            )
        }

        val bitmap = cachedBitmap ?: try {
            renderer?.let { pages.decodePage(it, unitIndex, target) }?.also { decoded ->
                pages.storeDecodedPage(unitIndex, target, decoded)
            }
        } catch (err: Throwable) {
            if (session.openedDocument === doc) handleDocumentReadFailure(err, wasAlreadyOpen = true)
            return
        }
        // The reader may have turned further while this picture was decoded; don't pull it back.
        val current = session.uiState.value.contentState as? ReaderContentState.Ready
        if (session.openedDocument !== doc || current?.currentUnitIndex != unitIndex) return

        slots = session.pageSlotsFor(doc.units)
        half = if (slots.isSplit(unitIndex)) current.currentHalf else 0
        val totalProg = if (doc.units > 1) {
            (unitIndex.toDouble() / (doc.units - 1).toDouble()).coerceIn(0.0, 1.0)
        } else {
            1.0
        }
        val ready = current.copy(
            currentPageInUnit = 0,
            totalPagesInUnit = 1,
            currentCharOffset = 0,
            totalProgression = totalProg,
            isRtlContent = false,
            isRtlPageTurn = isRtlTurn,
            paginatedUnit = null,
            pageBitmap = bitmap,
            pagedBitmaps = pages.pagedBitmapLru.toMap(),
            pagedAspectRatios = pages.pagedAspectRatios.toMap(),
            pagedThumbnails = pages.pagedThumbnailLru.toMap(),
            pagedTexts = pages.pagedTextLru.toMap(),
            isLoadingUnit = false,
            canSearch = canSearch(doc),
            pageView = session.pageView,
            pageSlots = slots,
            currentHalf = half,
            unitTitle = session.tocTitleForUnit(doc, unitIndex),
            totalUnits = doc.units,
            toc = doc.toc
        )
        session.uiState.update { state ->
            if ((state.contentState as? ReaderContentState.Ready)?.currentUnitIndex != unitIndex) state
            else state.copy(
                contentState = ready,
                isCurrentPositionBookmarked = anchors.isBookmarkedOnCurrentPage(ready, state.bookmarks)
            )
        }
        if (renderer != null) {
            pages.prefetchPagedNeighbors(doc, renderer, unitIndex)
        }
        if (scheduleSave) {
            progress.scheduleProgressSave()
        }
    }

    /** Rebuilds the page places of the open book and puts them in the reader state. */
    fun refreshPageViewState() {
        val doc = session.openedDocument ?: return
        if (doc.layoutKind != LayoutKind.PAGED) return
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
        val slots = session.pageSlotsFor(doc.units)
        val half = if (slots.isSplit(ready.currentUnitIndex)) ready.currentHalf else 0
        val updated = ready.copy(
            pageView = session.pageView,
            pageSlots = slots,
            currentHalf = half
        )
        if (updated == ready) return
        session.uiState.update { state ->
            if ((state.contentState as? ReaderContentState.Ready)?.currentUnitIndex != ready.currentUnitIndex) state
            else state.copy(
                contentState = updated,
                isCurrentPositionBookmarked = anchors.isBookmarkedOnCurrentPage(updated, state.bookmarks)
            )
        }
    }

    /**
     * Looks at the shape of every inner page when split is on. Pages stay whole until their shape is
     * known; a spread that is found later still lets the reader turn to its second half.
     */
    fun refreshSpreadScan() {
        spreadScanJob?.cancel()
        spreadScanJob = null
        val doc = session.openedDocument ?: return
        if (doc.layoutKind != LayoutKind.PAGED || !session.pageView.splitSpreads) return
        val renderer = doc as? PagedPageRenderer ?: return
        spreadScanJob = session.scope.launch {
            val total = doc.units
            val first = if (total > 2) 1 else 0
            val last = if (total > 2) total - 2 else total - 1
            var found = 0
            for (index in first..last) {
                if (session.openedDocument !== doc || !session.pageView.splitSpreads) break
                val wasWide = session.widePages.contains(index)
                pages.ensureAspectRatio(renderer, index)
                val nowWide = session.widePages.contains(index)
                if (nowWide && !wasWide) found++
                if (found >= 12) {
                    found = 0
                    refreshPageViewState()
                }
            }
            if (found > 0) refreshPageViewState()
        }
    }

    /**
     * Draws the current page again for the latest crop, split and viewport. The old picture stays on
     * screen until the sharper one is in, so a slider doesn't make the page blink.
     */
    fun redrawCurrentPage() {
        val doc = session.openedDocument ?: return
        if (doc.layoutKind != LayoutKind.PAGED) return
        val renderer = doc as? PagedPageRenderer ?: return
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
        pages.clearRenderedPages()
        session.scope.launch {
            if (session.pageView.splitSpreads) {
                pages.ensureAspectRatio(renderer, ready.currentUnitIndex)
                refreshPageViewState()
                pages.clearRenderedPages()
            }
            pages.requestPagedPageIfNeeded(ready.currentUnitIndex, prefetchNeighbors = true)
        }
    }

    fun repaginatePreservingCharOffset() {
        val unit = session.currentUnitModel ?: return
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
        // loadUnit picks up the latest viewport and settings itself; replacing its result here would lose
        // the target page and the new unit's details.
        if (ready.isLoadingUnit) return
        val settings = session.uiState.value.settings
        val metrics = session.viewportMetrics
        val generation = ++paginationGeneration

        repaginateJob?.cancel()
        repaginateJob = session.scope.launch {
            val reflowSettings = buildReflowSettings(settings, metrics, ready.isRtlContent)
            val paginated = paginator.paginate(unit, reflowSettings)
            if (generation != paginationGeneration) return@launch
            val latestReady = session.uiState.value.contentState as? ReaderContentState.Ready ?: return@launch
            if (latestReady.isLoadingUnit || latestReady.currentUnitIndex != ready.currentUnitIndex) return@launch

            val latestAnchor = latestReady.currentCharOffset.coerceIn(0, session.currentUnitPlainText.length)
            val newPage = paginated.pageForCharOffset(latestAnchor)
            val isRtlTurn = resolvePageTurnRtl(settings.pageTurnDirection, latestReady.isRtlContent)
            val updatedReady = latestReady.copy(
                currentPageInUnit = newPage,
                totalPagesInUnit = paginated.pageCount,
                currentCharOffset = latestAnchor,
                isRtlPageTurn = isRtlTurn,
                paginatedUnit = paginated,
                isLoadingUnit = false
            )
            session.uiState.update { state ->
                state.copy(
                    contentState = updatedReady,
                    isCurrentPositionBookmarked = anchors.isBookmarkedOnCurrentPage(updatedReady, state.bookmarks)
                )
            }
        }
    }

    fun updatePageTurnDirectionOnly(settings: AppSettings) {
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
        val doc = session.openedDocument
        val isRtlTurn = if (ready.layoutKind == LayoutKind.PAGED && doc != null) {
            resolvePagedPageTurnRtl(settings.pageTurnDirection, doc)
        } else {
            resolvePageTurnRtl(settings.pageTurnDirection, ready.isRtlContent)
        }
        session.uiState.update {
            it.copy(contentState = ready.copy(isRtlPageTurn = isRtlTurn))
        }
    }

    private fun canSearch(doc: OpenedDocument): Boolean =
        doc.layoutKind == LayoutKind.REFLOWABLE || doc is PageTextProvider

    private fun resolvePagedPageTurnRtl(setting: PageTurnDirection, doc: OpenedDocument): Boolean =
        when (setting) {
            PageTurnDirection.RTL -> true
            PageTurnDirection.LTR -> false
            PageTurnDirection.AUTO -> (doc as? PagedReadingDirectionHint)?.preferRtlPageOrder == true
        }

    private suspend fun buildReflowSettings(
        settings: AppSettings,
        metrics: ViewportMetrics,
        isArabicBook: Boolean = session.uiState.value.isCurrentBookArabic
    ): ReflowSettings {
        val colorTokens = settings.readerColorMode.toTokens()
        val horizPx = (settings.marginHorizontalDp * metrics.density).roundToInt().coerceAtLeast(8)
        val vertPx = (settings.marginVerticalDp * metrics.density).roundToInt().coerceAtLeast(8)
        val textSizePx = (settings.fontSizeSp * metrics.scaledDensity).coerceIn(18f, 144f)
        val customFont = settings.activeCustomFontId?.let { id ->
            settings.importedFonts.firstOrNull { it.id == id }
        }
        val (resolvedFontKey, resolvedTypeface) = if (customFont != null) {
            withContext(Dispatchers.IO) {
                val customTypeface = customTypefaceProvider(customFont)
                val key = if (customTypeface != null) {
                    "custom:${customFont.id}"
                } else {
                    settings.readerFont.storageKey
                }
                val typeface = customTypeface ?: typefaceProvider(settings.readerFont)
                key to typeface
            }
        } else {
            settings.readerFont.storageKey to typefaceProvider(settings.readerFont)
        }
        val effectiveAlignment = if (isArabicBook) settings.arabicAlignment else settings.alignment

        return ReflowSettings(
            viewportWidthPx = metrics.widthPx,
            viewportHeightPx = metrics.heightPx,
            marginHorizontalPx = horizPx,
            marginVerticalPx = vertPx,
            fontKey = resolvedFontKey,
            typeface = resolvedTypeface,
            textSizePx = textSizePx,
            fontWeight = settings.fontWeight,
            lineSpacingMultiplier = settings.lineSpacing,
            paragraphIndentEm = settings.paragraphIndentEm,
            paragraphSpacingEm = settings.paragraphSpacingEm,
            alignment = effectiveAlignment,
            hyphenation = settings.hyphenation,
            textColor = colorTokens.text.toArgb(),
            mutedColor = colorTokens.mutedText.toArgb(),
            linkColor = colorTokens.accent.toArgb()
        )
    }

    private fun isUnitOrBookRtl(unit: BookUnit, plainText: String): Boolean {
        val unitLang = unit.language?.lowercase()
        if (unitLang != null && (unitLang == "ar" || unitLang.startsWith("ar-") || unitLang.startsWith("ar_"))) {
            return true
        }
        val bookLang = session.uiState.value.bookLanguage?.lowercase()
        if (bookLang != null && (bookLang == "ar" || bookLang.startsWith("ar-") || bookLang.startsWith("ar_"))) {
            return true
        }
        return ReaderTextUtils.containsPredominantlyArabic(plainText)
    }

    private fun resolvePageTurnRtl(setting: PageTurnDirection, isRtlContent: Boolean): Boolean =
        when (setting) {
            PageTurnDirection.RTL -> true
            PageTurnDirection.LTR -> false
            PageTurnDirection.AUTO -> {
                val bookLang = session.uiState.value.bookLanguage?.lowercase()
                val bookIsArabic = bookLang != null &&
                    (bookLang == "ar" || bookLang.startsWith("ar-") || bookLang.startsWith("ar_"))
                bookIsArabic || isRtlContent
            }
        }

    private fun parseInitialLocator(): Locator? {
        val raw = initialLocatorJson ?: return null
        return runCatching { Json.decodeFromString<Locator>(raw) }.getOrNull()
    }

    fun cancelRepagination() {
        repaginateJob?.cancel()
    }

    fun close() {
        spreadScanJob?.cancel()
        spreadScanJob = null
        pages.clearPagedCaches()
        session.openedDocument?.let { doc ->
            runCatching { doc.close() }
        }
        session.openedDocument = null
    }
}
