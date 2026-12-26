package app.bookera.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.AutoAwesomeMotion
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.outlined.AutoAwesomeMotion
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.Locator
import app.bookera.core.contracts.ReaderLauncher
import app.bookera.data.repository.SettingsRepository
import app.bookera.data.scan.ExternalBookIntentOpener
import app.bookera.data.scan.ResolvedExternalBook
import app.bookera.data.scan.StorageAccessHelper
import app.bookera.di.AppContainer
import app.bookera.domain.model.LibraryBook
import app.bookera.domain.model.ShellThemePreset
import app.bookera.ui.library.LibraryScreen
import app.bookera.ui.library.LibrarySection
import app.bookera.ui.library.LibraryViewModel
import app.bookera.ui.library.labelRes
import app.bookera.ui.navigation.BookEraRoute
import app.bookera.ui.navigation.TransientReaderBook
import app.bookera.ui.screens.about.AboutScreen
import app.bookera.ui.screens.diagnostics.DiagnosticsScreen
import app.bookera.ui.screens.diagnostics.DiagnosticsViewModel
import app.bookera.ui.screens.reader.ReaderErrorCard
import app.bookera.ui.screens.reader.ReaderErrorKind
import app.bookera.ui.screens.reader.ReaderRouteUiState
import app.bookera.ui.screens.reader.ReaderRouteViewModel
import app.bookera.ui.screens.reader.ReaderScreen
import app.bookera.ui.screens.reader.ReaderViewModel
import app.bookera.ui.screens.reader.ReadiumReaderScreen
import app.bookera.ui.screens.reader.ReadiumReaderViewModel
import app.bookera.ui.screens.settings.SettingsScreen
import app.bookera.ui.screens.settings.SettingsViewModel
import app.bookera.ui.screens.storage.AllFilesAccessScreen
import app.bookera.ui.theme.BookEraTheme
import app.bookera.ui.theme.LocalAppThemeTokens
import app.bookera.BookEraApplication
import app.bookera.BuildConfig
import app.bookera.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private class NavControllerReaderLauncher(
    private val navController: NavHostController,
    private val coroutineScope: CoroutineScope,
    private val settingsRepository: SettingsRepository
) : ReaderLauncher {
    override fun open(fileHash: String, at: Locator?) {
        coroutineScope.launch(NonCancellable) {
            settingsRepository.setActiveReaderFileHash(fileHash)
        }
        val locatorJson = at?.let { Json.encodeToString(it) }
        navController.navigate(BookEraRoute.Reader(fileHash = fileHash, locatorJson = locatorJson))
    }
}

/**
 * Leaves the reader and restores the active-reader marker for whatever reader
 * remains on the back stack (a stacked reader kept open from an external
 * "Open with"), or clears it when returning to the library.
 */
private fun exitReaderAndSyncActiveHash(
    navController: NavHostController,
    coroutineScope: CoroutineScope,
    settingsRepository: SettingsRepository
) {
    navController.navigateUp()
    val nextReaderHash = navController.currentBackStackEntry
        ?.takeIf { it.destination.hasRoute<BookEraRoute.Reader>() }
        ?.toRoute<BookEraRoute.Reader>()
        ?.fileHash
    coroutineScope.launch(NonCancellable) {
        settingsRepository.setActiveReaderFileHash(nextReaderHash)
    }
}

private fun ResolvedExternalBook.toTransientReaderBook(): TransientReaderBook = TransientReaderBook(
    uri = uri,
    fileHash = fileHash,
    displayName = displayName,
    title = title,
    author = author,
    format = format.name,
    fileSizeBytes = fileSizeBytes,
    lastModifiedMs = lastModifiedMs,
    folderPath = folderPath
)

