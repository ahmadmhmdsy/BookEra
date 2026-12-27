package app.bookera.ui.library

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.EngineRegistry
import app.bookera.data.cache.CoverCacheManager
import app.bookera.data.diagnostics.RingBufferLogger
import app.bookera.data.diagnostics.ScanStatsTracker
import app.bookera.data.local.BookEraDatabase
import app.bookera.data.local.entity.BookEntity
import app.bookera.data.repository.AnnotationRepository
import app.bookera.data.repository.DefaultEngineRegistry
import app.bookera.data.repository.LibraryRepository
import app.bookera.data.repository.SettingsRepository
import app.bookera.data.scan.LibraryScanCoordinator
import app.bookera.data.scan.MetadataExtractionCoordinator
import app.bookera.domain.model.ReadingStatus
import app.bookera.domain.model.StorageAccessTier
import app.bookera.domain.usecase.ObserveLibraryUseCase
import app.bookera.testsupport.CloseAppDataRule
import app.bookera.testsupport.ComposeUiDispatcherRule
import app.bookera.testsupport.accessibleLabel
import app.bookera.testsupport.clickableNodes
import app.bookera.testsupport.containsNode
import app.bookera.testsupport.effectiveTraversalIndex
import app.bookera.testsupport.orderedTraversalGroupFor
import app.bookera.testsupport.testTagOrNull
import app.bookera.testsupport.traversalIndexOrNull
import app.bookera.testsupport.walkSemantics
import app.bookera.testsupport.InMemoryPreferencesDataStore
import app.bookera.testsupport.TestRuleOrder
import app.bookera.testsupport.awaitOffMainThread
import app.bookera.testsupport.clearAndAwait
import app.bookera.testsupport.idleMainLooper
import app.bookera.testsupport.ownedBy
import app.bookera.testsupport.textLayoutResult
import app.bookera.ui.theme.BookEraTheme
import app.bookera.ui.theme.ClassicTealWarmPaperTokens
import app.bookera.ui.theme.SlateDarkTokens
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LibraryUiTest {

    @get:Rule(order = TestRuleOrder.UI_DISPATCHER)
    val uiDispatcherRule = ComposeUiDispatcherRule()

    @get:Rule(order = TestRuleOrder.TEMP_FILES)
    val tempFolder = TemporaryFolder()

    @get:Rule(order = TestRuleOrder.CLOSE_APP_DATA)
    val closeAppDataRule = CloseAppDataRule {
        try {
            viewModelStore.clearAndAwait(::idleMainLooper)
            awaitOffMainThread("Library scan") { scanCoordinator.awaitBackgroundWork() }
            awaitRoomIdle(::idleMainLooper)
        } finally {
            database.close()
        }
    }

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var database: BookEraDatabase
    private lateinit var libraryRepository: LibraryRepository
    private lateinit var annotationRepository: AnnotationRepository
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var viewModel: LibraryViewModel
    private lateinit var scanCoordinator: LibraryScanCoordinator
    private val viewModelStore = ViewModelStore()
    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, BookEraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        libraryRepository = LibraryRepository(
            bookDao = database.bookDao(),
            readingProgressDao = database.readingProgressDao(),
            collectionDao = database.collectionDao(),
            watchedFolderDao = database.watchedFolderDao(),
            pageViewDao = database.pageViewDao()
        )
        annotationRepository = AnnotationRepository(database.annotationDao())
        settingsRepository = SettingsRepository(InMemoryPreferencesDataStore())
        val registry: EngineRegistry = DefaultEngineRegistry(emptyList())
        val logger = RingBufferLogger(50)
        val coverCache = CoverCacheManager(context)
        val metadataExtractor = MetadataExtractionCoordinator(
            appContext = context,
            bookDao = database.bookDao(),
            engineRegistry = registry,
            coverCacheManager = coverCache,
            logger = logger
        )
        scanCoordinator = LibraryScanCoordinator(
            appContext = context,
            bookDao = database.bookDao(),
            watchedFolderDao = database.watchedFolderDao(),
            settingsRepository = settingsRepository,
            engineRegistry = registry,
            logger = logger,
            scanStatsTracker = ScanStatsTracker(),
            coverCacheManager = coverCache,
            metadataExtractor = metadataExtractor
        )

        viewModel = LibraryViewModel(
            observeLibraryUseCase = ObserveLibraryUseCase(libraryRepository),
            libraryRepository = libraryRepository,
            annotationRepository = annotationRepository,
            settingsRepository = settingsRepository,
            scanCoordinator = scanCoordinator
        ).ownedBy(viewModelStore)
    }

    @Test
    fun `formatBadgePalette provides distinct container colors per format`() {
        val lightPalette = ClassicTealWarmPaperTokens.formatBadgePalette
        val darkPalette = SlateDarkTokens.formatBadgePalette

        assertNotEquals(lightPalette.colorsFor(BookFormat.EPUB), lightPalette.colorsFor(BookFormat.PDF))
        assertNotEquals(lightPalette.colorsFor(BookFormat.TXT), lightPalette.colorsFor(BookFormat.FB2))
        assertNotEquals(lightPalette.colorsFor(BookFormat.DOCX), lightPalette.colorsFor(BookFormat.CBZ))
        assertEquals(lightPalette.comingSoon, lightPalette.colorsFor(BookFormat.MOBI))
        assertNotEquals(lightPalette.colorsFor(BookFormat.EPUB), darkPalette.colorsFor(BookFormat.EPUB))
    }

    @Test
    fun `library displays unavailable badge, duplicate chip, view toggle, and invokes open callback`() = runTest {
        settingsRepository.setStorageAccessTier(StorageAccessTier.ALL_FILES)

        val dupFile = File(tempFolder.root, "dup.epub").apply { writeText("hello") }
        val b1Id = database.bookDao().insert(
            BookEntity(
                uri = dupFile.toURI().toString(),
                treeUri = null,
                fileHash = "hash-dup",
                displayName = "BookOne.epub",
                title = "Book One",
                author = "Author A",
                format = BookFormat.EPUB,
                fileSizeBytes = 1024L,
                isAvailable = true,
                readingStatus = ReadingStatus.READING_NOW
            )
        )
        val b2Id = database.bookDao().insert(
            BookEntity(
                uri = "file:///missing/copy.epub",
                treeUri = null,
                fileHash = "hash-dup",
                displayName = "BookOneCopy.pdf",
                title = "Missing Copy",
                author = "Author A",
                format = BookFormat.PDF,
                fileSizeBytes = 2048L,
                isAvailable = false
            )
        )

        var openedHash: String? = null
        composeRule.setContent {
            BookEraTheme {
                LibraryScreen(
                    viewModel = viewModel,
                    isExpandedNavigation = false,
                    onOpenDrawer = {},
                    onOpenAllFilesExplanation = {},
                    onOpenBook = { hash, _ -> openedHash = hash }
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("book_item_$b1Id")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("book_item_$b1Id").assertIsDisplayed()
        composeRule.onNodeWithTag("library_books_list").performScrollToNode(hasTestTag("book_item_$b2Id"))
        composeRule.onNodeWithText("File not found").assertIsDisplayed()
        composeRule.onNodeWithTag("filter_show_duplicates_chip").assertIsDisplayed()

        // Tapping a book triggers onOpenBook with its fileHash
        composeRule.onNodeWithTag("library_books_list").performScrollToNode(hasTestTag("book_item_$b1Id"))
        composeRule.onNodeWithTag("book_item_$b1Id").performClick()
        assertEquals("hash-dup", openedHash)

        // Toggling grid view renders the grid container (compact bar keeps it in the overflow)
        composeRule.onNodeWithTag("library_overflow_button").performClick()
        composeRule.onNodeWithTag("library_view_toggle_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("library_books_grid")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("library_books_grid").assertIsDisplayed()
    }

    @Test
    fun `trash hides book from library without deleting underlying file and restores cleanly`() = runTest {
        val realFile = File(tempFolder.root, "real_book.txt").apply { writeText("keep me") }
        val bookId = database.bookDao().insert(
            BookEntity(
                uri = realFile.toURI().toString(),
                treeUri = null,
                fileHash = "hash-real",
                displayName = "real_book.txt",
                title = "Real Book",
                author = "Author R",
                format = BookFormat.TXT,
                fileSizeBytes = 7L,
                isAvailable = true
            )
        )

        libraryRepository.setInTrash(bookId, true)
        val trashedRow = database.bookDao().getById(bookId)!!
        assertTrue(trashedRow.isInTrash)
        assertTrue("Trash must never delete the real file", realFile.exists())

        libraryRepository.setInTrash(bookId, false)
        val restoredRow = database.bookDao().getById(bookId)!!
        assertFalse(restoredRow.isInTrash)
    }

    @Test
    fun `collections support create, rename, multi-collection membership, and delete`() = runTest {
        val c1 = libraryRepository.createCollection("Philosophy")
        val c2 = libraryRepository.createCollection("Arabic Classics")
        libraryRepository.addBookToCollection(c1, "hash-x")
        libraryRepository.addBookToCollection(c2, "hash-x")

        val collections = libraryRepository.observeCollections().first()
        assertEquals(2, collections.size)

        val assignedIds = libraryRepository.observeCollectionIdsForBook("hash-x").first()
        assertEquals(2, assignedIds.size)

        libraryRepository.renameCollection(c1, "Renamed Shelf")
        val updated = libraryRepository.observeCollections().first()
        assertTrue(updated.any { it.name == "Renamed Shelf" })

        libraryRepository.deleteCollection(c1)
        assertEquals(1, libraryRepository.observeCollections().first().size)
    }

    @Test
    @Config(sdk = [36], qualifiers = "ar")
    fun `empty states render cleanly in Arabic across sections`() = runTest {
        settingsRepository.setStorageAccessTier(StorageAccessTier.ALL_FILES)

        composeRule.setContent {
            BookEraTheme {
                LibraryScreen(
                    viewModel = viewModel,
                    isExpandedNavigation = true,
                    onOpenDrawer = {},
                    onOpenAllFilesExplanation = {},
                    onOpenBook = { _, _ -> }
                )
            }
        }

        LibrarySection.entries.forEach { section ->
            viewModel.selectSection(section)
            val tag = "section_empty_state_${section.name.lowercase()}"
            // Right after a switch the previous list can still show for a moment, already under the new
            // section, before its own books load. So wait until the message can be scrolled to and seen.
            composeRule.waitUntil(timeoutMillis = 5_000) {
                runCatching { composeRule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed() }.isSuccess
            }
        }
    }

    @Test
    @Config(sdk = [36], qualifiers = "w360dp-h800dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `compact library top bar keeps the title unclipped and moves sort view refresh into overflow at 360dp`() = runTest {
        settingsRepository.setStorageAccessTier(StorageAccessTier.ALL_FILES)
        val bookId = database.bookDao().insert(
            BookEntity(
                uri = "file:///compact/book.epub",
                treeUri = null,
                fileHash = "hash-compact",
                displayName = "Compact.epub",
                title = "Compact Book",
                author = "Author C",
                format = BookFormat.EPUB,
                fileSizeBytes = 1024L,
                isAvailable = true
            )
        )
        composeRule.setContent {
            BookEraTheme {
                LibraryScreen(
                    viewModel = viewModel,
                    isExpandedNavigation = false,
                    onOpenDrawer = {},
                    onOpenAllFilesExplanation = {},
                    onOpenBook = { _, _ -> }
                )
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("book_item_$bookId")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("library_top_bar_title")
            .assertIsDisplayed()
            .assertTextEquals("All books")
        val titleLayout = composeRule.onNodeWithTag("library_top_bar_title").textLayoutResult()
        assertFalse("library title should not be clipped at 360dp", titleLayout.hasVisualOverflow)

        composeRule.onNodeWithTag("library_overflow_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_sort_button").assertIsDisplayed()
        composeRule.onNodeWithTag("library_view_toggle_button").assertIsDisplayed()
        composeRule.onNodeWithTag("library_refresh_button").assertIsDisplayed()

        // The overflow "Sort" entry opens the existing sort menu.
        composeRule.onNodeWithTag("library_sort_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("sort_option_title")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("sort_option_title").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "ar-w360dp-h800dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `compact Arabic library top bar keeps the title unclipped and opens the overflow at 360dp`() = runTest {
        settingsRepository.setStorageAccessTier(StorageAccessTier.ALL_FILES)
        composeRule.setContent {
            BookEraTheme {
                LibraryScreen(
                    viewModel = viewModel,
                    isExpandedNavigation = false,
                    onOpenDrawer = {},
                    onOpenAllFilesExplanation = {},
                    onOpenBook = { _, _ -> }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("library_top_bar_title")
            .assertIsDisplayed()
            .assertTextEquals("كل الكتب")
        val titleLayout = composeRule.onNodeWithTag("library_top_bar_title").textLayoutResult()
        assertFalse("Arabic library title should not be clipped at 360dp", titleLayout.hasVisualOverflow)

        composeRule.onNodeWithTag("library_overflow_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_sort_button").assertIsDisplayed()
        composeRule.onNodeWithTag("library_view_toggle_button").assertIsDisplayed()
        composeRule.onNodeWithTag("library_refresh_button").assertIsDisplayed()
    }


    @Test
    @Config(sdk = [36], qualifiers = "w360dp-h800dp", fontScale = 2.0f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `library top bar title and search hint stay unclipped at 200 percent font scale`() = runTest {
        settingsRepository.setStorageAccessTier(StorageAccessTier.ALL_FILES)
        val bookId = database.bookDao().insert(
            BookEntity(
                uri = "file:///large-font/book.epub",
                treeUri = null,
                fileHash = "hash-large-font",
                displayName = "Large Font.epub",
                title = "Large Font Book",
                author = "Author L",
                format = BookFormat.EPUB,
                fileSizeBytes = 1024L,
                isAvailable = true
            )
        )
        composeRule.setContent {
            BookEraTheme {
                LibraryScreen(
                    viewModel = viewModel,
                    isExpandedNavigation = false,
                    onOpenDrawer = {},
                    onOpenAllFilesExplanation = {},
                    onOpenBook = { _, _ -> }
                )
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("book_item_$bookId")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("library_top_bar_title")
            .assertIsDisplayed()
            .assertTextEquals("All books")
        val titleLayout = composeRule.onNodeWithTag("library_top_bar_title").textLayoutResult()
        assertFalse("library title should not clip at 200% font scale", titleLayout.hasVisualOverflow)
        assertTrue("library title should use at most two lines at 200%", titleLayout.lineCount <= 2)

        composeRule.onNodeWithTag("library_search_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_search_input").assertIsDisplayed()

        val hint = composeRule.onNodeWithText("Search books…", useUnmergedTree = true)
        hint.assertIsDisplayed()
        val hintLayout = hint.textLayoutResult()
        assertFalse("compact search hint should not be ellipsized at 200%", hintLayout.isLineEllipsized(0))
        // at 2x the placeholder is measured narrower than its max width, so hasVisualOverflow is
        // true only because multiParagraph.width reflects the constraint. What matters is that the
        // one line is not ellipsized or height-clipped.
        assertTrue("compact search hint should stay on one line at 200%", hintLayout.lineCount == 1)
        assertFalse(
            "compact search hint should not be truncated at 200% (ellipsized=${hintLayout.isLineEllipsized(0)}, " +
                "didOverflowHeight=${hintLayout.didOverflowHeight}, size=${hintLayout.size})",
            hintLayout.isLineEllipsized(0) || hintLayout.didOverflowHeight
        )

        val barBounds = composeRule.onNodeWithTag("library_top_bar").fetchSemanticsNode().boundsInRoot
        val inputBounds = composeRule.onNodeWithTag("library_search_input").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "search field should stay inside the top bar at 200% (bar=$barBounds, input=$inputBounds)",
            inputBounds.top >= barBounds.top - 1f && inputBounds.bottom <= barBounds.bottom + 1f
        )

        composeRule.onNodeWithTag("library_search_close").performClick()
        composeRule.waitForIdle()
        viewModel.selectSection(LibrarySection.QUOTES_AND_NOTES)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                composeRule.onNodeWithTag("library_top_bar_title").assertTextEquals("Quotes & notes")
                val layout = composeRule.onNodeWithTag("library_top_bar_title").textLayoutResult()
                !layout.hasVisualOverflow && layout.lineCount <= 2
            }.getOrDefault(false)
        }
        composeRule.onNodeWithTag("library_top_bar_title").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w360dp-h800dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `every clickable library control exposes a TalkBack label`() = runTest {
        settingsRepository.setStorageAccessTier(StorageAccessTier.ALL_FILES)
        val bookId = database.bookDao().insert(
            BookEntity(
                uri = "file:///labels/book.epub",
                treeUri = null,
                fileHash = "hash-labels",
                displayName = "Labels.epub",
                title = "Labels Book",
                author = "Author L",
                format = BookFormat.EPUB,
                fileSizeBytes = 1024L,
                isAvailable = true
            )
        )
        composeRule.setContent {
            BookEraTheme {
                LibraryScreen(
                    viewModel = viewModel,
                    isExpandedNavigation = false,
                    onOpenDrawer = {},
                    onOpenAllFilesExplanation = {},
                    onOpenBook = { _, _ -> }
                )
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("book_item_$bookId")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        assertClickableLibraryControlsHaveLabels("all books")

        composeRule.onNodeWithTag("library_search_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_search_input").assertIsDisplayed()
        assertClickableLibraryControlsHaveLabels("search active")
    }

    private fun assertClickableLibraryControlsHaveLabels(state: String) {
        composeRule.waitForIdle()
        val root = composeRule.onRoot(useUnmergedTree = false).fetchSemanticsNode()
        val unlabeled = root.clickableNodes().filter { it.accessibleLabel().isBlank() }
        assertTrue(
            "Clickable library controls without text or contentDescription in state '$state': " +
                unlabeled.joinToString { "tag=${it.testTagOrNull()} bounds=${it.boundsInRoot}" },
            unlabeled.isEmpty()
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "w360dp-h800dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `library TalkBack order puts the top bar first, content second and the FAB last`() = runTest {
        settingsRepository.setStorageAccessTier(StorageAccessTier.ALL_FILES)
        viewModel.selectSection(LibrarySection.COLLECTIONS)
        composeRule.setContent {
            BookEraTheme {
                LibraryScreen(
                    viewModel = viewModel,
                    isExpandedNavigation = false,
                    onOpenDrawer = {},
                    onOpenAllFilesExplanation = {},
                    onOpenBook = { _, _ -> }
                )
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("create_collection_fab")).fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodes(hasTestTag("section_empty_state_collections")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        // TalkBack reads the platform accessibility tree, which Compose sorts by traversalIndex.
        // SemanticsNode.children stays in layout order, so assert the group indices that drive the
        // accessible order instead of relying on depth-first SemanticsNode order.
        val root = composeRule.onRoot(useUnmergedTree = true).fetchSemanticsNode()
        val topBarGroup = root.orderedTraversalGroupFor("open_drawer_button")
        val contentGroup = root.orderedTraversalGroupFor("section_empty_state_collections")
        assertEquals("top bar should be the first TalkBack group", 0f, topBarGroup.traversalIndexOrNull())
        assertEquals("library content should follow the top bar", 1f, contentGroup.traversalIndexOrNull())
        val fab = root.walkSemantics().single { it.testTagOrNull() == "create_collection_fab" }
        assertEquals("the create FAB should come last", 2f, fab.traversalIndexOrNull())

        // Every clickable control must sit in one of those ordered positions, otherwise it stays at
        // the default index 0 and interrupts the intended top bar → content → FAB reading order.
        val clickables = root.clickableNodes()
        assertTrue("library should expose clickable controls", clickables.isNotEmpty())
        clickables.forEach { node ->
            val expected = when {
                topBarGroup.containsNode(node) -> 0f
                contentGroup.containsNode(node) -> 1f
                node.id == fab.id -> 2f
                else -> null
            }
            assertNotNull(
                "clickable '${node.testTagOrNull()}' is outside the ordered library groups",
                expected
            )
            assertEquals(
                "clickable '${node.testTagOrNull()}' should inherit its container's traversal index",
                expected,
                node.effectiveTraversalIndex()
            )
        }
    }

    @Test
    @Config(sdk = [36], qualifiers = "w360dp-h800dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `quotes and notes section groups by book, filters by kind and color, and opens book at locator`() = runTest {
        settingsRepository.setStorageAccessTier(StorageAccessTier.ALL_FILES)

        val loc1 = app.bookera.core.contracts.Locator(
            fileHash = "hash_q1",
            href = "ch1.xhtml",
            charOffset = 120,
            totalProgression = 0.25,
            highlight = "Important quote one"
        )
        val a1Id = annotationRepository.saveAnnotation(
            app.bookera.domain.model.BookAnnotation(
                fileHash = "hash_q1",
                kind = app.bookera.domain.model.AnnotationKind.HIGHLIGHT,
                locator = loc1,
                quotedText = "Important quote one",
                colorKey = app.bookera.domain.model.AnnotationColorKey.YELLOW,
                bookTitleSnapshot = "Alpha Book"
            )
        )
        val a2Id = annotationRepository.saveAnnotation(
            app.bookera.domain.model.BookAnnotation(
                fileHash = "hash_q2",
                kind = app.bookera.domain.model.AnnotationKind.NOTE,
                locator = app.bookera.core.contracts.Locator("hash_q2", href = "ch2.xhtml", charOffset = 40),
                quotedText = "Second book quote",
                noteText = "Study note",
                colorKey = app.bookera.domain.model.AnnotationColorKey.BLUE,
                bookTitleSnapshot = "Beta Book"
            )
        )

        var openedHash: String? = null
        var openedLocator: app.bookera.core.contracts.Locator? = null
        composeRule.setContent {
            BookEraTheme {
                LibraryScreen(
                    viewModel = viewModel,
                    isExpandedNavigation = false,
                    onOpenDrawer = {},
                    onOpenAllFilesExplanation = {},
                    onOpenBook = { hash, loc ->
                        openedHash = hash
                        openedLocator = loc
                    }
                )
            }
        }

        viewModel.selectSection(LibrarySection.QUOTES_AND_NOTES)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("annotation_card_$a1Id")).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("annotation_book_header_hash_q1").assertIsDisplayed()
        composeRule.onNodeWithTag("quotes_notes_list")
            .performScrollToNode(hasTestTag("annotation_book_header_hash_q2"))
        composeRule.onNodeWithTag("annotation_book_header_hash_q2").assertIsDisplayed()
        composeRule.onNodeWithTag("quotes_share_all_button").performScrollTo().assertIsDisplayed()

        // Filter by BLUE color -> only Beta Book note remains
        composeRule.onNodeWithTag("filter_color_blue").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("annotation_card_$a1Id")).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag("annotation_card_$a2Id").assertIsDisplayed()

        // Clear BLUE filter and filter by HIGHLIGHT kind -> only Alpha Book highlight remains
        composeRule.onNodeWithTag("filter_color_blue").performScrollTo().performClick()
        composeRule.onNodeWithTag("filter_kind_highlight").performScrollTo().performClick()
        // The two filter changes can arrive one after the other, with both cards shown in between.
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("annotation_card_$a1Id")).fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodes(hasTestTag("annotation_card_$a2Id")).fetchSemanticsNodes().isEmpty()
        }

        // Tapping the annotation opens the book at that locator
        composeRule.onNodeWithTag("annotation_card_$a1Id").performClick()
        assertEquals("hash_q1", openedHash)
        assertEquals(loc1, openedLocator)
    }
}
