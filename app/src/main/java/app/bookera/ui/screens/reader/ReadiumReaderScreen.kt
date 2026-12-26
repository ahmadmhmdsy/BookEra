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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bookera.R
import app.bookera.core.contracts.LayoutKind
import app.bookera.ui.theme.LocalAppThemeTokens
import kotlin.math.roundToInt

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
    var contentsTab by remember { mutableIntStateOf(0) }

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

    BackHandler {
        when {
            state.isSettingsOpen -> viewModel.dismissSettings()
            state.isContentsOpen -> viewModel.dismissContents()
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(tokens.background)
            ) {
                if (state.isBarsVisible) {
                    ReadiumTopBar(
                        bookTitle = state.bookTitle,
                        chapterTitle = state.chapterTitle,
                        onBack = onNavigateBack,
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
                ReadiumNavigatorHost(
                    book = book,
                    settings = state.settings,
                    isArabicBook = state.isArabicBook,
                    initialLocator = state.initialLocator,
                    viewModel = viewModel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .then(
                            if (state.isBarsVisible) {
                                Modifier
                            } else {
                                Modifier.safeDrawingPadding()
                            }
                        )
                )
                if (state.isBarsVisible) {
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

            if (state.isContentsOpen) {
                ReaderContentsBottomSheet(
                    initialTab = contentsTab,
                    toc = state.toc,
                    bookmarks = emptyList(),
                    quotesAndNotes = emptyList(),
                    isCurrentPositionBookmarked = false,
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
        }
    }
}

@Composable
private fun ReadiumTopBar(
    bookTitle: String,
    chapterTitle: String?,
    onBack: () -> Unit,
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
                        color = tokens.onTopBarContainer.copy(alpha = 0.75f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("reader_top_bar_subtitle")
                    )
                }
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
                    onClick = onPrevious,
                    modifier = Modifier.testTag("reader_prev_unit_button")
                ) {
                    Icon(
                        imageVector = if (isRtl) {
                            Icons.AutoMirrored.Filled.KeyboardArrowRight
                        } else {
                            Icons.AutoMirrored.Filled.KeyboardArrowLeft
                        },
                        contentDescription = stringResource(R.string.reader_previous),
                        tint = tokens.onSurface
                    )
                }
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
                IconButton(
                    onClick = onNext,
                    modifier = Modifier.testTag("reader_next_unit_button")
                ) {
                    Icon(
                        imageVector = if (isRtl) {
                            Icons.AutoMirrored.Filled.KeyboardArrowLeft
                        } else {
                            Icons.AutoMirrored.Filled.KeyboardArrowRight
                        },
                        contentDescription = stringResource(R.string.reader_next),
                        tint = tokens.onSurface
                    )
                }
            }
        }
    }
}
