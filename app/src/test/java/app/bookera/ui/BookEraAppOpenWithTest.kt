package app.bookera.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.core.app.ApplicationProvider
import app.bookera.BookEraApplication
import app.bookera.R
import app.bookera.core.contracts.BookFormat
import app.bookera.data.scan.FileHasher
import app.bookera.di.AppContainer
import app.bookera.domain.model.LibraryBook
import app.bookera.domain.model.StorageAccessTier
import app.bookera.testsupport.CloseAppDataRule
import app.bookera.testsupport.ComposeUiDispatcherRule
import app.bookera.testsupport.InMemoryPreferencesDataStore
import app.bookera.testsupport.TestRuleOrder
import app.bookera.testsupport.closeWhenIdle
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BookEraAppOpenWithTest {

    @get:Rule(order = TestRuleOrder.UI_DISPATCHER)
    val uiDispatcherRule = ComposeUiDispatcherRule()

    @get:Rule(order = TestRuleOrder.TEMP_FILES)
    val tempFolder = TemporaryFolder()

    @get:Rule(order = TestRuleOrder.CLOSE_APP_DATA)
    val closeAppDataRule = CloseAppDataRule {
        closeWhenIdle(viewModelStores, containers)
    }

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private val settingsDataStore = InMemoryPreferencesDataStore()
    private val containers = mutableListOf<AppContainer>()
    private val viewModelStores = mutableListOf<ViewModelStore>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun newSessionOwner(): ViewModelStoreOwner {
        val store = ViewModelStore()
        viewModelStores.add(store)
        return object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = store
        }
    }

    private fun longBookText(label: String): String = buildString {
        appendLine("$label chapter one")
        repeat(100) { idx ->
            appendLine("$label paragraph $idx with enough narrative text to span several reader pages cleanly.")
        }
        appendLine()
        appendLine("$label chapter two")
        repeat(100) { idx ->
            appendLine("$label second section paragraph $idx continues the story across pages.")
        }
    }

    private fun waitForReader() {
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodes(hasTestTag("reader_reflow_paged_canvas")).fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodes(hasTestTag("reader_unit_counter")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `external open from reader stacks a second reader and back returns to the first book`() {
        val dir = tempFolder.newFolder("stacked")
        val alphaFile = File(dir, "Alpha Book.txt").apply { writeText(longBookText("Alpha"), Charsets.UTF_8) }
        val betaFile = File(dir, "Beta Book.txt").apply { writeText(longBookText("Beta"), Charsets.UTF_8) }
        val betaHash = runBlocking { FileHasher.computeHashFromFile(betaFile) }
        val container = AppContainer(context, settingsDataStore).also { containers.add(it) }
        val owner = newSessionOwner()

        val alphaHash = "hash_alpha_open_with"
        val alphaId = runBlocking {
            container.settingsRepository.setStorageAccessTier(StorageAccessTier.ALL_FILES)
            container.settingsRepository.setActiveReaderFileHash(null)
            container.libraryRepository.insertBook(
                LibraryBook(
                    uri = alphaFile.toURI().toString(),
                    fileHash = alphaHash,
                    displayName = "Alpha Book.txt",
                    title = "Alpha Book",
                    format = BookFormat.TXT,
                    fileSizeBytes = alphaFile.length(),
                    isAvailable = true
                )
            )
        }

        val betaIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.fromFile(betaFile), "text/plain")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val pendingIntent = mutableStateOf<Intent?>(null)

        composeRule.setContent {
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                BookEraApp(
                    appContainer = container,
                    externalIntent = pendingIntent.value,
                    onExternalIntentConsumed = { pendingIntent.value = null }
                )
            }
        }

        // Open Alpha from the library.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.waitForIdle()
            composeRule.onAllNodes(hasTestTag("book_item_$alphaId")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("book_item_$alphaId").performClick()
        waitForReader()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.waitForIdle()
            runBlocking { container.settingsRepository.getActiveReaderFileHash() } == alphaHash
        }

        // Deliver Beta through an external VIEW intent while Alpha is open.
        composeRule.runOnUiThread { pendingIntent.value = betaIntent }
        composeRule.waitUntil(timeoutMillis = 15_000) {
            composeRule.waitForIdle()
            composeRule.onAllNodes(hasText("Beta Book")).fetchSemanticsNodes().isNotEmpty() &&
                runBlocking { container.settingsRepository.getActiveReaderFileHash() } == betaHash &&
                runBlocking {
                    container.libraryRepository.observeBooksByFileHash(betaHash).first().isNotEmpty()
                }
        }
        waitForReader()
        assertTrue(runBlocking { container.libraryRepository.observeBooksByFileHash(betaHash).first().isNotEmpty() })

        // First Back returns to Alpha and restores its active-reader marker.
        composeRule.onNodeWithTag("reader_back_button").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.waitForIdle()
            val active = runBlocking { container.settingsRepository.getActiveReaderFileHash() }
            active == alphaHash &&
                composeRule.onAllNodes(hasText("Alpha Book")).fetchSemanticsNodes().isNotEmpty()
        }
        waitForReader()

        // Second Back returns to the library and clears the marker.
        composeRule.onNodeWithTag("reader_back_button").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodes(hasTestTag("book_item_$alphaId")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.waitForIdle()
            runBlocking { container.settingsRepository.getActiveReaderFileHash() } == null
        }
        assertNull(runBlocking { container.settingsRepository.getActiveReaderFileHash() })
    }

    @Test
    fun `a book opened from another app is not hidden behind the open drawer`() {
        val dir = tempFolder.newFolder("drawer_open_with")
        val betaFile = File(dir, "Beta Book.txt").apply { writeText(longBookText("Beta"), Charsets.UTF_8) }
        val pendingIntent = mutableStateOf<Intent?>(null)
        showLibraryWithOpenDrawer(pendingIntent)

        composeRule.runOnUiThread {
            pendingIntent.value = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.fromFile(betaFile), "text/plain")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        waitForReader()
        waitForDrawerToClose()
    }

    @Test
    fun `back closes the open drawer and stays in the library`() {
        val backDispatcher = showLibraryWithOpenDrawer(mutableStateOf(null))

        composeRule.runOnUiThread { backDispatcher().onBackPressed() }
        waitForDrawerToClose()
        composeRule.onNodeWithTag("open_drawer_button").assertIsDisplayed()
    }

    private fun showLibraryWithOpenDrawer(pendingIntent: MutableState<Intent?>): () -> OnBackPressedDispatcher {
        val container = AppContainer(context, settingsDataStore).also { containers.add(it) }
        val owner = newSessionOwner()
        runBlocking {
            container.settingsRepository.setStorageAccessTier(StorageAccessTier.ALL_FILES)
            container.settingsRepository.setActiveReaderFileHash(null)
        }
        lateinit var backDispatcher: OnBackPressedDispatcher
        composeRule.setContent {
            backDispatcher = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                BookEraApp(
                    appContainer = container,
                    externalIntent = pendingIntent.value,
                    onExternalIntentConsumed = { pendingIntent.value = null }
                )
            }
        }
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.waitForIdle()
            composeRule.onAllNodes(hasTestTag("open_drawer_button")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("open_drawer_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(context.getString(R.string.drawer_offline_badge)).assertIsDisplayed()
        return { backDispatcher }
    }

    private fun waitForDrawerToClose() {
        composeRule.waitUntil("the drawer to close", timeoutMillis = 10_000) {
            composeRule.waitForIdle()
            !composeRule.onNodeWithText(context.getString(R.string.drawer_offline_badge)).isDisplayed()
        }
    }

    @Test
    fun `error card back to library clears the stacked reader and returns to the library`() {
        val dir = tempFolder.newFolder("corrupt_stacked")
        val alphaFile = File(dir, "Alpha Book.txt").apply { writeText(longBookText("Alpha"), Charsets.UTF_8) }
        val badEpub = File(dir, "broken.epub").apply { writeBytes("NOT A VALID EPUB ARCHIVE".toByteArray()) }
        val container = AppContainer(context, settingsDataStore).also { containers.add(it) }
        val owner = newSessionOwner()
        val alphaHash = "hash_alpha_error_stack"

        val alphaId = runBlocking {
            container.settingsRepository.setStorageAccessTier(StorageAccessTier.ALL_FILES)
            container.settingsRepository.setActiveReaderFileHash(null)
            container.libraryRepository.insertBook(
                LibraryBook(
                    uri = alphaFile.toURI().toString(),
                    fileHash = alphaHash,
                    displayName = "Alpha Book.txt",
                    title = "Alpha Book",
                    format = BookFormat.TXT,
                    fileSizeBytes = alphaFile.length(),
                    isAvailable = true
                )
            )
        }

        val badIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.fromFile(badEpub), "application/epub+zip")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val pendingIntent = mutableStateOf<Intent?>(null)

        composeRule.setContent {
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                BookEraApp(
                    appContainer = container,
                    externalIntent = pendingIntent.value,
                    onExternalIntentConsumed = { pendingIntent.value = null }
                )
            }
        }

        (context as BookEraApplication).crashReports.save(IllegalStateException())

        // Open Alpha, then stack the corrupt EPUB on top through an external VIEW intent.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.waitForIdle()
            composeRule.onAllNodes(hasTestTag("book_item_$alphaId")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("book_item_$alphaId").performClick()
        waitForReader()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.waitForIdle()
            runBlocking { container.settingsRepository.getActiveReaderFileHash() } == alphaHash
        }

        composeRule.runOnUiThread { pendingIntent.value = badIntent }
        composeRule.waitUntil(timeoutMillis = 15_000) {
            composeRule.waitForIdle()
            composeRule.onAllNodes(hasTestTag("reader_error_card")).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.waitForIdle()
            composeRule.onAllNodes(hasTestTag("copy_crash_report_button")).fetchSemanticsNodes().isNotEmpty()
        }

        // "Back to library" must go to the library root, not pop to Alpha's reader.
        composeRule.onNodeWithTag("reader_error_back_button").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.waitForIdle()
            composeRule.onAllNodes(hasTestTag("book_item_$alphaId")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.waitForIdle()
            runBlocking { container.settingsRepository.getActiveReaderFileHash() } == null
        }
        composeRule.onNodeWithTag("reader_error_card").assertDoesNotExist()
        composeRule.onNodeWithTag("reader_reflow_paged_canvas").assertDoesNotExist()
        assertNull(runBlocking { container.settingsRepository.getActiveReaderFileHash() })
    }

    @Test
    fun `truncated transient content URI shows the error card and keeps the previous reader beneath`() {
        val dir = tempFolder.newFolder("transient_corrupt")
        val alphaFile = File(dir, "Alpha Book.txt").apply { writeText(longBookText("Alpha"), Charsets.UTF_8) }
        val container = AppContainer(context, settingsDataStore).also { containers.add(it) }
        val owner = newSessionOwner()
        val alphaHash = "hash_alpha_transient_corrupt"
        val alphaId = runBlocking {
            container.settingsRepository.setStorageAccessTier(StorageAccessTier.ALL_FILES)
            container.settingsRepository.setActiveReaderFileHash(null)
            container.libraryRepository.insertBook(
                LibraryBook(
                    uri = alphaFile.toURI().toString(),
                    fileHash = alphaHash,
                    displayName = "Alpha Book.txt",
                    title = "Alpha Book",
                    format = BookFormat.TXT,
                    fileSizeBytes = alphaFile.length(),
                    isAvailable = true
                )
            )
        }

        val badUri = Uri.parse("content://bookera.test/transient-bad.epub")
        val badBytes = truncatedEpubBytes()
        Shadows.shadowOf(context.contentResolver).registerInputStreamSupplier(badUri) {
            ByteArrayInputStream(badBytes)
        }
        val badIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(badUri, "application/epub+zip")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val pendingIntent = mutableStateOf<Intent?>(null)

        composeRule.setContent {
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                BookEraApp(
                    appContainer = container,
                    externalIntent = pendingIntent.value,
                    onExternalIntentConsumed = { pendingIntent.value = null },
                    takePersistableReadPermission = { _, _ -> false }
                )
            }
        }

        // Open Alpha from the library, then deliver the corrupt content URI while it is open.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.waitForIdle()
            composeRule.onAllNodes(hasTestTag("book_item_$alphaId")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("book_item_$alphaId").performClick()
        waitForReader()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.waitForIdle()
            runBlocking { container.settingsRepository.getActiveReaderFileHash() } == alphaHash
        }

        composeRule.runOnUiThread { pendingIntent.value = badIntent }
        composeRule.waitUntil(timeoutMillis = 15_000) {
            composeRule.waitForIdle()
            composeRule.onAllNodes(hasTestTag("reader_error_card")).fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(runBlocking { container.libraryRepository.observeAllBooks().first().size == 1 })

        // The transient reader must be stacked, not replace Alpha: one top-bar Back returns to Alpha.
        composeRule.onNodeWithTag("reader_back_button").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.waitForIdle()
            runBlocking { container.settingsRepository.getActiveReaderFileHash() } == alphaHash &&
                composeRule.onAllNodes(hasText("Alpha Book")).fetchSemanticsNodes().isNotEmpty()
        }
        waitForReader()
        composeRule.onNodeWithTag("reader_error_card").assertDoesNotExist()
    }

    private fun truncatedEpubBytes(): ByteArray {
        val bytes = ByteArrayOutputStream().use { out ->
            ZipOutputStream(out).use { zip ->
                linkedMapOf(
                    "mimetype" to "application/epub+zip",
                    "META-INF/container.xml" to "<container/>",
                    "OEBPS/content.opf" to "<package/>"
                ).forEach { (name, text) ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(text.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
            }
            out.toByteArray()
        }
        // Remove only the end-of-central-directory record; the readable prefix that
        // ZipInputStream used to accept remains intact.
        return bytes.copyOf(bytes.size - 22)
    }

    @Test
    fun `failed external open shows the app snackbar`() {
        val invalidFile = File(tempFolder.newFolder("invalid"), "notes.unknown").apply {
            writeText("This is not a supported book format.", Charsets.UTF_8)
        }
        val invalidIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.fromFile(invalidFile), "application/octet-stream")
        }
        val container = AppContainer(context, settingsDataStore).also { containers.add(it) }
        val owner = newSessionOwner()
        composeRule.setContent {
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                BookEraApp(
                    appContainer = container,
                    externalIntent = invalidIntent,
                    onExternalIntentConsumed = {}
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodes(hasText("Couldn't open this file")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Couldn't open this file").assertIsDisplayed()
        assertTrue(runBlocking { container.libraryRepository.observeAllBooks().first().isEmpty() })
    }

    @Test
    fun `a crash caught by the app can be copied from Settings and About`() {
        ShadowEnvironment.addExternalDir("storage")
        val crash = Thread { throw IllegalStateException() }
        val crashReports = (context as BookEraApplication).crashReports
        assertNull(crashReports.read())
        crash.start()
        crash.join()
        assertTrue(crashReports.read()!!.contains("java.lang.IllegalStateException"))
        val container = AppContainer(context, settingsDataStore).also { containers.add(it) }
        val owner = newSessionOwner()
        composeRule.setContent {
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                BookEraApp(appContainer = container)
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_item_settings").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodes(hasTestTag("settings_about_button")).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("settings_about_button").performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodes(hasTestTag("copy_crash_report_button")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("copy_crash_report_button").performScrollTo().assertIsDisplayed()
    }
}
