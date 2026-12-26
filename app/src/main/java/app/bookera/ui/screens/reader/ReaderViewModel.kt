package app.bookera.ui.screens.reader

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.bookera.core.contracts.BookSource
import app.bookera.core.contracts.EngineRegistry
import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.Locator
import app.bookera.core.contracts.SpeechController
import app.bookera.core.contracts.TocEntry
import app.bookera.data.fonts.CustomFontImporter
import app.bookera.data.repository.AnnotationRepository
import app.bookera.data.repository.LibraryRepository
import app.bookera.data.repository.SettingsRepository
import app.bookera.data.speech.DefaultSpeechController
import app.bookera.data.speech.SleepTimerMode
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.BookAnnotation
import app.bookera.domain.model.ImportedFont
import app.bookera.domain.model.LibraryBook
import app.bookera.domain.model.PageTurnDirection
import app.bookera.domain.model.ReaderAlignment
import app.bookera.domain.model.ReaderColorMode
import app.bookera.domain.model.ReaderFont
import app.bookera.domain.model.ReaderFontWeight
import app.bookera.domain.model.ReaderOrientation
import app.bookera.domain.reader.PageMargins
import app.bookera.engines.common.BookSourceOpener
import app.bookera.reader.reflow.BookSpanTarget
import app.bookera.reader.reflow.ReaderFontResolver
import app.bookera.reader.reflow.ReflowPaginator
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class ReaderViewModel(
    fileHash: String,
    initialLocatorJson: String?,
    libraryRepository: LibraryRepository,
    engineRegistry: EngineRegistry,
    settingsRepository: SettingsRepository,
    annotationRepository: AnnotationRepository,
    typefaceProvider: (ReaderFont) -> Typeface = { Typeface.SERIF },
    customTypefaceProvider: (ImportedFont) -> Typeface? = { font ->
        ReaderFontResolver.resolveCustomTypeface(font.filePath)
    },
    fontImporter: CustomFontImporter? = null,
    speechController: SpeechController = DefaultSpeechController(),
    paginator: ReflowPaginator = ReflowPaginator(),
    debounceSaveDelayMs: Long = 1_000L,
    backChipDurationMs: Long = 10_000L,
    sourceAccessibilityChecker: (BookSource) -> Boolean = { source ->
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
    transientBook: LibraryBook? = null
) : ViewModel() {

    companion object {
        const val MAX_PAGED_DECODED_PAGES = 3
    }

    private val session = ReaderSession(fileHash, viewModelScope)
    private val anchors = ReaderAnchors(session, annotationRepository)
    private val progress = ReaderProgressSaver(session, libraryRepository, debounceSaveDelayMs)
    private val loader = ReaderDocumentLoader(
        session = session,
        initialLocatorJson = initialLocatorJson,
        transientBook = transientBook,
        libraryRepository = libraryRepository,
        engineRegistry = engineRegistry,
        settingsRepository = settingsRepository,
        speechController = speechController,
        paginator = paginator,
        typefaceProvider = typefaceProvider,
        customTypefaceProvider = customTypefaceProvider,
        sourceAccessibilityChecker = sourceAccessibilityChecker,
        anchors = anchors,
        progress = progress
    )
    private val navigator = ReaderNavigator(session, loader, anchors, progress, backChipDurationMs)
    private val annotations = ReaderAnnotationActions(session, annotationRepository, anchors, navigator, loader)
    private val pagedText = ReaderPagedTextActions(session, annotationRepository, loader.pages, annotations)
    private val search = ReaderSearchActions(session, anchors, navigator, loader.pages)
    private val pageView = ReaderPageViewActions(session, loader, libraryRepository)
    private val speech = ReaderSpeechBridge(
        session = session,
        speechController = speechController,
        settingsRepository = settingsRepository,
        loader = loader,
        navigator = navigator,
        annotations = annotations
    )
    private val settings = ReaderSettingsBridge(
        session = session,
        settingsRepository = settingsRepository,
        fontImporter = fontImporter,
        speechController = speechController,
        loader = loader
    )

    val uiState: StateFlow<ReaderUiState> = session.uiState.asStateFlow()

    init {
        settings.observeSettings()
        annotations.observeAnnotations()
        speech.observeSpeechState()
        loader.observeAndOpenBook()
    }

    fun retryOpen() = loader.observeAndOpenBook()

    fun openWithPassword(password: String) = loader.observeAndOpenBook(password)

    fun toggleBars() {
        session.uiState.update { it.copy(areBarsVisible = !it.areBarsVisible) }
    }

    fun setBarsVisible(visible: Boolean) {
        session.uiState.update { it.copy(areBarsVisible = visible) }
    }

    fun onTapZone(zone: TapZone) {
        val ready = session.uiState.value.contentState as? ReaderContentState.Ready ?: return
        when (zone) {
            TapZone.CENTER -> toggleBars()
            TapZone.LEFT -> if (ready.isRtlPageTurn) navigator.nextPage() else navigator.previousPage()
            TapZone.RIGHT -> if (ready.isRtlPageTurn) navigator.previousPage() else navigator.nextPage()
        }
    }

    fun onVolumeKeyTurnPage(isVolumeDown: Boolean) {
        if (!session.uiState.value.settings.volumeKeysTurnPages) return
        if (isVolumeDown) navigator.nextPage() else navigator.previousPage()
    }

    fun onPause() = progress.onPause()

    fun onBackgroundStop() {
        // Read-aloud continues in the background through SpeechMediaSessionService (T17);
        // only progress saving happens when the activity stops (screen off, Home).
        onPause()
    }

    override fun onCleared() {
        onPause()
        speech.close()
        pageView.close()
        progress.cancel()
        loader.cancelRepagination()
        navigator.cancelBackChip()
        loader.close()
        super.onCleared()
    }

    fun verifySourceWhileOpen() = loader.verifySourceWhileOpen()

    fun updateViewport(widthPx: Int, heightPx: Int, density: Float, scaledDensity: Float) =
        loader.updateViewport(widthPx, heightPx, density, scaledDensity)

    fun nextPage() = navigator.nextPage()

    fun previousPage() = navigator.previousPage()

    fun goToPageInUnit(pageIndex: Int) = navigator.goToPageInUnit(pageIndex)

    fun onContinuousScrollCharOffsetChanged(charOffset: Int) =
        navigator.onContinuousScrollCharOffsetChanged(charOffset)

    fun scrubToBookProgress(fraction: Float) = navigator.scrubToBookProgress(fraction)

    fun selectUnit(index: Int, targetCharOffset: Int = 0) = navigator.selectUnit(index, targetCharOffset)

    fun onPagedPageSelected(pageIndex: Int, half: Int = 0) = navigator.onPagedPageSelected(pageIndex, half)

    fun onPagedContinuousPageChanged(pageIndex: Int, half: Int = 0) =
        navigator.onPagedContinuousPageChanged(pageIndex, half)

    fun onPagedMarginsChanged(margins: PageMargins) = pageView.setMargins(margins)

    fun onPagedMarginsChangeFinished() = pageView.finishMargins()

    fun onSplitSpreadsChanged(enabled: Boolean) = pageView.setSplitSpreads(enabled)

    fun onResetPageView() = pageView.resetMargins()

    fun onDetectPagedMargins() = pageView.detectMargins()

    fun requestPagedPageIfNeeded(pageIndex: Int, prefetchNeighbors: Boolean = false) =
        loader.pages.requestPagedPageIfNeeded(pageIndex, prefetchNeighbors)

    fun requestPagedAspectRatioIfNeeded(pageIndex: Int) =
        loader.pages.requestPagedAspectRatioIfNeeded(pageIndex)

    fun requestPagedThumbnailIfNeeded(pageIndex: Int) = loader.pages.requestPagedThumbnailIfNeeded(pageIndex)

    fun previousUnit() = navigator.previousUnit()

    fun nextUnit() = navigator.nextUnit()

    fun selectTocEntry(entry: TocEntry) = navigator.selectTocEntry(entry)

    fun onInteractiveSpanTap(target: BookSpanTarget) = navigator.onInteractiveSpanTap(target)

    fun dismissFootnote() = navigator.dismissFootnote()

    fun dismissExternalLink() = navigator.dismissExternalLink()

    fun goToFootnote() = navigator.goToFootnote()

    fun followLink(linkTarget: String) = navigator.followLink(linkTarget)

    fun navigateBackInHistory(): Boolean = navigator.navigateBackInHistory()

    fun toggleSearch(visible: Boolean) = search.toggleSearch(visible)

    fun expandSearchPanel() = search.expandSearchPanel()

    fun updateSearchQuery(query: String) = search.updateSearchQuery(query)

    fun setMatchTypedTashkeel(enabled: Boolean) = search.setMatchTypedTashkeel(enabled)

    fun executeSearch() = search.executeSearch()

    fun jumpToSearchResult(locator: Locator) = search.jumpToSearchResult(locator)

    fun jumpToSearchMatchAt(index: Int) = search.jumpToSearchMatchAt(index)

    fun nextSearchMatch() = search.nextSearchMatch()

    fun previousSearchMatch() = search.previousSearchMatch()

    fun searchSelectionInBook() = search.searchSelectionInBook()

    fun onLongPressAtCharOffset(charOffset: Int) = annotations.onLongPressAtCharOffset(charOffset)

    fun updateSelectionHandle(isStartHandle: Boolean, newUnitOffset: Int) =
        annotations.updateSelectionHandle(isStartHandle, newUnitOffset)

    fun onCrossPageSelectionEdge(isStartHandle: Boolean, goNextPage: Boolean) =
        annotations.onCrossPageSelectionEdge(isStartHandle, goNextPage)

    fun clearSelection() = annotations.clearSelection()

    fun showSelectionNoteDialog() = annotations.showSelectionNoteDialog()

    fun dismissSelectionNoteDialog() = annotations.dismissSelectionNoteDialog()

    fun saveHighlightFromSelection(colorKey: AnnotationColorKey, noteText: String? = null) =
        if (session.openedDocument?.layoutKind == LayoutKind.PAGED) {
            pagedText.saveHighlight(colorKey, noteText)
        } else {
            annotations.saveHighlightFromSelection(colorKey, noteText)
        }

    fun requestPageTextIfNeeded(pageIndex: Int) = loader.pages.requestPageTextIfNeeded(pageIndex)

    fun onLongPressPage(pageIndex: Int, x: Float, y: Float) = pagedText.onLongPressPage(pageIndex, x, y)

    fun movePageSelectionHandle(isStartHandle: Boolean, offset: Int) =
        pagedText.moveSelectionHandle(isStartHandle, offset)

    fun openEditAnnotation(annotation: BookAnnotation) = annotations.openEditAnnotation(annotation)

    fun dismissEditAnnotation() = annotations.dismissEditAnnotation()

    fun updateAnnotationColor(annotationId: Long, colorKey: AnnotationColorKey) =
        annotations.updateAnnotationColor(annotationId, colorKey)

    fun updateAnnotationNote(annotationId: Long, noteText: String?) =
        annotations.updateAnnotationNote(annotationId, noteText)

    fun deleteAnnotationById(annotationId: Long) = annotations.deleteAnnotationById(annotationId)

    fun jumpToAnnotation(annotation: BookAnnotation) = annotations.jumpToAnnotation(annotation)

    fun readAloudFromSelection() = speech.readAloudFromSelection()

    fun startReadAloudFromCurrentPage() = speech.startReadAloudFromCurrentPage()

    fun togglePlayPauseReadAloud() = speech.togglePlayPauseReadAloud()

    fun previousSpokenSentence() = speech.previousSpokenSentence()

    fun nextSpokenSentence() = speech.nextSpokenSentence()

    fun setSpeechRate(rate: Float) = speech.setSpeechRate(rate)

    fun setSpeechPitch(pitch: Float) = speech.setSpeechPitch(pitch)

    fun setSleepTimer(mode: SleepTimerMode) = speech.setSleepTimer(mode)

    fun dismissMissingVoicePrompt() = speech.dismissMissingVoicePrompt()

    fun stopReadAloud() = speech.stopReadAloud()

    fun jumpToBookmark(bookmark: BookAnnotation) = annotations.jumpToBookmark(bookmark)

    fun toggleBookmarkAtCurrentPosition() = annotations.toggleBookmarkAtCurrentPosition()

    fun deleteBookmark(annotationId: Long) = annotations.deleteBookmark(annotationId)

    fun setReaderColorMode(mode: ReaderColorMode) = settings.setReaderColorMode(mode)

    fun setReaderFont(font: ReaderFont) = settings.setReaderFont(font)

    fun selectCustomFont(fontId: String) = settings.selectCustomFont(fontId)

    fun importCustomFont(uri: Uri) = settings.importCustomFont(uri)

    fun removeCustomFont(font: ImportedFont) = settings.removeCustomFont(font)

    fun clearFontImportError() = settings.clearFontImportError()

    fun setFontSizeSp(sizeSp: Float) = settings.setFontSizeSp(sizeSp)

    fun setFontWeight(weight: ReaderFontWeight) = settings.setFontWeight(weight)

    fun setLineSpacing(multiplier: Float) = settings.setLineSpacing(multiplier)

    fun setMargins(horizontalDp: Int, verticalDp: Int) = settings.setMargins(horizontalDp, verticalDp)

    fun setParagraphIndentEm(indentEm: Float) = settings.setParagraphIndentEm(indentEm)

    fun setParagraphSpacingEm(spacingEm: Float) = settings.setParagraphSpacingEm(spacingEm)

    fun setAlignment(alignment: ReaderAlignment) = settings.setAlignment(alignment)

    fun setHyphenation(enabled: Boolean) = settings.setHyphenation(enabled)

    fun setPageTurnDirection(direction: PageTurnDirection) = settings.setPageTurnDirection(direction)

    fun setContinuousScroll(enabled: Boolean) = settings.setContinuousScroll(enabled)

    fun setBrightnessFollowSystem(followSystem: Boolean) = settings.setBrightnessFollowSystem(followSystem)

    fun setManualBrightness(brightness: Float) = settings.setManualBrightness(brightness)

    fun adjustBrightnessByDelta(delta: Float) = settings.adjustBrightnessByDelta(delta)

    fun setBrightnessGestureActive(active: Boolean) = settings.setBrightnessGestureActive(active)

    fun setReaderOrientation(orientation: ReaderOrientation) = settings.setReaderOrientation(orientation)

    fun setKeepScreenOn(enabled: Boolean) = settings.setKeepScreenOn(enabled)

    fun setVolumeKeysTurnPages(enabled: Boolean) = settings.setVolumeKeysTurnPages(enabled)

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
