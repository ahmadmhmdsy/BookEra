package app.bookera.ui.screens.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.BookSource
import app.bookera.core.contracts.EngineRegistry
import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.Locator
import app.bookera.core.contracts.OpenedDocument
import app.bookera.core.contracts.SpeechController
import app.bookera.core.contracts.SpeechState
import app.bookera.core.contracts.TocEntry
import app.bookera.data.fonts.CustomFontImporter
import app.bookera.data.repository.AnnotationRepository
import app.bookera.data.repository.LibraryRepository
import app.bookera.data.repository.SettingsRepository
import app.bookera.data.scan.isComingSoon
import app.bookera.data.speech.DefaultSpeechController
import app.bookera.data.speech.SleepTimerMode
import app.bookera.data.speech.SpeechSessionState
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.AnnotationKind
import app.bookera.domain.model.AppSettings
import app.bookera.domain.model.BookAnnotation
import app.bookera.domain.model.ImportedFont
import app.bookera.domain.model.LibraryBook
import app.bookera.domain.model.PageTurnDirection
import app.bookera.domain.model.ReaderAlignment
import app.bookera.domain.model.ReaderColorMode
import app.bookera.domain.model.ReaderFont
import app.bookera.domain.model.ReaderFontWeight
import app.bookera.domain.model.ReaderOrientation
import app.bookera.domain.reader.PagedPageRenderer
import app.bookera.domain.reader.PagedReadingDirectionHint
import app.bookera.domain.reader.ReaderTextUtils
import app.bookera.domain.reader.ReflowAnchorProvider
import app.bookera.domain.reader.ReflowableBookProvider
import app.bookera.domain.reader.SearchOptionsAware
import app.bookera.domain.reader.TextSearchOptions
import app.bookera.engines.common.BookCorruptedException
import app.bookera.engines.common.BookFileUnavailableException
import app.bookera.engines.common.BookSourceOpener
import app.bookera.engines.common.BookTooLargeException
import app.bookera.engines.model.BookBlock
import app.bookera.engines.model.BookModelText
import app.bookera.engines.model.BookUnit
import app.bookera.reader.reflow.BookSpanTarget
import app.bookera.reader.reflow.PaginatedUnit
import app.bookera.reader.reflow.ReaderFontResolver
import app.bookera.reader.reflow.ReflowPaginator
import app.bookera.reader.reflow.ReflowSettings
import app.bookera.ui.theme.toTokens
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

enum class TapZone {
    LEFT,
    CENTER,
    RIGHT
}

data class ViewportMetrics(
    val widthPx: Int = 1080,
    val heightPx: Int = 1800,
    val density: Float = 2.75f,
    val scaledDensity: Float = 2.75f
)

data class ActiveFootnote(
    val id: String,
    val text: String,
    val targetLocator: Locator? = null
)

enum class ReaderErrorKind {
    BOOK_NOT_FOUND,
    FILE_UNAVAILABLE,
    FILE_DISAPPEARED,
    CORRUPTED_FILE,
    TOO_LARGE,
    EMPTY_CONTENT,
    UNKNOWN
}

sealed interface ReaderContentState {
    data object Loading : ReaderContentState
    data class ComingSoon(val format: BookFormat) : ReaderContentState
    data class Error(
        val message: String? = null,
        val kind: ReaderErrorKind = ReaderErrorKind.UNKNOWN
    ) : ReaderContentState
    data class Ready(
        val layoutKind: LayoutKind,
        val currentUnitIndex: Int,
        val totalUnits: Int,
        val toc: List<TocEntry>,
        val unitTitle: String?,
        val currentPageInUnit: Int,
        val totalPagesInUnit: Int,
        val currentCharOffset: Int,
        val totalProgression: Double,
        val isRtlContent: Boolean,
        val isRtlPageTurn: Boolean,
        val paginatedUnit: PaginatedUnit?,
        val pageBitmap: Bitmap?,
        val pagedBitmaps: Map<Int, Bitmap> = emptyMap(),
        val pagedAspectRatios: Map<Int, Float> = emptyMap(),
        val pagedThumbnails: Map<Int, Bitmap> = emptyMap(),
        val isLoadingUnit: Boolean
    ) : ReaderContentState
}

data class ReaderUiState(
    val bookTitle: String = "",
    val bookAuthor: String? = null,
    val bookLanguage: String? = null,
    val isCurrentBookArabic: Boolean = false,
    val format: BookFormat = BookFormat.UNKNOWN,
    val contentState: ReaderContentState = ReaderContentState.Loading,
    val settings: AppSettings = AppSettings(),
    val activeBrightnessFollowSystem: Boolean = true,
    val activeManualBrightness: Float = 0.7f,
    val isBrightnessGestureActive: Boolean = false,
    val isImportingFont: Boolean = false,
    val fontImportError: String? = null,
    val areBarsVisible: Boolean = true,
    val isSearchVisible: Boolean = false,
    val searchQuery: String = "",
    val isSearching: Boolean = false,
    val searchResults: List<Locator> = emptyList(),
    val activeSearchResultIndex: Int = -1,
    val matchTypedTashkeel: Boolean = false,
    val searchSubmittedQuery: String? = null,
    val currentUnitSearchMatches: List<SearchRenderRange> = emptyList(),
    val bookmarks: List<BookAnnotation> = emptyList(),
    val quotesAndNotes: List<BookAnnotation> = emptyList(),
    val currentUnitHighlights: List<HighlightRenderRange> = emptyList(),
    val activeSelection: TextRangeSelection? = null,
    val selectedText: String = "",
    val showNoteDialogForSelection: Boolean = false,
    val editingAnnotation: BookAnnotation? = null,
    val isCurrentPositionBookmarked: Boolean = false,
    val activeFootnote: ActiveFootnote? = null,
    /** A link that leaves the book, waiting for the reader to confirm it. */
    val pendingExternalLink: String? = null,
    val canNavigateBackInHistory: Boolean = false,
    val isBackChipVisible: Boolean = false,
    val speechState: SpeechState = SpeechState(),
    val speechSessionState: SpeechSessionState = SpeechSessionState(),
    val spokenSentenceRange: TextRangeSelection? = null
)

private val EXTERNAL_LINK_PREFIXES = listOf("http://", "https://", "mailto:", "tel:")

