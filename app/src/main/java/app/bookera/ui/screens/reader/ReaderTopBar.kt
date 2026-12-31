package app.bookera.ui.screens.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.bookera.R
import app.bookera.core.contracts.LayoutKind
import app.bookera.ui.theme.LocalAppThemeTokens
import kotlin.math.roundToInt

/** The bar above the page: title, back, and the actions as buttons or, on narrow screens, one menu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderTopBar(
    viewModel: ReaderViewModel,
    uiState: ReaderUiState,
    menuExpanded: Boolean,
    onMenuExpandedChange: (Boolean) -> Unit,
    onNavigateBack: () -> Unit,
    onOpenContents: (tab: Int) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenVoicesAndEngines: () -> Unit,
    onBottomChanged: (bottomPx: Int) -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    val readyState = uiState.contentState as? ReaderContentState.Ready
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val compactBar = maxWidth < 480.dp
        val density = LocalDensity.current
        val largeFont = density.fontScale >= 1.5f
        val titleLineHeight = with(density) { MaterialTheme.typography.titleMedium.lineHeight.toDp() }
        val subtitleLineHeight = with(density) { MaterialTheme.typography.bodySmall.lineHeight.toDp() }
        val hasSubtitle = !compactBar && !readyState?.unitTitle.isNullOrBlank()
        // Compact shows up to three title lines at 200% (two at normal scale); wide shows title +
        // unit subtitle. Grow the bar with the system font scale so no line is clipped.
        val compactTitleLines = if (largeFont) 3 else 2
        val wideTitleLines = if (largeFont) 2 else 1
        val contentHeight = if (compactBar) {
            titleLineHeight * compactTitleLines
        } else {
            titleLineHeight * wideTitleLines + if (hasSubtitle) subtitleLineHeight else 0.dp
        }
        val expandedHeight = (contentHeight + 16.dp)
            .coerceAtLeast(TopAppBarDefaults.TopAppBarExpandedHeight)
        TopAppBar(
            modifier = Modifier
                .testTag("reader_top_bar")
                .onGloballyPositioned { coordinates ->
                    onBottomChanged(coordinates.boundsInRoot().bottom.roundToInt())
                },
            expandedHeight = expandedHeight,
            title = {
                if (compactBar) {
                    // The unit title already appears in the bottom bar, so the
                    // compact top bar gives the book title two lines instead.
                    Text(
                        text = uiState.bookTitle.ifBlank { stringResource(R.string.reader_title) },
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.onTopBarContainer,
                        maxLines = compactTitleLines,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("reader_top_bar_title")
                    )
                } else {
                    Column {
                        Text(
                            text = uiState.bookTitle.ifBlank { stringResource(R.string.reader_title) },
                            style = MaterialTheme.typography.titleMedium,
                            color = tokens.onTopBarContainer,
                            maxLines = wideTitleLines,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("reader_top_bar_title")
                        )
                        val unitTitle = readyState?.unitTitle
                        if (!unitTitle.isNullOrBlank()) {
                            Text(
                                text = unitTitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.onTopBarContainerMuted,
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
                                onClick = { onMenuExpandedChange(true) },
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
                                expanded = menuExpanded,
                                onDismissRequest = { onMenuExpandedChange(false) },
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
                                        onMenuExpandedChange(false)
                                        onOpenContents(0)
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
                                            onMenuExpandedChange(false)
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
                                            onMenuExpandedChange(false)
                                            onOpenVoicesAndEngines()
                                        },
                                        modifier = Modifier.testTag("reader_voices_engines_button")
                                    )
                                }
                                if (readyState.canSearch) {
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
                                            onMenuExpandedChange(false)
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
                                        onMenuExpandedChange(false)
                                        onOpenContents(1)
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
                                        onMenuExpandedChange(false)
                                        onOpenSettings()
                                    },
                                    modifier = Modifier.testTag("reader_settings_button")
                                )
                            }
                        }
                    }
                } else {
                    if (readyState != null) {
                        IconButton(
                            onClick = { onOpenContents(0) },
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
                                    tokens.topBarAccent
                                } else {
                                    tokens.onTopBarContainer
                                }
                            )
                        }
                    }
                    if (readyState != null && readyState.canSearch) {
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
                            onClick = { onOpenContents(1) },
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
                            onClick = { onOpenSettings() },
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
}
