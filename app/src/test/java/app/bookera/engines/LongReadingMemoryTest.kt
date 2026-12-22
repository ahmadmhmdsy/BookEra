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
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random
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