internal fun TransientReaderBook.toLibraryBook(): LibraryBook = LibraryBook(
    id = 0L,
    uri = uri,
    fileHash = fileHash,
    displayName = displayName,
    title = title.ifBlank { displayName },
    author = author,
    format = runCatching { BookFormat.valueOf(format) }.getOrDefault(BookFormat.UNKNOWN),
    fileSizeBytes = fileSizeBytes,
    lastModifiedMs = lastModifiedMs,
    folderPath = folderPath,
    isAvailable = true,
    addedAt = lastModifiedMs,
    updatedAt = lastModifiedMs
)

private data class NavDestinationSpec(
    val id: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val section: LibrarySection? = null,
    val route: BookEraRoute? = null,
    val dividerAfter: Boolean = false
)

private val PrimaryDestinations: List<NavDestinationSpec> = listOf(
    NavDestinationSpec(
        id = "reading_now",
        labelRes = R.string.section_reading_now,
        selectedIcon = Icons.AutoMirrored.Filled.MenuBook,
        unselectedIcon = Icons.AutoMirrored.Outlined.MenuBook,
        section = LibrarySection.READING_NOW
    ),
    NavDestinationSpec(
        id = "books_documents",
        labelRes = R.string.section_books_documents,
        selectedIcon = Icons.AutoMirrored.Filled.LibraryBooks,
        unselectedIcon = Icons.AutoMirrored.Outlined.LibraryBooks,
        section = LibrarySection.ALL_BOOKS
    ),
    NavDestinationSpec(
        id = "favorites",
        labelRes = R.string.section_favorites,
        selectedIcon = Icons.Filled.Favorite,
        unselectedIcon = Icons.Outlined.FavoriteBorder,
        section = LibrarySection.FAVORITES
    ),
    NavDestinationSpec(
        id = "to_read",
        labelRes = R.string.section_to_read,
        selectedIcon = Icons.Filled.Bookmark,
        unselectedIcon = Icons.Outlined.BookmarkBorder,
        section = LibrarySection.TO_READ
    ),
    NavDestinationSpec(
        id = "have_read",
        labelRes = R.string.section_have_read,
        selectedIcon = Icons.Filled.DoneAll,
        unselectedIcon = Icons.Outlined.DoneAll,
        section = LibrarySection.HAVE_READ,
        dividerAfter = true
    ),
    NavDestinationSpec(
        id = "collections",
        labelRes = R.string.section_collections,
        selectedIcon = Icons.Filled.CollectionsBookmark,
        unselectedIcon = Icons.Outlined.CollectionsBookmark,
        section = LibrarySection.COLLECTIONS
    ),
    NavDestinationSpec(
        id = "authors",
        labelRes = R.string.section_authors,
        selectedIcon = Icons.Filled.Person,
        unselectedIcon = Icons.Outlined.PersonOutline,
        section = LibrarySection.AUTHORS
    ),
    NavDestinationSpec(
        id = "series",
        labelRes = R.string.section_series,
        selectedIcon = Icons.Filled.AutoAwesomeMotion,
        unselectedIcon = Icons.Outlined.AutoAwesomeMotion,
        section = LibrarySection.SERIES
    ),
    NavDestinationSpec(
        id = "formats",
        labelRes = R.string.section_formats,
        selectedIcon = Icons.Filled.Style,
        unselectedIcon = Icons.Outlined.Style,
        section = LibrarySection.FORMATS
    ),
    NavDestinationSpec(
        id = "folders",
        labelRes = R.string.section_folders,
        selectedIcon = Icons.Filled.Folder,
        unselectedIcon = Icons.Outlined.Folder,
        section = LibrarySection.FOLDERS,
        dividerAfter = true
    ),
    NavDestinationSpec(
        id = "quotes_notes",
        labelRes = R.string.section_quotes_notes,
        selectedIcon = Icons.Filled.FormatQuote,
        unselectedIcon = Icons.Outlined.FormatQuote,
        section = LibrarySection.QUOTES_AND_NOTES
    ),
    NavDestinationSpec(
        id = "trash",
        labelRes = R.string.section_trash,
        selectedIcon = Icons.Filled.Delete,
        unselectedIcon = Icons.Outlined.DeleteOutline,
        section = LibrarySection.TRASH,
        dividerAfter = true
    ),
    NavDestinationSpec(
        id = "settings",
        labelRes = R.string.drawer_settings,
        selectedIcon = Icons.Filled.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        route = BookEraRoute.Settings
    ),
    NavDestinationSpec(
        id = "about",
        labelRes = R.string.drawer_about,
        selectedIcon = Icons.Filled.Info,
        unselectedIcon = Icons.Outlined.Info,
        route = BookEraRoute.About
    )
)

