package app.bookera.ui

import android.content.Context
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.di.AppContainer
import app.bookera.domain.model.LibraryBook
import app.bookera.domain.model.StorageAccessTier
import app.bookera.testsupport.CloseAppDataRule
import app.bookera.testsupport.ComposeUiDispatcherRule
import app.bookera.testsupport.InMemoryPreferencesDataStore
import app.bookera.testsupport.TestRuleOrder
import app.bookera.testsupport.clearAndAwait
import app.bookera.testsupport.closeWhenIdle
import app.bookera.testsupport.idleMainLooper
import java.io.File
import java.util.concurrent.TimeUnit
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BookEraAppRestoreTest {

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

    private fun counterText(): String = composeRule
        .onNodeWithTag("reader_unit_counter")
        .fetchSemanticsNode()
        .config[SemanticsProperties.Text]
        .joinToString("")

    private fun waitForCounter(isExpected: (String) -> Boolean) {
        try {
            composeRule.waitUntil(timeoutMillis = 10_000) { isExpected(counterText()) }
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("Unexpected reader counter: ${counterText()}", e)
        }
    }

    @Test
    fun `closing app while reading reopens last open book at saved position and back clears it`() {
        val bookFile = File(tempFolder.newFolder(), "restore_me.txt").apply {
            writeText(
                buildString {
                    appendLine("Chapter 1")
                    repeat(120) { idx ->
                        appendLine("Opening section paragraph $idx with enough narrative text to span multiple pages in the reader viewport.")
                    }
                    appendLine()
                    appendLine("Chapter 2")
                    repeat(120) { idx ->
                        appendLine("Second section paragraph $idx continues the narrative cleanly across multiple pages.")
                    }
                },
                Charsets.UTF_8
            )
        }

        val container1 = AppContainer(context, settingsDataStore).also { containers.add(it) }
        val owner1 = newSessionOwner()
        val bookId = runBlocking {
            container1.settingsRepository.setStorageAccessTier(StorageAccessTier.ALL_FILES)
            container1.settingsRepository.setActiveReaderFileHash(null)
            container1.libraryRepository.insertBook(
                LibraryBook(
                    uri = bookFile.toURI().toString(),
                    fileHash = "hash_restore_app",
                    displayName = "restore_me.txt",
                    title = "Restore Me",
                    format = BookFormat.TXT,
                    fileSizeBytes = bookFile.length(),
                    isAvailable = true
                )
            )
        }

        var session by mutableIntStateOf(1)
        var currentContainer: AppContainer = container1
        var currentOwner: ViewModelStoreOwner = owner1

        composeRule.setContent {
            key(session) {
                if (session == 0) {
                    Box {}
                } else {
                    CompositionLocalProvider(LocalViewModelStoreOwner provides currentOwner) {
                        BookEraApp(appContainer = currentContainer)
                    }
                }
            }
        }

        // Session 1: opens on Library, user opens the book and advances a page
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodes(hasTestTag("book_item_$bookId")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("book_item_$bookId").performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodes(hasTestTag("reader_reflow_paged_canvas")).fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodes(hasTestTag("reader_unit_counter")).fetchSemanticsNodes().isNotEmpty()
        }
        // The book is first paginated for a default screen, then again for the real one. Until then
        // the chapter can count as a single page, and "next" would open the next chapter.
        waitForCounter { it.startsWith("Page 1 of") && !it.startsWith("Page 1 of 1 ") }

        composeRule.onNodeWithTag("reader_next_unit_button").performClick()
        waitForCounter { it.startsWith("Page 2 of") }
        composeRule.runOnUiThread {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(1_200, TimeUnit.MILLISECONDS)
        }
        composeRule.waitForIdle()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            val saved = runBlocking {
                currentContainer.libraryRepository.getReadingProgress("hash_restore_app")
            }
            val activeHash = runBlocking {
                currentContainer.settingsRepository.getActiveReaderFileHash()
            }
            (saved?.locator?.charOffset ?: 0) > 0 && activeHash == "hash_restore_app"
        }

        val savedLocatorSession1 = runBlocking {
            currentContainer.libraryRepository.getReadingProgress("hash_restore_app")!!.locator
        }
        val counterTextSession1 = counterText()
        assertTrue(counterTextSession1.startsWith("Page 2 of"))

        // Simulate app close & cold reopen: dispose Session 1 cleanly, then start Session 2
        composeRule.runOnUiThread { session = 0 }
        composeRule.waitForIdle()
        owner1.viewModelStore.clearAndAwait(::idleMainLooper)
        closeAppDataRule.closeWhenIdle(container1)
        containers.remove(container1)

        val container2 = AppContainer(context, settingsDataStore).also { containers.add(it) }
        val owner2 = newSessionOwner()
        composeRule.runOnUiThread {
            currentContainer = container2
            currentOwner = owner2
            session = 2
        }
        composeRule.waitForIdle()

        // Session 2: automatically reopens the last open book at the saved position
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodes(hasTestTag("reader_unit_counter")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("reader_reflow_paged_canvas").assertIsDisplayed()
        waitForCounter { it == counterTextSession1 }
        val restoredProgress = runBlocking {
            container2.libraryRepository.getReadingProgress("hash_restore_app")
        }
        assertEquals(savedLocatorSession1.href, restoredProgress?.locator?.href)
        assertEquals(savedLocatorSession1.charOffset, restoredProgress?.locator?.charOffset)

        // Pressing Back returns to Library underneath and clears activeReaderFileHash
        composeRule.onNodeWithTag("reader_back_button").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodes(hasTestTag("book_item_$bookId")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { container2.settingsRepository.getActiveReaderFileHash() } == null
        }
        assertNull(runBlocking { container2.settingsRepository.getActiveReaderFileHash() })

        // Session 3: reopening after returning to Library lands on Library instead of Reader
        composeRule.runOnUiThread { session = 0 }
        composeRule.waitForIdle()
        owner2.viewModelStore.clearAndAwait(::idleMainLooper)
        closeAppDataRule.closeWhenIdle(container2)
        containers.remove(container2)

        val container3 = AppContainer(context, settingsDataStore).also { containers.add(it) }
        val owner3 = newSessionOwner()
        composeRule.runOnUiThread {
            currentContainer = container3
            currentOwner = owner3
            session = 3
        }
        composeRule.waitForIdle()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodes(hasTestTag("book_item_$bookId")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(0, composeRule.onAllNodes(hasTestTag("reader_reflow_paged_canvas")).fetchSemanticsNodes().size)
    }
}
