package app.bookera.ui.screens.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bookera.R
import app.bookera.core.contracts.LayoutKind
import app.bookera.domain.reader.ReaderTextUtils
import app.bookera.ui.theme.LocalAppThemeTokens
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Full-screen reader for complex EPUBs rendered by Readium. Shares BookEra's settings sheet,
 * contents sheet, hardware controls, progress storage and RTL tap-zone conventions.
 */
@Composable
internal fun ReadiumReaderScreen(
    viewModel: ReadiumReaderViewModel,
    onNavigateBack: () -> Unit,
    readCrashReport: suspend () -> String?,
    onBackToLibrary: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tokens = LocalAppThemeTokens.current
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var contentsTab by remember { mutableIntStateOf(0) }
    var topChromeHeightPx by remember { mutableIntStateOf(0) }
    val copiedMessage = stringResource(R.string.selection_copied_message)
    val shareTitle = stringResource(R.string.selection_action_share)

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        viewModel.onPause()
    }
    ApplyReaderHardwareEffects(
        brightnessFollowSystem = state.settings.brightnessFollowSystem,
        manualBrightness = state.settings.manualBrightness,
        orientation = state.settings.readerOrientation,
        keepScreenOn = state.settings.keepScreenOn,
        volumeKeysTurnPages = state.settings.volumeKeysTurnPages,
        onVolumeUp = { viewModel.onVolumeKeyTurnPage(isVolumeDown = false) },
        onVolumeDown = { viewModel.onVolumeKeyTurnPage(isVolumeDown = true) }
    )

    // When Readium hides its bars the status bar sits on the reader background instead of the
    // teal top bar, so its icon appearance must follow the surface actually behind it.
    val view = LocalView.current
    val statusBarWindow = remember(view, context) { findActivity(context)?.window }
    val topChromeVisible = state.book != null && (state.isBarsVisible || state.isSearchVisible)
    val defaultLightStatusIcons = tokens.topBarContainer.luminance() > 0.5f
    val lightStatusIcons = if (topChromeVisible) {
        defaultLightStatusIcons
    } else {
        tokens.background.luminance() > 0.5f
    }
    val latestDefaultLightStatusIcons = rememberUpdatedState(defaultLightStatusIcons)
    SideEffect {
        if (statusBarWindow != null && !view.isInEditMode) {
            WindowCompat.getInsetsController(statusBarWindow, view).isAppearanceLightStatusBars =
                lightStatusIcons
        }
    }
    DisposableEffect(view, statusBarWindow) {
        onDispose {
            if (statusBarWindow != null && !view.isInEditMode) {
                WindowCompat.getInsetsController(statusBarWindow, view).isAppearanceLightStatusBars =
                    latestDefaultLightStatusIcons.value
            }
        }
    }

    BackHandler {
        when {
            state.isSelectionActive && state.selectedText.isNotBlank() -> viewModel.clearSelection()
            state.editingAnnotation != null -> viewModel.dismissEditAnnotation()
            state.isSettingsOpen -> viewModel.dismissSettings()
            state.isContentsOpen -> viewModel.dismissContents()
            state.isSearchVisible -> viewModel.toggleSearch(false)
            else -> onNavigateBack()
        }
    }

    when {
        state.error != null && state.book == null -> Box(
            modifier = Modifier
                .fillMaxSize()
                .background(tokens.background)
        ) {
            ReaderErrorCard(
                kind = ReaderErrorKind.CORRUPTED_FILE,
                detail = state.error,
                readCrashReport = readCrashReport,
                onRetry = viewModel::retry,
                onBackToLibrary = onBackToLibrary
            )
        }

        state.isLoading || state.book == null -> Box(
            modifier = Modifier
                .fillMaxSize()
                .background(tokens.background)
                .testTag("reader_loading"),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(color = tokens.primary)
                Text(
                    text = stringResource(R.string.reader_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.onSurfaceVariant
                )
            }
        }

        else -> {
            val book = state.book ?: return
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(tokens.background)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onSizeChanged { topChromeHeightPx = it.height }
                    ) {
                        if (state.isBarsVisible || state.isSearchVisible) {
                            ReadiumTopBar(
                                bookTitle = state.bookTitle,
                                chapterTitle = state.chapterTitle,
                                isSearchVisible = state.isSearchVisible,
                                onBack = onNavigateBack,
                                onSearch = { viewModel.toggleSearch(!state.isSearchVisible) },
                                onOpenContents = {
                                    contentsTab = 0
                                    viewModel.openContents()
                                },
                                onOpenBookmarks = {
                                    contentsTab = 1
                                    viewModel.openContents()
                                },
                                onOpenSettings = viewModel::openSettings
                            )
                        }
                        if (state.isSearchVisible) {
                            val showTashkeelOption = state.isArabicBook ||
                                ReaderTextUtils.containsArabicScript(state.searchQuery)
                            val showNoResults = !state.isSearching &&
                                state.searchResults.isEmpty() &&
                                state.searchQuery.isNotBlank() &&
                                state.searchSubmittedQuery == state.searchQuery.trim()
                            SearchBarPanel(
                                query = state.searchQuery,
                                isSearching = state.isSearching,
                                results = state.searchResults,
                                activeIndex = state.activeSearchResultIndex,
                                matchTypedTashkeel = state.matchTypedTashkeel,
                                showTashkeelOption = showTashkeelOption,
                                showNoResults = showNoResults,
                                collapsed = state.isSearchPanelCollapsed,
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
                    ReadiumNavigatorHost(
                        book = book,
                        settings = state.settings,
                        isArabicBook = state.isArabicBook,
                        initialLocator = state.initialLocator,
                        annotations = state.quotesAndNotes,
                        searchResults = state.searchResults,
                        activeSearchResultIndex = state.activeSearchResultIndex,
                        isSearchVisible = state.isSearchVisible,
                        viewModel = viewModel,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .then(
                                when {
                                    state.isBarsVisible -> Modifier
                                    state.isSearchVisible -> Modifier.navigationBarsPadding()
                                    else -> Modifier.safeDrawingPadding()
                                }
                            )
                    )
                    if (state.isBarsVisible && !state.isSearchVisible) {
                        ReadiumBottomBar(
                            bookTitle = state.bookTitle,
                            chapterTitle = state.chapterTitle,
                            totalProgression = state.totalProgression,
                            isRtl = state.isRtl,
                            onPrevious = viewModel::previousPage,
                            onNext = viewModel::nextPage,
                            onSeek = viewModel::seekToProgression
                        )
                    }
                }

                if (state.isSelectionActive && state.selectedText.isNotBlank()) {
                    val selectedText = state.selectedText
                    val translateIntent = remember(selectedText) {
                        ExternalTextActions.resolveTranslateIntent(context, selectedText)
                    }
                    val dictionaryIntent = remember(selectedText) {
                        ExternalTextActions.resolveDictionaryIntent(context, selectedText)
                    }
                    FloatingSelectionToolbar(
                        hasTranslateApp = translateIntent != null,
                        hasDictionaryApp = dictionaryIntent != null,
                        onHighlightColor = { colorKey ->
                            viewModel.saveHighlightFromSelection(colorKey = colorKey, noteText = null)
                        },
                        onAddNote = viewModel::showSelectionNoteDialog,
                        onCopy = {
                            coroutineScope.launch {
                                val text = viewModel.freshSelectionText() ?: selectedText
                                ExternalTextActions.copyToClipboard(context, state.bookTitle, text)
                                viewModel.clearSelection()
                                snackbarHostState.showSnackbar(copiedMessage)
                            }
                        },
                        onShare = {
                            coroutineScope.launch {
                                val text = viewModel.freshSelectionText() ?: selectedText
                                ExternalTextActions.launchExternalIntent(
                                    context = context,
                                    intent = ExternalTextActions.createShareTextIntent(text, shareTitle)
                                )
                                viewModel.clearSelection()
                            }
                        },
                        onTranslate = {
                            coroutineScope.launch {
                                val text = viewModel.freshSelectionText() ?: selectedText
                                ExternalTextActions.resolveTranslateIntent(context, text)?.let { intent ->
                                    ExternalTextActions.launchExternalIntent(context, intent)
                                }
                                viewModel.clearSelection()
                            }
                        },
                        onDictionary = {
                            coroutineScope.launch {
                                val text = viewModel.freshSelectionText() ?: selectedText
                                ExternalTextActions.resolveDictionaryIntent(context, text)?.let { intent ->
                                    ExternalTextActions.launchExternalIntent(context, intent)
                                }
                                viewModel.clearSelection()
                            }
                        },
                        onSearchInBook = viewModel::searchSelectionInBook,
                        onReadAloudFromHere = null,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .then(
                                if (topChromeHeightPx > 0) {
                                    Modifier.offset {
                                        IntOffset(0, topChromeHeightPx + 8.dp.roundToPx())
                                    }
                                } else {
                                    Modifier
                                        .statusBarsPadding()
                                        .padding(top = 8.dp)
                                }
                            )
                    )
                }

            if (state.isContentsOpen) {
                ReaderContentsBottomSheet(
                    initialTab = contentsTab,
                    toc = state.toc,
                    bookmarks = state.bookmarks,
                    quotesAndNotes = state.quotesAndNotes,
                    isCurrentPositionBookmarked = state.isCurrentPositionBookmarked,
                    onSelectTocEntry = viewModel::onSelectTocEntry,
                    onToggleCurrentBookmark = viewModel::toggleBookmarkAtCurrentPosition,
                    onJumpToAnnotation = viewModel::jumpToAnnotation,
                    onEditAnnotation = viewModel::editAnnotation,
                    onDeleteAnnotation = viewModel::deleteAnnotation,
                    onDismiss = viewModel::dismissContents
                )
            }

            if (state.isSettingsOpen) {
                ReaderSettingsBottomSheet(
                    settings = state.settings,
                    layoutKind = LayoutKind.REFLOWABLE,
                    isArabicBook = state.isArabicBook,
                    activeBrightnessFollowSystem = state.settings.brightnessFollowSystem,
                    activeManualBrightness = state.settings.manualBrightness,
                    isImportingFont = state.isImportingFont,
                    fontImportError = state.fontImportError,
                    onDismiss = viewModel::dismissSettings,
                    onColorModeChange = viewModel::setReaderColorMode,
                    onFontChange = viewModel::setReaderFont,
                    onSelectCustomFont = viewModel::selectCustomFont,
                    onImportCustomFont = viewModel::importCustomFont,
                    onRemoveCustomFont = viewModel::removeCustomFont,
                    onDismissFontImportError = viewModel::clearFontImportError,
                    onFontSizeChange = viewModel::setFontSizeSp,
                    onFontWeightChange = viewModel::setFontWeight,
                    onLineSpacingChange = viewModel::setLineSpacing,
                    onMarginsChange = { horizontal, _ ->
                        viewModel.setMargins(horizontal, state.settings.marginVerticalDp)
                    },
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
                    isRtlPageTurn = state.isRtl
                )
            }

            if (state.showNoteDialogForSelection && state.selectedText.isNotBlank()) {
                HighlightNoteDialog(
                    quotedText = state.selectedText,
                    onConfirm = { colorKey, note ->
                        viewModel.saveHighlightFromSelection(colorKey = colorKey, noteText = note)
                    },
                    onDismiss = viewModel::dismissSelectionNoteDialog
                )
            }

            val editingAnn = state.editingAnnotation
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
                    onDelete = { viewModel.deleteAnnotation(editingAnn.id) },
                    onDismiss = viewModel::dismissEditAnnotation
                )
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(
                        bottom = if (state.isBarsVisible && !state.isSearchVisible) 96.dp else 16.dp
                    )
            )
            }
        }
    }
}