@Composable
fun BookEraApp(
    appContainer: AppContainer,
    externalIntent: Intent? = null,
    onExternalIntentConsumed: () -> Unit = {},
    takePersistableReadPermission: (Context, Uri) -> Boolean = { context, uri ->
        StorageAccessHelper.takePersistableReadPermission(context.contentResolver, uri)
    }
) {
    val shellPreset by appContainer.settingsRepository.shellThemePreset
        .collectAsStateWithLifecycle(initialValue = ShellThemePreset.CLASSIC_TEAL_WARM_PAPER)

    BookEraTheme(preset = shellPreset) {
        val navController = rememberNavController()
        val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
        val coroutineScope = rememberCoroutineScope()
        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentDestination = navBackStackEntry?.destination
        val isReaderRoute = currentDestination?.hasRoute<BookEraRoute.Reader>() == true

        val libraryViewModel: LibraryViewModel = viewModel(
            factory = LibraryViewModel.Factory(
                observeLibraryUseCase = appContainer.observeLibraryUseCase,
                libraryRepository = appContainer.libraryRepository,
                annotationRepository = appContainer.annotationRepository,
                settingsRepository = appContainer.settingsRepository,
                scanCoordinator = appContainer.scanCoordinator
            )
        )
        val libraryUiState by libraryViewModel.uiState.collectAsStateWithLifecycle()

        val readerLauncher: ReaderLauncher = remember(navController, coroutineScope, appContainer) {
            NavControllerReaderLauncher(
                navController = navController,
                coroutineScope = coroutineScope,
                settingsRepository = appContainer.settingsRepository
            )
        }

        val openExternalBook: (ResolvedExternalBook) -> Unit = { target ->
            if (target.durable) {
                readerLauncher.open(target.fileHash)
            } else {
                // Stack the transient reader like a durable one: launchSingleTop
                // would replace an open reader and lose it from the back stack.
                navController.navigate(
                    BookEraRoute.Reader(
                        fileHash = target.fileHash,
                        transientBookJson = Json.encodeToString(target.toTransientReaderBook())
                    )
                )
            }
        }

        var isStartupRestoreResolved by remember { mutableStateOf(false) }
        var hasEnteredReader by remember { mutableStateOf(false) }
        val appSnackbarHostState = remember { SnackbarHostState() }
        val externalOpenFailedMessage = stringResource(R.string.external_open_failed)

        LaunchedEffect(isReaderRoute) {
            if (isReaderRoute) {
                hasEnteredReader = true
                // Another app can send a book while the drawer covers the library.
                if (drawerState.targetValue == DrawerValue.Open) launch { drawerState.close() }
            } else if (hasEnteredReader) {
                hasEnteredReader = false
                withContext(NonCancellable) {
                    appContainer.settingsRepository.setActiveReaderFileHash(null)
                }
            }
        }

        val isLibraryRoute = currentDestination?.hasRoute<BookEraRoute.Library>() == true
        val isSettingsRoute = currentDestination?.hasRoute<BookEraRoute.Settings>() == true
        val isAboutRoute = currentDestination?.hasRoute<BookEraRoute.About>() == true

        fun onDestinationSelected(spec: NavDestinationSpec) {
            coroutineScope.launch { drawerState.close() }
            if (spec.section != null) {
                libraryViewModel.selectSection(spec.section)
                if (!isLibraryRoute) {
                    navController.navigate(BookEraRoute.Library) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            } else if (spec.route != null) {
                navController.navigate(spec.route) {
                    launchSingleTop = true
                }
            }
        }

        fun isSelected(spec: NavDestinationSpec): Boolean = when {
            spec.section != null -> isLibraryRoute && libraryUiState.activeSection == spec.section
            spec.route == BookEraRoute.Settings -> isSettingsRoute
            spec.route == BookEraRoute.About -> isAboutRoute
            else -> false
        }

        Box(modifier = Modifier.fillMaxSize()) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useNavigationRail = maxWidth > 600.dp

                if (useNavigationRail) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        if (!isReaderRoute) {
                            BookEraNavigationRail(
                                destinations = PrimaryDestinations,
                                isSelected = ::isSelected,
                                onSelect = ::onDestinationSelected
                            )
                        }
                        BookEraNavHost(
                            appContainer = appContainer,
                            navController = navController,
                            libraryViewModel = libraryViewModel,
                            readerLauncher = readerLauncher,
                            isExpandedNavigation = true,
                            onOpenDrawer = {},
                            onExitReader = {
                                exitReaderAndSyncActiveHash(
                                    navController = navController,
                                    coroutineScope = coroutineScope,
                                    settingsRepository = appContainer.settingsRepository
                                )
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    ModalNavigationDrawer(
                        drawerState = drawerState,
                        gesturesEnabled = !isReaderRoute,
                        drawerContent = {
                            BookEraDrawerSheet(
                                destinations = PrimaryDestinations,
                                isSelected = ::isSelected,
                                onSelect = ::onDestinationSelected
                            )
                        }
                    ) {
                        BookEraNavHost(
                            appContainer = appContainer,
                            navController = navController,
                            libraryViewModel = libraryViewModel,
                            readerLauncher = readerLauncher,
                            isExpandedNavigation = false,
                            onOpenDrawer = {
                                coroutineScope.launch { drawerState.open() }
                            },
                            onExitReader = {
                                exitReaderAndSyncActiveHash(
                                    navController = navController,
                                    coroutineScope = coroutineScope,
                                    settingsRepository = appContainer.settingsRepository
                                )
                            }
                        )
                        // Added only while open, so it comes before the handlers of the screen below.
                        if (drawerState.isOpen) {
                            BackHandler { coroutineScope.launch { drawerState.close() } }
                        }
                    }
                }
            }

            if (!isStartupRestoreResolved) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(LocalAppThemeTokens.current.background)
                )
            }

            SnackbarHost(
                hostState = appSnackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("app_snackbar_host")
            )
        }

        val appContext = LocalContext.current.applicationContext

        LaunchedEffect(navController) {
            try {
                if (externalIntent == null &&
                    navController.currentDestination?.hasRoute<BookEraRoute.Reader>() != true
                ) {
                    val lastOpenHash = appContainer.settingsRepository.getActiveReaderFileHash()
                    if (!lastOpenHash.isNullOrBlank()) {
                        val matching = appContainer.libraryRepository
                            .observeBooksByFileHash(lastOpenHash)
                            .first()
                        if (matching.any { !it.isInTrash }) {
                            withContext(Dispatchers.Main.immediate) {
                                navController.navigate(BookEraRoute.Reader(fileHash = lastOpenHash)) {
                                    launchSingleTop = true
                                }
                            }
                        } else {
                            appContainer.settingsRepository.setActiveReaderFileHash(null)
                        }
                    }
                }
            } finally {
                isStartupRestoreResolved = true
            }
        }

        LaunchedEffect(externalIntent, navController) {
            val request = ExternalBookIntentOpener.extractIncomingBookIntent(externalIntent)
                ?: return@LaunchedEffect
            try {
                val result = ExternalBookIntentOpener.resolveAndIndex(
                    appContext = appContext,
                    request = request,
                    bookDao = appContainer.database.bookDao(),
                    metadataExtractor = appContainer.metadataExtractor,
                    takePersistablePermission = takePersistableReadPermission
                )
                result.onSuccess { target ->
                    withContext(Dispatchers.Main.immediate) {
                        openExternalBook(target)
                    }
                }.onFailure { err ->
                    appContainer.logger.e("ExternalIntent", "Failed opening intent URI: ${err.message}")
                    coroutineScope.launch {
                        appSnackbarHostState.showSnackbar(externalOpenFailedMessage)
                    }
                }
            } finally {
                isStartupRestoreResolved = true
                onExternalIntentConsumed()
            }
        }
    }
}

