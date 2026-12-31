package app.bookera.ui.library

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import app.bookera.core.contracts.Locator
import app.bookera.domain.model.BookAnnotation
import app.bookera.domain.model.BookCollection
import app.bookera.domain.model.LibraryBook
import app.bookera.domain.model.LibrarySortOption
import app.bookera.domain.model.LibraryViewMode
import app.bookera.domain.model.StorageAccessTier
import app.bookera.ui.theme.LocalAppThemeTokens
import app.bookera.R
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    isExpandedNavigation: Boolean,
    onOpenDrawer: () -> Unit,
    onOpenAllFilesExplanation: () -> Unit,
    onOpenBook: (fileHash: String, at: Locator?) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAppThemeTokens.current
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val pagedBooks: LazyPagingItems<LibraryBook> = viewModel.pagedBooks.collectAsLazyPagingItems()
    val pagedAnnotations: LazyPagingItems<BookAnnotation> = viewModel.pagedAnnotations.collectAsLazyPagingItems()

    // Top-bar text grows with the system font scale. Keep the bar taller instead of clipping:
    // a two-line section title at large scales, and a single-line search field that fits its
    // internal padding (24sp line + 32dp padding, plus breathing room).
    val density = LocalDensity.current
    val fontScale = density.fontScale
    val largeFont = fontScale >= 1.5f
    val titleLineHeight = with(density) { MaterialTheme.typography.titleLarge.lineHeight.toDp() }
    val searchLineHeight = with(density) { MaterialTheme.typography.bodyLarge.lineHeight.toDp() }
    val libraryTopBarHeight = when {
        uiState.isSearchActive -> (searchLineHeight + 40.dp)
            .coerceAtLeast(TopAppBarDefaults.TopAppBarExpandedHeight)
        largeFont -> (titleLineHeight * 2 + 16.dp)
            .coerceAtLeast(TopAppBarDefaults.TopAppBarExpandedHeight)
        else -> TopAppBarDefaults.TopAppBarExpandedHeight
    }
    val searchHintRes = if (largeFont) R.string.library_search_hint_compact else R.string.library_search_hint

    var sortMenuExpanded by remember { mutableStateOf(false) }
    var overflowMenuExpanded by remember { mutableStateOf(false) }
    var activeMenuBook by remember { mutableStateOf<LibraryBook?>(null) }
    var collectionsDialogBook by remember { mutableStateOf<LibraryBook?>(null) }
    var locationDialogBook by remember { mutableStateOf<LibraryBook?>(null) }
    var detailsDialogBook by remember { mutableStateOf<LibraryBook?>(null) }

    var showCreateCollectionDialog by remember { mutableStateOf(false) }
    var collectionToRename by remember { mutableStateOf<BookCollection?>(null) }
    var collectionToDelete by remember { mutableStateOf<BookCollection?>(null) }

    BackHandler(enabled = uiState.isSearchActive || uiState.drillDown != LibraryDrillDown.None) {
        if (uiState.isSearchActive) {
            viewModel.setSearchActive(false)
        } else if (uiState.drillDown != LibraryDrillDown.None) {
            viewModel.navigateBackFromDrillDown()
        }
    }

    val openFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            viewModel.onSafFolderPicked(treeUri)
        }
    }

    val openFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.onStandaloneFilesPicked(uris)
        }
    }

    val movedToTrashMessage = stringResource(R.string.book_moved_to_trash_message)
    val restoreActionLabel = stringResource(R.string.book_action_restore)
    val restoredMessage = stringResource(R.string.book_restored_message)
    val shareFailedMessage = stringResource(R.string.book_share_failed)
    val pathCopiedMessage = stringResource(R.string.book_path_copied)

    activeMenuBook?.let { selectedBook ->
        BookActionsBottomSheet(
            book = selectedBook,
            onDismiss = { activeMenuBook = null },
            onOpen = { onOpenBook(selectedBook.fileHash, null) },
            onMarkStatus = { status -> viewModel.markReadingStatus(selectedBook.id, status) },
            onToggleFavorite = { viewModel.toggleFavorite(selectedBook) },
            onOpenCollections = { collectionsDialogBook = selectedBook },
            onShareFile = {
                if (!shareBookFile(context, selectedBook)) {
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar(shareFailedMessage)
                    }
                }
            },
            onShowLocation = { locationDialogBook = selectedBook },
            onShowDetails = { detailsDialogBook = selectedBook },
            onMoveToTrash = {
                viewModel.moveToTrash(selectedBook.id)
                coroutineScope.launch {
                    val result = snackbarHostState.showSnackbar(
                        message = movedToTrashMessage,
                        actionLabel = restoreActionLabel
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        viewModel.restoreFromTrash(selectedBook.id)
                    }
                }
            },
            onRestore = {
                viewModel.restoreFromTrash(selectedBook.id)
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(restoredMessage)
                }
            }
        )
    }

    collectionsDialogBook?.let { targetBook ->
        val assignedIds by viewModel.observeBookCollectionIds(targetBook.fileHash)
            .collectAsStateWithLifecycle(initialValue = emptyList())
        BookCollectionsDialog(
            book = targetBook,
            collections = uiState.collections,
            assignedCollectionIds = assignedIds.toSet(),
            onToggleCollection = { colId, assign ->
                viewModel.setBookInCollection(colId, targetBook.fileHash, assign)
            },
            onCreateAndAssign = { name ->
                viewModel.createCollection(name = name, fileHashToAdd = targetBook.fileHash)
            },
            onDismiss = { collectionsDialogBook = null }
        )
    }

    locationDialogBook?.let { targetBook ->
        FileLocationDialog(
            book = targetBook,
            onDismiss = { locationDialogBook = null },
            onCopiedPath = {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(pathCopiedMessage)
                }
            }
        )
    }

    detailsDialogBook?.let { targetBook ->
        BookDetailsDialog(
            book = targetBook,
            context = context,
            onDismiss = { detailsDialogBook = null }
        )
    }

    if (showCreateCollectionDialog) {
        CollectionNameDialog(
            title = stringResource(R.string.collection_create),
            confirmLabel = stringResource(R.string.collection_create_short),
            onConfirm = { name ->
                viewModel.createCollection(name)
                showCreateCollectionDialog = false
            },
            onDismiss = { showCreateCollectionDialog = false }
        )
    }

    collectionToRename?.let { target ->
        CollectionNameDialog(
            title = stringResource(R.string.collection_rename),
            initialName = target.name,
            confirmLabel = stringResource(R.string.action_save),
            onConfirm = { newName ->
                viewModel.renameCollection(target.id, newName)
                collectionToRename = null
            },
            onDismiss = { collectionToRename = null }
        )
    }

    collectionToDelete?.let { target ->
        DeleteCollectionConfirmDialog(
            collection = target,
            onConfirm = {
                viewModel.deleteCollection(target.id)
                collectionToDelete = null
            },
            onDismiss = { collectionToDelete = null }
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = tokens.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            if (uiState.activeSection == LibrarySection.COLLECTIONS && uiState.drillDown == LibraryDrillDown.None) {
                FloatingActionButton(
                    onClick = { showCreateCollectionDialog = true },
                    containerColor = tokens.primary,
                    contentColor = tokens.onPrimary,
                    modifier = Modifier
                        .semantics { traversalIndex = 2f }
                        .testTag("create_collection_fab")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = stringResource(R.string.collection_create)
                    )
                }
            }
        },
        topBar = {
            Column(
                modifier = Modifier.semantics {
                    isTraversalGroup = true
                    traversalIndex = 0f
                }
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val compactActions = maxWidth < 480.dp
                    TopAppBar(
                        modifier = Modifier.testTag("library_top_bar"),
                        expandedHeight = libraryTopBarHeight,
                        title = {
                            if (uiState.isSearchActive) {
                                TextField(
                                    value = uiState.searchQuery,
                                    onValueChange = viewModel::setSearchQuery,
                                    placeholder = {
                                        Text(
                                            text = stringResource(searchHintRes),
                                            color = tokens.onTopBarContainerMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(
                                        onSearch = { focusManager.clearFocus() }
                                    ),
                                    colors = TextFieldDefaults.colors(
                                        focusedContainerColor = Color.Transparent,
                                        unfocusedContainerColor = Color.Transparent,
                                        focusedTextColor = tokens.onTopBarContainer,
                                        unfocusedTextColor = tokens.onTopBarContainer,
                                        cursorColor = tokens.onTopBarContainer,
                                        focusedIndicatorColor = Color.Transparent,
                                        unfocusedIndicatorColor = Color.Transparent
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("library_search_input")
                                )
                            } else {
                                Text(
                                    text = resolveScreenTitle(uiState.activeSection, uiState.drillDown),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = tokens.onTopBarContainer,
                                    maxLines = if (largeFont) 2 else 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("library_top_bar_title")
                                )
                            }
                        },
                        navigationIcon = {
                            when {
                                uiState.isSearchActive -> {
                                    IconButton(
                                        onClick = { viewModel.setSearchActive(false) },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("library_search_close")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = stringResource(R.string.reader_close_search),
                                            tint = tokens.onTopBarContainer
                                        )
                                    }
                                }
                                uiState.drillDown != LibraryDrillDown.None -> {
                                    IconButton(
                                        onClick = { viewModel.navigateBackFromDrillDown() },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("library_drill_back_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = stringResource(R.string.nav_back),
                                            tint = tokens.onTopBarContainer
                                        )
                                    }
                                }
                                !isExpandedNavigation -> {
                                    IconButton(
                                        onClick = onOpenDrawer,
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("open_drawer_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Menu,
                                            contentDescription = stringResource(R.string.nav_open_drawer),
                                            tint = tokens.onTopBarContainer
                                        )
                                    }
                                }
                            }
                        },
                        actions = {
                            if (uiState.isSearchActive) {
                                if (uiState.searchQuery.isNotEmpty()) {
                                    IconButton(
                                        onClick = { viewModel.setSearchQuery("") },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("library_search_clear")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Close,
                                            contentDescription = stringResource(R.string.library_search_clear),
                                            tint = tokens.onTopBarContainer
                                        )
                                    }
                                }
                            } else {
                                IconButton(
                                    onClick = { viewModel.setSearchActive(true) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("library_search_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Search,
                                        contentDescription = stringResource(R.string.library_search),
                                        tint = tokens.onTopBarContainer
                                    )
                                }

                                if (compactActions) {
                                    if (uiState.isShowingBookList) {
                                        Box {
                                            IconButton(
                                                onClick = { overflowMenuExpanded = true },
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("library_overflow_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.MoreVert,
                                                    contentDescription = stringResource(R.string.library_more_actions),
                                                    tint = tokens.onTopBarContainer
                                                )
                                            }

                                            DropdownMenu(
                                                expanded = overflowMenuExpanded,
                                                onDismissRequest = { overflowMenuExpanded = false },
                                                containerColor = tokens.surface
                                            ) {
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = stringResource(R.string.library_sort),
                                                            color = tokens.onSurface
                                                        )
                                                    },
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = Icons.AutoMirrored.Outlined.Sort,
                                                            contentDescription = null,
                                                            tint = tokens.onSurfaceVariant
                                                        )
                                                    },
                                                    onClick = {
                                                        overflowMenuExpanded = false
                                                        sortMenuExpanded = true
                                                    },
                                                    modifier = Modifier.testTag("library_sort_button")
                                                )
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = stringResource(
                                                                if (uiState.viewMode == LibraryViewMode.LIST) {
                                                                    R.string.library_view_grid
                                                                } else {
                                                                    R.string.library_view_list
                                                                }
                                                            ),
                                                            color = tokens.onSurface
                                                        )
                                                    },
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = if (uiState.viewMode == LibraryViewMode.LIST) {
                                                                Icons.Outlined.GridView
                                                            } else {
                                                                Icons.AutoMirrored.Outlined.ViewList
                                                            },
                                                            contentDescription = null,
                                                            tint = tokens.onSurfaceVariant
                                                        )
                                                    },
                                                    onClick = {
                                                        overflowMenuExpanded = false
                                                        viewModel.toggleViewMode()
                                                    },
                                                    modifier = Modifier.testTag("library_view_toggle_button")
                                                )
                                                if (uiState.activeSection == LibrarySection.ALL_BOOKS &&
                                                    uiState.drillDown == LibraryDrillDown.None
                                                ) {
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                text = stringResource(R.string.library_refresh),
                                                                color = tokens.onSurface
                                                            )
                                                        },
                                                        leadingIcon = {
                                                            Icon(
                                                                imageVector = Icons.Outlined.Refresh,
                                                                contentDescription = null,
                                                                tint = tokens.onSurfaceVariant
                                                            )
                                                        },
                                                        onClick = {
                                                            overflowMenuExpanded = false
                                                            viewModel.refreshLibrary()
                                                        },
                                                        enabled = !uiState.scanState.isScanning,
                                                        modifier = Modifier.testTag("library_refresh_button")
                                                    )
                                                }
                                            }

                                            SortDropdownMenu(
                                                expanded = sortMenuExpanded,
                                                currentOption = uiState.sortOption,
                                                ascending = uiState.sortAscending,
                                                onSelectOption = { option ->
                                                    viewModel.selectSortOption(option)
                                                    sortMenuExpanded = false
                                                },
                                                onDismiss = { sortMenuExpanded = false }
                                            )
                                        }
                                    }
                                } else {
                                    if (uiState.isShowingBookList) {
                                        Box {
                                            IconButton(
                                                onClick = { sortMenuExpanded = true },
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("library_sort_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Outlined.Sort,
                                                    contentDescription = stringResource(R.string.library_sort),
                                                    tint = tokens.onTopBarContainer
                                                )
                                            }

                                            SortDropdownMenu(
                                                expanded = sortMenuExpanded,
                                                currentOption = uiState.sortOption,
                                                ascending = uiState.sortAscending,
                                                onSelectOption = { option ->
                                                    viewModel.selectSortOption(option)
                                                    sortMenuExpanded = false
                                                },
                                                onDismiss = { sortMenuExpanded = false }
                                            )
                                        }

                                        IconButton(
                                            onClick = { viewModel.toggleViewMode() },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("library_view_toggle_button")
                                        ) {
                                            Icon(
                                                imageVector = if (uiState.viewMode == LibraryViewMode.LIST) {
                                                    Icons.Outlined.GridView
                                                } else {
                                                    Icons.AutoMirrored.Outlined.ViewList
                                                },
                                                contentDescription = stringResource(
                                                    if (uiState.viewMode == LibraryViewMode.LIST) {
                                                        R.string.library_view_grid
                                                    } else {
                                                        R.string.library_view_list
                                                    }
                                                ),
                                                tint = tokens.onTopBarContainer
                                            )
                                        }
                                    }

                                    if (uiState.activeSection == LibrarySection.ALL_BOOKS &&
                                        uiState.drillDown == LibraryDrillDown.None
                                    ) {
                                        IconButton(
                                            onClick = { viewModel.refreshLibrary() },
                                            enabled = !uiState.scanState.isScanning,
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("library_refresh_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Refresh,
                                                contentDescription = stringResource(R.string.library_refresh),
                                                tint = tokens.onTopBarContainer
                                            )
                                        }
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

                AnimatedVisibility(visible = uiState.scanState.isScanning) {
                    val scan = uiState.scanState
                    if (scan.totalCount > 0) {
                        LinearProgressIndicator(
                            progress = {
                                (scan.processedCount.toFloat() / scan.totalCount.toFloat()).coerceIn(0f, 1f)
                            },
                            // topBarAccent is tuned for the dark top bar; secondaryAccent is
                            // reserved for light surfaces where its contrast is AA-safe.
                            color = tokens.topBarAccent,
                            trackColor = tokens.topBarContainer.copy(alpha = 0.35f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .testTag("library_scan_progress_bar")
                        )
                    } else {
                        LinearProgressIndicator(
                            // topBarAccent is tuned for the dark top bar; secondaryAccent is
                            // reserved for light surfaces where its contrast is AA-safe.
                            color = tokens.topBarAccent,
                            trackColor = tokens.topBarContainer.copy(alpha = 0.35f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .testTag("library_scan_progress_bar")
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(tokens.background)
                .padding(innerPadding)
                .semantics {
                    isTraversalGroup = true
                    traversalIndex = 1f
                }
        ) {
            when {
                uiState.isShowingBookList -> {
                    PullToRefreshBox(
                        isRefreshing = uiState.isUserRefreshing,
                        onRefresh = { viewModel.refreshLibrary() },
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            if (uiState.activeSection != LibrarySection.TRASH &&
                                (uiState.duplicateHashes.isNotEmpty() || uiState.onlyDuplicates)
                            ) {
                                DuplicatesFilterBar(
                                    onlyDuplicates = uiState.onlyDuplicates,
                                    duplicateGroupCount = uiState.duplicateHashes.size,
                                    onToggleDuplicates = { viewModel.toggleDuplicatesFilter() }
                                )
                            } else if (uiState.activeSection == LibrarySection.TRASH) {
                                TrashNoticeBanner()
                            }

                            BookListContent(
                                uiState = uiState,
                                pagedBooks = pagedBooks,
                                onOpenAllFilesExplanation = onOpenAllFilesExplanation,
                                onSelectScopedTier = { viewModel.selectScopedTier() },
                                onAddFolder = { openFolderLauncher.launch(null) },
                                onOpenFiles = { openFilesLauncher.launch(arrayOf("*/*")) },
                                onOpenBook = { book -> onOpenBook(book.fileHash, null) },
                                onOpenMenu = { book -> activeMenuBook = book },
                                onClearFilters = { viewModel.clearActiveListFilters() }
                            )
                        }
                    }
                }

                uiState.activeSection == LibrarySection.COLLECTIONS -> {
                    CollectionsListContent(
                        collections = uiState.collections,
                        searchQuery = uiState.searchQuery,
                        onOpenCollection = { viewModel.openCollection(it) },
                        onRenameCollection = { collectionToRename = it },
                        onDeleteCollection = { collectionToDelete = it },
                        onCreateCollection = { showCreateCollectionDialog = true }
                    )
                }

                uiState.activeSection == LibrarySection.AUTHORS -> {
                    AuthorsListContent(
                        authors = uiState.authors,
                        searchQuery = uiState.searchQuery,
                        onOpenAuthor = { viewModel.openAuthor(it) }
                    )
                }

                uiState.activeSection == LibrarySection.SERIES -> {
                    SeriesListContent(
                        seriesList = uiState.seriesList,
                        searchQuery = uiState.searchQuery,
                        onOpenSeries = { viewModel.openSeries(it) }
                    )
                }

                uiState.activeSection == LibrarySection.FORMATS -> {
                    FormatsListContent(
                        formats = uiState.formats,
                        searchQuery = uiState.searchQuery,
                        onOpenFormat = { viewModel.openFormat(it) }
                    )
                }

                uiState.activeSection == LibrarySection.FOLDERS -> {
                    FoldersListContent(
                        folders = uiState.folders,
                        searchQuery = uiState.searchQuery,
                        onOpenFolder = { viewModel.openFolder(it) }
                    )
                }

                uiState.activeSection == LibrarySection.QUOTES_AND_NOTES -> {
                    val shareChooserTitle = stringResource(R.string.annotation_share_quote)
                    QuotesNotesSectionContent(
                        pagedAnnotations = pagedAnnotations,
                        selectedKind = uiState.annotationKindFilter,
                        selectedColor = uiState.annotationColorFilter,
                        hasSearchQuery = uiState.searchQuery.isNotBlank(),
                        onSelectKind = { viewModel.setAnnotationKindFilter(it) },
                        onSelectColor = { viewModel.setAnnotationColorFilter(it) },
                        onOpenAnnotation = { ann -> onOpenBook(ann.fileHash, ann.locator) },
                        onShareAnnotation = { ann ->
                            val text = app.bookera.ui.screens.reader.ExternalTextActions
                                .formatSingleQuoteForShare(ann)
                            app.bookera.ui.screens.reader.ExternalTextActions.launchExternalIntent(
                                context = context,
                                intent = app.bookera.ui.screens.reader.ExternalTextActions
                                    .createShareTextIntent(text, shareChooserTitle)
                            )
                        },
                        onShareAll = {
                            coroutineScope.launch {
                                val items = viewModel.getFilteredAnnotationsForShare()
                                val text = app.bookera.ui.screens.reader.ExternalTextActions
                                    .formatAnnotationsForShare(items)
                                if (text.isNotBlank()) {
                                    app.bookera.ui.screens.reader.ExternalTextActions.launchExternalIntent(
                                        context = context,
                                        intent = app.bookera.ui.screens.reader.ExternalTextActions
                                            .createShareTextIntent(text, shareChooserTitle)
                                    )
                                }
                            }
                        },
                        onDeleteAnnotation = { viewModel.deleteAnnotation(it) },
                        onClearFilters = { viewModel.setSearchQuery("") }
                    )
                }
            }
        }
    }
}

@Composable
private fun BookListContent(
    uiState: LibraryUiState,
    pagedBooks: LazyPagingItems<LibraryBook>,
    onOpenAllFilesExplanation: () -> Unit,
    onSelectScopedTier: () -> Unit,
    onAddFolder: () -> Unit,
    onOpenFiles: () -> Unit,
    onOpenBook: (LibraryBook) -> Unit,
    onOpenMenu: (LibraryBook) -> Unit,
    onClearFilters: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    val showStorageCard = uiState.activeSection == LibrarySection.ALL_BOOKS &&
        uiState.drillDown == LibraryDrillDown.None &&
        !uiState.onlyDuplicates &&
        uiState.searchQuery.isBlank()

    val isRefreshing = pagedBooks.loadState.refresh is LoadState.Loading
    val hasActiveFilters = uiState.onlyDuplicates || uiState.searchQuery.isNotBlank()

    when {
        isRefreshing && pagedBooks.itemCount == 0 -> {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    color = tokens.primary,
                    modifier = Modifier.testTag("library_loading")
                )
            }
        }

        pagedBooks.itemCount == 0 -> {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 600.dp)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    if (showStorageCard) {
                        StorageCardIfNeeded(
                            tier = uiState.storageAccessTier,
                            onEnableAllFiles = onOpenAllFilesExplanation,
                            onUseScopedTier = onSelectScopedTier,
                            onAddFolder = onAddFolder,
                            onOpenFiles = onOpenFiles
                        )
                    }

                    SectionEmptyState(
                        section = uiState.activeSection,
                        drillDown = uiState.drillDown,
                        isScopedMode = uiState.storageAccessTier == StorageAccessTier.SCOPED_SAF,
                        hasActiveFilters = hasActiveFilters,
                        onClearFilters = onClearFilters,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp)
                    )
                }
            }
        }

        uiState.viewMode == LibraryViewMode.GRID -> {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 152.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("library_books_grid"),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (showStorageCard && uiState.storageAccessTier != StorageAccessTier.ALL_FILES) {
                    item(
                        key = "grid_storage_card",
                        span = { GridItemSpan(maxLineSpan) }
                    ) {
                        StorageCardIfNeeded(
                            tier = uiState.storageAccessTier,
                            onEnableAllFiles = onOpenAllFilesExplanation,
                            onUseScopedTier = onSelectScopedTier,
                            onAddFolder = onAddFolder,
                            onOpenFiles = onOpenFiles
                        )
                    }
                }

                items(
                    count = pagedBooks.itemCount,
                    key = pagedBooks.itemKey { it.id }
                ) { index ->
                    val book = pagedBooks[index]
                    if (book != null) {
                        BookGridItemCard(
                            book = book,
                            isDuplicate = book.isAvailable && !book.isInTrash && book.fileHash in uiState.duplicateHashes,
                            onClick = { onOpenBook(book) },
                            onLongClick = { onOpenMenu(book) },
                            onMenuClick = { onOpenMenu(book) }
                        )
                    }
                }
            }
        }

        else -> {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 760.dp)
                        .fillMaxSize()
                        .testTag("library_books_list"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (showStorageCard && uiState.storageAccessTier != StorageAccessTier.ALL_FILES) {
                        item(key = "list_storage_card") {
                            StorageCardIfNeeded(
                                tier = uiState.storageAccessTier,
                                onEnableAllFiles = onOpenAllFilesExplanation,
                                onUseScopedTier = onSelectScopedTier,
                                onAddFolder = onAddFolder,
                                onOpenFiles = onOpenFiles
                            )
                        }
                    }

                    items(
                        count = pagedBooks.itemCount,
                        key = pagedBooks.itemKey { it.id }
                    ) { index ->
                        val book = pagedBooks[index]
                        if (book != null) {
                            BookListItemCard(
                                book = book,
                                isDuplicate = book.isAvailable && !book.isInTrash && book.fileHash in uiState.duplicateHashes,
                                onClick = { onOpenBook(book) },
                                onLongClick = { onOpenMenu(book) },
                                onMenuClick = { onOpenMenu(book) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DuplicatesFilterBar(
    onlyDuplicates: Boolean,
    duplicateGroupCount: Int,
    onToggleDuplicates: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChip(
            selected = onlyDuplicates,
            onClick = onToggleDuplicates,
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            },
            label = {
                Text(
                    text = if (duplicateGroupCount > 0) {
                        stringResource(R.string.library_show_duplicates_count, duplicateGroupCount)
                    } else {
                        stringResource(R.string.library_show_duplicates)
                    }
                )
            },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = tokens.primaryContainer,
                selectedLabelColor = tokens.onPrimaryContainer
            ),
            modifier = Modifier.testTag("filter_show_duplicates_chip")
        )
    }
}

@Composable
private fun TrashNoticeBanner() {
    val tokens = LocalAppThemeTokens.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = tokens.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = tokens.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.trash_safety_notice),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SortDropdownMenu(
    expanded: Boolean,
    currentOption: LibrarySortOption,
    ascending: Boolean,
    onSelectOption: (LibrarySortOption) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = tokens.surface
    ) {
        LibrarySortOption.entries.forEach { option ->
            val selected = option == currentOption
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(option.labelRes()),
                        color = if (selected) tokens.primary else tokens.onSurface
                    )
                },
                leadingIcon = {
                    if (selected) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = tokens.primary
                        )
                    }
                },
                trailingIcon = {
                    if (selected) {
                        Icon(
                            imageVector = if (ascending) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward,
                            contentDescription = stringResource(
                                if (ascending) R.string.sort_ascending else R.string.sort_descending
                            ),
                            tint = tokens.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                },
                onClick = { onSelectOption(option) },
                modifier = Modifier.testTag("sort_option_${option.name.lowercase()}")
            )
        }
    }
}

