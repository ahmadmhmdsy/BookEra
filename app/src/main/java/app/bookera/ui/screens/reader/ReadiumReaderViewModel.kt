package app.bookera.ui.screens.reader

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.bookera.core.contracts.Locator
import app.bookera.core.contracts.TocEntry
import app.bookera.data.fonts.CustomFontImporter
import app.bookera.data.repository.AnnotationRepository
import app.bookera.data.repository.LibraryRepository
import app.bookera.data.repository.SettingsRepository
import app.bookera.domain.model.AppSettings
import app.bookera.domain.model.BookAnnotation
import app.bookera.domain.model.ImportedFont
import app.bookera.domain.model.PageTurnDirection
import app.bookera.domain.model.ReaderAlignment
import app.bookera.domain.model.ReaderColorMode
import app.bookera.domain.model.ReaderFont
import app.bookera.domain.model.ReaderFontWeight
import app.bookera.domain.model.ReaderOrientation
import app.bookera.engines.readium.ReadiumBook
import app.bookera.engines.readium.ReadiumLocatorMapper
import app.bookera.engines.readium.ReadiumPublicationLoader
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator as ReadiumLocator
import org.readium.r2.shared.publication.ReadingProgression as R2ReadingProgression
import org.readium.r2.shared.publication.services.positions

internal data class ReadiumReaderUiState(
    val isLoading: Boolean = true,
    val error: String? = null,
    val book: ReadiumBook? = null,
    val settings: AppSettings = AppSettings(),
    val toc: List<TocEntry> = emptyList(),
    val initialLocator: Locator? = null,
    val currentLocator: Locator? = null,
    val chapterTitle: String? = null,
    val totalProgression: Double = 0.0,
    val isRtl: Boolean = false,
    val isArabicBook: Boolean = false,
    val isBarsVisible: Boolean = true,
    val isContentsOpen: Boolean = false,
    val isSettingsOpen: Boolean = false,
    val isImportingFont: Boolean = false,
    val fontImportError: String? = null,
    val bookmarks: List<BookAnnotation> = emptyList(),
    val quotesAndNotes: List<BookAnnotation> = emptyList(),
    val isCurrentPositionBookmarked: Boolean = false
) {
    val bookTitle: String
        get() = book?.title.orEmpty()
}

/**
 * Drives the Readium navigator: opens the publication, maps settings and locations, and saves
 * reading progress. The fragment itself is owned by the Compose host and attached here only so
 * page turns and TOC jumps can be forwarded.
 */
