package app.bookera.engines

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.BookSource
import app.bookera.core.contracts.Locator
import app.bookera.domain.reader.PagedPageRenderer
import app.bookera.domain.reader.ReflowableBookProvider
import app.bookera.engines.comic.CbzDocumentEngine
import app.bookera.engines.common.BookReadBudget
import app.bookera.engines.common.BookTooLargeException
import app.bookera.engines.epub.EpubDocumentEngine
import app.bookera.engines.model.BookBlock
import app.bookera.engines.model.BookUnit
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** Books opened from content URIs must stay readable, and stay small in memory, in long sessions. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LongReadingMemoryTest {

    private lateinit var context: Context
    private var streamOpens = 0

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun `paging back and forth through a content uri comic does not use up the read budget`() = runTest {
        val pages = (1..5).associate { "$it.png" to createPngBytes(32 + it, 48) }
        val source = contentSource("comic.cbz", BookFormat.CBZ, pages)
        // Room for every page once, but not for reading the comic twice.
        val budget = pages.values.sumOf { it.size.toLong() } * 3 / 2

        CbzDocumentEngine(context) { BookReadBudget(budget) }.open(source).use { doc ->
            val renderer = doc as PagedPageRenderer
            repeat(4) {
                for (page in 0 until doc.units) {
                    assertNotNull(renderer.pageAspectRatio(page))
                    assertNotNull(renderer.renderPage(page, 100, 100))
                    assertNotNull(renderer.renderThumbnail(page, 60, 60))
                }
            }
        }
    }

    @Test
    fun `content uri comic still stops when its distinct pages exceed the read budget`() = runTest {
        val pages = (1..5).associate { "$it.png" to createPngBytes(32 + it, 48) }
        val source = contentSource("bomb.cbz", BookFormat.CBZ, pages)
        val budget = pages.values.sumOf { it.size.toLong() } - 1

        CbzDocumentEngine(context) { BookReadBudget(budget) }.open(source).use { doc ->
            val renderer = doc as PagedPageRenderer
            val failure = runCatching {
                for (page in 0 until doc.units) renderer.renderPage(page, 100, 100)
            }.exceptionOrNull()
            assertTrue("Expected BookTooLargeException but got $failure", failure is BookTooLargeException)
        }
    }

    @Test
    fun `epub lets go of chapters read long ago and can read them again`() = runTest {
        val chapters = 12
        val source = epubSource("chapters.epub", chapters) { listOf("img$it.png") }
        val budget = chapters * (IMAGE_BYTES + 2_000L) + 10_000L

        EpubDocumentEngine(context) { BookReadBudget(budget) }.open(source).use { doc ->
            val provider = doc as ReflowableBookProvider
            val first = provider.unitDocument(0)
            assertSame("The open chapter should be reused", first, provider.unitDocument(0))
            for (index in 1 until chapters) provider.unitDocument(index)

            val again = provider.unitDocument(0)
            assertNotSame("The first chapter was still held after reading the book", first, again)
            assertEquals(first, again)

            // Going through the book again must not count the same chapters twice.
            repeat(2) {
                for (index in 0 until chapters) {
                    assertEquals(IMAGE_BYTES, provider.unitDocument(index).images().single().bytes?.size)
                }
            }
        }
    }

    @Test
    fun `epub search reads text without loading images`() = runTest {
        val chapters = 6
        val source = epubSource("search.epub", chapters) { listOf("img$it.png") }
        // Less than the images need, more than the text needs.
        val budget = IMAGE_BYTES * 2L

        EpubDocumentEngine(context) { BookReadBudget(budget) }.open(source).use { doc ->
            assertEquals(chapters, doc.search("needle").size)
            assertEquals("needle 5", doc.unitText(5).lineSequence().first())
            assertEquals(IMAGE_BYTES, (doc as ReflowableBookProvider).unitDocument(0).images().single().bytes?.size)
        }
    }

    @Test
    fun `an image repeated in one epub chapter is held once`() = runTest {
        val source = epubSource("repeated.epub", 1) { List(20) { "img0.png" } }

        EpubDocumentEngine(context) { BookReadBudget(IMAGE_BYTES * 2L) }.open(source).use { doc ->
            val images = (doc as ReflowableBookProvider).unitDocument(0).images()
            assertEquals(20, images.size)
            assertEquals(IMAGE_BYTES, images.first().bytes?.size)
            images.forEach { assertSame(images.first().bytes, it.bytes) }
        }
    }

    @Test
    fun `an epub chapter cannot hold unlimited copies of one image under other names`() = runTest {
        val spellings = listOf("img0.png", "IMG0.png", "Img0.png", "iMg0.png")
        val source = epubSource("copies.epub", 1, stored = { it.take(1) }) { spellings }

        EpubDocumentEngine(context) { BookReadBudget(IMAGE_BYTES * 2L + 2_000L) }.open(source).use { doc ->
            val failure = runCatching { (doc as ReflowableBookProvider).unitDocument(0) }.exceptionOrNull()
            assertTrue("Expected BookTooLargeException but got $failure", failure is BookTooLargeException)
        }
    }

    @Test
    fun `an epub that lists one chapter many times cannot be read without limit`() = runTest {
        val source = epubSource("spine.epub", 1, spineRepeats = 200) { emptyList() }

        EpubDocumentEngine(context) { BookReadBudget(10_000L) }.open(source).use { doc ->
            assertEquals(200, doc.units)
            repeat(3) { doc.unitText(0) }
            val failure = runCatching { for (index in 0 until doc.units) doc.unitText(index) }.exceptionOrNull()
            assertTrue("Expected BookTooLargeException but got $failure", failure is BookTooLargeException)
        }
    }

    @Test
    fun `resolving a position in a chapter whose text is not in memory keeps the position`() = runTest {
        val source = epubSource("resolve.epub", 2) { emptyList() }

        EpubDocumentEngine(context).open(source).use { doc ->
            val saved = Locator(
                fileHash = source.fileHash,
                href = "c1.xhtml",
                charOffset = 0,
                progression = 0.5,
                totalProgression = 0.75,
                highlight = "le"
            )
            assertEquals(saved, doc.resolve(saved))
            doc.unitText(1)
            assertEquals(4, doc.resolve(saved).charOffset)
        }
    }

    @Test
    fun `reading a content uri epub does not go through the whole file again for every chapter`() = runTest {
        val source = epubSource("seek.epub", 8) { listOf("img$it.png") }
        EpubDocumentEngine(context).open(source).use { doc ->
            val opensToOpen = streamOpens
            assertTrue("Opening the book read the file $opensToOpen times", opensToOpen <= 2)
            for (index in 0 until doc.units) {
                assertEquals(IMAGE_BYTES, (doc as ReflowableBookProvider).unitDocument(index).images().single().bytes?.size)
            }
            assertEquals("Reading chapters must not start the file again", opensToOpen, streamOpens)
        }
        assertNoCopiesLeft()
    }

    @Test
    fun `reading a content uri comic does not go through the whole file again for every page`() = runTest {
        val source = contentSource("seek.cbz", BookFormat.CBZ, (1..8).associate { "$it.png" to createPngBytes(32 + it, 48) })
        CbzDocumentEngine(context).open(source).use { doc ->
            val opensToOpen = streamOpens
            assertTrue("Opening the book read the file $opensToOpen times", opensToOpen <= 2)
            for (page in 0 until doc.units) assertNotNull((doc as PagedPageRenderer).renderPage(page, 100, 100))
            assertEquals("Reading pages must not start the file again", opensToOpen, streamOpens)
        }
        assertNoCopiesLeft()
    }

    @Test
    fun `a book stays readable when the system clears the cache`() = runTest {
        val source = epubSource("cleared.epub", 3) { listOf("img$it.png") }
        EpubDocumentEngine(context).open(source).use { doc ->
            assertTrue("The test needs a copy to remove", copies().isNotEmpty())
            copies().forEach { assertTrue(it.delete()) }
            assertEquals("needle 2", doc.unitText(2).lineSequence().first())
        }
    }

    @Test
    fun `a book that cannot be opened leaves no copy behind`() = runTest {
        val source = contentSource("empty.cbz", BookFormat.CBZ, mapOf("readme.txt" to ByteArray(10)))
        assertNotNull(runCatching { CbzDocumentEngine(context).open(source) }.exceptionOrNull())
        val epub = contentSource("empty.epub", BookFormat.EPUB, mapOf("readme.txt" to ByteArray(10)))
        assertNotNull(runCatching { EpubDocumentEngine(context).open(epub) }.exceptionOrNull())
        assertNoCopiesLeft()
    }

    @Test
    fun `leaving while a book is being copied stops the copy and leaves nothing behind`() = runTest {
        val opens = cancelledOpens(cancelAtEnd = false)
        opens.forEach { (name, stream) ->
            assertTrue("$name: the copy went on for ${stream.readsAfterCancel} reads", stream.readsAfterCancel <= 1)
        }
        assertNoCopiesLeft()
    }

    @Test
    fun `leaving just before a book has finished opening leaves no copy behind`() = runTest {
        cancelledOpens(cancelAtEnd = true)
        assertNoCopiesLeft()
    }

    /** Opens an EPUB and a comic, each cancelled while its file is being read. */
    private suspend fun TestScope.cancelledOpens(cancelAtEnd: Boolean): Map<String, CancellingStream> {
        val sources = listOf(
            EpubDocumentEngine(context) to epubSource("left.epub", 3) { listOf("img$it.png") },
            CbzDocumentEngine(context) to contentSource("left.cbz", BookFormat.CBZ, mapOf("1.png" to createPngBytes(32, 48)))
        )
        return sources.associate { (engine, source) ->
            val uri = Uri.parse(source.uri)
            val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            lateinit var opening: Job
            lateinit var stream: CancellingStream
            Shadows.shadowOf(context.contentResolver).registerInputStreamSupplier(uri) {
                CancellingStream(bytes, cancelAtEnd) { opening.cancel() }.also { stream = it }
            }
            opening = backgroundScope.async(start = CoroutineStart.LAZY) { engine.open(source) }
            opening.start()
            opening.join()
            assertTrue("${source.displayName} should have been cancelled", opening.isCancelled)
            source.displayName to stream
        }
    }

    private class CancellingStream(
        bytes: ByteArray,
        private val cancelAtEnd: Boolean,
        private val cancel: () -> Unit
    ) : InputStream() {
        private val input = ByteArrayInputStream(bytes)
        private var cancelled = false
        var readsAfterCancel = 0
            private set

        override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xFF }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (cancelled) readsAfterCancel++
            val count = input.read(b, off, minOf(len, 256))
            if (!cancelled && (count < 0 || !cancelAtEnd)) {
                cancelled = true
                cancel()
            }
            return count
        }
    }

    private fun copies(): List<File> =
        context.cacheDir.walkTopDown().filter { it.isFile && it.name.startsWith("bookera-archive-") }.toList()

    /** Copies are deleted in the background after a book is closed. */
    private fun assertNoCopiesLeft() {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (copies().isNotEmpty() && System.nanoTime() < deadline) Thread.sleep(10)
        assertEquals(emptyList<File>(), copies())
    }

    private fun BookUnit.images(): List<BookBlock.Image> = blocks.filterIsInstance<BookBlock.Image>()

    private fun epubSource(
        name: String,
        chapters: Int,
        stored: (List<String>) -> List<String> = { it },
        spineRepeats: Int = 1,
        imagesOf: (Int) -> List<String>
    ): BookSource {
        val entries = linkedMapOf<String, ByteArray>()
        entries["META-INF/container.xml"] = """
            <container><rootfiles><rootfile full-path="book.opf"/></rootfiles></container>
        """.trimIndent().toByteArray()
        entries["book.opf"] = buildString {
            append("<package><metadata><title>Long book</title></metadata><manifest>")
            repeat(chapters) { append("""<item id="c$it" href="c$it.xhtml" media-type="application/xhtml+xml"/>""") }
            append("</manifest><spine>")
            repeat(spineRepeats) { repeat(chapters) { append("""<itemref idref="c$it"/>""") } }
            append("</spine></package>")
        }.toByteArray()
        repeat(chapters) { index ->
            val images = imagesOf(index)
            val tags = images.joinToString("") { """<img src="$it" alt="picture"/>""" }
            entries["c$index.xhtml"] = "<html><body><p>needle $index</p>$tags</body></html>".toByteArray()
            stored(images).forEach { entries.getOrPut(it) { Random(index).nextBytes(IMAGE_BYTES) } }
        }
        return contentSource(name, BookFormat.EPUB, entries)
    }

    private fun contentSource(name: String, format: BookFormat, entries: Map<String, ByteArray>): BookSource {
        val zipBytes = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zip ->
                entries.forEach { (entryName, bytes) ->
                    zip.putNextEntry(ZipEntry(entryName))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
        }.toByteArray()
        val uri = Uri.parse("content://bookera.test/$name")
        Shadows.shadowOf(context.contentResolver).registerInputStreamSupplier(uri) {
            streamOpens++
            ByteArrayInputStream(zipBytes)
        }
        return BookSource(uri = uri.toString(), fileHash = "hash_$name", format = format, displayName = name)
    }

    private fun createPngBytes(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(30, 120, 110))
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            bitmap.recycle()
            out.toByteArray()
        }
    }

    private companion object {
        const val IMAGE_BYTES = 40_000
    }
}
