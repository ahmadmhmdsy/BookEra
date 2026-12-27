package app.bookera.ui.screens.reader

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.Locator
import app.bookera.data.debug.SampleDocumentGenerator
import app.bookera.data.local.BookEraDatabase
import app.bookera.data.repository.AnnotationRepository
import app.bookera.data.repository.LibraryRepository
import app.bookera.data.repository.SettingsRepository
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.AnnotationKind
import app.bookera.domain.model.BookAnnotation
import app.bookera.engines.readium.ReadiumPublicationLoader
import app.bookera.testsupport.CloseAppDataRule
import app.bookera.testsupport.InMemoryPreferencesDataStore
import app.bookera.testsupport.TestRuleOrder
import app.bookera.testsupport.clearAndAwait
import app.bookera.testsupport.closeWhenIdle
import app.bookera.testsupport.idleMainLooper
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Covers the Readium path for annotations: loading saved records, orphan detection, editing and
 * deleting, and bookmark toggling across a close/reopen of the reader.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReadiumReaderViewModelTest {

    @get:Rule(order = TestRuleOrder.TEMP_FILES)
    val tempFolder = TemporaryFolder()

    @get:Rule(order = TestRuleOrder.CLOSE_APP_DATA)
    val closeAppDataRule = CloseAppDataRule {
        closeWhenIdle(viewModelStore, testDispatcher, libraryRepository, database)
    }

    private val testDispatcher = StandardTestDispatcher()
    private val viewModelStore = ViewModelStore()
    private lateinit var context: Context
    private lateinit var database: BookEraDatabase
    private lateinit var libraryRepository: LibraryRepository
    private lateinit var annotationRepository: AnnotationRepository
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var loader: ReadiumPublicationLoader
    private lateinit var uri: String
    private var viewModel: ReadiumReaderViewModel? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        val file = File(tempFolder.newFolder(), "arabic.epub").apply {
            writeBytes(SampleDocumentGenerator.generateArabicEpubBytes())
        }
        uri = file.toURI().toString()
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
        loader = ReadiumPublicationLoader(context)
    }

    private fun createVm(key: String = "vm"): ReadiumReaderViewModel {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ReadiumReaderViewModel(
                    uri = uri,
                    fileHash = HASH,
                    initialLocatorJson = null,
                    libraryRepository = libraryRepository,
                    settingsRepository = settingsRepository,
                    annotationRepository = annotationRepository,
                    customFontImporter = null,
                    loader = loader,
                    debounceSaveDelayMs = 60_000L,
                    orphanDebounceMs = 0L
                ) as T
            }
        }
        return ViewModelProvider(viewModelStore, factory)[key, ReadiumReaderViewModel::class.java]
            .also { viewModel = it }
    }

    private fun advance() {
        testDispatcher.scheduler.advanceUntilIdle()
        idleMainLooper()
    }

    // The Release workflow runs this suite beside R8 in the same Gradle invocation; a loaded
    // runner can pause a Robolectric test for several seconds, so keep a generous wall-clock margin.
    private fun awaitState(
        timeoutMs: Long = 60_000L,
        predicate: (ReadiumReaderUiState) -> Boolean
    ): ReadiumReaderUiState {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            advance()
            val state = checkNotNull(viewModel).uiState.value
            if (predicate(state)) return state
            Thread.sleep(10)
        }
        val state = checkNotNull(viewModel).uiState.value
        throw AssertionError(
            "Timed out waiting for Readium reader state; isLoading=${state.isLoading}, " +
                "error=${state.error}, book=${state.book?.title}, current=${state.currentLocator}, " +
                "bookmarks=${state.bookmarks.map { it.id to it.quotedText }}, " +
                "quotes=${state.quotesAndNotes.map { Triple(it.id, it.isOrphaned, it.quotedText) }}"
        )
    }

    private fun seedAnnotation(
        quotedText: String,
        href: String = CHAPTER1,
        kind: AnnotationKind = AnnotationKind.HIGHLIGHT,
        colorKey: AnnotationColorKey = AnnotationColorKey.YELLOW,
        noteText: String? = null,
        isOrphaned: Boolean = false,
        progression: Double = 0.2
    ): Long {
        val now = 1_000L
        val locator = Locator(
            fileHash = HASH,
            href = href,
            progression = progression,
            totalProgression = 0.3,
            textBefore = "نص قبل",
            highlight = quotedText,
            textAfter = "نص بعد"
        )
        val annotation = BookAnnotation(
            fileHash = HASH,
            kind = kind,
            locator = locator,
            quotedText = quotedText,
            noteText = noteText,
            colorKey = colorKey,
            isOrphaned = isOrphaned,
            bookTitleSnapshot = "كتاب تجريبي",
            createdAt = now,
            updatedAt = now
        )
        return runBlocking { annotationRepository.saveAnnotation(annotation) }
    }

    @Test
    fun `loading a Readium book keeps findable quotes, restores stale orphan flags and marks missing quotes`() {
        val keptId = seedAnnotation("الْكُتُبِ")
        val restoredId = seedAnnotation("الكتب", isOrphaned = true)
        val missingId = seedAnnotation("نص محذوف من الكتاب")
        val wrongResourceId = seedAnnotation("الْكُتُبِ", href = CHAPTER2)
        val bookmarkId = seedAnnotation(
            "الْكُتُبِ",
            kind = AnnotationKind.BOOKMARK,
            colorKey = AnnotationColorKey.YELLOW
        )

        val vm = createVm()
        val state = awaitState { current ->
            current.book != null &&
                current.quotesAndNotes.size == 4 &&
                current.bookmarks.size == 1 &&
                current.quotesAndNotes.firstOrNull { it.id == keptId }?.isOrphaned == false &&
                current.quotesAndNotes.firstOrNull { it.id == restoredId }?.isOrphaned == false &&
                current.quotesAndNotes.firstOrNull { it.id == missingId }?.isOrphaned == true &&
                current.quotesAndNotes.firstOrNull { it.id == wrongResourceId }?.isOrphaned == true
        }

        assertEquals("الْكُتُبِ", state.quotesAndNotes.first { it.id == keptId }.quotedText)
        assertEquals(bookmarkId, state.bookmarks.single().id)
        assertFalse("bookmarks are not orphan-checked", state.bookmarks.single().isOrphaned)

        // The orphan check updates rows in place; nothing is deleted.
        val stored = runBlocking { annotationRepository.getAnnotationsForBook(HASH) }.associateBy { it.id }
        assertEquals(5, stored.size)
        assertFalse(stored.getValue(keptId).isOrphaned)
        assertFalse(stored.getValue(restoredId).isOrphaned)
        assertTrue(stored.getValue(restoredId).updatedAt > 1_000L)
        assertTrue(stored.getValue(missingId).isOrphaned)
        assertTrue(stored.getValue(wrongResourceId).isOrphaned)
        assertEquals("نص محذوف من الكتاب", stored.getValue(missingId).quotedText)
        assertEquals(AnnotationKind.BOOKMARK, stored.getValue(bookmarkId).kind)
        assertFalse(stored.getValue(bookmarkId).isOrphaned)
    }

    @Test
    fun `highlight color and note edits persist, survive reopen, and deletion removes only that row`() {
        val noteId = seedAnnotation("الْكُتُبِ", colorKey = AnnotationColorKey.YELLOW)
        val orphanId = seedAnnotation("نص محذوف تماما", progression = 0.4)

        val vm = createVm()
        awaitState { state ->
            state.book != null &&
                state.quotesAndNotes.size == 2 &&
                state.quotesAndNotes.firstOrNull { it.id == orphanId }?.isOrphaned == true &&
                state.quotesAndNotes.firstOrNull { it.id == noteId }?.isOrphaned == false
        }

        val original = checkNotNull(vm.uiState.value.quotesAndNotes.firstOrNull { it.id == noteId })
        vm.editAnnotation(original)
        assertEquals(noteId, vm.uiState.value.editingAnnotation?.id)

        vm.updateAnnotationColor(noteId, AnnotationColorKey.BLUE)
        awaitState { state ->
            state.quotesAndNotes.firstOrNull { it.id == noteId }?.colorKey == AnnotationColorKey.BLUE &&
                state.editingAnnotation?.colorKey == AnnotationColorKey.BLUE
        }
        assertEquals(
            AnnotationColorKey.BLUE,
            runBlocking { annotationRepository.getAnnotationsForBook(HASH) }
                .first { it.id == noteId }.colorKey
        )

        vm.updateAnnotationNote(noteId, "  ملاحظة مهمة  ")
        awaitState { state ->
            val edited = state.quotesAndNotes.firstOrNull { it.id == noteId }
            edited?.kind == AnnotationKind.NOTE &&
                edited.noteText == "ملاحظة مهمة" &&
                edited.colorKey == AnnotationColorKey.BLUE
        }
        vm.dismissEditAnnotation()
        assertNull(vm.uiState.value.editingAnnotation)

        // Reopen the same book through a fresh ViewModel.
        viewModelStore.clearAndAwait(::advance)
        val reopened = createVm("vm-reopened")
        val reopenedState = awaitState { state ->
            state.book != null &&
                state.quotesAndNotes.size == 2 &&
                state.quotesAndNotes.firstOrNull { it.id == orphanId }?.isOrphaned == true &&
                state.quotesAndNotes.firstOrNull { it.id == noteId }?.let { annotation ->
                    annotation.kind == AnnotationKind.NOTE &&
                        annotation.colorKey == AnnotationColorKey.BLUE &&
                        annotation.noteText == "ملاحظة مهمة" &&
                        !annotation.isOrphaned
                } == true
        }
        val reopenedNote = reopenedState.quotesAndNotes.first { it.id == noteId }
        assertEquals("ملاحظة مهمة", reopenedNote.noteText)
        assertFalse(reopenedNote.isOrphaned)

        reopened.openContents()
        assertTrue(reopened.uiState.value.isContentsOpen)
        reopened.jumpToAnnotation(reopenedNote)
        assertFalse(reopened.uiState.value.isContentsOpen)

        reopened.deleteAnnotation(noteId)
        awaitState { state -> state.quotesAndNotes.size == 1 && state.quotesAndNotes.none { it.id == noteId } }
        val remaining = runBlocking { annotationRepository.getAnnotationsForBook(HASH) }
        assertEquals(listOf(orphanId), remaining.map { it.id })
        assertTrue(remaining.single().isOrphaned)
    }

    @Test
    fun `bookmark toggle saves the current Readium position, feeds contents state and survives reopen`() {
        val initialLocator = Locator(
            fileHash = HASH,
            href = CHAPTER1,
            progression = 0.1,
            totalProgression = 0.2
        )
        runBlocking {
            libraryRepository.saveReadingProgress(
                fileHash = HASH,
                locator = initialLocator,
                totalProgression = 0.2
            )
        }

        val vm = createVm()
        val opened = awaitState { state ->
            state.book != null && state.currentLocator != null
        }
        assertEquals(CHAPTER1, opened.currentLocator?.href)
        assertFalse(opened.isCurrentPositionBookmarked)
        assertTrue(opened.bookmarks.isEmpty())

        vm.toggleBookmarkAtCurrentPosition()
        val bookmarked = awaitState { state ->
            state.bookmarks.size == 1 && state.isCurrentPositionBookmarked
        }
        val bookmark = bookmarked.bookmarks.single()
        assertEquals(AnnotationKind.BOOKMARK, bookmark.kind)
        assertEquals(HASH, bookmark.fileHash)
        assertEquals(CHAPTER1, bookmark.locator.href)
        assertEquals(initialLocator.progression, bookmark.locator.progression, 0.01)
        assertEquals(bookmarked.bookTitle, bookmark.bookTitleSnapshot)
        assertTrue(!bookmark.quotedText.isNullOrBlank())
        assertFalse(bookmark.isOrphaned)

        vm.openContents()
        assertTrue(vm.uiState.value.isContentsOpen)
        assertEquals(listOf(bookmark.id), vm.uiState.value.bookmarks.map { it.id })
        vm.jumpToAnnotation(bookmark)
        assertFalse(vm.uiState.value.isContentsOpen)

        vm.toggleBookmarkAtCurrentPosition()
        awaitState { state -> state.bookmarks.isEmpty() && !state.isCurrentPositionBookmarked }
        assertTrue(runBlocking { annotationRepository.getAnnotationsForBook(HASH) }.isEmpty())

        vm.toggleBookmarkAtCurrentPosition()
        awaitState { state -> state.bookmarks.size == 1 && state.isCurrentPositionBookmarked }

        // Close and reopen: the bookmark and the current-position flag are restored.
        viewModelStore.clearAndAwait(::advance)
        val reopened = createVm("vm-reopened")
        val reopenedState = awaitState { state ->
            state.book != null &&
                state.bookmarks.size == 1 &&
                state.isCurrentPositionBookmarked
        }
        assertEquals(bookmark.quotedText, reopenedState.bookmarks.single().quotedText)
        assertEquals(CHAPTER1, reopenedState.bookmarks.single().locator.href)

        reopened.toggleBookmarkAtCurrentPosition()
        awaitState { state -> state.bookmarks.isEmpty() && !state.isCurrentPositionBookmarked }
        assertTrue(runBlocking { annotationRepository.getAnnotationsForBook(HASH) }.isEmpty())
    }

    private companion object {
        const val HASH = "hash-ar"
        const val CHAPTER1 = "OEBPS/chapter1.xhtml"
        const val CHAPTER2 = "OEBPS/chapter2.xhtml"
    }
}
