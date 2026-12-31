package app.bookera.ui.screens.reader

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.BrightnessMedium
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bookera.R
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.LayoutKind
import app.bookera.data.speech.TtsSettingsLauncher
import app.bookera.domain.reader.ReaderTextUtils
import app.bookera.ui.screens.speech.VoicesAndEnginesDialog
import app.bookera.ui.theme.LocalAppThemeTokens
import app.bookera.ui.theme.toTokens
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** In landscape the page stays readable, even if the row then covers a little of it. */
private const val MIN_SEARCH_PAGE_SCALE = 0.6f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    viewModel: ReaderViewModel,
    onNavigateBack: () -> Unit,
    onBackToLibrary: () -> Unit = onNavigateBack,
    readCrashReport: suspend () -> String? = { null },
    modifier: Modifier = Modifier
) {
    val tokens = LocalAppThemeTokens.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val readerColorTokens = tokens.readerColorModes[uiState.settings.readerColorMode]
        ?: uiState.settings.readerColorMode.toTokens()

    var contentsSheetInitialTab by remember { mutableStateOf<Int?>(null) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showPageGrid by remember { mutableStateOf(false) }
    var showVoicesAndEngines by remember { mutableStateOf(false) }
    var readerMenuExpanded by remember { mutableStateOf(false) }
    var readerTopBarBottomPx by remember { mutableIntStateOf(0) }

    // While only the small search row is shown, the page shrinks to fit below it, so that a match in
    // its first line is not covered. Its layout stays the same.
    val fitsBelowSearchRow = uiState.isSearchVisible && uiState.isSearchPanelCollapsed
    var searchRowBottomPx by remember { mutableIntStateOf(0) }
    val shrinkBelowSearchRow by animateFloatAsState(
        targetValue = if (fitsBelowSearchRow) 1f else 0f,
        label = "reader_fit_below_search_row"
    )
    // Only pages with drawn text report this; reflowable books keep the toolbar at the top.
    var pageSelectionSpan by remember { mutableStateOf<IntRange?>(null) }
    var screenHeightPx by remember { mutableIntStateOf(0) }

    val readyState = uiState.contentState as? ReaderContentState.Ready
    val statusBarHeightPx = WindowInsets.statusBars.getTop(density)
    val copiedMessage = stringResource(R.string.selection_copied_message)
    val shareTitle = stringResource(R.string.selection_action_share)
    val linkUnavailableMsg = stringResource(R.string.voices_engines_open_link_failed)
    val voiceInstallerUnavailableMsg = stringResource(R.string.tts_missing_voice_unavailable)

    ApplyReaderHardwareEffects(
        brightnessFollowSystem = uiState.activeBrightnessFollowSystem,
        manualBrightness = uiState.activeManualBrightness,
        orientation = uiState.settings.readerOrientation,
        keepScreenOn = uiState.settings.keepScreenOn,
        volumeKeysTurnPages = uiState.settings.volumeKeysTurnPages,
        onVolumeUp = { viewModel.onVolumeKeyTurnPage(isVolumeDown = false) },
        onVolumeDown = { viewModel.onVolumeKeyTurnPage(isVolumeDown = true) }
    )

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.verifySourceWhileOpen()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        viewModel.onPause()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        viewModel.onBackgroundStop()
    }

    DisposableEffect(viewModel) {
        onDispose {
            viewModel.onPause()
        }
    }

    BackHandler(enabled = uiState.activeSelection != null) {
        viewModel.clearSelection()
    }

    BackHandler(enabled = uiState.editingAnnotation != null && uiState.activeSelection == null) {
        viewModel.dismissEditAnnotation()
    }

    BackHandler(enabled = uiState.activeFootnote != null) {
        viewModel.dismissFootnote()
    }

    BackHandler(enabled = uiState.isSearchVisible && uiState.activeFootnote == null) {
        viewModel.toggleSearch(false)
    }

    BackHandler(
        enabled = uiState.activeSelection == null &&
            uiState.editingAnnotation == null &&
            uiState.activeFootnote == null &&
            !uiState.isSearchVisible &&
            contentsSheetInitialTab == null &&
            !showSettingsSheet &&
            !showPageGrid
    ) {
        if (uiState.canNavigateBackInHistory) {
            viewModel.navigateBackInHistory()
        } else {
            viewModel.onPause()
            onNavigateBack()
        }
    }

    val initialTab = contentsSheetInitialTab
    if (initialTab != null && readyState != null) {
        ReaderContentsBottomSheet(
            initialTab = initialTab,
            toc = readyState.toc,
            bookmarks = uiState.bookmarks,
            quotesAndNotes = uiState.quotesAndNotes,
            isCurrentPositionBookmarked = uiState.isCurrentPositionBookmarked,
            onSelectTocEntry = viewModel::selectTocEntry,
            onToggleCurrentBookmark = viewModel::toggleBookmarkAtCurrentPosition,
            onJumpToAnnotation = viewModel::jumpToAnnotation,
            onEditAnnotation = { ann ->
                contentsSheetInitialTab = null
                viewModel.openEditAnnotation(ann)
            },
            onDeleteAnnotation = viewModel::deleteAnnotationById,
            onDismiss = { contentsSheetInitialTab = null }
        )
    }

    LaunchedEffect(readyState == null) {
        if (readyState == null) showPageGrid = false
    }
    if (showPageGrid && readyState != null) {
        ReaderPageGridSheet(
            readyState = readyState,
            onRequestThumbnail = viewModel::requestPagedThumbnailIfNeeded,
            onSelectPage = { page -> viewModel.onPagedPageSelected(page) },
            onDismiss = { showPageGrid = false }
        )
    }

    if (uiState.showNoteDialogForSelection && uiState.activeSelection != null) {
        HighlightNoteDialog(
            quotedText = uiState.selectedText,
            onConfirm = { colorKey, note ->
                viewModel.saveHighlightFromSelection(colorKey = colorKey, noteText = note)
            },
            onDismiss = viewModel::dismissSelectionNoteDialog
        )
    }

    val editingAnn = uiState.editingAnnotation
    if (editingAnn != null) {
        EditHighlightBottomSheet(
            annotation = editingAnn,
            onChangeColor = { color -> viewModel.updateAnnotationColor(editingAnn.id, color) },
            onSaveNote = { note -> viewModel.updateAnnotationNote(editingAnn.id, note) },
            onShare = {
                val formatted = ExternalTextActions.formatSingleQuoteForShare(editingAnn)
                ExternalTextActions.launchExternalIntent(
                    context = context,
                    intent = ExternalTextActions.createShareTextIntent(formatted, shareTitle)
                )
            },
            onDelete = { viewModel.deleteAnnotationById(editingAnn.id) },
            onDismiss = viewModel::dismissEditAnnotation
        )
    }

    if (showSettingsSheet) {
        ReaderSettingsBottomSheet(
            settings = uiState.settings,
            layoutKind = readyState?.layoutKind ?: LayoutKind.REFLOWABLE,
            isArabicBook = uiState.isCurrentBookArabic,
            activeBrightnessFollowSystem = uiState.activeBrightnessFollowSystem,
            activeManualBrightness = uiState.activeManualBrightness,
            isImportingFont = uiState.isImportingFont,
            fontImportError = uiState.fontImportError,
            onDismiss = { showSettingsSheet = false },
            onColorModeChange = viewModel::setReaderColorMode,
            onFontChange = viewModel::setReaderFont,
            onSelectCustomFont = viewModel::selectCustomFont,
            onImportCustomFont = viewModel::importCustomFont,
            onRemoveCustomFont = viewModel::removeCustomFont,
            onDismissFontImportError = viewModel::clearFontImportError,
            onFontSizeChange = viewModel::setFontSizeSp,
            onFontWeightChange = viewModel::setFontWeight,
            onLineSpacingChange = viewModel::setLineSpacing,
            onMarginsChange = viewModel::setMargins,
            onParagraphIndentChange = viewModel::setParagraphIndentEm,
            onParagraphSpacingChange = viewModel::setParagraphSpacingEm,
            onAlignmentChange = viewModel::setAlignment,
            onHyphenationChange = viewModel::setHyphenation,
            onPageTurnDirectionChange = viewModel::setPageTurnDirection,
            onContinuousScrollChange = viewModel::setContinuousScroll,
            onBrightnessFollowSystemChange = viewModel::setBrightnessFollowSystem,
            onManualBrightnessChange = viewModel::setManualBrightness,
            onOrientationChange = viewModel::setReaderOrientation,
            onKeepScreenOnChange = viewModel::setKeepScreenOn,
            onVolumeKeysTurnPagesChange = viewModel::setVolumeKeysTurnPages,
            onOpenVoicesAndEngines = {
                showSettingsSheet = false
                showVoicesAndEngines = true
            },
            pageView = readyState?.pageView ?: app.bookera.domain.reader.PageView(),
            isRtlPageTurn = readyState?.isRtlPageTurn ?: false,
            onPagedMarginsChange = viewModel::onPagedMarginsChanged,
            onPagedMarginsChangeFinished = viewModel::onPagedMarginsChangeFinished,
            onSplitSpreadsChange = viewModel::onSplitSpreadsChanged,
            onDetectPagedMargins = viewModel::onDetectPagedMargins,
            onResetPageView = viewModel::onResetPageView
        )
    }

    val pendingExternalLink = uiState.pendingExternalLink
    if (pendingExternalLink != null) {
        ExternalLinkDialog(
            link = pendingExternalLink,
            onOpen = {
                viewModel.dismissExternalLink()
                if (!TtsSettingsLauncher.launchExternalLink(context, pendingExternalLink)) {
                    coroutineScope.launch { snackbarHostState.showSnackbar(linkUnavailableMsg) }
                }
            },
            onDismiss = viewModel::dismissExternalLink
        )
    }

    val activeFootnote = uiState.activeFootnote
    if (activeFootnote != null) {
        ReaderFootnoteSheet(
            footnote = activeFootnote,
            onGoToNote = viewModel::goToFootnote,
            onDismiss = viewModel::dismissFootnote
        )
    }

    val missingVoiceLocale = uiState.speechSessionState.missingVoiceLocale
    if (missingVoiceLocale != null) {
        TtsVoiceMissingSheet(
            missingLocale = missingVoiceLocale,
            onInstallVoiceData = {
                val launched = TtsVoiceInstallHelper.launchInstallTtsData(context)
                if (!launched) {
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar(voiceInstallerUnavailableMsg)
                    }
                }
                viewModel.dismissMissingVoicePrompt()
            },
            onDismiss = viewModel::dismissMissingVoicePrompt
        )
    }

    if (showVoicesAndEngines) {
        VoicesAndEnginesDialog(onDismiss = { showVoicesAndEngines = false })
    }

    val viewportBackground = if (readyState != null) {
        readerColorTokens.background
    } else {
        tokens.background
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(viewportBackground)
            .onSizeChanged { screenHeightPx = it.height }
    ) {
        val isStartEdgeRtl = (LocalLayoutDirection.current == LayoutDirection.Rtl) ||
            (readyState?.isRtlContent == true)

        val safeDrawingInsets = WindowInsets.safeDrawing

        // Primary reader viewport keeps stable dimensions regardless of overlay bar visibility
        Box(
            modifier = Modifier
                .fillMaxSize()
                .startEdgeBrightnessSwipe(
                    isRtlEdge = isStartEdgeRtl,
                    onBrightnessDragDelta = viewModel::adjustBrightnessByDelta,
                    onBrightnessDragActiveChange = viewModel::setBrightnessGestureActive
                )
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .graphicsLayer {
                    if (size.height > 0f) {
                        val covered = searchRowBottomPx - safeDrawingInsets.getTop(this)
                        val fitted = 1f - covered.coerceAtLeast(0) / size.height
                        val scale = 1f + (fitted.coerceAtLeast(MIN_SEARCH_PAGE_SCALE) - 1f) * shrinkBelowSearchRow
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(0.5f, 1f)
                    }
                }
                .onSizeChanged { size ->
                    if (size.width > 0 && size.height > 0) {
                        viewModel.updateViewport(
                            widthPx = size.width,
                            heightPx = size.height,
                            density = density.density,
                            scaledDensity = density.density * density.fontScale
                        )
                    }
                }
                // TalkBack order: top bar (0) → page (2) → selection toolbar (3) → bottom chrome (4).
                .semantics {
                    isTraversalGroup = true
                    traversalIndex = 2f
                }
        ) {
            when (val content = uiState.contentState) {
                ReaderContentState.Loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                color = tokens.primary,
                                modifier = Modifier.testTag("reader_loading")
                            )
                            Text(
                                text = stringResource(R.string.reader_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.onSurfaceVariant
                            )
                        }
                    }
                }

                is ReaderContentState.ComingSoon -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        ComingSoonCard(format = content.format)
                    }
                }

                is ReaderContentState.Error -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            // The top bar is drawn over this area and stays visible here.
                            .padding(top = TopAppBarDefaults.TopAppBarExpandedHeight)
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val leaveReader = {
                            viewModel.onPause()
                            onBackToLibrary()
                        }
                        if (content.kind == ReaderErrorKind.PASSWORD_NEEDED ||
                            content.kind == ReaderErrorKind.PASSWORD_WRONG
                        ) {
                            ReaderPasswordCard(
                                wrongPassword = content.kind == ReaderErrorKind.PASSWORD_WRONG,
                                onSubmit = viewModel::openWithPassword,
                                onBackToLibrary = leaveReader
                            )
                        } else {
                            ReaderErrorCard(
                                kind = content.kind,
                                detail = content.message,
                                readCrashReport = readCrashReport,
                                onRetry = viewModel::retryOpen,
                                onBackToLibrary = leaveReader
                            )
                        }
                    }
                }

                is ReaderContentState.Ready -> {
                    if (content.layoutKind == LayoutKind.PAGED) {
                        PagedImageReaderViewer(
                            state = content,
                            continuousScroll = uiState.settings.continuousScroll,
                            backgroundColor = readerColorTokens.background,
                            onViewportChanged = viewModel::updateViewport,
                            onSelectPage = { page, half -> viewModel.onPagedPageSelected(page, half) },
                            onContinuousPageChanged = { page, half -> viewModel.onPagedContinuousPageChanged(page, half) },
                            onRequestPageBitmap = { idx -> viewModel.requestPagedPageIfNeeded(idx, prefetchNeighbors = false) },
                            onRequestAspectRatio = viewModel::requestPagedAspectRatioIfNeeded,
                            onTapZone = viewModel::onTapZone,
                            textLayer = if (uiState.format == BookFormat.PDF) {
                                PagedTextLayer(
                                    highlights = uiState.quotesAndNotes,
                                    searchResults = uiState.searchResults,
                                    activeMatch = uiState.searchResults
                                        .getOrNull(uiState.activeSearchResultIndex),
                                    matchJumpCount = uiState.searchJumpCount,
                                    selection = uiState.activeSelection,
                                    onRequestText = viewModel::requestPageTextIfNeeded,
                                    onLongPress = viewModel::onLongPressPage,
                                    onMoveHandle = viewModel::movePageSelectionHandle,
                                    onHighlightTap = viewModel::openEditAnnotation,
                                    onClearSelection = viewModel::clearSelection,
                                    onSelectionPlaced = { top, bottom ->
                                        pageSelectionSpan = top.roundToInt()..bottom.roundToInt()
                                    }
                                )
                            } else {
                                null
                            }
                        )
                    } else if (uiState.settings.continuousScroll) {
                        ReflowContinuousScrollViewer(
                            paginatedUnit = content.paginatedUnit,
                            currentPageInUnit = content.currentPageInUnit,
                            currentUnitIndex = content.currentUnitIndex,
                            totalUnits = content.totalUnits,
                            colorTokens = readerColorTokens,
                            highlights = uiState.currentUnitHighlights,
                            searchMatches = uiState.currentUnitSearchMatches,
                            activeSelection = uiState.activeSelection,
                            spokenSentenceRange = uiState.spokenSentenceRange,
                            onViewportChanged = viewModel::updateViewport,
                            onCharOffsetChanged = viewModel::onContinuousScrollCharOffsetChanged,
                            onToggleBars = viewModel::toggleBars,
                            onPreviousUnit = viewModel::previousUnit,
                            onNextUnit = viewModel::nextUnit,
                            onInteractiveSpanTap = viewModel::onInteractiveSpanTap,
                            onHighlightTap = viewModel::openEditAnnotation,
                            onLongPressCharOffset = viewModel::onLongPressAtCharOffset,
                            onDragSelectionHandle = viewModel::updateSelectionHandle,
                            onClearSelection = viewModel::clearSelection
                        )
                    } else {
                        ReflowPagedCanvasViewer(
                            paginatedUnit = content.paginatedUnit,
                            currentPageInUnit = content.currentPageInUnit,
                            isRtlPageTurn = content.isRtlPageTurn,
                            colorTokens = readerColorTokens,
                            highlights = uiState.currentUnitHighlights,
                            searchMatches = uiState.currentUnitSearchMatches,
                            activeSelection = uiState.activeSelection,
                            spokenSentenceRange = uiState.spokenSentenceRange,
                            onViewportChanged = viewModel::updateViewport,
                            onTapZone = viewModel::onTapZone,
                            onNextPage = viewModel::nextPage,
                            onPreviousPage = viewModel::previousPage,
                            onInteractiveSpanTap = viewModel::onInteractiveSpanTap,
                            onHighlightTap = viewModel::openEditAnnotation,
                            onLongPressCharOffset = viewModel::onLongPressAtCharOffset,
                            onDragSelectionHandle = viewModel::updateSelectionHandle,
                            onCrossPageSelectionEdge = viewModel::onCrossPageSelectionEdge,
                            onClearSelection = viewModel::clearSelection
                        )
                    }
                }
            }

            if (readyState != null && !uiState.isSearchVisible) {
                val cornerTopPadding = if (uiState.areBarsVisible) 64.dp else 0.dp
                BookmarkRibbonCornerButton(
                    isBookmarked = uiState.isCurrentPositionBookmarked,
                    ribbonColor = tokens.primary,
                    onClick = viewModel::toggleBookmarkAtCurrentPosition,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = cornerTopPadding)
                )
            }
        }

        // Top bar overlay (Back, TOC, Search, Bookmarks, Settings)
        AnimatedVisibility(
            visible = uiState.areBarsVisible || uiState.isSearchVisible || readyState == null,
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { if (fitsBelowSearchRow) searchRowBottomPx = it.height }
                    .semantics {
                        isTraversalGroup = true
                        traversalIndex = 0f
                    }
            ) {
                ReaderTopBar(
                    viewModel = viewModel,
                    uiState = uiState,
                    menuExpanded = readerMenuExpanded,
                    onMenuExpandedChange = { readerMenuExpanded = it },
                    onNavigateBack = onNavigateBack,
                    onOpenContents = { tab -> contentsSheetInitialTab = tab },
                    onOpenSettings = { showSettingsSheet = true },
                    onOpenVoicesAndEngines = { showVoicesAndEngines = true },
                    onBottomChanged = { readerTopBarBottomPx = it }
                )

                if (uiState.isSearchVisible && readyState != null) {
                    val showTashkeelOption = uiState.isCurrentBookArabic ||
                        ReaderTextUtils.containsArabicScript(uiState.searchQuery)
                    val showNoResults = !uiState.isSearching &&
                        uiState.searchResults.isEmpty() &&
                        uiState.searchQuery.isNotBlank() &&
                        uiState.searchSubmittedQuery == uiState.searchQuery.trim()
                    SearchBarPanel(
                        query = uiState.searchQuery,
                        isSearching = uiState.isSearching,
                        results = uiState.searchResults,
                        activeIndex = uiState.activeSearchResultIndex,
                        matchTypedTashkeel = uiState.matchTypedTashkeel,
                        showTashkeelOption = showTashkeelOption,
                        showNoResults = showNoResults,
                        collapsed = uiState.isSearchPanelCollapsed,
                        onExpand = viewModel::expandSearchPanel,
                        onMatchTypedTashkeelChange = viewModel::setMatchTypedTashkeel,
                        onQueryChange = viewModel::updateSearchQuery,
                        onSearch = viewModel::executeSearch,
                        onResultClick = viewModel::jumpToSearchMatchAt,
                        onPreviousMatch = viewModel::previousSearchMatch,
                        onNextMatch = viewModel::nextSearchMatch
                    )
                }
            }
        }

        if (uiState.activeSelection != null && uiState.selectedText.isNotBlank()) {
            val selectedText = uiState.selectedText
            val translateIntent = remember(selectedText) {
                ExternalTextActions.resolveTranslateIntent(context, selectedText)
            }
            val dictionaryIntent = remember(selectedText) {
                ExternalTextActions.resolveDictionaryIntent(context, selectedText)
            }
            var selectionToolbarHeightPx by remember { mutableIntStateOf(0) }
            DisposableEffect(Unit) { onDispose { pageSelectionSpan = null } }
            FloatingSelectionToolbar(
                hasTranslateApp = translateIntent != null,
                hasDictionaryApp = dictionaryIntent != null,
                onHighlightColor = { colorKey ->
                    viewModel.saveHighlightFromSelection(colorKey = colorKey)
                },
                onAddNote = viewModel::showSelectionNoteDialog,
                onCopy = {
                    ExternalTextActions.copyToClipboard(context, uiState.bookTitle, selectedText)
                    viewModel.clearSelection()
                    coroutineScope.launch { snackbarHostState.showSnackbar(copiedMessage) }
                },
                onShare = {
                    ExternalTextActions.launchExternalIntent(
                        context = context,
                        intent = ExternalTextActions.createShareTextIntent(selectedText, shareTitle)
                    )
                    viewModel.clearSelection()
                },
                onTranslate = {
                    translateIntent?.let { ExternalTextActions.launchExternalIntent(context, it) }
                    viewModel.clearSelection()
                },
                onDictionary = {
                    dictionaryIntent?.let { ExternalTextActions.launchExternalIntent(context, it) }
                    viewModel.clearSelection()
                },
                onSearchInBook = viewModel::searchSelectionInBook,
                onReadAloudFromHere = viewModel::readAloudFromSelection.takeIf {
                    (uiState.contentState as? ReaderContentState.Ready)?.layoutKind == LayoutKind.REFLOWABLE
                },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset {
                        val topPx = if (uiState.areBarsVisible && readerTopBarBottomPx > 0) {
                            readerTopBarBottomPx + 8.dp.roundToPx()
                        } else {
                            statusBarHeightPx + 8.dp.roundToPx()
                        }
                        IntOffset(
                            0,
                            selectionToolbarTop(
                                defaultTop = topPx,
                                toolbarHeight = selectionToolbarHeightPx,
                                selection = pageSelectionSpan,
                                screenHeight = screenHeightPx,
                                gap = 8.dp.roundToPx()
                            )
                        )
                    }
                    .onSizeChanged { selectionToolbarHeightPx = it.height }
                    .semantics {
                        isTraversalGroup = true
                        traversalIndex = 3f
                    }
            )
        }

        // While searching, the page needs the room to show its matches.
        val bottomBarVisible = uiState.areBarsVisible && readyState != null && !uiState.isSearchVisible

        // Bottom area: Read Aloud chip + 10s history Back chip + Bottom bar overlay
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .semantics {
                    isTraversalGroup = true
                    traversalIndex = 4f
                },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val isMiniPlayerVisible = uiState.speechSessionState.isActive || uiState.speechState.isSpeaking
            AnimatedVisibility(visible = isMiniPlayerVisible) {
                val playerModifier = if (bottomBarVisible) {
                    Modifier.padding(bottom = 8.dp)
                } else {
                    Modifier
                        .navigationBarsPadding()
                        .padding(bottom = 12.dp)
                }
                ReaderSpeechMiniPlayer(
                    sessionState = uiState.speechSessionState,
                    speechState = uiState.speechState,
                    onPlayPause = viewModel::togglePlayPauseReadAloud,
                    onPreviousSentence = viewModel::previousSpokenSentence,
                    onNextSentence = viewModel::nextSpokenSentence,
                    onStop = viewModel::stopReadAloud,
                    onSpeedChange = viewModel::setSpeechRate,
                    onPitchChange = viewModel::setSpeechPitch,
                    onSleepTimerSelect = viewModel::setSleepTimer,
                    onOpenVoicesAndEngines = { showVoicesAndEngines = true },
                    modifier = playerModifier
                )
            }

            AnimatedVisibility(
                visible = uiState.isBackChipVisible && readyState != null,
                enter = slideInVertically { it / 2 } + fadeIn(),
                exit = slideOutVertically { it / 2 } + fadeOut()
            ) {
                val chipBottomPadding = if (bottomBarVisible) 8.dp else 16.dp
                val chipBaseModifier = if (bottomBarVisible) {
                    Modifier.padding(bottom = chipBottomPadding)
                } else {
                    Modifier
                        .navigationBarsPadding()
                        .padding(bottom = chipBottomPadding)
                }
                AssistChip(
                    onClick = { viewModel.navigateBackInHistory() },
                    label = {
                        Text(
                            text = stringResource(R.string.reader_back_chip),
                            style = MaterialTheme.typography.labelLarge
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = tokens.surface.copy(alpha = 0.96f),
                        labelColor = tokens.onSurface,
                        leadingIconContentColor = tokens.primary
                    ),
                    modifier = chipBaseModifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_history_back_chip")
                )
            }

            AnimatedVisibility(
                visible = bottomBarVisible,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut()
            ) {
                if (readyState != null) {
                    ReaderBottomNavBar(
                        bookTitle = uiState.bookTitle,
                        readyState = readyState,
                        onScrubProgress = viewModel::scrubToBookProgress,
                        onSelectPage = { page -> viewModel.onPagedPageSelected(page) },
                        onRequestThumbnail = viewModel::requestPagedThumbnailIfNeeded,
                        onOpenPageGrid = { showPageGrid = true },
                        onPrevious = viewModel::previousPage,
                        onNext = viewModel::nextPage
                    )
                }
            }
        }

        // Brightness / extra-dim gesture HUD
        AnimatedVisibility(
            visible = uiState.isBrightnessGestureActive,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 72.dp)
                .semantics {
                    isTraversalGroup = true
                    traversalIndex = 5f
                }
        ) {
            val brightnessText = if (uiState.activeManualBrightness < 0.02f) {
                val dimPercent = ((-uiState.activeManualBrightness + 0.02f) / 0.77f * 100f)
                    .roundToInt()
                    .coerceIn(1, 100)
                stringResource(R.string.reader_brightness_extra_dim, dimPercent)
            } else {
                val normalPercent = (uiState.activeManualBrightness * 100f).roundToInt().coerceIn(2, 100)
                stringResource(R.string.reader_brightness_level, normalPercent)
            }
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = tokens.surface.copy(alpha = 0.94f),
                tonalElevation = 6.dp,
                modifier = Modifier.testTag("reader_brightness_hud")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.BrightnessMedium,
                        contentDescription = null,
                        tint = tokens.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = brightnessText,
                        style = MaterialTheme.typography.labelLarge,
                        color = tokens.onSurface
                    )
                }
            }
        }

        // Extra-dimming overlay below system minimum brightness
        val extraDimAlpha = computeExtraDimAlpha(
            followSystem = uiState.activeBrightnessFollowSystem,
            manualBrightness = uiState.activeManualBrightness
        )
        if (extraDimAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = extraDimAlpha))
                    .testTag("reader_dim_overlay")
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 64.dp)
        )
    }
}