class ReaderViewModel(
    private val fileHash: String,
    private val initialLocatorJson: String?,
    private val libraryRepository: LibraryRepository,
    private val engineRegistry: EngineRegistry,
    private val settingsRepository: SettingsRepository,
    private val annotationRepository: AnnotationRepository,
    private val typefaceProvider: (ReaderFont) -> Typeface = { Typeface.SERIF },
    private val customTypefaceProvider: (ImportedFont) -> Typeface? = { font ->
        ReaderFontResolver.resolveCustomTypeface(font.filePath)
    },
    private val fontImporter: CustomFontImporter? = null,
    private val speechController: SpeechController = DefaultSpeechController(),
    private val paginator: ReflowPaginator = ReflowPaginator(),
    private val debounceSaveDelayMs: Long = 1_000L,
    private val backChipDurationMs: Long = 10_000L,
    private val sourceAccessibilityChecker: (BookSource) -> Boolean = { source ->
        val raw = source.uri
        when {
            raw.startsWith("file:", ignoreCase = true) -> {
                val f = runCatching { java.io.File(java.net.URI(raw)) }.getOrNull()
                f != null && f.isFile && f.canRead()
            }
            raw.startsWith("/") -> {
                val f = java.io.File(raw)
                f.isFile && f.canRead()
            }
            else -> true
        }
    },
    private val transientBook: LibraryBook? = null
) : ViewModel() {

    companion object {
        const val MAX_PAGED_DECODED_PAGES = 3
        private const val MAX_PAGED_THUMBNAILS = 16
    }

    private var openedDocument: OpenedDocument? = null
    private var activeBook: LibraryBook? = null
    private var currentUnitModel: BookUnit? = null
    private var currentUnitPlainText: String = ""
    private var currentUnitHref: String? = null
    private var unitCharLengths: IntArray = IntArray(0)
    private var totalBookCharLength: Long = 0L

    private var viewportMetrics = ViewportMetrics()
    private var hasExplicitViewport = false
    private var progressSaveJob: Job? = null
    private var repaginateJob: Job? = null
    private var pagedPrefetchJob: Job? = null
    private var backChipHideJob: Job? = null
    private var hasPendingProgressSave = false
    private var paginationGeneration: Long = 0L
    private var lastSavedLocator: Locator? = null
    private val pageHistory = ArrayDeque<Locator>()

    private val pagedBitmapLru = object : LinkedHashMap<Int, Bitmap>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Bitmap>?): Boolean {
            return size > MAX_PAGED_DECODED_PAGES
        }
    }
    private val pagedAspectRatios = LinkedHashMap<Int, Float>()
    private val pagedThumbnailLru = object : LinkedHashMap<Int, Bitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Bitmap>?): Boolean {
            return size > MAX_PAGED_THUMBNAILS
        }
    }
    private val inFlightPageDecodes = mutableSetOf<Int>()
    private val inFlightThumbDecodes = mutableSetOf<Int>()
    private val inFlightAspectRatios = mutableSetOf<Int>()
    private var pagedDecodeViewportWidthPx: Int = 0
    private var pagedDecodeViewportHeightPx: Int = 0

    private val _uiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    init {
        observeSettings()
        observeAnnotations()
        observeSpeechState()
        observeAndOpenBook()
    }

    fun retryOpen() {
        observeAndOpenBook()
    }

    private fun observeSettings() {
        viewModelScope.launch {
            settingsRepository.settings
                .distinctUntilChanged()
                .collect { newSettings ->
                    val oldSettings = _uiState.value.settings
                    _uiState.update { state ->
                        if (state.isBrightnessGestureActive) {
                            state.copy(settings = newSettings)
                        } else {
                            state.copy(
                                settings = newSettings,
                                activeBrightnessFollowSystem = newSettings.brightnessFollowSystem,
                                activeManualBrightness = newSettings.manualBrightness
                            )
                        }
                    }
                    val doc = openedDocument ?: return@collect
                    val turnDirChanged = oldSettings.pageTurnDirection != newSettings.pageTurnDirection
                    if (doc.layoutKind == LayoutKind.REFLOWABLE && currentUnitModel != null) {
                        val layoutChanged =
                            oldSettings.readerFont != newSettings.readerFont ||
                                oldSettings.activeCustomFontId != newSettings.activeCustomFontId ||
                                oldSettings.importedFonts != newSettings.importedFonts ||
                                oldSettings.fontSizeSp != newSettings.fontSizeSp ||
                                oldSettings.fontWeight != newSettings.fontWeight ||
                                oldSettings.lineSpacing != newSettings.lineSpacing ||
                                oldSettings.marginHorizontalDp != newSettings.marginHorizontalDp ||
                                oldSettings.marginVerticalDp != newSettings.marginVerticalDp ||
                                oldSettings.paragraphIndentEm != newSettings.paragraphIndentEm ||
                                oldSettings.paragraphSpacingEm != newSettings.paragraphSpacingEm ||
                                oldSettings.alignment != newSettings.alignment ||
                                oldSettings.arabicAlignment != newSettings.arabicAlignment ||
                                oldSettings.hyphenation != newSettings.hyphenation ||
                                oldSettings.readerColorMode != newSettings.readerColorMode

                        if (turnDirChanged) {
                            updatePageTurnDirectionOnly(newSettings)
                        }
                        if (layoutChanged) {
                            repaginatePreservingCharOffset()
                        }
                    } else if (doc.layoutKind == LayoutKind.PAGED) {
                        if (turnDirChanged) {
                            updatePageTurnDirectionOnly(newSettings)
                        }
                    }
                    (speechController as? DefaultSpeechController)?.let { ctrl ->
                        ctrl.setSpeechRate(newSettings.ttsSpeechRate)
                        ctrl.setPitch(newSettings.ttsPitch)
                    }
                }
        }
    }

    private fun observeAnnotations() {
        viewModelScope.launch {
            annotationRepository.observeAnnotationsForBook(fileHash)
                .collect { all ->
                    val bookmarks = all.filter { it.kind == AnnotationKind.BOOKMARK }
                    val quotes = all.filter {
                        it.kind == AnnotationKind.HIGHLIGHT || it.kind == AnnotationKind.NOTE
                    }
                    _uiState.update { state ->
                        val ready = state.contentState as? ReaderContentState.Ready
                        val refreshedEditing = state.editingAnnotation?.let { editing ->
                            all.firstOrNull { it.id == editing.id }
                        }
                        state.copy(
                            bookmarks = bookmarks,
                            quotesAndNotes = quotes,
                            currentUnitHighlights = computeHighlightsForUnit(ready, quotes),
                            editingAnnotation = refreshedEditing,
                            isCurrentPositionBookmarked = isBookmarkedOnCurrentPage(
                                ready = ready,
                                bookmarks = bookmarks
                            )
                        )
                    }
                }
        }
    }

    private fun observeSpeechState() {
        viewModelScope.launch {
            speechController.state.collect { speech ->
                _uiState.update { it.copy(speechState = speech) }
            }
        }
        val defaultSpeech = speechController as? DefaultSpeechController ?: return
        defaultSpeech.addUnitCompletedListener(fileHash) { completedUnitIdx ->
            handleSpeechUnitCompleted(fileHash, completedUnitIdx)
        }
        viewModelScope.launch {
            defaultSpeech.sessionState.collect { session ->
                val ready = _uiState.value.contentState as? ReaderContentState.Ready
                val currentFileHash = activeBook?.fileHash ?: fileHash
                val sentence = session.currentSentence
                val spokenRange = if (
                    session.isActive &&
                    session.fileHash == currentFileHash &&
                    ready != null &&
                    ready.layoutKind == LayoutKind.REFLOWABLE &&
                    session.unitIndex == ready.currentUnitIndex &&
                    sentence != null
                ) {
                    TextRangeSelection(
                        unitIndex = session.unitIndex,
                        startOffset = sentence.startOffset,
                        endOffset = sentence.endOffset
                    )
                } else {
                    null
                }
                _uiState.update {
                    it.copy(
                        speechSessionState = session,
                        spokenSentenceRange = spokenRange
                    )
                }
                if (
                    session.isActive &&
                    (session.isPlaying || session.isPaused) &&
                    session.fileHash == currentFileHash &&
                    ready != null &&
                    ready.layoutKind == LayoutKind.REFLOWABLE &&
                    !ready.isLoadingUnit &&
                    session.unitIndex == ready.currentUnitIndex &&
                    sentence != null
                ) {
                    val paginated = ready.paginatedUnit
                    if (paginated != null) {
                        val targetPage = paginated.pageForCharOffset(sentence.startOffset)
                        if (targetPage != ready.currentPageInUnit) {
                            goToPageInUnit(targetPage)
                        }
                    }
                }
            }
        }
    }

    private fun observeAndOpenBook() {
        viewModelScope.launch {
            _uiState.update { it.copy(contentState = ReaderContentState.Loading) }

            val book = if (transientBook != null) {
                transientBook
            } else {
                val matchingBooks = libraryRepository.observeBooksByFileHash(fileHash).first()
                matchingBooks.firstOrNull { it.isAvailable } ?: matchingBooks.firstOrNull()
            }
            if (book == null) {
                _uiState.update {
                    it.copy(contentState = ReaderContentState.Error(null, ReaderErrorKind.BOOK_NOT_FOUND))
                }
                return@launch
            }

            activeBook = book
            val currentSettings = settingsRepository.settings.first()
            _uiState.update {
                it.copy(
                    bookTitle = book.title,
                    bookAuthor = book.author,
                    bookLanguage = book.language,
                    format = book.format,
                    settings = currentSettings
                )
            }

            if (book.format.isComingSoon()) {
                _uiState.update {
                    it.copy(contentState = ReaderContentState.ComingSoon(book.format))
                }
                return@launch
            }

            val engine = engineRegistry.engineFor(book.format)
            if (engine == null) {
                _uiState.update {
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
                _uiState.update {
                    it.copy(
                        contentState = ReaderContentState.Error(
                            message = null,
                            kind = ReaderErrorKind.FILE_UNAVAILABLE
                        )
                    )
                }
                return@launch
            }

            val openResult = runCatching {
                withContext(Dispatchers.IO) {
                    engine.open(source)
                }
            }

            val doc = openResult.getOrElse { err ->
                handleDocumentReadFailure(err, wasAlreadyOpen = false)
                return@launch
            }

            openedDocument?.let { previous -> runCatching { previous.close() } }
            openedDocument = doc
            paginator.clearCache()
            clearPagedCaches()

            if (doc.units <= 0) {
                _uiState.update {
                    it.copy(contentState = ReaderContentState.Error(null, ReaderErrorKind.EMPTY_CONTENT))
                }
                return@launch
            }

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
                unitCharLengths = lengths
                totalBookCharLength = total
                if (detectedBookLang != null && _uiState.value.bookLanguage.isNullOrBlank()) {
                    _uiState.update { it.copy(bookLanguage = detectedBookLang) }
                }
            }

            if (transientBook == null) {
                libraryRepository.markBookOpened(book.id)
            }

            if (doc.layoutKind == LayoutKind.REFLOWABLE) {
                viewModelScope.launch(Dispatchers.IO) {
                    reanchorBookAnnotations(doc, book.fileHash)
                }
            }

            val savedLocator = parseInitialLocator()
                ?: libraryRepository.getReadingProgress(book.fileHash)?.locator
            val startIndex = resolveUnitIndex(doc, savedLocator)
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
                scheduleSave = false
            )
        }
    }

    fun verifySourceWhileOpen() {
        val book = activeBook ?: return
        if (_uiState.value.contentState !is ReaderContentState.Ready) return
        viewModelScope.launch {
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
        openedDocument?.let { doc -> runCatching { doc.close() } }
        openedDocument = null
        currentUnitModel = null
        clearPagedCaches()

        val errorKind = when (err) {
            is BookFileUnavailableException -> {
                if (transientBook == null) {
                    activeBook?.id?.let { id ->
                        runCatching { libraryRepository.markBookUnavailable(id) }
                    }
                }
                if (wasAlreadyOpen) ReaderErrorKind.FILE_DISAPPEARED else ReaderErrorKind.FILE_UNAVAILABLE
            }
            is BookTooLargeException -> ReaderErrorKind.TOO_LARGE
            is BookCorruptedException,
            is java.util.zip.ZipException,
            is org.xmlpull.v1.XmlPullParserException -> ReaderErrorKind.CORRUPTED_FILE
            else -> ReaderErrorKind.UNKNOWN
        }
        _uiState.update {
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
        if (hasExplicitViewport && next == viewportMetrics) return
        viewportMetrics = next
        hasExplicitViewport = true
        val doc = openedDocument ?: return
        if (doc.layoutKind == LayoutKind.REFLOWABLE && currentUnitModel != null) {
            repaginatePreservingCharOffset()
        } else if (doc.layoutKind == LayoutKind.PAGED) {
            val ready = _uiState.value.contentState as? ReaderContentState.Ready ?: return
            if (widthPx != pagedDecodeViewportWidthPx || heightPx != pagedDecodeViewportHeightPx) {
                pagedBitmapLru.clear()
                inFlightPageDecodes.clear()
                requestPagedPageIfNeeded(ready.currentUnitIndex, prefetchNeighbors = true)
            }
        }
    }

    fun toggleBars() {
        _uiState.update { it.copy(areBarsVisible = !it.areBarsVisible) }
    }

    fun setBarsVisible(visible: Boolean) {
        _uiState.update { it.copy(areBarsVisible = visible) }
    }

    fun onTapZone(zone: TapZone) {
        val ready = _uiState.value.contentState as? ReaderContentState.Ready ?: return
        when (zone) {
            TapZone.CENTER -> toggleBars()
            TapZone.LEFT -> if (ready.isRtlPageTurn) nextPage() else previousPage()
            TapZone.RIGHT -> if (ready.isRtlPageTurn) previousPage() else nextPage()
        }
    }

    /** True while the chapter's pages are recounted, so its first and last page aren't known yet. */
    private fun isRecountingPages(): Boolean = repaginateJob?.isActive == true

    // Page turns are ignored while a chapter loads: until then its page count is a placeholder, or
    // belongs to the previous chapter, and a turn would skip a whole chapter.
    fun nextPage() {
        val doc = openedDocument ?: return
        val ready = _uiState.value.contentState as? ReaderContentState.Ready ?: return
        if (ready.layoutKind == LayoutKind.PAGED) {
            if (ready.currentUnitIndex < ready.totalUnits - 1) {
                selectUnit(ready.currentUnitIndex + 1)
            }
            return
        }
        if (ready.isLoadingUnit) return
        val paginated = ready.paginatedUnit
        if (paginated != null && ready.currentPageInUnit + 1 < paginated.pageCount) {
            goToPageInUnit(ready.currentPageInUnit + 1)
        } else if (ready.currentUnitIndex + 1 < doc.units && !isRecountingPages()) {
            viewModelScope.launch {
                loadUnit(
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
        val doc = openedDocument ?: return
        val ready = _uiState.value.contentState as? ReaderContentState.Ready ?: return
        if (ready.layoutKind == LayoutKind.PAGED) {
            if (ready.currentUnitIndex > 0) {
                selectUnit(ready.currentUnitIndex - 1)
            }
            return
        }
        if (ready.isLoadingUnit) return
        val paginated = ready.paginatedUnit
        if (paginated != null && ready.currentPageInUnit > 0) {
            goToPageInUnit(ready.currentPageInUnit - 1)
        } else if (ready.currentUnitIndex > 0 && !isRecountingPages()) {
            viewModelScope.launch {
                loadUnit(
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
        val ready = _uiState.value.contentState as? ReaderContentState.Ready ?: return
        val paginated = ready.paginatedUnit ?: return
        val clampedPage = pageIndex.coerceIn(0, paginated.pageCount - 1)
        val charOffset = paginated.charOffsetForPage(clampedPage)
        val unitLen = currentUnitPlainText.length
        val unitProg = if (unitLen > 0) (charOffset.toDouble() / unitLen.toDouble()).coerceIn(0.0, 1.0) else 0.0
        val totalProg = computeTotalProgression(ready.currentUnitIndex, unitProg)

        val updatedReady = ready.copy(
            currentPageInUnit = clampedPage,
            totalPagesInUnit = paginated.pageCount,
            currentCharOffset = charOffset,
            totalProgression = totalProg
        )
        _uiState.update { state ->
            state.copy(
                contentState = updatedReady,
                isCurrentPositionBookmarked = isBookmarkedOnCurrentPage(updatedReady, state.bookmarks)
            )
        }
        scheduleProgressSave()
    }

    fun onContinuousScrollCharOffsetChanged(charOffset: Int) {
        val ready = _uiState.value.contentState as? ReaderContentState.Ready ?: return
        val paginated = ready.paginatedUnit ?: return
        val clamped = charOffset.coerceIn(0, currentUnitPlainText.length)
        if (clamped == ready.currentCharOffset) return

        val pageIdx = paginated.pageForCharOffset(clamped)
        val unitLen = currentUnitPlainText.length
        val unitProg = if (unitLen > 0) (clamped.toDouble() / unitLen.toDouble()).coerceIn(0.0, 1.0) else 0.0
        val totalProg = computeTotalProgression(ready.currentUnitIndex, unitProg)

        val updatedReady = ready.copy(
            currentPageInUnit = pageIdx,
            totalPagesInUnit = paginated.pageCount,
            currentCharOffset = clamped,
            totalProgression = totalProg
        )
        _uiState.update { state ->
            state.copy(
                contentState = updatedReady,
                isCurrentPositionBookmarked = isBookmarkedOnCurrentPage(updatedReady, state.bookmarks)
            )
        }
        scheduleProgressSave()
    }

    fun scrubToBookProgress(fraction: Float) {
        val doc = openedDocument ?: return
        val clamped = fraction.coerceIn(0f, 1f).toDouble()
        if (doc.layoutKind == LayoutKind.PAGED) {
            val targetPage = ((doc.units - 1) * clamped).roundToInt().coerceIn(0, doc.units - 1)
            selectUnit(targetPage)
            return
        }

        if (totalBookCharLength > 0 && unitCharLengths.size == doc.units) {
            val targetGlobalOffset = (totalBookCharLength * clamped).toLong()
            var accumulated = 0L
            var targetUnit = 0
            var targetLocalOffset = 0
            for (i in unitCharLengths.indices) {
                val len = unitCharLengths[i]
                if (accumulated + len >= targetGlobalOffset || i == unitCharLengths.lastIndex) {
                    targetUnit = i
                    targetLocalOffset = (targetGlobalOffset - accumulated).toInt().coerceIn(0, len)
                    break
                }
                accumulated += len
            }
            val currentReady = _uiState.value.contentState as? ReaderContentState.Ready
            if (currentReady != null && currentReady.currentUnitIndex == targetUnit && currentReady.paginatedUnit != null) {
                val pageIdx = currentReady.paginatedUnit.pageForCharOffset(targetLocalOffset)
                goToPageInUnit(pageIdx)
            } else {
                viewModelScope.launch {
                    loadUnit(
                        doc = doc,
                        unitIndex = targetUnit,
                        targetCharOffset = targetLocalOffset,
                        landOnLastPage = false,
                        scheduleSave = true
                    )
                }
            }
        } else {
            val ready = _uiState.value.contentState as? ReaderContentState.Ready ?: return
            val paginated = ready.paginatedUnit ?: return
            val targetPage = ((paginated.pageCount - 1) * clamped).roundToInt()
                .coerceIn(0, paginated.pageCount - 1)
            goToPageInUnit(targetPage)
        }
    }

    fun selectUnit(index: Int, targetCharOffset: Int = 0) {
        val doc = openedDocument ?: return
        val clamped = index.coerceIn(0, doc.units - 1)
        val ready = _uiState.value.contentState as? ReaderContentState.Ready
        if (doc.layoutKind == LayoutKind.PAGED && ready != null && ready.currentUnitIndex == clamped && ready.pageBitmap != null) {
            return
        }
        viewModelScope.launch {
            loadUnit(
                doc = doc,
                unitIndex = clamped,
                targetCharOffset = targetCharOffset,
                landOnLastPage = false,
                scheduleSave = true
            )
        }
    }

    fun onPagedPageSelected(pageIndex: Int) {
        val doc = openedDocument ?: return
        if (doc.layoutKind != LayoutKind.PAGED) return
        val clamped = pageIndex.coerceIn(0, doc.units - 1)
        val ready = _uiState.value.contentState as? ReaderContentState.Ready
        if (ready != null && ready.currentUnitIndex == clamped) {
            requestPagedPageIfNeeded(clamped, prefetchNeighbors = true)
            return
        }
        selectUnit(clamped)
    }

    fun onPagedContinuousPageChanged(pageIndex: Int) {
        val doc = openedDocument ?: return
        if (doc.layoutKind != LayoutKind.PAGED) return
        val ready = _uiState.value.contentState as? ReaderContentState.Ready ?: return
        val clamped = pageIndex.coerceIn(0, doc.units - 1)
        if (clamped == ready.currentUnitIndex) return

        val totalProg = if (doc.units > 1) {
            (clamped.toDouble() / (doc.units - 1).toDouble()).coerceIn(0.0, 1.0)
        } else {
            1.0
        }
        val activeBitmap = pagedBitmapLru[clamped] ?: ready.pageBitmap
        val updatedReady = ready.copy(
            currentUnitIndex = clamped,
            unitTitle = tocTitleForUnit(doc, clamped),
            totalProgression = totalProg,
            pageBitmap = activeBitmap,
            pagedBitmaps = pagedBitmapLru.toMap(),
            pagedAspectRatios = pagedAspectRatios.toMap(),
            pagedThumbnails = pagedThumbnailLru.toMap(),
            isLoadingUnit = false
        )
        _uiState.update { state ->
            state.copy(
                contentState = updatedReady,
                isCurrentPositionBookmarked = isBookmarkedOnCurrentPage(updatedReady, state.bookmarks)
            )
        }
        requestPagedPageIfNeeded(clamped, prefetchNeighbors = true)
        scheduleProgressSave()
    }

    fun requestPagedPageIfNeeded(pageIndex: Int, prefetchNeighbors: Boolean = false) {
        val doc = openedDocument ?: return
        if (doc.layoutKind != LayoutKind.PAGED) return
        val renderer = doc as? PagedPageRenderer ?: return
        val clamped = pageIndex.coerceIn(0, doc.units - 1)
        val targetW = viewportMetrics.widthPx.coerceAtLeast(320)
        val targetH = viewportMetrics.heightPx.coerceAtLeast(320)
        val viewportMatches = pagedDecodeViewportWidthPx == targetW && pagedDecodeViewportHeightPx == targetH

        if (viewportMatches && pagedBitmapLru.containsKey(clamped)) {
            if (prefetchNeighbors) {
                prefetchPagedNeighbors(doc, renderer, clamped, targetW, targetH)
            }
            return
        }
        if (!inFlightPageDecodes.add(clamped)) return

        viewModelScope.launch {
            try {
                if (!viewportMatches) {
                    pagedBitmapLru.clear()
                    pagedDecodeViewportWidthPx = targetW
                    pagedDecodeViewportHeightPx = targetH
                }
                val decoded = runCatching {
                    renderer.renderPage(clamped, maxWidthPx = targetW, maxHeightPx = targetH)
                }.getOrElse { err ->
                    if (openedDocument === doc) {
                        handleDocumentReadFailure(err, wasAlreadyOpen = true)
                    }
                    return@launch
                }
                if (decoded != null && openedDocument === doc) {
                    pagedBitmapLru[clamped] = decoded
                    pagedAspectRatios.putIfAbsent(
                        clamped,
                        decoded.width.toFloat() / decoded.height.coerceAtLeast(1).toFloat()
                    )
                    syncPagedCachesToUiState()
                }
                if (prefetchNeighbors && openedDocument === doc) {
                    prefetchPagedNeighbors(doc, renderer, clamped, targetW, targetH)
                }
            } finally {
                inFlightPageDecodes.remove(clamped)
            }
        }
    }

    fun requestPagedAspectRatioIfNeeded(pageIndex: Int) {
        val doc = openedDocument ?: return
        if (doc.layoutKind != LayoutKind.PAGED) return
        val renderer = doc as? PagedPageRenderer ?: return
        val clamped = pageIndex.coerceIn(0, doc.units - 1)
        if (pagedAspectRatios.containsKey(clamped) || !inFlightAspectRatios.add(clamped)) return

        viewModelScope.launch {
            try {
                val ratio = renderer.pageAspectRatio(clamped)
                if (ratio != null && ratio > 0f && openedDocument === doc) {
                    pagedAspectRatios[clamped] = ratio
                    syncPagedCachesToUiState()
                }
            } finally {
                inFlightAspectRatios.remove(clamped)
            }
        }
    }

    fun requestPagedThumbnailIfNeeded(pageIndex: Int) {
        val doc = openedDocument ?: return
        if (doc.layoutKind != LayoutKind.PAGED) return
        val renderer = doc as? PagedPageRenderer ?: return
        val clamped = pageIndex.coerceIn(0, doc.units - 1)
        if (pagedThumbnailLru.containsKey(clamped) || !inFlightThumbDecodes.add(clamped)) return

        viewModelScope.launch {
            try {
                val thumb = renderer.renderThumbnail(clamped, maxWidthPx = 140, maxHeightPx = 200)
                if (thumb != null && openedDocument === doc) {
                    pagedThumbnailLru[clamped] = thumb
                    pagedAspectRatios.putIfAbsent(
                        clamped,
                        thumb.width.toFloat() / thumb.height.coerceAtLeast(1).toFloat()
                    )
                    syncPagedCachesToUiState()
                }
            } finally {
                inFlightThumbDecodes.remove(clamped)
            }
        }
    }

    fun previousUnit() {
        val ready = _uiState.value.contentState as? ReaderContentState.Ready ?: return
        if (ready.currentUnitIndex > 0) {
            selectUnit(ready.currentUnitIndex - 1)
        }
    }

    fun nextUnit() {
        val ready = _uiState.value.contentState as? ReaderContentState.Ready ?: return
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
        _uiState.update { it.copy(activeFootnote = null) }
    }

    fun dismissExternalLink() {
        _uiState.update { it.copy(pendingExternalLink = null) }
    }

    fun goToFootnote() {
        val active = _uiState.value.activeFootnote ?: return
        val targetLocator = active.targetLocator ?: return
        _uiState.update { it.copy(activeFootnote = null) }
        navigateWithHistory(targetLocator)
    }

    private fun isExternalLink(link: String): Boolean =
        EXTERNAL_LINK_PREFIXES.any { link.startsWith(it, ignoreCase = true) }

    fun followLink(linkTarget: String) {
        val doc = openedDocument ?: return
        val trimmed = linkTarget.trim()
        if (trimmed.isEmpty()) return
        if (isExternalLink(trimmed)) {
            _uiState.update { it.copy(pendingExternalLink = trimmed) }
            return
        }

        val anchorProvider = doc as? ReflowAnchorProvider
        val resolvedAnchor = anchorProvider?.resolveAnchor(trimmed)
        if (resolvedAnchor != null) {
            val href = tocHrefForUnit(doc, resolvedAnchor.unitIndex)
            val destination = Locator(
                fileHash = activeBook?.fileHash ?: fileHash,
                href = href,
                charOffset = resolvedAnchor.charOffset,
                progression = 0.0,
                totalProgression = computeTotalProgression(resolvedAnchor.unitIndex, 0.0)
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
                        fileHash = activeBook?.fileHash ?: fileHash,
                        href = provider.unitHrefs[matchedIdx],
                        charOffset = 0,
                        progression = 0.0,
                        totalProgression = computeTotalProgression(matchedIdx, 0.0)
                    )
                    navigateWithHistory(destination)
                }
            }
        }
    }

    fun navigateBackInHistory(): Boolean {
        val doc = openedDocument ?: return false
        val previous = pageHistory.removeLastOrNull() ?: return false
        backChipHideJob?.cancel()
        backChipHideJob = null
        _uiState.update {
            it.copy(
                canNavigateBackInHistory = pageHistory.isNotEmpty(),
                isBackChipVisible = false
            )
        }
        val unitIdx = resolveUnitIndex(doc, previous)
        val charOffset = previous.charOffset ?: 0
        jumpToUnitAndOffset(
            doc = doc,
            unitIndex = unitIdx,
            targetCharOffset = charOffset,
            scheduleSave = true
        )
        return true
    }

    private fun openFootnoteSheet(footnoteId: String) {
        val doc = openedDocument ?: return
        val ready = _uiState.value.contentState as? ReaderContentState.Ready
        val bookFileHash = activeBook?.fileHash ?: fileHash
        val activeFormat = activeBook?.format
        val currentUnitSnapshot = currentUnitModel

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
                    totalProgression = computeTotalProgression(foundUnitIndex, unitProg)
                )
            }
            doc is ReflowAnchorProvider -> {
                val anchor = doc.resolveAnchor("#$footnoteId") ?: doc.resolveAnchor(footnoteId)
                anchor?.let {
                    Locator(
                        fileHash = bookFileHash,
                        href = tocHrefForUnit(doc, it.unitIndex),
                        charOffset = it.charOffset,
                        progression = 0.0,
                        totalProgression = computeTotalProgression(it.unitIndex, 0.0)
                    )
                }
            }
            else -> null
        }

        _uiState.update {
            it.copy(
                activeFootnote = ActiveFootnote(
                    id = footnoteId,
                    text = noteText,
                    targetLocator = targetLocator
                )
            )
        }
    }

    private fun navigateWithHistory(destination: Locator) {
        val doc = openedDocument ?: return
        val ready = _uiState.value.contentState as? ReaderContentState.Ready
        val prevLocator = ready?.let { buildCurrentLocator(it) }
        val targetUnitIdx = resolveUnitIndex(doc, destination)
        val targetOffset = destination.charOffset ?: 0

        if (prevLocator != null &&
            (targetUnitIdx != ready.currentUnitIndex || targetOffset != ready.currentCharOffset)
        ) {
            pushHistoryAndShowBackChip(prevLocator)
        }

        jumpToUnitAndOffset(
            doc = doc,
            unitIndex = targetUnitIdx,
            targetCharOffset = targetOffset,
            scheduleSave = true
        )
    }

    private fun pushHistoryAndShowBackChip(previousLocator: Locator) {
        if (pageHistory.lastOrNull() != previousLocator) {
            pageHistory.addLast(previousLocator)
        }
        backChipHideJob?.cancel()
        _uiState.update {
            it.copy(
                canNavigateBackInHistory = pageHistory.isNotEmpty(),
                isBackChipVisible = true
            )
        }
        backChipHideJob = viewModelScope.launch {
            delay(backChipDurationMs)
            _uiState.update { it.copy(isBackChipVisible = false) }
        }
    }

    private fun jumpToUnitAndOffset(
        doc: OpenedDocument,
        unitIndex: Int,
        targetCharOffset: Int,
        scheduleSave: Boolean
    ) {
        val ready = _uiState.value.contentState as? ReaderContentState.Ready
        val clampedUnit = unitIndex.coerceIn(0, (doc.units - 1).coerceAtLeast(0))
        if (ready != null &&
            clampedUnit == ready.currentUnitIndex &&
            doc.layoutKind == LayoutKind.REFLOWABLE &&
            ready.paginatedUnit != null
        ) {
            val clampedOffset = targetCharOffset.coerceIn(0, currentUnitPlainText.length)
            val targetPage = ready.paginatedUnit.pageForCharOffset(clampedOffset)
            val unitLen = currentUnitPlainText.length
            val unitProg = if (unitLen > 0) (clampedOffset.toDouble() / unitLen.toDouble()).coerceIn(0.0, 1.0) else 0.0
            val totalProg = computeTotalProgression(clampedUnit, unitProg)
            val updatedReady = ready.copy(
                currentPageInUnit = targetPage,
                totalPagesInUnit = ready.paginatedUnit.pageCount,
                currentCharOffset = clampedOffset,
                totalProgression = totalProg
            )
            _uiState.update { state ->
                state.copy(
                    contentState = updatedReady,
                    isCurrentPositionBookmarked = isBookmarkedOnCurrentPage(updatedReady, state.bookmarks)
                )
            }
            if (scheduleSave) {
                scheduleProgressSave()
            }
        } else {
            viewModelScope.launch {
                loadUnit(
                    doc = doc,
                    unitIndex = clampedUnit,
                    targetCharOffset = targetCharOffset,
                    landOnLastPage = false,
                    scheduleSave = scheduleSave
                )
            }
        }
    }

    private var searchRequestId = 0

    fun toggleSearch(visible: Boolean) {
        if (!visible) searchRequestId++
        _uiState.update {
            if (!visible) {
                it.copy(
                    isSearchVisible = false,
                    isSearching = false,
                    searchQuery = "",
                    searchResults = emptyList(),
                    activeSearchResultIndex = -1,
                    currentUnitSearchMatches = emptyList(),
                    searchSubmittedQuery = null
                )
            } else {
                it.copy(isSearchVisible = true)
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun setMatchTypedTashkeel(enabled: Boolean) {
        val state = _uiState.value
        if (state.matchTypedTashkeel == enabled) return
        _uiState.update { it.copy(matchTypedTashkeel = enabled) }
        // A submitted query should reflect the new mode immediately; an unsubmitted
        // query waits for the user to press Search.
        val submittedQuery = state.searchSubmittedQuery
        if (submittedQuery != null && submittedQuery == state.searchQuery.trim()) {
            executeSearch()
        }
    }

    fun executeSearch() {
        val doc = openedDocument ?: return
        val state = _uiState.value
        val query = state.searchQuery.trim()
        val requestId = ++searchRequestId
        if (query.isEmpty()) {
            _uiState.update {
                it.copy(
                    searchResults = emptyList(),
                    isSearching = false,
                    activeSearchResultIndex = -1,
                    currentUnitSearchMatches = emptyList(),
                    searchSubmittedQuery = null
                )
            }
            return
        }
        val options = TextSearchOptions(matchTypedTashkeel = state.matchTypedTashkeel)
        viewModelScope.launch {
            // The search may have been closed or replaced before this coroutine started.
            if (requestId != searchRequestId) return@launch
            _uiState.update { it.copy(isSearching = true) }
            val matches = runCatching {
                withContext(Dispatchers.Default) {
                    val searchable = doc as? SearchOptionsAware
                    if (searchable != null) {
                        searchable.search(query, options)
                    } else {
                        doc.search(query)
                    }
                }
            }.getOrDefault(emptyList())
            if (requestId != searchRequestId) return@launch
            val firstIdx = if (matches.isNotEmpty()) 0 else -1
            _uiState.update { state ->
                val ready = state.contentState as? ReaderContentState.Ready
                state.copy(
                    isSearching = false,
                    searchResults = matches,
                    activeSearchResultIndex = firstIdx,
                    searchSubmittedQuery = query,
                    currentUnitSearchMatches = computeSearchMatchesForUnit(ready, matches, firstIdx)
                )
            }
        }
    }

    fun jumpToSearchResult(locator: Locator) {
        val idx = _uiState.value.searchResults.indexOf(locator)
        if (idx >= 0) {
            jumpToSearchMatchAt(idx)
        } else {
            val doc = openedDocument ?: return
            val unitIdx = resolveUnitIndex(doc, locator)
            jumpToUnitAndOffset(
                doc = doc,
                unitIndex = unitIdx,
                targetCharOffset = locator.charOffset ?: 0,
                scheduleSave = true
            )
        }
    }

    fun jumpToSearchMatchAt(index: Int) {
        val doc = openedDocument ?: return
        val results = _uiState.value.searchResults
        if (results.isEmpty() || index !in results.indices) return
        val locator = results[index]
        val unitIdx = resolveUnitIndex(doc, locator)
        val targetOffset = locator.charOffset ?: 0
        _uiState.update { state ->
            val ready = state.contentState as? ReaderContentState.Ready
            state.copy(
                activeSearchResultIndex = index,
                currentUnitSearchMatches = computeSearchMatchesForUnit(
                    ready = ready,
                    results = results,
                    activeIndex = index
                )
            )
        }
        jumpToUnitAndOffset(
            doc = doc,
            unitIndex = unitIdx,
            targetCharOffset = targetOffset,
            scheduleSave = true
        )
    }

    fun nextSearchMatch() {
        val results = _uiState.value.searchResults
        if (results.isEmpty()) return
        val nextIdx = if (_uiState.value.activeSearchResultIndex < 0) {
            0
        } else {
            (_uiState.value.activeSearchResultIndex + 1) % results.size
        }
        jumpToSearchMatchAt(nextIdx)
    }

    fun previousSearchMatch() {
        val results = _uiState.value.searchResults
        if (results.isEmpty()) return
        val current = _uiState.value.activeSearchResultIndex
        val prevIdx = if (current <= 0) results.lastIndex else current - 1
        jumpToSearchMatchAt(prevIdx)
    }

    fun searchSelectionInBook() {
        val text = _uiState.value.selectedText.trim()
        if (text.isEmpty()) return
        _uiState.update {
            it.copy(
                activeSelection = null,
                selectedText = "",
                showNoteDialogForSelection = false,
                isSearchVisible = true,
                searchQuery = text
            )
        }
        executeSearch()
    }

    fun onLongPressAtCharOffset(charOffset: Int) {
        val ready = _uiState.value.contentState as? ReaderContentState.Ready ?: return
        if (ready.layoutKind != LayoutKind.REFLOWABLE || currentUnitPlainText.isEmpty()) return
        val range = ReflowSelectionHelper.expandWordRangeAt(currentUnitPlainText, charOffset) ?: return
        val (start, end) = range
        _uiState.update {
            it.copy(
                activeSelection = TextRangeSelection(
                    unitIndex = ready.currentUnitIndex,
                    startOffset = start,
                    endOffset = end
                ),
                selectedText = currentUnitPlainText.substring(start, end),
                showNoteDialogForSelection = false
            )
        }
    }

    fun updateSelectionHandle(isStartHandle: Boolean, newUnitOffset: Int) {
        val selection = _uiState.value.activeSelection ?: return
        val ready = _uiState.value.contentState as? ReaderContentState.Ready ?: return
        if (selection.unitIndex != ready.currentUnitIndex || currentUnitPlainText.isEmpty()) return
        val maxLen = currentUnitPlainText.length
        val clamped = newUnitOffset.coerceIn(0, maxLen)
        val rawStart = if (isStartHandle) clamped else selection.startOffset
        val rawEnd = if (isStartHandle) selection.endOffset else clamped
        val normStart = minOf(rawStart, rawEnd).coerceIn(0, maxLen)
        val normEnd = maxOf(rawStart, rawEnd).coerceIn(0, maxLen)
        if (normEnd <= normStart) return
        _uiState.update {
            it.copy(
                activeSelection = TextRangeSelection(
                    unitIndex = selection.unitIndex,
                    startOffset = normStart,
                    endOffset = normEnd
                ),
                selectedText = currentUnitPlainText.substring(normStart, normEnd)
            )
        }
    }

    fun onCrossPageSelectionEdge(isStartHandle: Boolean, goNextPage: Boolean) {
        val selection = _uiState.value.activeSelection ?: return
        val ready = _uiState.value.contentState as? ReaderContentState.Ready ?: return
        val paginated = ready.paginatedUnit ?: return
        if (selection.unitIndex != ready.currentUnitIndex) return

        val targetPageIdx = if (goNextPage) {
            (ready.currentPageInUnit + 1).takeIf { it < paginated.pageCount }
        } else {
            (ready.currentPageInUnit - 1).takeIf { it >= 0 }
        } ?: return

        val targetPage = paginated.pages.getOrNull(targetPageIdx) ?: return
        goToPageInUnit(targetPageIdx)

        val edgeOffset = if (goNextPage) {
            targetPage.startCharOffset.coerceAtLeast(selection.startOffset + 1)
        } else {
            targetPage.endCharOffset.coerceAtMost(selection.endOffset - 1)
        }
        updateSelectionHandle(isStartHandle = isStartHandle, newUnitOffset = edgeOffset)
    }

    fun clearSelection() {
        _uiState.update {
            it.copy(
                activeSelection = null,
                selectedText = "",
                showNoteDialogForSelection = false
            )
        }
    }

    fun showSelectionNoteDialog() {
        if (_uiState.value.activeSelection?.isValid == true) {
            _uiState.update { it.copy(showNoteDialogForSelection = true) }
        }
    }

    fun dismissSelectionNoteDialog() {
        _uiState.update { it.copy(showNoteDialogForSelection = false) }
    }

    fun saveHighlightFromSelection(
        colorKey: AnnotationColorKey,
        noteText: String? = null
    ) {
        val book = activeBook ?: return
        val doc = openedDocument ?: return
        val ready = _uiState.value.contentState as? ReaderContentState.Ready ?: return
        val selection = _uiState.value.activeSelection ?: return
        if (!selection.isValid || selection.unitIndex != ready.currentUnitIndex) return

        val unitText = currentUnitPlainText
        val start = selection.normalizedStart.coerceIn(0, unitText.length)
        val end = selection.normalizedEnd.coerceIn(start, unitText.length)
        if (end <= start) return

        val selected = unitText.substring(start, end)
        val beforeStart = (start - 50).coerceAtLeast(0)
        val afterEnd = (end + 50).coerceAtMost(unitText.length)
        val textBefore = unitText.substring(beforeStart, start)
        val textAfter = unitText.substring(end, afterEnd)
        val href = currentUnitHref ?: tocHrefForUnit(doc, ready.currentUnitIndex)

        val startProg = if (unitText.isNotEmpty()) {
            (start.toDouble() / unitText.length.toDouble()).coerceIn(0.0, 1.0)
        } else {
            0.0
        }
        val endProg = if (unitText.isNotEmpty()) {
            (end.toDouble() / unitText.length.toDouble()).coerceIn(0.0, 1.0)
        } else {
            0.0
        }

        val startLocator = Locator(
            fileHash = book.fileHash,
            href = href,
            charOffset = start,
            progression = startProg,
            totalProgression = computeTotalProgression(ready.currentUnitIndex, startProg),
            textBefore = textBefore,
            highlight = selected,
            textAfter = textAfter
        )
        val endLocator = Locator(
            fileHash = book.fileHash,
            href = href,
            charOffset = end,
            progression = endProg,
            totalProgression = computeTotalProgression(ready.currentUnitIndex, endProg),
            textBefore = textBefore,
            highlight = selected,
            textAfter = textAfter
        )
        val trimmedNote = noteText?.trim()?.takeIf { it.isNotEmpty() }
        val kind = if (trimmedNote != null) AnnotationKind.NOTE else AnnotationKind.HIGHLIGHT

        viewModelScope.launch {
            annotationRepository.saveAnnotation(
                BookAnnotation(
                    fileHash = book.fileHash,
                    kind = kind,
                    locator = startLocator,
                    endLocator = endLocator,
                    quotedText = selected,
                    noteText = trimmedNote,
                    colorKey = colorKey,
                    isOrphaned = false,
                    bookTitleSnapshot = book.title
                )
            )
            clearSelection()
        }
    }

    fun openEditAnnotation(annotation: BookAnnotation) {
        _uiState.update {
            it.copy(
                editingAnnotation = annotation,
                activeSelection = null,
                selectedText = "",
                showNoteDialogForSelection = false
            )
        }
    }

    fun dismissEditAnnotation() {
        _uiState.update { it.copy(editingAnnotation = null) }
    }

    fun updateAnnotationColor(annotationId: Long, colorKey: AnnotationColorKey) {
        val target = _uiState.value.quotesAndNotes.firstOrNull { it.id == annotationId }
            ?: _uiState.value.editingAnnotation?.takeIf { it.id == annotationId }
            ?: return
        val updated = target.copy(
            colorKey = colorKey,
            updatedAt = System.currentTimeMillis()
        )
        viewModelScope.launch {
            annotationRepository.updateAnnotation(updated)
        }
    }

    fun updateAnnotationNote(annotationId: Long, noteText: String?) {
        val target = _uiState.value.quotesAndNotes.firstOrNull { it.id == annotationId }
            ?: _uiState.value.editingAnnotation?.takeIf { it.id == annotationId }
            ?: return
        val cleaned = noteText?.trim()?.takeIf { it.isNotEmpty() }
        val nextKind = when {
            cleaned != null -> AnnotationKind.NOTE
            target.kind == AnnotationKind.NOTE -> AnnotationKind.HIGHLIGHT
            else -> target.kind
        }
        val updated = target.copy(
            kind = nextKind,
            noteText = cleaned,
            updatedAt = System.currentTimeMillis()
        )
        viewModelScope.launch {
            annotationRepository.updateAnnotation(updated)
        }
    }

    fun deleteAnnotationById(annotationId: Long) {
        if (_uiState.value.editingAnnotation?.id == annotationId) {
            _uiState.update { it.copy(editingAnnotation = null) }
        }
        viewModelScope.launch {
            annotationRepository.deleteAnnotation(annotationId)
        }
    }

    fun jumpToAnnotation(annotation: BookAnnotation) {
        val doc = openedDocument ?: return
        val idx = resolveUnitIndex(doc, annotation.locator)
        val resolvedOffset = annotation.locator.charOffset ?: 0
        navigateWithHistory(
            annotation.locator.copy(
                href = annotation.locator.href ?: tocHrefForUnit(doc, idx),
                charOffset = resolvedOffset
            )
        )
    }

    fun readAloudFromSelection() {
        val ready = _uiState.value.contentState as? ReaderContentState.Ready ?: return
        val selection = _uiState.value.activeSelection ?: return
        if (ready.layoutKind != LayoutKind.REFLOWABLE || currentUnitPlainText.isEmpty()) return

        val start = selection.normalizedStart.coerceIn(0, currentUnitPlainText.length)
        startSpeechOnLoadedUnit(ready, startCharOffset = start, fallbackHighlight = _uiState.value.selectedText)
        clearSelection()
    }

    fun startReadAloudFromCurrentPage() {
        val ready = _uiState.value.contentState as? ReaderContentState.Ready ?: return
        if (ready.layoutKind != LayoutKind.REFLOWABLE || currentUnitPlainText.isEmpty()) return
        startSpeechOnLoadedUnit(ready, startCharOffset = ready.currentCharOffset)
    }

    fun togglePlayPauseReadAloud() {
        val defaultSpeech = speechController as? DefaultSpeechController
        if (defaultSpeech != null) {
            defaultSpeech.togglePlayPause()
        } else if (_uiState.value.speechState.isSpeaking) {
            speechController.pause()
        } else {
            speechController.resume()
        }
    }

    fun previousSpokenSentence() {
        speechController.previous()
    }

    fun nextSpokenSentence() {
        speechController.next()
    }

    fun setSpeechRate(rate: Float) {
        val clamped = rate.coerceIn(0.5f, 2.0f)
        (speechController as? DefaultSpeechController)?.setSpeechRate(clamped)
        viewModelScope.launch { settingsRepository.setTtsSpeechRate(clamped) }
    }

    fun setSpeechPitch(pitch: Float) {
        val clamped = pitch.coerceIn(0.5f, 2.0f)
        (speechController as? DefaultSpeechController)?.setPitch(clamped)
        viewModelScope.launch { settingsRepository.setTtsPitch(clamped) }
    }

    fun setSleepTimer(mode: SleepTimerMode) {
        (speechController as? DefaultSpeechController)?.setSleepTimer(mode)
    }

    fun dismissMissingVoicePrompt() {
        (speechController as? DefaultSpeechController)?.dismissMissingVoicePrompt()
    }

    fun stopReadAloud() {
        speechController.stop()
    }

    private fun startSpeechOnLoadedUnit(
        ready: ReaderContentState.Ready,
        startCharOffset: Int,
        fallbackHighlight: String? = null
    ) {
        val book = activeBook ?: return
        val doc = openedDocument ?: return
        val unitText = currentUnitPlainText
        if (unitText.isBlank()) return

        val clampedStart = startCharOffset.coerceIn(0, unitText.length)
        val href = currentUnitHref ?: tocHrefForUnit(doc, ready.currentUnitIndex)
        val defaultSpeech = speechController as? DefaultSpeechController
        if (defaultSpeech != null) {
            val currentSettings = _uiState.value.settings
            defaultSpeech.setSpeechRate(currentSettings.ttsSpeechRate)
            defaultSpeech.setPitch(currentSettings.ttsPitch)
            defaultSpeech.startReadingUnit(
                fileHash = book.fileHash,
                unitIndex = ready.currentUnitIndex,
                unitHref = href,
                unitText = unitText,
                startCharOffset = clampedStart,
                bookLanguage = _uiState.value.bookLanguage,
                unitLanguage = currentUnitModel?.language,
                totalProgressionFn = { unitIdx, unitProg -> computeTotalProgression(unitIdx, unitProg) }
            )
        } else {
            val speakContent = unitText.substring(clampedStart).trim()
            if (speakContent.isEmpty()) return
            val prog = (clampedStart.toDouble() / unitText.length.toDouble()).coerceIn(0.0, 1.0)
            val locator = Locator(
                fileHash = book.fileHash,
                href = href,
                charOffset = clampedStart,
                progression = prog,
                totalProgression = computeTotalProgression(ready.currentUnitIndex, prog),
                highlight = fallbackHighlight ?: speakContent
            )
            speechController.speak(book.fileHash, locator)
        }
    }

    private fun handleSpeechUnitCompleted(completedFileHash: String, completedUnitIdx: Int) {
        val doc = openedDocument ?: run {
            speechController.stop()
            return
        }
        val book = activeBook ?: run {
            speechController.stop()
            return
        }
        if (completedFileHash != book.fileHash || doc.layoutKind != LayoutKind.REFLOWABLE) {
            speechController.stop()
            return
        }
        val nextUnitIdx = completedUnitIdx + 1
        if (nextUnitIdx >= doc.units) {
            speechController.stop()
            return
        }
        viewModelScope.launch {
            loadUnit(
                doc = doc,
                unitIndex = nextUnitIdx,
                targetCharOffset = 0,
                landOnLastPage = false,
                scheduleSave = true,
                autoAdvanceSpeech = true
            )
            val readyAfter = _uiState.value.contentState as? ReaderContentState.Ready
            if (readyAfter != null && readyAfter.currentUnitIndex == nextUnitIdx && currentUnitPlainText.isNotBlank()) {
                startSpeechOnLoadedUnit(readyAfter, startCharOffset = 0)
            } else if (nextUnitIdx + 1 < doc.units) {
                handleSpeechUnitCompleted(book.fileHash, nextUnitIdx)
            } else {
                speechController.stop()
            }
        }
    }

    fun jumpToBookmark(bookmark: BookAnnotation) {
        jumpToAnnotation(bookmark)
    }

    fun toggleBookmarkAtCurrentPosition() {
        val book = activeBook ?: return
        val ready = _uiState.value.contentState as? ReaderContentState.Ready ?: return
        val existing = findBookmarkOnCurrentPage(ready, _uiState.value.bookmarks)
        viewModelScope.launch {
            if (existing != null) {
                annotationRepository.deleteAnnotation(existing.id)
            } else {
                val locator = buildCurrentLocator(ready) ?: return@launch
                val snippet = buildBookmarkSnippet(ready, locator)
                annotationRepository.saveAnnotation(
                    BookAnnotation(
                        fileHash = book.fileHash,
                        kind = AnnotationKind.BOOKMARK,
                        locator = locator,
                        quotedText = snippet,
                        bookTitleSnapshot = book.title
                    )
                )
            }
        }
    }

    fun deleteBookmark(annotationId: Long) {
        deleteAnnotationById(annotationId)
    }

    fun setReaderColorMode(mode: ReaderColorMode) {
        viewModelScope.launch { settingsRepository.setReaderColorMode(mode) }
    }

    fun setReaderFont(font: ReaderFont) {
        viewModelScope.launch { settingsRepository.setReaderFont(font) }
    }

    fun selectCustomFont(fontId: String) {
        viewModelScope.launch { settingsRepository.selectCustomFont(fontId) }
    }

    fun importCustomFont(uri: Uri) {
        val importer = fontImporter ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingFont = true, fontImportError = null) }
            val result = importer.importFromUri(uri)
            result.onSuccess { imported ->
                settingsRepository.addImportedFont(imported, selectImmediately = true)
                _uiState.update { it.copy(isImportingFont = false, fontImportError = null) }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isImportingFont = false,
                        fontImportError = err.message ?: "Failed to import font"
                    )
                }
            }
        }
    }

    fun removeCustomFont(font: ImportedFont) {
        viewModelScope.launch {
            settingsRepository.removeImportedFont(font.id)
            fontImporter?.deleteFontFile(font)
        }
    }

    fun clearFontImportError() {
        _uiState.update { it.copy(fontImportError = null) }
    }

    fun setFontSizeSp(sizeSp: Float) {
        viewModelScope.launch { settingsRepository.setFontSizeSp(sizeSp) }
    }

    fun setFontWeight(weight: ReaderFontWeight) {
        viewModelScope.launch { settingsRepository.setFontWeight(weight) }
    }

    fun setLineSpacing(multiplier: Float) {
        viewModelScope.launch { settingsRepository.setLineSpacing(multiplier) }
    }

    fun setMargins(horizontalDp: Int, verticalDp: Int) {
        viewModelScope.launch { settingsRepository.setMargins(horizontalDp, verticalDp) }
    }

    fun setParagraphIndentEm(indentEm: Float) {
        viewModelScope.launch { settingsRepository.setParagraphIndentEm(indentEm) }
    }

    fun setParagraphSpacingEm(spacingEm: Float) {
        viewModelScope.launch { settingsRepository.setParagraphSpacingEm(spacingEm) }
    }

    fun setAlignment(alignment: ReaderAlignment) {
        val isArabic = _uiState.value.isCurrentBookArabic
        viewModelScope.launch {
            if (isArabic) {
                settingsRepository.setArabicAlignment(alignment)
            } else {
                settingsRepository.setAlignment(alignment)
            }
        }
    }

    fun setHyphenation(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setHyphenation(enabled) }
    }

    fun setPageTurnDirection(direction: PageTurnDirection) {
        viewModelScope.launch { settingsRepository.setPageTurnDirection(direction) }
    }

    fun setContinuousScroll(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setContinuousScroll(enabled) }
    }

    fun setBrightnessFollowSystem(followSystem: Boolean) {
        _uiState.update {
            it.copy(
                activeBrightnessFollowSystem = followSystem,
                isBrightnessGestureActive = false
            )
        }
        viewModelScope.launch { settingsRepository.setBrightnessFollowSystem(followSystem) }
    }

    fun setManualBrightness(brightness: Float) {
        val clamped = brightness.coerceIn(-0.75f, 1.0f)
        _uiState.update {
            it.copy(
                activeBrightnessFollowSystem = false,
                activeManualBrightness = clamped
            )
        }
        viewModelScope.launch { settingsRepository.setManualBrightness(clamped) }
    }

    fun adjustBrightnessByDelta(delta: Float) {
        val state = _uiState.value
        val base = if (state.activeBrightnessFollowSystem) {
            state.settings.manualBrightness.coerceIn(0.05f, 1.0f)
        } else {
            state.activeManualBrightness
        }
        val next = (base + delta).coerceIn(-0.75f, 1.0f)
        _uiState.update {
            it.copy(
                activeBrightnessFollowSystem = false,
                activeManualBrightness = next
            )
        }
    }

    fun setBrightnessGestureActive(active: Boolean) {
        val current = _uiState.value
        _uiState.update { it.copy(isBrightnessGestureActive = active) }
        if (!active && !current.activeBrightnessFollowSystem) {
            val committed = current.activeManualBrightness.coerceIn(-0.75f, 1.0f)
            viewModelScope.launch { settingsRepository.setManualBrightness(committed) }
        }
    }

    fun setReaderOrientation(orientation: ReaderOrientation) {
        viewModelScope.launch { settingsRepository.setReaderOrientation(orientation) }
    }

    fun setKeepScreenOn(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setKeepScreenOn(enabled) }
    }

    fun setVolumeKeysTurnPages(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setVolumeKeysTurnPages(enabled) }
    }

    fun onVolumeKeyTurnPage(isVolumeDown: Boolean) {
        if (!_uiState.value.settings.volumeKeysTurnPages) return
        if (isVolumeDown) nextPage() else previousPage()
    }

    fun onPause() {
        val hadPending = hasPendingProgressSave
        progressSaveJob?.cancel()
        progressSaveJob = null
        val ready = _uiState.value.contentState as? ReaderContentState.Ready ?: return
        val locator = buildCurrentLocator(ready) ?: return
        val book = activeBook ?: return
        hasPendingProgressSave = false
        if (!hadPending && locator == lastSavedLocator) return
        lastSavedLocator = locator
        libraryRepository.saveReadingProgressAsync(
            fileHash = book.fileHash,
            locator = locator,
            totalProgression = locator.totalProgression
        )
    }

    fun onBackgroundStop() {
        onPause()
        if (_uiState.value.speechSessionState.isPlaying || _uiState.value.speechState.isSpeaking) {
            speechController.pause()
        }
    }

    private fun scheduleProgressSave() {
        hasPendingProgressSave = true
        progressSaveJob?.cancel()
        progressSaveJob = viewModelScope.launch {
            delay(debounceSaveDelayMs)
            persistProgressNow()
        }
    }

    private suspend fun persistProgressNow() {
        val book = activeBook ?: return
        val ready = _uiState.value.contentState as? ReaderContentState.Ready ?: return
        val locator = buildCurrentLocator(ready) ?: return
        hasPendingProgressSave = false
        if (locator == lastSavedLocator) return
        libraryRepository.saveReadingProgress(
            fileHash = book.fileHash,
            locator = locator,
            totalProgression = locator.totalProgression
        )
        lastSavedLocator = locator
    }

    private fun buildCurrentLocator(ready: ReaderContentState.Ready): Locator? {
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

    private fun buildBookmarkSnippet(ready: ReaderContentState.Ready, locator: Locator): String {
        val text = currentUnitPlainText
        if (text.isEmpty()) return ready.unitTitle ?: _uiState.value.bookTitle
        val start = (locator.charOffset ?: 0).coerceIn(0, text.length)
        val end = (start + 96).coerceAtMost(text.length)
        val excerpt = text.substring(start, end).replace(Regex("""\s+"""), " ").trim()
        return excerpt.ifEmpty { ready.unitTitle ?: _uiState.value.bookTitle }
    }

    private suspend fun loadUnit(
        doc: OpenedDocument,
        unitIndex: Int,
        targetCharOffset: Int,
        landOnLastPage: Boolean,
        scheduleSave: Boolean,
        autoAdvanceSpeech: Boolean = false
    ) {
        if (!autoAdvanceSpeech &&
            _uiState.value.speechSessionState.isActive &&
            _uiState.value.speechSessionState.unitIndex != unitIndex
        ) {
            speechController.stop()
        }
        val existingReady = _uiState.value.contentState as? ReaderContentState.Ready
        val settings = _uiState.value.settings
        _uiState.update {
            it.copy(
                contentState = ReaderContentState.Ready(
                    layoutKind = doc.layoutKind,
                    currentUnitIndex = unitIndex,
                    totalUnits = doc.units,
                    toc = doc.toc,
                    unitTitle = tocTitleForUnit(doc, unitIndex),
                    currentPageInUnit = existingReady?.currentPageInUnit ?: 0,
                    totalPagesInUnit = existingReady?.totalPagesInUnit ?: 1,
                    currentCharOffset = targetCharOffset,
                    totalProgression = existingReady?.totalProgression ?: 0.0,
                    isRtlContent = existingReady?.isRtlContent ?: false,
                    isRtlPageTurn = existingReady?.isRtlPageTurn ?: false,
                    paginatedUnit = existingReady?.paginatedUnit,
                    pageBitmap = existingReady?.pageBitmap,
                    isLoadingUnit = true
                )
            )
        }

        if (doc.layoutKind == LayoutKind.PAGED) {
            val renderer = doc as? PagedPageRenderer
            val targetW = viewportMetrics.widthPx.coerceAtLeast(320)
            val targetH = viewportMetrics.heightPx.coerceAtLeast(320)
            val viewportChanged = pagedDecodeViewportWidthPx != targetW || pagedDecodeViewportHeightPx != targetH
            if (viewportChanged) {
                pagedBitmapLru.clear()
                pagedDecodeViewportWidthPx = targetW
                pagedDecodeViewportHeightPx = targetH
            }

            val cachedBitmap = pagedBitmapLru[unitIndex]
            val bitmap = cachedBitmap ?: try {
                renderer?.renderPage(
                    index = unitIndex,
                    maxWidthPx = targetW,
                    maxHeightPx = targetH
                )?.also { decoded ->
                    pagedBitmapLru[unitIndex] = decoded
                    pagedAspectRatios.putIfAbsent(
                        unitIndex,
                        decoded.width.toFloat() / decoded.height.coerceAtLeast(1).toFloat()
                    )
                }
            } catch (err: Throwable) {
                handleDocumentReadFailure(err, wasAlreadyOpen = true)
                return
            }

            val totalProg = if (doc.units > 1) {
                (unitIndex.toDouble() / (doc.units - 1).toDouble()).coerceIn(0.0, 1.0)
            } else {
                1.0
            }
            val ready = ReaderContentState.Ready(
                layoutKind = LayoutKind.PAGED,
                currentUnitIndex = unitIndex,
                totalUnits = doc.units,
                toc = doc.toc,
                unitTitle = tocTitleForUnit(doc, unitIndex),
                currentPageInUnit = 0,
                totalPagesInUnit = 1,
                currentCharOffset = 0,
                totalProgression = totalProg,
                isRtlContent = false,
                isRtlPageTurn = resolvePagedPageTurnRtl(settings.pageTurnDirection, doc),
                paginatedUnit = null,
                pageBitmap = bitmap,
                pagedBitmaps = pagedBitmapLru.toMap(),
                pagedAspectRatios = pagedAspectRatios.toMap(),
                pagedThumbnails = pagedThumbnailLru.toMap(),
                isLoadingUnit = false
            )
            _uiState.update { state ->
                state.copy(
                    contentState = ready,
                    isCurrentPositionBookmarked = isBookmarkedOnCurrentPage(ready, state.bookmarks)
                )
            }
            if (renderer != null) {
                prefetchPagedNeighbors(doc, renderer, unitIndex, targetW, targetH)
            }
            if (scheduleSave) {
                scheduleProgressSave()
            }
            return
        }

        val provider = doc as? ReflowableBookProvider
        val unitModel = try {
            if (provider != null) {
                provider.unitDocument(unitIndex)
            } else {
                val raw = withContext(Dispatchers.IO) { doc.unitText(unitIndex) }
                BookUnit(
                    id = "unit_$unitIndex",
                    href = tocHrefForUnit(doc, unitIndex) ?: "unit_$unitIndex",
                    title = tocTitleForUnit(doc, unitIndex),
                    blocks = raw.split(Regex("""\n{2,}""")).map { it.trim() }.filter { it.isNotEmpty() }
                        .map { app.bookera.engines.model.BookBlock.Paragraph(listOf(app.bookera.engines.model.TextSpan(it))) }
                )
            }
        } catch (err: Throwable) {
            handleDocumentReadFailure(err, wasAlreadyOpen = true)
            return
        }

        currentUnitModel = unitModel
        currentUnitPlainText = unitModel.toPlainText()
        currentUnitHref = unitModel.href.takeIf { it.isNotBlank() } ?: tocHrefForUnit(doc, unitIndex)

        val isRtlContent = isUnitOrBookRtl(unitModel, currentUnitPlainText)
        _uiState.update { it.copy(isCurrentBookArabic = isRtlContent) }

        repaginateJob?.cancel()
        val generation = ++paginationGeneration
        // Viewport and settings changes don't repaginate while a unit loads, so lay out again here until
        // the result matches the latest ones.
        var layoutMetrics: ViewportMetrics
        var layoutSettings: AppSettings
        var paginated: PaginatedUnit
        do {
            layoutMetrics = viewportMetrics
            layoutSettings = _uiState.value.settings
            paginated = paginator.paginate(
                unitModel,
                buildReflowSettings(layoutSettings, layoutMetrics, isRtlContent)
            )
            if (generation != paginationGeneration) return
        } while (viewportMetrics != layoutMetrics || _uiState.value.settings != layoutSettings)
        val isRtlTurn = resolvePageTurnRtl(layoutSettings.pageTurnDirection, isRtlContent)

        val resolvedPageIndex = if (landOnLastPage) {
            (paginated.pageCount - 1).coerceAtLeast(0)
        } else {
            paginated.pageForCharOffset(targetCharOffset)
        }
        val resolvedCharOffset = if (landOnLastPage) {
            paginated.charOffsetForPage(resolvedPageIndex)
        } else {
            targetCharOffset.coerceIn(0, currentUnitPlainText.length)
        }

        val unitProg = if (currentUnitPlainText.isNotEmpty()) {
            (resolvedCharOffset.toDouble() / currentUnitPlainText.length.toDouble()).coerceIn(0.0, 1.0)
        } else {
            0.0
        }
        val totalProg = computeTotalProgression(unitIndex, unitProg)

        val ready = ReaderContentState.Ready(
            layoutKind = LayoutKind.REFLOWABLE,
            currentUnitIndex = unitIndex,
            totalUnits = doc.units,
            toc = doc.toc,
            unitTitle = unitModel.title?.takeIf { it.isNotBlank() } ?: tocTitleForUnit(doc, unitIndex),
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

        _uiState.update { state ->
            state.copy(
                contentState = ready,
                activeSelection = null,
                selectedText = "",
                showNoteDialogForSelection = false,
                currentUnitHighlights = computeHighlightsForUnit(ready, state.quotesAndNotes),
                currentUnitSearchMatches = computeSearchMatchesForUnit(
                    ready = ready,
                    results = state.searchResults,
                    activeIndex = state.activeSearchResultIndex
                ),
                isCurrentPositionBookmarked = isBookmarkedOnCurrentPage(ready, state.bookmarks)
            )
        }

        if (scheduleSave) {
            scheduleProgressSave()
        }
    }

    private fun repaginatePreservingCharOffset() {
        val unit = currentUnitModel ?: return
        val ready = _uiState.value.contentState as? ReaderContentState.Ready ?: return
        // loadUnit picks up the latest viewport and settings itself; replacing its result here would lose
        // the target page and the new unit's details.
        if (ready.isLoadingUnit) return
        val settings = _uiState.value.settings
        val metrics = viewportMetrics
        val generation = ++paginationGeneration

        repaginateJob?.cancel()
        repaginateJob = viewModelScope.launch {
            val reflowSettings = buildReflowSettings(settings, metrics, ready.isRtlContent)
            val paginated = paginator.paginate(unit, reflowSettings)
            if (generation != paginationGeneration) return@launch
            val latestReady = _uiState.value.contentState as? ReaderContentState.Ready ?: return@launch
            if (latestReady.isLoadingUnit || latestReady.currentUnitIndex != ready.currentUnitIndex) return@launch

            val latestAnchor = latestReady.currentCharOffset.coerceIn(0, currentUnitPlainText.length)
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
            _uiState.update { state ->
                state.copy(
                    contentState = updatedReady,
                    isCurrentPositionBookmarked = isBookmarkedOnCurrentPage(updatedReady, state.bookmarks)
                )
            }
        }
    }

    private fun updatePageTurnDirectionOnly(settings: AppSettings) {
        val ready = _uiState.value.contentState as? ReaderContentState.Ready ?: return
        val doc = openedDocument
        val isRtlTurn = if (ready.layoutKind == LayoutKind.PAGED && doc != null) {
            resolvePagedPageTurnRtl(settings.pageTurnDirection, doc)
        } else {
            resolvePageTurnRtl(settings.pageTurnDirection, ready.isRtlContent)
        }
        _uiState.update {
            it.copy(contentState = ready.copy(isRtlPageTurn = isRtlTurn))
        }
    }

    private fun resolvePagedPageTurnRtl(setting: PageTurnDirection, doc: OpenedDocument): Boolean =
        when (setting) {
            PageTurnDirection.RTL -> true
            PageTurnDirection.LTR -> false
            PageTurnDirection.AUTO -> (doc as? PagedReadingDirectionHint)?.preferRtlPageOrder == true
        }

    private fun prefetchPagedNeighbors(
        doc: OpenedDocument,
        renderer: PagedPageRenderer,
        centerIndex: Int,
        targetW: Int,
        targetH: Int
    ) {
        pagedPrefetchJob?.cancel()
        val candidates = listOf(centerIndex + 1, centerIndex - 1)
            .filter { it in 0 until doc.units && !pagedBitmapLru.containsKey(it) }
        if (candidates.isEmpty()) return

        pagedPrefetchJob = viewModelScope.launch {
            for (neighborIdx in candidates) {
                if (openedDocument !== doc) break
                val latestReady = _uiState.value.contentState as? ReaderContentState.Ready
                if (latestReady != null && latestReady.currentUnitIndex != centerIndex) break
                val decoded = runCatching {
                    renderer.renderPage(neighborIdx, maxWidthPx = targetW, maxHeightPx = targetH)
                }.getOrElse { err ->
                    if (err is BookFileUnavailableException && openedDocument === doc) {
                        handleDocumentReadFailure(err, wasAlreadyOpen = true)
                    }
                    null
                }
                if (decoded != null && openedDocument === doc) {
                    pagedBitmapLru[neighborIdx] = decoded
                    // Re-touch centerIndex so it remains MRU in the 3-page LRU cache
                    pagedBitmapLru[centerIndex]
                    pagedAspectRatios.putIfAbsent(
                        neighborIdx,
                        decoded.width.toFloat() / decoded.height.coerceAtLeast(1).toFloat()
                    )
                    syncPagedCachesToUiState()
                }
            }
        }
    }

    private fun syncPagedCachesToUiState() {
        _uiState.update { state ->
            val ready = state.contentState as? ReaderContentState.Ready ?: return@update state
            if (ready.layoutKind != LayoutKind.PAGED) return@update state
            val activeBitmap = pagedBitmapLru[ready.currentUnitIndex] ?: ready.pageBitmap
            state.copy(
                contentState = ready.copy(
                    pageBitmap = activeBitmap,
                    pagedBitmaps = pagedBitmapLru.toMap(),
                    pagedAspectRatios = pagedAspectRatios.toMap(),
                    pagedThumbnails = pagedThumbnailLru.toMap()
                )
            )
        }
    }

    private fun clearPagedCaches() {
        pagedPrefetchJob?.cancel()
        pagedPrefetchJob = null
        pagedBitmapLru.clear()
        pagedAspectRatios.clear()
        pagedThumbnailLru.clear()
        inFlightPageDecodes.clear()
        inFlightThumbDecodes.clear()
        inFlightAspectRatios.clear()
        pagedDecodeViewportWidthPx = 0
        pagedDecodeViewportHeightPx = 0
    }

    private suspend fun buildReflowSettings(
        settings: AppSettings,
        metrics: ViewportMetrics,
        isArabicBook: Boolean = _uiState.value.isCurrentBookArabic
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
        val bookLang = _uiState.value.bookLanguage?.lowercase()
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
                val bookLang = _uiState.value.bookLanguage?.lowercase()
                val bookIsArabic = bookLang != null &&
                    (bookLang == "ar" || bookLang.startsWith("ar-") || bookLang.startsWith("ar_"))
                bookIsArabic || isRtlContent
            }
        }

    private fun computeTotalProgression(unitIndex: Int, unitProgression: Double): Double {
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

    private fun findBookmarkOnCurrentPage(
        ready: ReaderContentState.Ready?,
        bookmarks: List<BookAnnotation>
    ): BookAnnotation? {
        if (ready == null || bookmarks.isEmpty()) return null
        val doc = openedDocument
        val activeHref = currentUnitHref ?: doc?.let { tocHrefForUnit(it, ready.currentUnitIndex) }
        if (ready.layoutKind == LayoutKind.PAGED) {
            return bookmarks.firstOrNull { it.locator.page == ready.currentUnitIndex }
        }
        val paginated = ready.paginatedUnit
        val page = paginated?.pages?.getOrNull(ready.currentPageInUnit)
        return bookmarks.firstOrNull { bm ->
            val sameUnit = bm.locator.href == activeHref ||
                (bm.locator.href == null && doc != null && resolveUnitIndex(doc, bm.locator) == ready.currentUnitIndex)
            if (!sameUnit) return@firstOrNull false
            val offset = bm.locator.charOffset ?: 0
            if (page != null) {
                offset in page.startCharOffset..page.endCharOffset
            } else {
                offset == ready.currentCharOffset
            }
        }
    }

    private fun isBookmarkedOnCurrentPage(
        ready: ReaderContentState.Ready?,
        bookmarks: List<BookAnnotation>
    ): Boolean = findBookmarkOnCurrentPage(ready, bookmarks) != null

    private fun parseInitialLocator(): Locator? {
        val raw = initialLocatorJson ?: return null
        return runCatching { Json.decodeFromString<Locator>(raw) }.getOrNull()
    }

    private fun resolveUnitIndex(doc: OpenedDocument, locator: Locator?): Int {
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

    private fun tocTitleForUnit(doc: OpenedDocument, unitIndex: Int): String? {
        if (doc.toc.isEmpty() || doc.units <= 0) return null
        if (doc.layoutKind == LayoutKind.PAGED) {
            return doc.toc.firstOrNull { it.locator.page == unitIndex }?.title
        }
        val targetProg = if (doc.units > 1) {
            unitIndex.toDouble() / (doc.units - 1).toDouble()
        } else {
            0.0
        }
        return doc.toc.minByOrNull { kotlin.math.abs(it.locator.totalProgression - targetProg) }?.title
    }

    private fun tocHrefForUnit(doc: OpenedDocument, unitIndex: Int): String? {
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

    private suspend fun reanchorBookAnnotations(doc: OpenedDocument, bookFileHash: String) {
        val existing = annotationRepository.getAnnotationsForBook(bookFileHash)
        if (existing.isEmpty()) return

        for (ann in existing) {
            if (ann.kind != AnnotationKind.HIGHLIGHT && ann.kind != AnnotationKind.NOTE) continue
            val targetHighlight = ann.locator.highlight?.takeIf { it.isNotEmpty() }
                ?: ann.quotedText?.takeIf { it.isNotEmpty() }
                ?: continue

            val unitIndex = resolveUnitIndex(doc, ann.locator)
            val unitText = withContext(Dispatchers.IO) {
                runCatching { doc.unitText(unitIndex) }.getOrDefault("")
            }
            val probeLocator = if (ann.locator.highlight.isNullOrEmpty()) {
                ann.locator.copy(highlight = targetHighlight)
            } else {
                ann.locator
            }
            val resolvedStart = withContext(Dispatchers.IO) {
                runCatching { doc.resolve(probeLocator) }.getOrDefault(probeLocator)
            }
            val isAnchored = ReaderTextUtils.isHighlightAnchored(
                unitText = unitText,
                locator = resolvedStart.copy(highlight = targetHighlight)
            )

            if (!isAnchored) {
                if (!ann.isOrphaned) {
                    annotationRepository.updateAnnotation(
                        ann.copy(
                            isOrphaned = true,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
            } else {
                val resolvedStartOffset = (resolvedStart.charOffset ?: 0).coerceIn(0, unitText.length)
                val resolvedEndOffset = (resolvedStartOffset + targetHighlight.length).coerceAtMost(unitText.length)
                val endProg = if (unitText.isNotEmpty()) {
                    (resolvedEndOffset.toDouble() / unitText.length.toDouble()).coerceIn(0.0, 1.0)
                } else {
                    0.0
                }
                val newEndLocator = (ann.endLocator ?: resolvedStart).copy(
                    href = resolvedStart.href ?: ann.locator.href,
                    charOffset = resolvedEndOffset,
                    progression = endProg,
                    totalProgression = computeTotalProgression(unitIndex, endProg),
                    textBefore = resolvedStart.textBefore,
                    highlight = targetHighlight,
                    textAfter = resolvedStart.textAfter
                )
                val changed = ann.isOrphaned ||
                    ann.locator.charOffset != resolvedStart.charOffset ||
                    ann.endLocator?.charOffset != newEndLocator.charOffset
                if (changed) {
                    annotationRepository.updateAnnotation(
                        ann.copy(
                            locator = resolvedStart,
                            endLocator = newEndLocator,
                            isOrphaned = false,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
            }
        }
    }

    private fun computeHighlightsForUnit(
        ready: ReaderContentState.Ready?,
        annotations: List<BookAnnotation>
    ): List<HighlightRenderRange> {
        if (ready == null || ready.layoutKind != LayoutKind.REFLOWABLE || annotations.isEmpty()) {
            return emptyList()
        }
        val doc = openedDocument
        val activeHref = currentUnitHref ?: doc?.let { tocHrefForUnit(it, ready.currentUnitIndex) }
        return annotations.mapNotNull { ann ->
            if (ann.isOrphaned) return@mapNotNull null
            if (ann.kind != AnnotationKind.HIGHLIGHT && ann.kind != AnnotationKind.NOTE) return@mapNotNull null
            val sameUnit = when {
                ann.locator.href != null && activeHref != null -> ann.locator.href == activeHref
                doc != null -> resolveUnitIndex(doc, ann.locator) == ready.currentUnitIndex
                else -> false
            }
            if (!sameUnit) return@mapNotNull null
            val start = (ann.locator.charOffset ?: return@mapNotNull null).coerceAtLeast(0)
            val fallbackLen = ann.locator.highlight?.length ?: ann.quotedText?.length ?: 0
            val end = ann.endLocator?.charOffset ?: (start + fallbackLen)
            if (end <= start) return@mapNotNull null
            HighlightRenderRange(
                annotation = ann,
                startOffset = start,
                endOffset = end,
                colorKey = ann.colorKey,
                hasNote = !ann.noteText.isNullOrBlank()
            )
        }
    }

    private fun computeSearchMatchesForUnit(
        ready: ReaderContentState.Ready?,
        results: List<Locator>,
        activeIndex: Int
    ): List<SearchRenderRange> {
        if (ready == null || ready.layoutKind != LayoutKind.REFLOWABLE || results.isEmpty()) {
            return emptyList()
        }
        val doc = openedDocument
        val activeHref = currentUnitHref ?: doc?.let { tocHrefForUnit(it, ready.currentUnitIndex) }
        return results.mapIndexedNotNull { idx, loc ->
            val sameUnit = when {
                loc.href != null && activeHref != null -> loc.href == activeHref
                doc != null -> resolveUnitIndex(doc, loc) == ready.currentUnitIndex
                else -> false
            }
            if (!sameUnit) return@mapIndexedNotNull null
            val start = loc.charOffset ?: return@mapIndexedNotNull null
            val len = loc.highlight?.length?.coerceAtLeast(1) ?: return@mapIndexedNotNull null
            SearchRenderRange(
                matchIndex = idx,
                startOffset = start,
                endOffset = start + len,
                isActive = idx == activeIndex
            )
        }
    }

    override fun onCleared() {
        onPause()
        (speechController as? DefaultSpeechController)?.removeUnitCompletedListener(fileHash)
        speechController.stop()
        progressSaveJob?.cancel()
        repaginateJob?.cancel()
        pagedPrefetchJob?.cancel()
        backChipHideJob?.cancel()
        clearPagedCaches()
        openedDocument?.let { doc ->
            runCatching { doc.close() }
        }
        openedDocument = null
        super.onCleared()
    }

    class Factory(
        private val fileHash: String,
        private val initialLocatorJson: String?,
        private val libraryRepository: LibraryRepository,
        private val engineRegistry: EngineRegistry,
        private val settingsRepository: SettingsRepository,
        private val annotationRepository: AnnotationRepository,
        private val appContext: Context,
        private val customFontImporter: CustomFontImporter = CustomFontImporter(appContext),
        private val speechController: SpeechController = DefaultSpeechController(appContext),
        private val transientBook: LibraryBook? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ReaderViewModel(
                fileHash = fileHash,
                initialLocatorJson = initialLocatorJson,
                libraryRepository = libraryRepository,
                engineRegistry = engineRegistry,
                settingsRepository = settingsRepository,
                annotationRepository = annotationRepository,
                typefaceProvider = { font -> ReaderFontResolver.resolveTypeface(appContext, font) },
                customTypefaceProvider = { font -> ReaderFontResolver.resolveCustomTypeface(font.filePath) },
                fontImporter = customFontImporter,
                speechController = speechController,
                sourceAccessibilityChecker = { source ->
                    BookSourceOpener.isSourceAccessible(appContext, source)
                },
                transientBook = transientBook
            ) as T
        }
    }
}
