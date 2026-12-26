package app.bookera.ui.reader

import android.content.Context
import android.net.Uri
import android.view.KeyEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.LayoutKind
import app.bookera.data.fonts.CustomFontImporter
import app.bookera.data.local.BookEraDatabase
import app.bookera.data.repository.AnnotationRepository
import app.bookera.data.repository.DefaultEngineRegistry
import app.bookera.data.repository.LibraryRepository
import app.bookera.data.repository.SettingsRepository
import app.bookera.domain.model.AppSettings
import app.bookera.domain.model.ImportedFont
import app.bookera.domain.model.LibraryBook
import app.bookera.domain.model.ReaderAlignment
import app.bookera.domain.model.ReaderColorMode
import app.bookera.domain.model.ReaderFont
import app.bookera.domain.model.ReaderFontWeight
import app.bookera.domain.model.ReaderOrientation
import app.bookera.engines.text.TxtDocumentEngine
import app.bookera.reader.reflow.ReaderFontResolver
import app.bookera.reader.reflow.ReflowPaginator
import app.bookera.testsupport.CloseAppDataRule
import app.bookera.testsupport.ComposeUiDispatcherRule
import app.bookera.testsupport.InMemoryPreferencesDataStore
import app.bookera.testsupport.TestRuleOrder
import app.bookera.testsupport.closeWhenIdle
import app.bookera.testsupport.ownedBy
import app.bookera.ui.screens.reader.ReaderContentState
import app.bookera.ui.screens.reader.ReaderScreen
import app.bookera.ui.screens.reader.ReaderSettingsSheetContent
import app.bookera.ui.screens.reader.ReaderViewModel
import app.bookera.ui.screens.reader.VolumeKeyPageTurnBridge
import app.bookera.ui.screens.reader.computeExtraDimAlpha
import app.bookera.ui.theme.BookEraTheme
import app.bookera.ui.theme.ClassicTealWarmPaperTokens
import app.bookera.R
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReaderSettingsAndControlsTest {

    @get:Rule(order = TestRuleOrder.UI_DISPATCHER)
    val uiDispatcherRule = ComposeUiDispatcherRule()

    @get:Rule(order = TestRuleOrder.TEMP_FILES)
    val tempFolder = TemporaryFolder()

    @get:Rule(order = TestRuleOrder.CLOSE_APP_DATA)
    val closeAppDataRule = CloseAppDataRule {
        closeWhenIdle(viewModelStore, testDispatcher, libraryRepository, database)
        File(context.filesDir, "imported_fonts").deleteRecursively()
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
    private lateinit var fontImporter: CustomFontImporter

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
        fontImporter = CustomFontImporter(context)
    }

    private suspend fun seedBook(name: String, content: String, language: String? = null): LibraryBook {
        val file = File(tempFolder.newFolder(), name).apply { writeText(content, Charsets.UTF_8) }
        val book = LibraryBook(
            uri = file.toURI().toString(),
            fileHash = "hash_$name",
            displayName = name,
            title = name.substringBeforeLast('.'),
            language = language,
            format = BookFormat.TXT,
            fileSizeBytes = file.length()
        )
        libraryRepository.insertBook(book)
        return book
    }

    private suspend fun awaitReady(
        vm: ReaderViewModel,
        predicate: (ReaderContentState.Ready) -> Boolean = { true }
    ): ReaderContentState.Ready {
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            testDispatcher.scheduler.advanceUntilIdle()
            val state = vm.uiState.value.contentState
            if (state is ReaderContentState.Ready && !state.isLoadingUnit && predicate(state)) {
                return state
            }
            Thread.sleep(15)
        }
        throw AssertionError("Timed out waiting for ReaderContentState.Ready")
    }

    @Test
    fun `AppThemeTokens readerColorModes defines exact Day Night Sepia Twilight Console colors`() {
        val modes = ClassicTealWarmPaperTokens.readerColorModes
        assertEquals(5, modes.size)

        assertEquals(Color(0xFFFFFFFF), modes[ReaderColorMode.DAY]?.background)
        assertEquals(Color(0xFF1A1A1A), modes[ReaderColorMode.DAY]?.text)

        assertEquals(Color(0xFF121212), modes[ReaderColorMode.NIGHT]?.background)
        assertEquals(Color(0xFFCFCFCF), modes[ReaderColorMode.NIGHT]?.text)

        assertEquals(Color(0xFFF4ECD8), modes[ReaderColorMode.SEPIA]?.background)
        assertEquals(Color(0xFF5B4636), modes[ReaderColorMode.SEPIA]?.text)

        assertEquals(Color(0xFF2B2A33), modes[ReaderColorMode.TWILIGHT]?.background)
        assertEquals(Color(0xFFB8B2A7), modes[ReaderColorMode.TWILIGHT]?.text)

        assertEquals(Color(0xFF000000), modes[ReaderColorMode.CONSOLE]?.background)
        assertEquals(Color(0xFF33FF66), modes[ReaderColorMode.CONSOLE]?.text)
    }

    @Test
    fun `CustomFontImporter imports valid ttf, rejects invalid files, and deletes imported font`() = runTest {
        val validSource = File(tempFolder.newFolder(), "CustomLiterata.ttf")
        context.resources.openRawResource(R.font.literata).use { input ->
            validSource.outputStream().use { out -> input.copyTo(out) }
        }

        val imported = fontImporter.importFromUri(Uri.fromFile(validSource)).getOrThrow()
        assertEquals("CustomLiterata", imported.displayName)
        assertTrue(File(imported.filePath).exists())
        assertNotNull(ReaderFontResolver.resolveCustomTypeface(imported.filePath))

        val badSource = File(tempFolder.newFolder(), "broken.ttf").apply {
            writeText("NOT A VALID FONT FILE")
        }
        val badResult = fontImporter.importFromUri(Uri.fromFile(badSource))
        assertTrue(badResult.isFailure)

        fontImporter.deleteFontFile(imported)
        assertFalse(File(imported.filePath).exists())
    }

    @Test
    fun `Arabic books default to start-aligned even when Latin alignment is justified`() = runTest {
        settingsRepository.setAlignment(ReaderAlignment.JUSTIFY)

        val arabicText = buildString {
            repeat(30) { idx ->
                append("هذه فقرة عربية طويلة رقم $idx تهدف لاختبار المحاذاة الافتراضية لبداية السطر دون تباعد أحرف.\n\n")
            }
        }
        val book = seedBook("arabic_book.txt", arabicText, language = "ar")

        val vm = ReaderViewModel(
            fileHash = book.fileHash,
            initialLocatorJson = null,
            libraryRepository = libraryRepository,
            engineRegistry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context))),
            settingsRepository = settingsRepository,
            annotationRepository = annotationRepository,
            fontImporter = fontImporter,
            paginator = ReflowPaginator()
        ).ownedBy(viewModelStore)

        val ready = awaitReady(vm)
        assertTrue(vm.uiState.value.isCurrentBookArabic)
        assertTrue(ready.isRtlContent)
        assertEquals(ReaderAlignment.START, vm.uiState.value.settings.arabicAlignment)
        assertEquals(ReaderAlignment.JUSTIFY, vm.uiState.value.settings.alignment)
    }

    @Test
    fun `live typography and font settings re-paginate without losing reading position`() = runTest {
        val longBookText = buildString {
            repeat(60) { idx ->
                append("Paragraph $idx of the English reading sample includes thoughtful prose across quiet pages and clear margins.\n\n")
            }
        }
        val book = seedBook("live_repaginate.txt", longBookText, language = "en")

        val vm = ReaderViewModel(
            fileHash = book.fileHash,
            initialLocatorJson = null,
            libraryRepository = libraryRepository,
            engineRegistry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context))),
            settingsRepository = settingsRepository,
            annotationRepository = annotationRepository,
            fontImporter = fontImporter,
            paginator = ReflowPaginator()
        ).ownedBy(viewModelStore)

        val initialReady = awaitReady(vm)
        assertTrue(initialReady.totalPagesInUnit >= 3)
        vm.goToPageInUnit(2)
        val anchorBefore = awaitReady(vm) { it.currentPageInUnit == 2 }.currentCharOffset
        assertTrue(anchorBefore > 0)

        // Change font size, weight, paragraph indent/spacing, and margins live
        vm.setFontSizeSp(28f)
        vm.setFontWeight(ReaderFontWeight.BOLD)
        vm.setParagraphIndentEm(1.5f)
        vm.setParagraphSpacingEm(1.2f)
        vm.setMargins(32, 24)
        advanceUntilIdle()

        val repaginated = awaitReady(vm) {
            it.paginatedUnit?.settingsHash != initialReady.paginatedUnit?.settingsHash
        }
        val resolvedPage = repaginated.paginatedUnit!!.pages[repaginated.currentPageInUnit]
        assertTrue(
            "Expected charOffset $anchorBefore to remain in [${resolvedPage.startCharOffset}, ${resolvedPage.endCharOffset}]",
            anchorBefore in resolvedPage.startCharOffset..resolvedPage.endCharOffset
        )
    }

    @Test
    fun `volume key bridge, brightness calculations, and extra-dim overlay behave correctly`() = runTest {
        var nextCount = 0
        var prevCount = 0
        val bridge = VolumeKeyPageTurnBridge().apply {
            onVolumeDown = { nextCount++ }
            onVolumeUp = { prevCount++ }
        }

        // Disabled by default
        assertFalse(bridge.handleKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_DOWN, 0))
        assertEquals(0, nextCount)

        // Enabled turns pages on ACTION_DOWN without repeats
        bridge.isEnabled = true
        assertTrue(bridge.handleKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_DOWN, 0))
        assertTrue(bridge.handleKeyEvent(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_DOWN, 1))
        assertTrue(bridge.handleKeyEvent(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 0))
        assertEquals(1, nextCount)
        assertEquals(1, prevCount)

        // Extra-dimming alpha only active when manual brightness is below 0.02f
        assertEquals(0f, computeExtraDimAlpha(followSystem = true, manualBrightness = -0.5f), 0.001f)
        assertEquals(0f, computeExtraDimAlpha(followSystem = false, manualBrightness = 0.5f), 0.001f)
        assertTrue(computeExtraDimAlpha(followSystem = false, manualBrightness = -0.6f) > 0.5f)
    }

    @Test
    fun `settings sheet renders all controls, custom font Latin+Arabic preview, and dim overlay`() {
        val importedFontFile = File(tempFolder.newFolder(), "ImportedTest.ttf")
        context.resources.openRawResource(R.font.literata).use { input ->
            importedFontFile.outputStream().use { out -> input.copyTo(out) }
        }
        val customFont = ImportedFont(
            id = "custom_1",
            displayName = "Imported Literata",
            fileName = "ImportedTest.ttf",
            filePath = importedFontFile.absolutePath
        )

        var currentSettings = AppSettings(
            importedFonts = listOf(customFont),
            activeCustomFontId = "custom_1",
            brightnessFollowSystem = false,
            manualBrightness = -0.35f,
            readerOrientation = ReaderOrientation.PORTRAIT,
            keepScreenOn = true,
            volumeKeysTurnPages = true
        )
        var removedFont: ImportedFont? = null
        var selectedColorMode: ReaderColorMode? = null
        var selectedOrientation: ReaderOrientation? = null
        var voicesEnginesOpened = false

        composeRule.setContent {
            BookEraTheme {
                ReaderSettingsSheetContent(
                    settings = currentSettings,
                    layoutKind = LayoutKind.REFLOWABLE,
                    isArabicBook = true,
                    activeBrightnessFollowSystem = currentSettings.brightnessFollowSystem,
                    activeManualBrightness = currentSettings.manualBrightness,
                    isImportingFont = false,
                    fontImportError = null,
                    onColorModeChange = { selectedColorMode = it },
                    onFontChange = {},
                    onSelectCustomFont = {},
                    onImportCustomFont = {},
                    onRemoveCustomFont = { removedFont = it },
                    onDismissFontImportError = {},
                    onFontSizeChange = {},
                    onFontWeightChange = {},
                    onLineSpacingChange = {},
                    onMarginsChange = { _, _ -> },
                    onParagraphIndentChange = {},
                    onParagraphSpacingChange = {},
                    onAlignmentChange = {},
                    onHyphenationChange = {},
                    onPageTurnDirectionChange = {},
                    onContinuousScrollChange = {},
                    onBrightnessFollowSystemChange = {},
                    onManualBrightnessChange = {},
                    onOrientationChange = { selectedOrientation = it },
                    onKeepScreenOnChange = {},
                    onVolumeKeysTurnPagesChange = {},
                    onOpenVoicesAndEngines = { voicesEnginesOpened = true }
                )
            }
        }

        // Color swatches including Console
        composeRule.onNodeWithTag("reader_color_mode_console").performClick()
        assertEquals(ReaderColorMode.CONSOLE, selectedColorMode)

        // Font preview shows BOTH Latin and Arabic sample text for bundled and imported fonts
        composeRule.onNodeWithTag("reader_custom_font_preview_custom_1", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("The quick brown fox", substring = true)
            .assertTextContains("الخط العربي الجميل", substring = true)

        // Remove imported font button invokes callback
        composeRule.onNodeWithTag("remove_imported_font_custom_1", useUnmergedTree = true)
            .performScrollTo()
            .performClick()
        assertEquals(customFont, removedFont)

        // Import font button and typography / hardware controls exist
        composeRule.onNodeWithTag("import_font_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("reader_weight_medium").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("reader_paragraph_indent_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("reader_paragraph_spacing_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("reader_arabic_alignment_hint").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("reader_hyphenation_switch").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("reader_brightness_follow_system_switch").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("reader_brightness_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("reader_orientation_landscape").performScrollTo().performClick()
        assertEquals(ReaderOrientation.LANDSCAPE, selectedOrientation)
        composeRule.onNodeWithTag("reader_keep_screen_on_switch").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("reader_volume_keys_switch").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("reader_settings_voices_engines_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertTrue(voicesEnginesOpened)
    }

    @Test
    fun `ReaderScreen renders dimming overlay when brightness is below system minimum`() = runTest {
        settingsRepository.setBrightnessFollowSystem(false)
        settingsRepository.setManualBrightness(-0.5f)
        val book = seedBook("dim_test.txt", "Dim overlay verification text.", language = "en")

        val vm = ReaderViewModel(
            fileHash = book.fileHash,
            initialLocatorJson = null,
            libraryRepository = libraryRepository,
            engineRegistry = DefaultEngineRegistry(listOf(TxtDocumentEngine(context))),
            settingsRepository = settingsRepository,
            annotationRepository = annotationRepository,
            fontImporter = fontImporter,
            paginator = ReflowPaginator()
        ).ownedBy(viewModelStore)

        awaitReady(vm)

        composeRule.setContent {
            BookEraTheme {
                ReaderScreen(
                    viewModel = vm,
                    onNavigateBack = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reader_dim_overlay").assertIsDisplayed()
    }
}