@Composable
private fun BookEraDrawerSheet(
    destinations: List<NavDestinationSpec>,
    isSelected: (NavDestinationSpec) -> Boolean,
    onSelect: (NavDestinationSpec) -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    ModalDrawerSheet(
        drawerContainerColor = tokens.drawerContainer,
        drawerContentColor = tokens.onSurface,
        windowInsets = WindowInsets(0, 0, 0, 0)
    ) {
        Surface(
            color = tokens.topBarContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(horizontal = 20.dp, vertical = 18.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.MenuBook,
                    contentDescription = null,
                    tint = tokens.onTopBarContainer,
                    modifier = Modifier.size(30.dp)
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                    color = tokens.onTopBarContainer
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.drawer_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.onTopBarContainer.copy(alpha = 0.85f)
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp)
        ) {
            destinations.forEach { spec ->
                val selected = isSelected(spec)
                NavigationDrawerItem(
                    label = {
                        Text(
                            text = stringResource(spec.labelRes),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    selected = selected,
                    onClick = { onSelect(spec) },
                    icon = {
                        Icon(
                            imageVector = if (selected) spec.selectedIcon else spec.unselectedIcon,
                            contentDescription = null
                        )
                    },
                    colors = NavigationDrawerItemDefaults.colors(
                        selectedContainerColor = tokens.drawerSelectedContainer,
                        selectedIconColor = tokens.drawerSelectedContent,
                        selectedTextColor = tokens.drawerSelectedContent,
                        unselectedIconColor = tokens.onSurfaceVariant,
                        unselectedTextColor = tokens.onSurface
                    ),
                    modifier = Modifier
                        .padding(NavigationDrawerItemDefaults.ItemPadding)
                        .testTag("drawer_item_${spec.id}")
                )
                if (spec.dividerAfter) {
                    HorizontalDivider(
                        color = tokens.outline.copy(alpha = 0.35f),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }
            }
        }

        HorizontalDivider(color = tokens.outline.copy(alpha = 0.5f))
        Text(
            text = stringResource(R.string.drawer_offline_badge),
            style = MaterialTheme.typography.labelMedium,
            color = tokens.onSurfaceVariant,
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 20.dp, vertical = 12.dp)
        )
    }
}

@Composable
private fun BookEraNavigationRail(
    destinations: List<NavDestinationSpec>,
    isSelected: (NavDestinationSpec) -> Boolean,
    onSelect: (NavDestinationSpec) -> Unit
) {
    val tokens = LocalAppThemeTokens.current
    NavigationRail(
        containerColor = tokens.drawerContainer,
        contentColor = tokens.onSurface,
        windowInsets = WindowInsets.safeDrawing,
        modifier = Modifier
            .fillMaxHeight()
            .width(92.dp)
            .testTag("library_navigation_rail")
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp)
        ) {
            destinations.forEach { spec ->
                val selected = isSelected(spec)
                val labelText = stringResource(spec.labelRes)
                NavigationRailItem(
                    selected = selected,
                    onClick = { onSelect(spec) },
                    icon = {
                        Icon(
                            imageVector = if (selected) spec.selectedIcon else spec.unselectedIcon,
                            contentDescription = labelText
                        )
                    },
                    label = {
                        Text(
                            text = labelText,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    alwaysShowLabel = true,
                    colors = NavigationRailItemDefaults.colors(
                        selectedIconColor = tokens.drawerSelectedContent,
                        selectedTextColor = tokens.drawerSelectedContent,
                        indicatorColor = tokens.drawerSelectedContainer,
                        unselectedIconColor = tokens.onSurfaceVariant,
                        unselectedTextColor = tokens.onSurfaceVariant
                    ),
                    modifier = Modifier.testTag("rail_item_${spec.id}")
                )
                if (spec.dividerAfter) {
                    HorizontalDivider(
                        color = tokens.outline.copy(alpha = 0.3f),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun BookEraNavHost(
    appContainer: AppContainer,
    navController: NavHostController,
    libraryViewModel: LibraryViewModel,
    readerLauncher: ReaderLauncher,
    isExpandedNavigation: Boolean,
    onOpenDrawer: () -> Unit,
    onExitReader: () -> Unit,
    modifier: Modifier = Modifier
) {
    val application = LocalContext.current.applicationContext
    val readCrashReport: suspend () -> String? = {
        withContext(Dispatchers.IO) {
            (application as? BookEraApplication)?.crashReports?.read()
        }
    }
    NavHost(
        navController = navController,
        startDestination = BookEraRoute.Library,
        modifier = modifier
    ) {
        composable<BookEraRoute.Library> {
            LibraryScreen(
                viewModel = libraryViewModel,
                isExpandedNavigation = isExpandedNavigation,
                onOpenDrawer = onOpenDrawer,
                onOpenAllFilesExplanation = {
                    navController.navigate(BookEraRoute.AllFilesAccessExplanation) {
                        launchSingleTop = true
                    }
                },
                onOpenBook = { fileHash, locator ->
                    readerLauncher.open(fileHash, locator)
                }
            )
        }

        composable<BookEraRoute.Settings> {
            val settingsViewModel: SettingsViewModel = viewModel(
                factory = SettingsViewModel.Factory(
                    settingsRepository = appContainer.settingsRepository,
                    libraryRepository = appContainer.libraryRepository,
                    scanCoordinator = appContainer.scanCoordinator,
                    testLibrarySeeder = if (BuildConfig.DEBUG) appContainer.testLibrarySeeder else null,
                    backupManager = appContainer.backupManager
                )
            )
            SettingsScreen(
                viewModel = settingsViewModel,
                onNavigateBack = { navController.navigateUp() },
                onOpenAllFilesExplanation = {
                    navController.navigate(BookEraRoute.AllFilesAccessExplanation) {
                        launchSingleTop = true
                    }
                },
                onOpenDiagnostics = {
                    if (BuildConfig.DEBUG) {
                        navController.navigate(BookEraRoute.Diagnostics) {
                            launchSingleTop = true
                        }
                    }
                },
                onOpenAbout = {
                    navController.navigate(BookEraRoute.About) { launchSingleTop = true }
                }
            )
        }

        composable<BookEraRoute.AllFilesAccessExplanation> {
            AllFilesAccessScreen(
                settingsRepository = appContainer.settingsRepository,
                scanCoordinator = appContainer.scanCoordinator,
                onGrantedAndDone = { navController.navigateUp() },
                onDeclineToScoped = { navController.navigateUp() },
                onNavigateBack = { navController.navigateUp() }
            )
        }

        composable<BookEraRoute.About> {
            AboutScreen(
                onNavigateBack = { navController.navigateUp() },
                readCrashReport = readCrashReport
            )
        }

        if (BuildConfig.DEBUG) {
            composable<BookEraRoute.Diagnostics> {
                val appContext = LocalContext.current.applicationContext
                val diagnosticsViewModel: DiagnosticsViewModel = viewModel(
                    factory = DiagnosticsViewModel.Factory(
                        appContext = appContext,
                        libraryRepository = appContainer.libraryRepository,
                        logger = appContainer.logger,
                        scanStatsTracker = appContainer.scanStatsTracker
                    )
                )
                DiagnosticsScreen(
                    viewModel = diagnosticsViewModel,
                    onNavigateBack = { navController.navigateUp() }
                )
            }
        }

        composable<BookEraRoute.Reader> { backStackEntry ->
            val route = backStackEntry.toRoute<BookEraRoute.Reader>()
            val appContext = LocalContext.current.applicationContext
            val transientBook = route.transientBookJson?.let { encoded ->
                runCatching { Json.decodeFromString<TransientReaderBook>(encoded) }.getOrNull()
            }
            val backToLibrary: () -> Unit = {
                navController.navigate(BookEraRoute.Library) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        inclusive = false
                    }
                    launchSingleTop = true
                }
            }
            val routeViewModel: ReaderRouteViewModel = viewModel(
                key = "reader_route_${route.fileHash}",
                factory = ReaderRouteViewModel.Factory(
                    fileHash = route.fileHash,
                    transientBook = transientBook,
                    appContext = appContext,
                    libraryRepository = appContainer.libraryRepository,
                    annotationRepository = appContainer.annotationRepository,
                    readerRouteRepository = appContainer.readerRouteRepository
                )
            )
            val routeState by routeViewModel.uiState.collectAsStateWithLifecycle()
            when (val state = routeState) {
                ReaderRouteUiState.Loading -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(LocalAppThemeTokens.current.background)
                        .testTag("reader_loading"),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = LocalAppThemeTokens.current.primary)
                }

                is ReaderRouteUiState.Error -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(LocalAppThemeTokens.current.background)
                ) {
                    ReaderErrorCard(
                        kind = ReaderErrorKind.BOOK_NOT_FOUND,
                        detail = state.message,
                        readCrashReport = readCrashReport,
                        onRetry = routeViewModel::retry,
                        onBackToLibrary = backToLibrary
                    )
                }

                is ReaderRouteUiState.Ready -> {
                    if (state.route == app.bookera.domain.reader.ReaderRoute.READIUM) {
                        val readiumViewModel: ReadiumReaderViewModel = viewModel(
                            key = "readium_reader_${route.fileHash}",
                            factory = ReadiumReaderViewModel.Factory(
                                uri = state.book.uri,
                                fileHash = route.fileHash,
                                initialLocatorJson = route.locatorJson,
                                libraryRepository = appContainer.libraryRepository,
                                settingsRepository = appContainer.settingsRepository,
                                annotationRepository = appContainer.annotationRepository,
                                customFontImporter = appContainer.customFontImporter,
                                appContext = appContext
                            )
                        )
                        ReadiumReaderScreen(
                            viewModel = readiumViewModel,
                            onNavigateBack = onExitReader,
                            readCrashReport = readCrashReport,
                            onBackToLibrary = backToLibrary
                        )
                    } else {
                        val readerViewModel: ReaderViewModel = viewModel(
                            key = "reader_${route.fileHash}",
                            factory = ReaderViewModel.Factory(
                                fileHash = route.fileHash,
                                initialLocatorJson = route.locatorJson,
                                libraryRepository = appContainer.libraryRepository,
                                engineRegistry = appContainer.engineRegistry,
                                settingsRepository = appContainer.settingsRepository,
                                annotationRepository = appContainer.annotationRepository,
                                appContext = appContext,
                                customFontImporter = appContainer.customFontImporter,
                                speechController = appContainer.speechController,
                                transientBook = if (state.transientBook != null) state.book else null
                            )
                        )
                        ReaderScreen(
                            viewModel = readerViewModel,
                            onNavigateBack = onExitReader,
                            readCrashReport = readCrashReport,
                            onBackToLibrary = backToLibrary
                        )
                    }
                }
            }
        }
    }
}