@OptIn(ExperimentalReadiumApi::class)
internal class ReadiumReaderViewModel(
    private val uri: String,
    private val fileHash: String,
    private val initialLocatorJson: String?,
    private val libraryRepository: LibraryRepository,
    private val settingsRepository: SettingsRepository,
    private val annotationRepository: AnnotationRepository,
    private val customFontImporter: CustomFontImporter?,
    private val loader: ReadiumPublicationLoader,
    private val debounceSaveDelayMs: Long = 800L
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReadiumReaderUiState())
    val uiState: StateFlow<ReadiumReaderUiState> = _uiState.asStateFlow()

    private var navigator: EpubNavigatorFragment? = null
    private var openJob: Job? = null
    private var progressJob: Job? = null
    private var settingsJob: Job? = null
    private var generation = 0
    private var pendingLocator: Locator? = null
    private var lastSavedLocator: Locator? = null
    private var hasPendingProgressSave = false
    private var initialBookEraLocator: Locator? = null
    private val retiredBooks = mutableListOf<ReadiumBook>()

    init {
        initialBookEraLocator = decodeInitialLocator()
        observeSettings()
        openBook(preserveBookEraLocator = null, preserveReadiumLocator = null)
    }

    private fun decodeInitialLocator(): Locator? {
        val fromRoute = initialLocatorJson?.let { encoded ->
            runCatching { Json.decodeFromString<Locator>(encoded) }.getOrNull()
        }
        if (fromRoute != null) return fromRoute
        return null
    }

    private fun observeSettings() {
        settingsJob = viewModelScope.launch {
            settingsRepository.settings.collect { newSettings ->
                val old = _uiState.value
                val book = old.book
                _uiState.update {
                    it.copy(
                        settings = newSettings,
                        isRtl = computeIsRtl(newSettings, book),
                        isArabicBook = isArabicBook(book)
                    )
                }
                val signatureChanged = book != null && book.importedFontSignature != importedSignature(newSettings)
                if (signatureChanged && old.error == null) {
                    reopenWithFonts(newSettings)
                }
            }
        }
    }

    private fun reopenWithFonts(settings: AppSettings) {
        val preserveBookEra = pendingLocator ?: initialBookEraLocator
        openBook(
            preserveBookEraLocator = preserveBookEra,
            preserveReadiumLocator = navigator?.currentLocator?.value
        )
    }

    private fun openBook(preserveBookEraLocator: Locator?, preserveReadiumLocator: ReadiumLocator?) {
        openJob?.cancel()
        openJob = viewModelScope.launch {
            // Resolve the initial position once: route locator, else saved progress.
            if (initialBookEraLocator == null) {
                initialBookEraLocator = preserveBookEraLocator
                    ?: libraryRepository.getReadingProgress(fileHash)?.locator
            }
            val settings = _uiState.value.settings
            val nextGeneration = ++generation
            _uiState.update { it.copy(isLoading = true, error = null) }
            val result = loader.open(
                uri = uri,
                fileHash = fileHash,
                fallbackTitle = _uiState.value.book?.title ?: "",
                fallbackAuthor = null,
                importedFonts = settings.importedFonts,
                generation = nextGeneration
            )
            result.onSuccess { book ->
                val previous = _uiState.value.book
                if (previous != null && previous !== book) {
                    retiredBooks.add(previous)
                }
                val mapper = ReadiumLocatorMapper(book.publication, fileHash)
                val targetLocator: ReadiumLocator? = when {
                    preserveBookEraLocator != null -> mapper.toReadium(preserveBookEraLocator)
                    initialBookEraLocator != null -> mapper.toReadium(initialBookEraLocator!!)
                    else -> null
                }
                val mappedLocator = when {
                    preserveReadiumLocator != null -> mapper.toBookEra(preserveReadiumLocator)
                    targetLocator != null -> mapper.toBookEra(targetLocator)
                    else -> null
                }
                val toc = mapper.toc()
                pendingLocator = mappedLocator
                initialBookEraLocator = initialBookEraLocator ?: mappedLocator
                val newSettings = _uiState.value.settings
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = null,
                        book = book,
                        toc = toc,
                        initialLocator = mappedLocator,
                        currentLocator = mappedLocator,
                        chapterTitle = mappedLocator?.let { loc -> chapterTitleFor(loc, toc, book) },
                        totalProgression = mappedLocator?.totalProgression ?: 0.0,
                        settings = newSettings,
                        isRtl = computeIsRtl(newSettings, book),
                        isArabicBook = isArabicBook(book)
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = err.message ?: "Could not open this book",
                        book = null
                    )
                }
            }
        }
    }

    private fun importedSignature(settings: AppSettings): List<String> =
        settings.importedFonts.map { "${it.id}:${it.filePath}" }

    private fun isArabicBook(book: ReadiumBook?): Boolean =
        book?.languageTag?.let { ReadiumPreferencesMapper.isRtlLanguage(it) } == true

    private fun computeIsRtl(settings: AppSettings, book: ReadiumBook?): Boolean {
        val metadataRtl = book?.publication?.metadata?.readingProgression == R2ReadingProgression.RTL
        return ReadiumPreferencesMapper.effectiveRtl(
            direction = settings.pageTurnDirection,
            metadataRtl = metadataRtl,
            languageTag = book?.languageTag
        )
    }

    private fun chapterTitleFor(locator: Locator, toc: List<TocEntry>, book: ReadiumBook): String? {
        val target = locator.href?.substringBefore('#') ?: return null
        val fromToc = toc.lastOrNull { it.locator.href?.substringBefore('#') == target }
        if (fromToc != null) return fromToc.title
        val link = book.publication.readingOrder.firstOrNull { it.href.toString() == target }
        return link?.title?.takeIf { it.isNotBlank() }
            ?: target.substringAfterLast('/').substringBeforeLast('.')
    }

    fun retry() {
        openBook(
            preserveBookEraLocator = pendingLocator ?: initialBookEraLocator,
            preserveReadiumLocator = null
        )
    }

    /** Called by the fragment host when a new navigator fragment is ready. */
    fun attachNavigator(fragment: EpubNavigatorFragment) {
        navigator = fragment
        if (retiredBooks.isNotEmpty()) {
            retiredBooks.forEach { it.close() }
            retiredBooks.clear()
        }
    }

    fun detachNavigator(fragment: EpubNavigatorFragment) {
        if (navigator === fragment) navigator = null
    }

    fun onReadiumLocatorChanged(locator: ReadiumLocator?) {
        val book = _uiState.value.book ?: return
        if (locator == null) return
        val mapper = ReadiumLocatorMapper(book.publication, fileHash)
        val mapped = mapper.toBookEra(locator)
        pendingLocator = mapped
        hasPendingProgressSave = true
        _uiState.update { state ->
            state.copy(
                currentLocator = mapped,
                chapterTitle = chapterTitleFor(mapped, state.toc, book),
                totalProgression = mapped.totalProgression
            )
        }
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            delay(debounceSaveDelayMs)
            persistProgressNow()
        }
    }

    private suspend fun persistProgressNow() {
        val locator = pendingLocator ?: return
        if (!hasPendingProgressSave && locator == lastSavedLocator) return
        hasPendingProgressSave = false
        lastSavedLocator = locator
        libraryRepository.saveReadingProgress(
            fileHash = fileHash,
            locator = locator,
            totalProgression = locator.totalProgression
        )
    }

    fun onPause() {
        progressJob?.cancel()
        progressJob = null
        val locator = pendingLocator ?: return
        if (!hasPendingProgressSave && locator == lastSavedLocator) return
        hasPendingProgressSave = false
        lastSavedLocator = locator
        libraryRepository.saveReadingProgressAsync(
            fileHash = fileHash,
            locator = locator,
            totalProgression = locator.totalProgression
        )
    }

    override fun onCleared() {
        onPause()
        progressJob?.cancel()
        navigator = null
        retiredBooks.forEach { it.close() }
        retiredBooks.clear()
        _uiState.value.book?.close()
        super.onCleared()
    }

    fun toggleBars() = _uiState.update { it.copy(isBarsVisible = !it.isBarsVisible) }

    fun setBarsVisible(visible: Boolean) = _uiState.update { it.copy(isBarsVisible = visible) }

    fun onTapZone(zone: TapZone) {
        when (zone) {
            TapZone.CENTER -> toggleBars()
            TapZone.LEFT -> if (_uiState.value.isRtl) nextPage() else previousPage()
            TapZone.RIGHT -> if (_uiState.value.isRtl) previousPage() else nextPage()
        }
    }

    fun onVolumeKeyTurnPage(isVolumeDown: Boolean) {
        if (!_uiState.value.settings.volumeKeysTurnPages) return
        if (isVolumeDown) nextPage() else previousPage()
    }

    fun nextPage() {
        navigator?.goForward(animated = true)
    }

    fun previousPage() {
        navigator?.goBackward(animated = true)
    }

    fun goTo(locator: Locator) {
        val book = _uiState.value.book ?: return
        val target = ReadiumLocatorMapper(book.publication, fileHash).toReadium(locator) ?: return
        navigator?.go(target, animated = true)
    }

    fun onSelectTocEntry(entry: TocEntry) {
        _uiState.update { it.copy(isContentsOpen = false) }
        goTo(entry.locator)
    }

    fun seekToProgression(fraction: Double) {
        val book = _uiState.value.book ?: return
        val clamped = fraction.coerceIn(0.0, 1.0)
        viewModelScope.launch {
            val positions = runCatching { book.publication.positions() }.getOrDefault(emptyList())
            val target = positions.minByOrNull { position ->
                kotlin.math.abs((position.locations.totalProgression ?: 0.0) - clamped)
            } ?: return@launch
            navigator?.go(target, animated = false)
        }
    }

    fun openContents() = _uiState.update { it.copy(isContentsOpen = true, isBarsVisible = true) }

    fun dismissContents() = _uiState.update { it.copy(isContentsOpen = false) }

    fun openSettings() = _uiState.update { it.copy(isSettingsOpen = true, isBarsVisible = true) }

    fun dismissSettings() = _uiState.update { it.copy(isSettingsOpen = false) }

    // Bookmarks and notes arrive with T14b; the sheet still needs empty lists and no-op handlers.
    fun toggleBookmarkAtCurrentPosition() = Unit

    fun jumpToAnnotation(annotation: BookAnnotation) = Unit

    fun editAnnotation(annotation: BookAnnotation) = Unit

    fun deleteAnnotation(annotationId: Long) = Unit

    // Settings
    fun setReaderColorMode(mode: ReaderColorMode) = launchSettings { setReaderColorMode(mode) }

    fun setReaderFont(font: ReaderFont) = launchSettings { setReaderFont(font) }

    fun selectCustomFont(fontId: String) = launchSettings { selectCustomFont(fontId) }

    fun importCustomFont(uri: Uri) {
        val importer = customFontImporter ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingFont = true, fontImportError = null) }
            importer.importFromUri(uri)
                .onSuccess { imported ->
                    settingsRepository.addImportedFont(imported, selectImmediately = true)
                    _uiState.update { it.copy(isImportingFont = false, fontImportError = null) }
                }
                .onFailure { err ->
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
            customFontImporter?.deleteFontFile(font)
        }
    }

    fun clearFontImportError() = _uiState.update { it.copy(fontImportError = null) }

    fun setFontSizeSp(sizeSp: Float) = launchSettings { setFontSizeSp(sizeSp) }

    fun setFontWeight(weight: ReaderFontWeight) = launchSettings { setFontWeight(weight) }

    fun setLineSpacing(multiplier: Float) = launchSettings { setLineSpacing(multiplier) }

    fun setMargins(horizontalDp: Int, verticalDp: Int) =
        launchSettings { setMargins(horizontalDp, verticalDp) }

    fun setParagraphIndentEm(indentEm: Float) = launchSettings { setParagraphIndentEm(indentEm) }

    fun setParagraphSpacingEm(spacingEm: Float) = launchSettings { setParagraphSpacingEm(spacingEm) }

    fun setAlignment(alignment: ReaderAlignment) {
        val isArabic = _uiState.value.isArabicBook
        launchSettings {
            if (isArabic) setArabicAlignment(alignment) else setAlignment(alignment)
        }
    }

    fun setHyphenation(enabled: Boolean) = launchSettings { setHyphenation(enabled) }

    fun setPageTurnDirection(direction: PageTurnDirection) =
        launchSettings { setPageTurnDirection(direction) }

    fun setContinuousScroll(enabled: Boolean) = launchSettings { setContinuousScroll(enabled) }

    fun setBrightnessFollowSystem(followSystem: Boolean) =
        launchSettings { setBrightnessFollowSystem(followSystem) }

    fun setManualBrightness(brightness: Float) = launchSettings { setManualBrightness(brightness) }

    fun setReaderOrientation(orientation: ReaderOrientation) =
        launchSettings { setReaderOrientation(orientation) }

    fun setKeepScreenOn(enabled: Boolean) = launchSettings { setKeepScreenOn(enabled) }

    fun setVolumeKeysTurnPages(enabled: Boolean) =
        launchSettings { setVolumeKeysTurnPages(enabled) }

    private fun launchSettings(action: suspend SettingsRepository.() -> Unit) {
        viewModelScope.launch { settingsRepository.action() }
    }

    class Factory(
        private val uri: String,
        private val fileHash: String,
        private val initialLocatorJson: String?,
        private val libraryRepository: LibraryRepository,
        private val settingsRepository: SettingsRepository,
        private val annotationRepository: AnnotationRepository,
        private val customFontImporter: CustomFontImporter?,
        private val appContext: Context
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ReadiumReaderViewModel(
                uri = uri,
                fileHash = fileHash,
                initialLocatorJson = initialLocatorJson,
                libraryRepository = libraryRepository,
                settingsRepository = settingsRepository,
                annotationRepository = annotationRepository,
                customFontImporter = customFontImporter,
                loader = ReadiumPublicationLoader(appContext)
            ) as T
    }
}
