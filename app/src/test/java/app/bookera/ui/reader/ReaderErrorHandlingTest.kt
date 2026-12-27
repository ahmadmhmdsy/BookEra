package app.bookera.ui.reader

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.BookSource
import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.Locator
import app.bookera.data.local.BookEraDatabase
import app.bookera.data.repository.AnnotationRepository
import app.bookera.data.repository.DefaultEngineRegistry
import app.bookera.data.repository.LibraryRepository
import app.bookera.data.repository.SettingsRepository
import app.bookera.domain.model.LibraryBook
import app.bookera.domain.reader.ReaderTextUtils
import app.bookera.engines.comic.CbzDocumentEngine
import app.bookera.engines.common.BookCorruptedException
import app.bookera.engines.common.BookReadBudget
import app.bookera.engines.docx.DocxDocumentEngine
import app.bookera.engines.epub.EpubDocumentEngine
import app.bookera.engines.fb2.Fb2DocumentEngine
import app.bookera.engines.pdf.PdfDocumentEngine
import app.bookera.engines.pdf.failingPdfOpener
import app.bookera.engines.text.TxtDocumentEngine
import app.bookera.reader.reflow.ReflowPaginator
import app.bookera.testsupport.CloseAppDataRule
import app.bookera.testsupport.ComposeUiDispatcherRule
import app.bookera.testsupport.InMemoryPreferencesDataStore
import app.bookera.testsupport.TestRuleOrder
import app.bookera.testsupport.closeWhenIdle
import app.bookera.ui.screens.about.AboutScreen
import app.bookera.ui.screens.reader.ReaderContentState
import app.bookera.ui.screens.reader.ReaderErrorKind
import app.bookera.ui.screens.reader.ReaderScreen
import app.bookera.ui.screens.reader.ReaderViewModel
import app.bookera.ui.theme.BookEraTheme
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReaderErrorHandlingTest {

    @get:Rule(order = TestRuleOrder.UI_DISPATCHER)
    val uiDispatcherRule = ComposeUiDispatcherRule()

    @get:Rule(order = TestRuleOrder.TEMP_FILES)
    val tempFolder = TemporaryFolder()

    @get:Rule(order = TestRuleOrder.CLOSE_APP_DATA)
    val closeAppDataRule = CloseAppDataRule {
        closeWhenIdle(viewModelStore, testDispatcher, libraryRepository, database)
    }

    @get:Rule
    val composeRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()
    private val viewModelStore = ViewModelStore()
    private lateinit var context: Context
    private lateinit var database: BookEraDatabase
    private lateinit var libraryRepository: LibraryRepository
    private lateinit var annotationRepository: AnnotationRepository
    private lateinit var settingsRepository: SettingsRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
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
    }

    private fun createVm(
        key: String,
        fileHash: String,
        registry: DefaultEngineRegistry,
        transientBook: LibraryBook? = null
    ): ReaderViewModel {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                return ReaderViewModel(
                    fileHash = fileHash,
                    initialLocatorJson = null,
                    libraryRepository = libraryRepository,
                    engineRegistry = registry,
                    settingsRepository = settingsRepository,
                    annotationRepository = annotationRepository,
                    typefaceProvider = { Typeface.SERIF },
                    paginator = ReflowPaginator(),
                    debounceSaveDelayMs = 1_000L,
                    transientBook = transientBook
                ) as T
            }
        }
        return ViewModelProvider(viewModelStore, factory)[key, ReaderViewModel::class.java]
    }

    @Test
    fun `engines reject corrupted files cleanly with BookCorruptedException`() = runTest(testDispatcher) {
        val dir = tempFolder.newFolder("corrupted")
        val junkBytes = "NOT A VALID ARCHIVE OR DOCUMENT 1234567890".toByteArray()

        val epubFile = File(dir, "broken.epub").apply { writeBytes(junkBytes) }
        val fb2File = File(dir, "broken.fb2").apply { writeText("<<< not xml at all") }
        val docxFile = File(dir, "broken.docx").apply { writeBytes(junkBytes) }
        val pdfFile = File(dir, "broken.pdf").apply { writeBytes(junkBytes) }
        val cbzFile = File(dir, "broken.cbz").apply { writeBytes(junkBytes) }
        val emptyZipTxt = File(dir, "corrupt_txt.txt").apply { writeBytes(ByteArray(0)) }

        suspend fun assertCorrupted(block: suspend () -> Unit) {
            try {
                block()
                fail("Expected BookCorruptedException")
            } catch (_: BookCorruptedException) {
                // Expected
            }
        }

        assertCorrupted {
            EpubDocumentEngine(context).open(BookSource(epubFile.toURI().toString(), "h1", BookFormat.EPUB, "broken.epub"))
        }
        assertCorrupted {
            Fb2DocumentEngine(context).open(BookSource(fb2File.toURI().toString(), "h2", BookFormat.FB2, "broken.fb2"))
        }
        assertCorrupted {
            DocxDocumentEngine(context).open(BookSource(docxFile.toURI().toString(), "h3", BookFormat.DOCX, "broken.docx"))
        }
        assertCorrupted {
            // PDFium itself only runs on Android, so an opener that fails stands in for it.
            PdfDocumentEngine(context, failingPdfOpener).open(BookSource(pdfFile.toURI().toString(), "h4", BookFormat.PDF, "broken.pdf"))
        }
        assertCorrupted {
            CbzDocumentEngine(context).open(BookSource(cbzFile.toURI().toString(), "h5", BookFormat.CBZ, "broken.cbz"))
        }
        // Empty TXT also opens cleanly -> verify ReaderViewModel maps corrupted EPUB to CORRUPTED_FILE UI error
        libraryRepository.insertBook(
            LibraryBook(
                uri = epubFile.toURI().toString(),
                fileHash = "hash_broken_epub",
                displayName = "broken.epub",
                title = "Broken EPUB",
                format = BookFormat.EPUB,
                fileSizeBytes = epubFile.length(),
                isAvailable = true
            )
        )
        assertTrue(emptyZipTxt.exists())

        val vm = createVm(
            "vm_corrupted",
            "hash_broken_epub",
            DefaultEngineRegistry(listOf(EpubDocumentEngine(context)))
        )
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            testDispatcher.scheduler.advanceUntilIdle()
            if (vm.uiState.value.contentState is ReaderContentState.Error) break
            Thread.sleep(15)
        }
        val errState = vm.uiState.value.contentState as ReaderContentState.Error
        assertEquals(ReaderErrorKind.CORRUPTED_FILE, errState.kind)

        composeRule.setContent {
            BookEraTheme {
                ReaderScreen(viewModel = vm, onNavigateBack = {})
            }
        }
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodes(hasTestTag("reader_error_card")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("reader_error_card").assertIsDisplayed()
        composeRule.onNodeWithTag("reader_error_back_button").assertIsDisplayed()
    }

    @Test
    fun `deleting open book file mid-session triggers FILE_DISAPPEARED error and marks unavailable`() = runTest(testDispatcher) {
        val epubFile = File(tempFolder.newFolder(), "disappearing.epub")
        ZipOutputStream(epubFile.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("META-INF/container.xml"))
            zip.write(
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                  <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
                </container>
                """.trimIndent().toByteArray()
            )
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("OEBPS/content.opf"))
            zip.write(
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="uid">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                    <dc:title>Vanishing Book</dc:title>
                  </metadata>
                  <manifest>
                    <item id="c1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
                    <item id="c2" href="ch2.xhtml" media-type="application/xhtml+xml"/>
                  </manifest>
                  <spine><itemref idref="c1"/><itemref idref="c2"/></spine>
                </package>
                """.trimIndent().toByteArray()
            )
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("OEBPS/ch1.xhtml"))
            zip.write("<html xmlns=\"http://www.w3.org/1999/xhtml\"><body><p>Chapter one readable text.</p></body></html>".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("OEBPS/ch2.xhtml"))
            zip.write("<html xmlns=\"http://www.w3.org/1999/xhtml\"><body><p>Chapter two text.</p></body></html>".toByteArray())
            zip.closeEntry()
        }

        libraryRepository.insertBook(
            LibraryBook(
                uri = epubFile.toURI().toString(),
                fileHash = "hash_vanish",
                displayName = "disappearing.epub",
                title = "Vanishing Book",
                format = BookFormat.EPUB,
                fileSizeBytes = epubFile.length(),
                isAvailable = true
            )
        )

        val vm = createVm(
            "vm_vanish",
            "hash_vanish",
            DefaultEngineRegistry(listOf(EpubDocumentEngine(context)))
        )
        vm.updateViewport(720, 960, 2f, 2f)

        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            testDispatcher.scheduler.advanceUntilIdle()
            val s = vm.uiState.value.contentState
            if (s is ReaderContentState.Ready && !s.isLoadingUnit) break
            Thread.sleep(15)
        }
        assertTrue(vm.uiState.value.contentState is ReaderContentState.Ready)

        // Delete the file while open, then try verifying / moving to chapter 2
        assertTrue(epubFile.delete())
        vm.verifySourceWhileOpen()

        val errDeadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < errDeadline) {
            testDispatcher.scheduler.advanceUntilIdle()
            if (vm.uiState.value.contentState is ReaderContentState.Error) break
            Thread.sleep(15)
        }

        val err = vm.uiState.value.contentState as ReaderContentState.Error
        assertEquals(ReaderErrorKind.FILE_DISAPPEARED, err.kind)
        val dbBook = database.bookDao().getByFileHash("hash_vanish").single()
        assertFalse(dbBook.isAvailable)
    }

    @Test
    fun `transient content URI opens without creating a library row`() = runTest(testDispatcher) {
        val contentUri = Uri.parse("content://bookera.test/transient-open.txt")
        val text = buildString {
            appendLine("Transient Open")
            appendLine()
            repeat(40) { idx ->
                appendLine("Transient paragraph $idx with enough readable content for the paginator.")
            }
        }
        Shadows.shadowOf(context.contentResolver).registerInputStreamSupplier(contentUri) {
            ByteArrayInputStream(text.toByteArray(Charsets.UTF_8))
        }
        val transientBook = LibraryBook(
            uri = contentUri.toString(),
            fileHash = "hash_transient_open",
            displayName = "transient-open.txt",
            title = "Transient Open",
            format = BookFormat.TXT,
            fileSizeBytes = text.toByteArray(Charsets.UTF_8).size.toLong(),
            isAvailable = true
        )

        val vm = createVm(
            key = "vm_transient",
            fileHash = "hash_transient_open",
            registry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context))),
            transientBook = transientBook
        )
        vm.updateViewport(720, 960, 2f, 2f)

        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            testDispatcher.scheduler.advanceUntilIdle()
            val state = vm.uiState.value.contentState
            if (state is ReaderContentState.Ready && !state.isLoadingUnit) break
            Thread.sleep(15)
        }

        val state = vm.uiState.value.contentState
        assertTrue("expected Ready but was $state", state is ReaderContentState.Ready)
        assertTrue("transient open must not insert a library row", database.bookDao().getAllBooks().isEmpty())
    }

    @Test
    fun `OpenedDocument resolve shifts Locator offset accurately after text edits and detects deletions`() = runTest {
        val original = "Chapter 1\n\nIntro words before the unique silver compass phrase and trailing words after."
        val target = "unique silver compass phrase"
        val origStart = original.indexOf(target)
        val origEnd = origStart + target.length
        val locator = Locator(
            fileHash = "hash_resolve",
            href = "unit_0",
            charOffset = origStart,
            textBefore = original.substring(origStart - 20, origStart),
            highlight = target,
            textAfter = original.substring(origEnd, origEnd + 20)
        )

        // 1. Text inserted earlier (> 2500 chars shift, beyond nearbyRadius, caught by whole-unit search)
        val longPrologue = "Editorial preface line. ".repeat(140)
        val editedInserted = longPrologue + original
        val fileInserted = File(tempFolder.newFolder(), "edited_insert.txt").apply {
            writeText(editedInserted, Charsets.UTF_8)
        }
        val expectedOffset = editedInserted.indexOf(target)
        assertTrue(expectedOffset > origStart + 2000)

        TxtDocumentEngine(context).open(
            BookSource(fileInserted.toURI().toString(), "hash_resolve", BookFormat.TXT, "edited_insert.txt")
        ).use { doc ->
            val resolved = doc.resolve(locator)
            assertEquals(expectedOffset, resolved.charOffset)
            assertEquals(LayoutKind.REFLOWABLE, doc.layoutKind)
            assertTrue(ReaderTextUtils.isHighlightAnchored(doc.unitText(0), resolved))
        }

        // 2. Highlighted passage deleted completely -> isHighlightAnchored is false
        val deletedContent = "Chapter 1\n\nIntro words before something completely rewritten and trailing words after."
        val fileDeleted = File(tempFolder.newFolder(), "edited_delete.txt").apply {
            writeText(deletedContent, Charsets.UTF_8)
        }
        TxtDocumentEngine(context).open(
            BookSource(fileDeleted.toURI().toString(), "hash_resolve", BookFormat.TXT, "edited_delete.txt")
        ).use { doc ->
            val resolved = doc.resolve(locator)
            assertFalse(ReaderTextUtils.isHighlightAnchored(doc.unitText(0), resolved))
        }
    }

    @Test
    @Config(sdk = [36], qualifiers = "w640dp-h320dp-land")
    fun `oversized book maps to TOO_LARGE and shows the too-large error card`() = runTest(testDispatcher) {
        val cbzFile = File(tempFolder.newFolder("too_large"), "too_large.cbz")
        ZipOutputStream(cbzFile.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("1.png"))
            zip.write(byteArrayOf(1, 2, 3, 4))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("ComicInfo.xml"))
            zip.write("<ComicInfo><Title>Oversized</Title></ComicInfo>".toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        libraryRepository.insertBook(
            LibraryBook(
                uri = cbzFile.toURI().toString(),
                fileHash = "hash_too_large",
                displayName = "too_large.cbz",
                title = "Oversized CBZ",
                format = BookFormat.CBZ,
                fileSizeBytes = cbzFile.length(),
                isAvailable = true
            )
        )
        val vm = createVm(
            "vm_too_large",
            "hash_too_large",
            DefaultEngineRegistry(
                listOf(CbzDocumentEngine(context) { BookReadBudget(maxBytes = 10L) })
            )
        )
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            testDispatcher.scheduler.advanceUntilIdle()
            if (vm.uiState.value.contentState is ReaderContentState.Error) break
            Thread.sleep(15)
        }
        val errState = vm.uiState.value.contentState as ReaderContentState.Error
        assertEquals(ReaderErrorKind.TOO_LARGE, errState.kind)

        composeRule.setContent {
            BookEraTheme {
                ReaderScreen(viewModel = vm, onNavigateBack = {}, readCrashReport = { "the report" })
            }
        }
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodes(hasTestTag("reader_error_card")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("reader_error_card").assertIsDisplayed()
        composeRule.onNodeWithText("File too large to open").assertIsDisplayed()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("copy_crash_report_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `AboutScreen copies the last crash report`() {
        composeRule.setContent {
            BookEraTheme { AboutScreen(onNavigateBack = {}, readCrashReport = { "the report" }) }
        }
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodes(hasTestTag("copy_crash_report_button")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("copy_crash_report_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
        assertEquals("the report", clipboard.primaryClip!!.getItemAt(0).text.toString())
        composeRule.onNodeWithText("Crash report copied").assertIsDisplayed()
    }

    @Test
    fun `AboutScreen has no copy button when nothing crashed`() {
        composeRule.setContent {
            BookEraTheme { AboutScreen(onNavigateBack = {}) }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("No crash has been recorded.").assertExists()
        composeRule.onNodeWithTag("copy_crash_report_button").assertDoesNotExist()
    }

    @Test
    fun `AboutScreen shows GPLv3 license dialog from assets and open-source libraries list`() {
        composeRule.setContent {
            BookEraTheme {
                AboutScreen(onNavigateBack = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("about_version_text").assertIsDisplayed()
        composeRule.onNodeWithTag("about_gplv3_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("about_libraries_card")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("PdfiumAndroid")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("Readium Kotlin toolkit")
            .performScrollTo()
            .assertIsDisplayed()

        composeRule.onNodeWithTag("about_view_gpl_button")
            .performScrollTo()
            .performClick()
        composeRule.waitUntil(30_000L) {
            composeRule.onAllNodes(hasTestTag("about_gpl_full_text")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("about_gpl_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("about_gpl_full_text")
            .assertIsDisplayed()
            .assertTextContains("GNU GENERAL PUBLIC LICENSE", substring = true)
            .assertTextContains("Version 3, 29 June 2007", substring = true)
        composeRule.onNodeWithTag("about_gpl_close_button").performClick()
    }

    @Test
    fun `AboutScreen shows privacy contact, bundled fonts and every third-party license dialog`() {
        composeRule.setContent {
            BookEraTheme {
                AboutScreen(onNavigateBack = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("about_privacy_contact")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("Contact: https://github.com/ahmadhmhmdsy/BookEra/issues")
        composeRule.onNodeWithTag("about_fonts_section").performScrollTo()
        composeRule.onNodeWithText("OpenDyslexic").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Source Serif 4").performScrollTo().assertIsDisplayed()

        listOf(
            "about_license_apache2_button" to "Apache License",
            "about_license_bsd3_button" to "Neither the name of the copyright holder",
            "about_license_mit_button" to "MIT License",
            "about_license_ofl1_1_button" to "SIL OPEN FONT LICENSE",
            "about_license_gpl2_button" to "Classpath Exception"
        ).forEach { (buttonTag, expectedText) ->
            composeRule.onNodeWithTag(buttonTag).performScrollTo().performClick()
            composeRule.waitUntil(30_000L) {
                composeRule.onAllNodes(hasTestTag("about_license_full_text"))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("about_license_dialog").assertIsDisplayed()
            composeRule.onNodeWithTag("about_license_full_text")
                .assertTextContains(expectedText, substring = true)
            composeRule.onNodeWithTag("about_license_close_button").performClick()
            composeRule.waitUntil(10_000L) {
                composeRule.onAllNodes(hasTestTag("about_license_dialog"))
                    .fetchSemanticsNodes().isEmpty()
            }
        }
    }

    @Test
    fun `AboutScreen shows the complete third-party library list dialog`() {
        composeRule.setContent {
            BookEraTheme {
                AboutScreen(onNavigateBack = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("about_all_libraries_button").performScrollTo().performClick()
        composeRule.waitUntil(30_000L) {
            composeRule.onAllNodes(hasTestTag("about_all_libraries_text"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("about_all_libraries_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("about_all_libraries_text")
            .assertTextContains("androidx.media3:media3-exoplayer:1.11.0", substring = true)
            .assertTextContains("org.jsoup:jsoup:1.23.2", substring = true)
            .assertTextContains("com.android.tools:desugar_jdk_libs:2.1.5", substring = true)
        composeRule.onNodeWithTag("about_all_libraries_close_button").performClick()
        composeRule.waitUntil(10_000L) {
            composeRule.onAllNodes(hasTestTag("about_all_libraries_dialog"))
                .fetchSemanticsNodes().isEmpty()
        }
    }
}