@Composable
private fun ReadiumTopBar(
    bookTitle: String,
    chapterTitle: String?,
    isSearchVisible: Boolean,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onOpenContents: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAppThemeTokens.current
    Surface(
        color = tokens.topBarContainer,
        contentColor = tokens.onTopBarContainer,
        modifier = modifier
            .fillMaxWidth()
            .testTag("reader_top_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("reader_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.reader_back_chip),
                    tint = tokens.onTopBarContainer
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = bookTitle.ifBlank { stringResource(R.string.reader_title) },
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.onTopBarContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("reader_top_bar_title")
                )
                if (!chapterTitle.isNullOrBlank()) {
                    Text(
                        text = chapterTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.onTopBarContainerMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("reader_top_bar_subtitle")
                    )
                }
            }
            IconButton(
                onClick = onSearch,
                modifier = Modifier.testTag("reader_search_button")
            ) {
                Icon(
                    imageVector = if (isSearchVisible) Icons.Outlined.Close else Icons.Outlined.Search,
                    contentDescription = stringResource(
                        if (isSearchVisible) R.string.reader_close_search else R.string.reader_search
                    ),
                    tint = tokens.onTopBarContainer
                )
            }
            IconButton(
                onClick = onOpenContents,
                modifier = Modifier.testTag("reader_toc_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.FormatListBulleted,
                    contentDescription = stringResource(R.string.reader_toc),
                    tint = tokens.onTopBarContainer
                )
            }
            IconButton(
                onClick = onOpenBookmarks,
                modifier = Modifier.testTag("reader_bookmarks_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.BookmarkBorder,
                    contentDescription = stringResource(R.string.reader_bookmarks),
                    tint = tokens.onTopBarContainer
                )
            }
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.testTag("reader_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = stringResource(R.string.reader_settings),
                    tint = tokens.onTopBarContainer
                )
            }
        }
    }
}

