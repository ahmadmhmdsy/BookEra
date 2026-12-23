package app.bookera.engines.pdf

import android.content.Context
import android.util.Size
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.BookSource
import app.bookera.core.contracts.Locator
import app.bookera.domain.reader.PageTextProvider
import app.bookera.domain.reader.PagedPageRenderer
import app.bookera.engines.common.BookCorruptedException
import app.bookera.engines.common.BookPasswordException
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PdfDocumentEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var source: BookSource
    private val a4 = Size(1190, 1684)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val file = File(tempFolder.newFolder(), "book.pdf").apply { writeText("%PDF-1.4") }
        source = BookSource(file.toURI().toString(), "hash", BookFormat.PDF, "book.pdf")
    }

    private fun engine(file: PdfFile, password: String? = null) =
        PdfDocumentEngine(context, FakePdfOpener(file, password))

    /** Files are closed in the background. */
    private fun awaitClosed(file: FakePdfFile) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (file.closeCount.get() == 0 && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertEquals(1, file.closeCount.get())
    }

    @Test
    fun `contents follow the outline, skip pages outside the book and keep their children`() = runTest {
        val outline = listOf(
            PdfOutlineItem("One", 0, listOf(PdfOutlineItem("One A", 1), PdfOutlineItem("Lost", 99))),
            PdfOutlineItem("Group", -1, listOf(PdfOutlineItem("  ", 3)))
        )
        engine(FakePdfFile(List(5) { a4 }, outline)).open(source).use { doc ->
            assertEquals(
                listOf(Triple("One", 0, 0), Triple("One A", 1, 1), Triple("4", 3, 0)),
                doc.toc.map { Triple(it.title, it.locator.page, it.level) }
            )
        }
    }

    @Test
    fun `contents list the pages when there is no outline, and a page locator resolves to itself`() = runTest {
        engine(FakePdfFile(List(3) { a4 })).open(source).use { doc ->
            assertEquals(listOf("1", "2", "3"), doc.toc.map { it.title })
            val saved = Locator(fileHash = "hash", page = 2, totalProgression = 1.0)
            assertEquals(2, doc.resolve(saved).page)
            val inText = saved.copy(charOffset = 7, highlight = "desert")
            assertEquals(7, doc.resolve(inText).charOffset)
        }
    }

    @Test
    fun `a locked file asks for a password and says when it was wrong`() = runTest {
        val engine = engine(FakePdfFile(listOf(a4)), password = "secret")
        try {
            engine.open(source)
            fail("Expected BookPasswordException")
        } catch (e: BookPasswordException) {
            assertFalse(e.wrongPassword)
        }
        try {
            engine.open(source, "guess")
            fail("Expected BookPasswordException")
        } catch (e: BookPasswordException) {
            assertTrue(e.wrongPassword)
        }
        engine.open(source, "secret").use { assertEquals(1, it.units) }
        assertNull(engine.readMetadata(source).coverBytes)
    }

    @Test
    fun `a PDF library that cannot load is not reported as a damaged file`() = runTest {
        // The real opener: PDFium has no native library for the computer that runs this test.
        val engine = PdfDocumentEngine(context)
        try {
            engine.open(source)
            fail("Expected PdfLibraryException")
        } catch (e: PdfLibraryException) {
            assertNotNull(e.cause)
        }
        assertNull(engine.readMetadata(source).coverBytes)
    }

    @Test
    fun `a file that finishes opening after the reader was left is closed`() = runBlocking {
        val file = FakePdfFile(listOf(a4))
        val opening = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val engine = PdfDocumentEngine(context) { descriptor, _ ->
            descriptor.close()
            opening.countDown()
            finish.await(5, TimeUnit.SECONDS)
            file
        }
        val job = launch(Dispatchers.Default) { engine.open(source) }
        assertTrue(opening.await(5, TimeUnit.SECONDS))
        job.cancel()
        finish.countDown()
        job.join()
        awaitClosed(file)
    }

    @Test
    fun `pages keep their shape and stay inside the pixel limit`() = runTest {
        val tall = Size(600, 6000)
        engine(FakePdfFile(listOf(a4, tall, null))).open(source).use { doc ->
            val renderer = doc as PagedPageRenderer
            val normal = checkNotNull(renderer.renderPage(0, 1080, 1920))
            assertEquals(1080, normal.width)
            assertEquals(1190f / 1684f, normal.width.toFloat() / normal.height, 0.01f)

            val long = checkNotNull(renderer.renderPage(1, 1080, 1920))
            assertEquals(0.1f, long.width.toFloat() / long.height, 0.005f)
            assertTrue(long.height <= 4096)

            val thumb = checkNotNull(renderer.renderThumbnail(1, 140, 200))
            assertTrue(thumb.width <= 140 && thumb.height <= 200)

            assertNull(renderer.pageAspectRatio(2))
            try {
                renderer.renderPage(2, 1080, 1920)
                fail("Expected BookCorruptedException")
            } catch (e: BookCorruptedException) {
                // Expected
            }
        }
        assertNotNull(engine(FakePdfFile(listOf(tall))).readMetadata(source).coverBytes)
    }

    @Test
    fun `search finds words with their page and place, and ignores Arabic marks`() = runTest {
        val file = FakePdfFile(
            pages = List(4) { a4 },
            texts = mapOf(0 to "The desert wind", 2 to "A desert and a Desert", 3 to "هذا كِتَابٌ جديد")
        )
        engine(file).open(source).use { doc ->
            val found = doc.search("desert").toList()
            assertEquals(listOf(0 to 4, 2 to 2, 2 to 15), found.map { it.page to it.charOffset })
            assertEquals(listOf("desert", "desert", "Desert"), found.map { it.highlight })

            val arabic = doc.search("كتاب").toList().single()
            assertEquals(3, arabic.page)
            assertEquals("كِتَابٌ", arabic.highlight)

            val pages = doc as PageTextProvider
            assertEquals("The desert wind", pages.pageText(0)?.text)
            assertNull("a scan has no text", pages.pageText(1))
            assertNull(pages.pageText(9))
        }
    }

    @Test
    fun `an empty file is refused and closed, and a book closes its file once`() = runTest {
        val empty = FakePdfFile(emptyList())
        try {
            engine(empty).open(source)
            fail("Expected BookCorruptedException")
        } catch (e: BookCorruptedException) {
            awaitClosed(empty)
        }

        val file = FakePdfFile(listOf(a4))
        val doc = engine(file).open(source)
        doc.close()
        doc.close()
        awaitClosed(file)
        assertNull((doc as PagedPageRenderer).renderPage(0, 1080, 1920))
    }
}