@Composable
private fun StorageCardIfNeeded(
    tier: StorageAccessTier,
    onEnableAllFiles: () -> Unit,
    onUseScopedTier: () -> Unit,
    onAddFolder: () -> Unit,
    onOpenFiles: () -> Unit
) {
    when (tier) {
        StorageAccessTier.UNSET -> FirstLaunchStorageSetupCard(
            onEnableAllFiles = onEnableAllFiles,
            onUseScopedTier = onUseScopedTier,
            onAddFolder = onAddFolder,
            onOpenFiles = onOpenFiles
        )
        StorageAccessTier.SCOPED_SAF -> ScopedQuickActionsCard(
            onAddFolder = onAddFolder,
            onOpenFiles = onOpenFiles
        )
        StorageAccessTier.ALL_FILES -> Unit
    }
}

@Composable
private fun FirstLaunchStorageSetupCard(
    onEnableAllFiles: () -> Unit,
    onUseScopedTier: () -> Unit,
    onAddFolder: () -> Unit,
    onOpenFiles: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = tokens.surface,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("first_launch_storage_setup_card")
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.FolderSpecial,
                    contentDescription = null,
                    tint = tokens.primary,
                    modifier = Modifier.size(26.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.storage_setup_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.onSurface
                )
            }

            Text(
                text = stringResource(R.string.storage_setup_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.onSurfaceVariant
            )

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = tokens.primaryContainer.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.storage_tier_a_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = tokens.onSurface
                    )
                    Text(
                        text = stringResource(R.string.storage_tier_a_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.onSurfaceVariant
                    )
                    Button(
                        onClick = onEnableAllFiles,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = tokens.primary,
                            contentColor = tokens.onPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("setup_enable_all_files_button")
                    ) {
                        Text(text = stringResource(R.string.storage_tier_a_cta))
                    }
                }
            }

            HorizontalDivider(color = tokens.outline.copy(alpha = 0.4f))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.storage_tier_b_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = tokens.onSurface
                )
                Text(
                    text = stringResource(R.string.storage_tier_b_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.onSurfaceVariant
                )
                DownloadRootNoticeBanner()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onAddFolder,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("setup_add_folder_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CreateNewFolder,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = tokens.primary
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.storage_action_add_folder),
                            color = tokens.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenFiles,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("setup_open_files_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FileOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = tokens.primary
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.storage_action_open_files),
                            color = tokens.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                OutlinedButton(
                    onClick = onUseScopedTier,
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("setup_use_scoped_button")
                ) {
                    Text(
                        text = stringResource(R.string.storage_action_use_scoped),
                        color = tokens.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ScopedQuickActionsCard(
    onAddFolder: () -> Unit,
    onOpenFiles: () -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = tokens.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DownloadRootNoticeBanner()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onAddFolder,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("library_add_folder_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CreateNewFolder,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = tokens.primary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.storage_action_add_folder),
                        color = tokens.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onOpenFiles,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("library_open_files_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FileOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = tokens.primary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.storage_action_open_files),
                        color = tokens.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadRootNoticeBanner() {
    val tokens = LocalAppThemeTokens.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = tokens.surfaceVariant.copy(alpha = 0.7f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = tokens.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.storage_download_root_note),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun resolveScreenTitle(
    section: LibrarySection,
    drillDown: LibraryDrillDown
): String = when (drillDown) {
    is LibraryDrillDown.CollectionBooks -> drillDown.name
    is LibraryDrillDown.AuthorBooks -> drillDown.author
    is LibraryDrillDown.SeriesBooks -> drillDown.series
    is LibraryDrillDown.FormatBooks -> drillDown.format.name
    is LibraryDrillDown.FolderBooks ->
        drillDown.folderPath.trimEnd('/').substringAfterLast('/').ifBlank { drillDown.folderPath }
    LibraryDrillDown.None -> stringResource(section.labelRes())
}

fun LibrarySection.labelRes(): Int = when (this) {
    LibrarySection.READING_NOW -> R.string.section_reading_now
    LibrarySection.ALL_BOOKS -> R.string.section_books_documents
    LibrarySection.FAVORITES -> R.string.section_favorites
    LibrarySection.TO_READ -> R.string.section_to_read
    LibrarySection.HAVE_READ -> R.string.section_have_read
    LibrarySection.COLLECTIONS -> R.string.section_collections
    LibrarySection.AUTHORS -> R.string.section_authors
    LibrarySection.SERIES -> R.string.section_series
    LibrarySection.FORMATS -> R.string.section_formats
    LibrarySection.FOLDERS -> R.string.section_folders
    LibrarySection.QUOTES_AND_NOTES -> R.string.section_quotes_notes
    LibrarySection.TRASH -> R.string.section_trash
}

private fun LibrarySortOption.labelRes(): Int = when (this) {
    LibrarySortOption.LAST_OPENED -> R.string.sort_last_opened
    LibrarySortOption.TITLE -> R.string.sort_title
    LibrarySortOption.AUTHOR -> R.string.sort_author
    LibrarySortOption.SIZE -> R.string.sort_size
    LibrarySortOption.PROGRESS -> R.string.sort_progress
    LibrarySortOption.ADDED -> R.string.sort_added
}