@Composable
private fun ReadiumBottomBar(
    bookTitle: String,
    chapterTitle: String?,
    totalProgression: Double,
    isRtl: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAppThemeTokens.current
    var sliderValue by remember { mutableFloatStateOf(totalProgression.toFloat().coerceIn(0f, 1f)) }
    var isDragging by remember { mutableStateOf(false) }
    LaunchedEffect(totalProgression, isDragging) {
        if (!isDragging) sliderValue = totalProgression.toFloat().coerceIn(0f, 1f)
    }
    val sliderDirection = if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    Surface(
        color = tokens.surface.copy(alpha = 0.96f),
        tonalElevation = 4.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("reader_bottom_bar")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = chapterTitle?.takeIf { it.isNotBlank() } ?: bookTitle,
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reader_chapter_title")
                )
                Text(
                    text = "${(totalProgression * 100.0).roundToInt().coerceIn(0, 100)}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.onSurfaceVariant,
                    modifier = Modifier.testTag("reader_total_percent")
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = if (isRtl) onNext else onPrevious,
                    modifier = Modifier.testTag("reader_prev_unit_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = stringResource(
                            if (isRtl) R.string.reader_next else R.string.reader_previous
                        ),
                        tint = tokens.onSurface
                    )
                }
                CompositionLocalProvider(LocalLayoutDirection provides sliderDirection) {
                    Slider(
                        value = sliderValue,
                        onValueChange = {
                            isDragging = true
                            sliderValue = it
                        },
                        onValueChangeFinished = {
                            isDragging = false
                            onSeek(sliderValue.toDouble())
                        },
                        valueRange = 0f..1f,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reader_progress_slider")
                    )
                }
                IconButton(
                    onClick = if (isRtl) onPrevious else onNext,
                    modifier = Modifier.testTag("reader_next_unit_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = stringResource(
                            if (isRtl) R.string.reader_previous else R.string.reader_next
                        ),
                        tint = tokens.onSurface
                    )
                }
            }
        }
    }
}
