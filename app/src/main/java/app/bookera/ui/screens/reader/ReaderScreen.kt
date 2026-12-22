package app.bookera.ui.screens.reader

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.BrightnessMedium
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.Locator
import app.bookera.domain.reader.ReaderTextUtils
import app.bookera.ui.screens.speech.VoicesAndEnginesDialog
import app.bookera.ui.theme.LocalAppThemeTokens
import app.bookera.ui.theme.toTokens
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.produceState
import androidx.compose.ui.text.style.TextDirection
import app.bookera.data.speech.TtsSettingsLauncher
import app.bookera.ui.components.CopyCrashReportButton
import app.bookera.R
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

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
    var showVoicesAndEngines by remember { mutableStateOf(false) }
    var readerMenuExpanded by remember { mutableStateOf(false) }
    var readerTopBarBottomPx by remember { mutableIntStateOf(0) }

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
            !showSettingsSheet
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
            }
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
        ModalBottomSheet(
            onDismissRequest = viewModel::dismissFootnote,
            containerColor = tokens.surface,
            modifier = Modifier.testTag("reader_footnote_sheet")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.reader_footnote_title, activeFootnote.id),
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.onSurface
                )
                HorizontalDivider(color = tokens.outline.copy(alpha = 0.4f))
                Text(
                    text = activeFootnote.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reader_footnote_body")
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = viewModel::dismissFootnote,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("footnote_close_button")
                    ) {
                        Text(stringResource(R.string.action_close))
                    }
                    if (activeFootnote.targetLocator != null) {
                        Spacer(modifier = Modifier.widthIn(min = 8.dp))
                        Button(
                            onClick = viewModel::goToFootnote,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("footnote_go_to_note_button")
                        ) {
                            Text(stringResource(R.string.reader_footnote_go_to_note))
                        }
                    }
                }
            }
        }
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
    ) {
        val isStartEdgeRtl = (LocalLayoutDirection.current == LayoutDirection.Rtl) ||
            (readyState?.isRtlContent == true)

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
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        ReaderErrorCard(
                            kind = content.kind,
                            detail = content.message,
                            readCrashReport = readCrashReport,
                            onRetry = viewModel::retryOpen,
                            onBackToLibrary = {
                                viewModel.onPause()
                                onBackToLibrary()
                            }
                        )
                    }
                }

                is ReaderContentState.Ready -> {
                    if (content.layoutKind == LayoutKind.PAGED) {
                        PagedImageReaderViewer(
                            state = content,
                            continuousScroll = uiState.settings.continuousScroll,
                            backgroundColor = readerColorTokens.background,
                            onViewportChanged = viewModel::updateViewport,
                            onSelectPage = viewModel::onPagedPageSelected,
                            onContinuousPageChanged = viewModel::onPagedContinuousPageChanged,
                            onRequestPageBitmap = { idx -> viewModel.requestPagedPageIfNeeded(idx, prefetchNeighbors = false) },
                            onRequestAspectRatio = viewModel::requestPagedAspectRatioIfNeeded,
                            onTapZone = viewModel::onTapZone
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
            Column(modifier = Modifier.fillMaxWidth()) {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val compactBar = maxWidth < 480.dp
                    TopAppBar(
                        modifier = Modifier
                            .testTag("reader_top_bar")
                            .onGloballyPositioned { coordinates ->
                                readerTopBarBottomPx = coordinates.boundsInRoot().bottom.roundToInt()
                            },
                        title = {
                            if (compactBar) {
                                // The unit title already appears in the bottom bar, so the
                                // compact top bar gives the book title two lines instead.
                                Text(
                                    text = uiState.bookTitle.ifBlank { stringResource(R.string.reader_title) },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = tokens.onTopBarContainer,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("reader_top_bar_title")
                                )
                            } else {
                                Column {
                                    Text(
                                        text = uiState.bookTitle.ifBlank { stringResource(R.string.reader_title) },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = tokens.onTopBarContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.testTag("reader_top_bar_title")
                                    )
                                    val unitTitle = readyState?.unitTitle
                                    if (!unitTitle.isNullOrBlank()) {
                                        Text(
                                            text = unitTitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = tokens.onTopBarContainer.copy(alpha = 0.8f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.testTag("reader_top_bar_subtitle")
                                        )
                                    }
                                }
                            }
                        },
                        navigationIcon = {
                            IconButton(
                                onClick = {
                                    if (uiState.canNavigateBackInHistory) {
                                        viewModel.navigateBackInHistory()
                                    } else {
                                        viewModel.onPause()
                                        onNavigateBack()
                                    }
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("reader_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.nav_back),
                                    tint = tokens.onTopBarContainer
                                )
                            }
                        },
                        actions = {
                            if (compactBar) {
                                if (readyState != null) {
                                    Box {
                                        IconButton(
                                            onClick = { readerMenuExpanded = true },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("reader_overflow_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.MoreVert,
                                                contentDescription = stringResource(R.string.reader_more_actions),
                                                tint = tokens.onTopBarContainer
                                            )
                                        }

                                        DropdownMenu(
                                            expanded = readerMenuExpanded,
                                            onDismissRequest = { readerMenuExpanded = false },
                                            containerColor = tokens.surface
                                        ) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = stringResource(R.string.reader_toc),
                                                        color = tokens.onSurface
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = Icons.AutoMirrored.Outlined.FormatListBulleted,
                                                        contentDescription = null,
                                                        tint = tokens.onSurfaceVariant
                                                    )
                                                },
                                                onClick = {
                                                    readerMenuExpanded = false
                                                    contentsSheetInitialTab = 0
                                                },
                                                modifier = Modifier.testTag("reader_toc_button")
                                            )
                                            if (readyState.layoutKind == LayoutKind.REFLOWABLE) {
                                                val speechActive = uiState.speechSessionState.isActive
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = stringResource(R.string.reader_read_aloud_start),
                                                            color = if (speechActive) tokens.primary else tokens.onSurface
                                                        )
                                                    },
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                                                            contentDescription = null,
                                                            tint = if (speechActive) tokens.primary else tokens.onSurfaceVariant
                                                        )
                                                    },
                                                    onClick = {
                                                        readerMenuExpanded = false
                                                        if (speechActive) {
                                                            viewModel.togglePlayPauseReadAloud()
                                                        } else {
                                                            viewModel.startReadAloudFromCurrentPage()
                                                        }
                                                    },
                                                    modifier = Modifier.testTag("reader_read_aloud_button")
                                                )
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = stringResource(R.string.voices_engines_title),
                                                            color = tokens.onSurface
                                                        )
                                                    },
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                                                            contentDescription = null,
                                                            tint = tokens.onSurfaceVariant
                                                        )
                                                    },
                                                    onClick = {
                                                        readerMenuExpanded = false
                                                        showVoicesAndEngines = true
                                                    },
                                                    modifier = Modifier.testTag("reader_voices_engines_button")
                                                )
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = stringResource(
                                                                if (uiState.isSearchVisible) {
                                                                    R.string.reader_close_search
                                                                } else {
                                                                    R.string.reader_search
                                                                }
                                                            ),
                                                            color = tokens.onSurface
                                                        )
                                                    },
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = if (uiState.isSearchVisible) {
                                                                Icons.Outlined.Close
                                                            } else {
                                                                Icons.Outlined.Search
                                                            },
                                                            contentDescription = null,
                                                            tint = tokens.onSurfaceVariant
                                                        )
                                                    },
                                                    onClick = {
                                                        readerMenuExpanded = false
                                                        viewModel.toggleSearch(!uiState.isSearchVisible)
                                                    },
                                                    modifier = Modifier.testTag("reader_search_button")
                                                )
                                            }
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = stringResource(R.string.reader_bookmarks),
                                                        color = tokens.onSurface
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = if (uiState.isCurrentPositionBookmarked) {
                                                            Icons.Filled.Bookmark
                                                        } else {
                                                            Icons.Outlined.BookmarkBorder
                                                        },
                                                        contentDescription = null,
                                                        tint = tokens.onSurfaceVariant
                                                    )
                                                },
                                                onClick = {
                                                    readerMenuExpanded = false
                                                    contentsSheetInitialTab = 1
                                                },
                                                modifier = Modifier.testTag("reader_bookmarks_button")
                                            )
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = stringResource(R.string.reader_settings),
                                                        color = tokens.onSurface
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Tune,
                                                        contentDescription = null,
                                                        tint = tokens.onSurfaceVariant
                                                    )
                                                },
                                                onClick = {
                                                    readerMenuExpanded = false
                                                    showSettingsSheet = true
                                                },
                                                modifier = Modifier.testTag("reader_settings_button")
                                            )
                                        }
                                    }
                                }
                            } else {
                                if (readyState != null) {
                                    IconButton(
                                        onClick = { contentsSheetInitialTab = 0 },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("reader_toc_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.FormatListBulleted,
                                            contentDescription = stringResource(R.string.reader_toc),
                                            tint = tokens.onTopBarContainer
                                        )
                                    }
                                }
                                if (readyState != null && readyState.layoutKind == LayoutKind.REFLOWABLE) {
                                    IconButton(
                                        onClick = {
                                            if (uiState.speechSessionState.isActive) {
                                                viewModel.togglePlayPauseReadAloud()
                                            } else {
                                                viewModel.startReadAloudFromCurrentPage()
                                            }
                                        },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("reader_read_aloud_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                                            contentDescription = stringResource(R.string.reader_read_aloud_start),
                                            tint = if (uiState.speechSessionState.isActive) {
                                                tokens.primary
                                            } else {
                                                tokens.onTopBarContainer
                                            }
                                        )
                                    }
                                    IconButton(
                                        onClick = { viewModel.toggleSearch(!uiState.isSearchVisible) },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("reader_search_button")
                                    ) {
                                        Icon(
                                            imageVector = if (uiState.isSearchVisible) {
                                                Icons.Outlined.Close
                                            } else {
                                                Icons.Outlined.Search
                                            },
                                            contentDescription = stringResource(
                                                if (uiState.isSearchVisible) {
                                                    R.string.reader_close_search
                                                } else {
                                                    R.string.reader_search
                                                }
                                            ),
                                            tint = tokens.onTopBarContainer
                                        )
                                    }
                                }
                                if (readyState != null) {
                                    IconButton(
                                        onClick = { contentsSheetInitialTab = 1 },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("reader_bookmarks_button")
                                    ) {
                                        Icon(
                                            imageVector = if (uiState.isCurrentPositionBookmarked) {
                                                Icons.Filled.Bookmark
                                            } else {
                                                Icons.Outlined.BookmarkBorder
                                            },
                                            contentDescription = stringResource(R.string.reader_bookmarks),
                                            tint = tokens.onTopBarContainer
                                        )
                                    }
                                }
                                if (readyState != null) {
                                    IconButton(
                                        onClick = { showSettingsSheet = true },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("reader_settings_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Tune,
                                            contentDescription = stringResource(R.string.reader_settings),
                                            tint = tokens.onTopBarContainer
                                        )
                                    }
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = tokens.topBarContainer,
                            titleContentColor = tokens.onTopBarContainer,
                            navigationIconContentColor = tokens.onTopBarContainer
                        )
                    )
                }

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
                onReadAloudFromHere = viewModel::readAloudFromSelection,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset {
                        val topPx = if (uiState.areBarsVisible && readerTopBarBottomPx > 0) {
                            readerTopBarBottomPx + 8.dp.roundToPx()
                        } else {
                            statusBarHeightPx + 8.dp.roundToPx()
                        }
                        IntOffset(0, topPx)
                    }
            )
        }

        // Bottom area: Read Aloud chip + 10s history Back chip + Bottom bar overlay
        Column(
            modifier = Modifier.align(Alignment.BottomCenter),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val isMiniPlayerVisible = uiState.speechSessionState.isActive || uiState.speechState.isSpeaking
            AnimatedVisibility(visible = isMiniPlayerVisible) {
                val playerModifier = if (uiState.areBarsVisible && readyState != null) {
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
                val chipBottomPadding = if (uiState.areBarsVisible) 8.dp else 16.dp
                val chipBaseModifier = if (uiState.areBarsVisible) {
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
                visible = uiState.areBarsVisible && readyState != null,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut()
            ) {
                if (readyState != null) {
                    ReaderBottomNavBar(
                        bookTitle = uiState.bookTitle,
                        readyState = readyState,
                        onScrubProgress = viewModel::scrubToBookProgress,
                        onSelectPage = viewModel::onPagedPageSelected,
                        onRequestThumbnail = viewModel::requestPagedThumbnailIfNeeded,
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

@Composable
private fun ReaderBottomNavBar(
    bookTitle: String,
    readyState: ReaderContentState.Ready,
    onScrubProgress: (Float) -> Unit,
    onSelectPage: (Int) -> Unit,
    onRequestThumbnail: (Int) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    val totalPercent = (readyState.totalProgression * 100.0).roundToInt().coerceIn(0, 100)
    val remoteProgress = readyState.totalProgression.toFloat().coerceIn(0f, 1f)
    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderDragValue by remember(remoteProgress) { mutableFloatStateOf(remoteProgress) }
    val displaySliderValue = if (isDraggingSlider) sliderDragValue else remoteProgress

    Surface(
        color = tokens.surface.copy(alpha = 0.96f),
        tonalElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reader_bottom_bar")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = readyState.unitTitle?.takeIf { it.isNotBlank() } ?: bookTitle,
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reader_chapter_title")
                )
                Text(
                    text = stringResource(R.string.reader_total_percent, totalPercent),
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.primary,
                    modifier = Modifier
                        .padding(start = 12.dp)
                        .testTag("reader_total_percent")
                )
            }

            if (readyState.layoutKind == LayoutKind.PAGED && readyState.totalUnits > 0) {
                PagedThumbnailStrip(
                    totalUnits = readyState.totalUnits,
                    currentUnitIndex = readyState.currentUnitIndex,
                    isRtl = readyState.isRtlPageTurn,
                    thumbnails = readyState.pagedThumbnails,
                    onRequestThumbnail = onRequestThumbnail,
                    onSelectPage = onSelectPage
                )
            }

            val sliderDir = if (readyState.isRtlPageTurn) LayoutDirection.Rtl else LayoutDirection.Ltr
            CompositionLocalProvider(LocalLayoutDirection provides sliderDir) {
                Slider(
                    value = displaySliderValue,
                    onValueChange = { next ->
                        isDraggingSlider = true
                        sliderDragValue = next
                    },
                    onValueChangeFinished = {
                        val target = sliderDragValue
                        isDraggingSlider = false
                        onScrubProgress(target)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reader_progress_slider")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val canGoPrev = if (readyState.layoutKind == LayoutKind.PAGED) {
                    readyState.currentUnitIndex > 0
                } else {
                    readyState.currentPageInUnit > 0 || readyState.currentUnitIndex > 0
                }
                val canGoNext = if (readyState.layoutKind == LayoutKind.PAGED) {
                    readyState.currentUnitIndex < readyState.totalUnits - 1
                } else {
                    readyState.currentPageInUnit < readyState.totalPagesInUnit - 1 ||
                        readyState.currentUnitIndex < readyState.totalUnits - 1
                }

                IconButton(
                    onClick = if (readyState.isRtlPageTurn) onNext else onPrevious,
                    enabled = if (readyState.isRtlPageTurn) canGoNext else canGoPrev,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_prev_unit_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = stringResource(
                            if (readyState.isRtlPageTurn) R.string.reader_next else R.string.reader_previous
                        ),
                        tint = tokens.primary
                    )
                }

                val counterText = if (readyState.layoutKind == LayoutKind.PAGED) {
                    stringResource(
                        R.string.reader_page_counter,
                        readyState.currentUnitIndex + 1,
                        readyState.totalUnits
                    )
                } else {
                    stringResource(
                        R.string.reader_page_in_chapter,
                        readyState.currentPageInUnit + 1,
                        readyState.totalPagesInUnit.coerceAtLeast(1)
                    )
                }
                Text(
                    text = counterText,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.onSurfaceVariant,
                    modifier = Modifier.testTag("reader_unit_counter")
                )

                IconButton(
                    onClick = if (readyState.isRtlPageTurn) onPrevious else onNext,
                    enabled = if (readyState.isRtlPageTurn) canGoPrev else canGoNext,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_next_unit_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = stringResource(
                            if (readyState.isRtlPageTurn) R.string.reader_previous else R.string.reader_next
                        ),
                        tint = tokens.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchBarPanel(
    query: String,
    isSearching: Boolean,
    results: List<Locator>,
    activeIndex: Int,
    matchTypedTashkeel: Boolean,
    showTashkeelOption: Boolean,
    showNoResults: Boolean,
    onMatchTypedTashkeelChange: (Boolean) -> Unit,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onResultClick: (Int) -> Unit,
    onPreviousMatch: () -> Unit,
    onNextMatch: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    Surface(
        color = tokens.surface,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = { Text(stringResource(R.string.reader_search_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reader_search_input")
                )
                Button(
                    onClick = onSearch,
                    enabled = !isSearching,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_search_submit_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = stringResource(R.string.reader_search)
                    )
                }
            }

            if (showTashkeelOption) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(
                            value = matchTypedTashkeel,
                            role = Role.Switch,
                            onValueChange = onMatchTypedTashkeelChange
                        )
                        .testTag("reader_search_tashkeel_toggle"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Switch(
                        checked = matchTypedTashkeel,
                        onCheckedChange = null
                    )
                    Text(
                        text = stringResource(R.string.reader_search_match_tashkeel),
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }
                val trimmedQuery = query.trim()
                if (trimmedQuery.isNotEmpty()) {
                    val queryHasTashkeel = ReaderTextUtils.containsArabicTashkeel(trimmedQuery)
                    when {
                        matchTypedTashkeel && !queryHasTashkeel -> Text(
                            text = stringResource(R.string.reader_search_tashkeel_hint_narrow),
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.onSurfaceVariant,
                            modifier = Modifier.testTag("reader_search_tashkeel_narrow_hint")
                        )
                        !matchTypedTashkeel && queryHasTashkeel -> Text(
                            text = stringResource(R.string.reader_search_tashkeel_hint_ignored),
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.onSurfaceVariant,
                            modifier = Modifier.testTag("reader_search_tashkeel_ignored_hint")
                        )
                    }
                }
            }

            if (isSearching) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else if (results.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val currentDisplay = if (activeIndex in results.indices) activeIndex + 1 else 1
                    Text(
                        text = stringResource(R.string.reader_search_match_counter, currentDisplay, results.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = tokens.primary,
                        modifier = Modifier.testTag("reader_search_counter")
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onPreviousMatch,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reader_search_prev_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowUp,
                                contentDescription = stringResource(R.string.reader_search_prev_match),
                                tint = tokens.onSurface
                            )
                        }
                        IconButton(
                            onClick = onNextMatch,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reader_search_next_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowDown,
                                contentDescription = stringResource(R.string.reader_search_next_match),
                                tint = tokens.onSurface
                            )
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp)
                        .testTag("reader_search_results_list")
                ) {
                    itemsIndexed(results) { index, loc ->
                        val isActive = index == activeIndex
                        val annotated = buildAnnotatedString {
                            if (!loc.textBefore.isNullOrBlank()) {
                                append("…${loc.textBefore}")
                            }
                            withStyle(
                                SpanStyle(
                                    fontWeight = FontWeight.Bold,
                                    color = tokens.primary,
                                    background = tokens.primaryContainer.copy(alpha = if (isActive) 0.85f else 0.35f)
                                )
                            ) {
                                append(loc.highlight.orEmpty())
                            }
                            if (!loc.textAfter.isNullOrBlank()) {
                                append("${loc.textAfter}…")
                            }
                        }
                        Surface(
                            color = if (isActive) tokens.primaryContainer.copy(alpha = 0.28f) else Color.Transparent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onResultClick(index) }
                                .testTag("reader_search_result_$index")
                        ) {
                            Text(
                                text = annotated,
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
                            )
                        }
                        HorizontalDivider(color = tokens.outline.copy(alpha = 0.25f))
                    }
                }
            } else if (showNoResults) {
                Text(
                    text = stringResource(R.string.reader_search_no_results),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.onSurfaceVariant,
                    modifier = Modifier.testTag("reader_search_no_results")
                )
            }
        }
    }
}

@Composable
private fun ComingSoonCard(format: BookFormat) {
    val tokens = LocalAppThemeTokens.current
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = tokens.surface,
        tonalElevation = 2.dp,
        modifier = Modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .testTag("reader_coming_soon_card")
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.HourglassTop,
                contentDescription = null,
                tint = tokens.primary,
                modifier = Modifier.size(44.dp)
            )
            Text(
                text = stringResource(R.string.reader_coming_soon_title, format.name),
                style = MaterialTheme.typography.headlineSmall,
                color = tokens.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.reader_coming_soon_body, format.name),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

/** Shows invisible characters as codes: some of them reorder text and can disguise an address. */
internal fun visibleLinkAddress(link: String): String =
    Regex("[\\p{Cc}\\p{Cf}]").replace(link) { "\\u%04X".format(java.util.Locale.ROOT, it.value.codePointAt(0)) }

@Composable
private fun ExternalLinkDialog(
    link: String,
    onOpen: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("reader_external_link_dialog"),
        title = { Text(stringResource(R.string.reader_external_link_title)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 240.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(stringResource(R.string.reader_external_link_body))
                Text(
                    text = visibleLinkAddress(link),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        textDirection = TextDirection.Ltr
                    ),
                    modifier = Modifier.testTag("reader_external_link_address")
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onOpen,
                modifier = Modifier.testTag("reader_external_link_open")
            ) {
                Text(stringResource(R.string.reader_external_link_open))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("reader_external_link_cancel")
            ) {
                Text(stringResource(R.string.reader_external_link_cancel))
            }
        }
    )
}

@Composable
private fun ReaderErrorCard(
    kind: app.bookera.ui.screens.reader.ReaderErrorKind,
    detail: String?,
    readCrashReport: suspend () -> String?,
    onRetry: () -> Unit,
    onBackToLibrary: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    val crashReport by produceState<String?>(null) { value = readCrashReport() }
    val titleRes = when (kind) {
        app.bookera.ui.screens.reader.ReaderErrorKind.FILE_DISAPPEARED ->
            R.string.reader_error_disappeared_title
        app.bookera.ui.screens.reader.ReaderErrorKind.CORRUPTED_FILE ->
            R.string.reader_error_corrupted_title
        else -> R.string.reader_error_title
    }
    val bodyText = when (kind) {
        app.bookera.ui.screens.reader.ReaderErrorKind.BOOK_NOT_FOUND ->
            stringResource(R.string.reader_error_missing_book)
        app.bookera.ui.screens.reader.ReaderErrorKind.FILE_UNAVAILABLE ->
            stringResource(R.string.reader_error_unavailable_body)
        app.bookera.ui.screens.reader.ReaderErrorKind.FILE_DISAPPEARED ->
            stringResource(R.string.reader_error_disappeared_body)
        app.bookera.ui.screens.reader.ReaderErrorKind.CORRUPTED_FILE ->
            stringResource(R.string.reader_error_corrupted_body)
        app.bookera.ui.screens.reader.ReaderErrorKind.TOO_LARGE ->
            stringResource(R.string.reader_error_too_large_body)
        app.bookera.ui.screens.reader.ReaderErrorKind.EMPTY_CONTENT ->
            stringResource(R.string.reader_error_empty_content)
        app.bookera.ui.screens.reader.ReaderErrorKind.UNKNOWN ->
            detail?.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.reader_error_missing_book)
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = tokens.surface,
        tonalElevation = 2.dp,
        modifier = Modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .testTag("reader_error_card")
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = tokens.primary,
                modifier = Modifier.size(44.dp)
            )
            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.headlineSmall,
                color = tokens.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = bodyText,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onBackToLibrary,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_error_back_button")
                ) {
                    Text(stringResource(R.string.reader_back_to_library))
                }
                Button(
                    onClick = onRetry,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reader_retry_button")
                ) {
                    Text(stringResource(R.string.reader_retry))
                }
            }
            crashReport?.let { CopyCrashReportButton(it) }
        }
    }
}
