package app.bookera.engines

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.BookSource
import app.bookera.core.contracts.LayoutKind
import app.bookera.data.debug.SampleDocumentGenerator
import app.bookera.domain.reader.PagedReadingDirectionHint
import app.bookera.engines.common.BookTooLargeException
import app.bookera.engines.common.BoundedRead
import app.bookera.engines.comic.CbzDocumentEngine
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CbzDocumentEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun `cbz open uses natural sort, skips junk entries, parses ComicInfo manga RTL, and never extracts to disk`() = runTest {
        val tinyPng = createPngBytes(32, 48, Color.rgb(30, 120, 110))
        val comicInfo = """
            <?xml version="1.0" encoding="utf-8"?>
            <ComicInfo>
              <Title>Tidal Volume 1</Title>
              <Writer>A. Illustrator</Writer>
              <Series>Tidal</Series>
              <Number>1</Number>
              <LanguageISO>ja</LanguageISO>
              <Manga>YesAndRightToLeft</Manga>
            </ComicInfo>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val dir = tempFolder.newFolder("cbz_dir")
        val cbzFile = File(dir, "manga.cbz").apply {
            writeBytes(
                buildZipBytes(
                    linkedMapOf(
                        "10.png" to tinyPng,
                        "2.png" to tinyPng,
                        "1.png" to tinyPng,
                        "ch10/1.png" to tinyPng,
                        "ch2/2.png" to tinyPng,
                        "ch2/10.png" to tinyPng,
                        "__MACOSX/._1.png" to tinyPng,
                        ".DS_Store" to "junk".toByteArray(),
                        "ComicInfo.xml" to comicInfo
                    )
                )
            )
        }

        val filesBefore = dir.listFiles()?.map { it.name }?.sorted()
        val cacheCountBefore = context.cacheDir?.walkTopDown()?.count() ?: 0

        val engine = CbzDocumentEngine(context)
        val source = BookSource(
            uri = cbzFile.toURI().toString(),
            fileHash = "hash_manga_cbz",
            format = BookFormat.CBZ,
            displayName = "manga.cbz"
        )

        val meta = engine.readMetadata(source)
        assertEquals("Tidal Volume 1", meta.title)
        assertEquals("A. Illustrator", meta.author)
        assertEquals("Tidal", meta.series)
        assertEquals(1f, meta.seriesIndex)

        engine.open(source).use { opened ->
            assertEquals(LayoutKind.PAGED, opened.layoutKind)
            assertEquals(6, opened.units)
            assertEquals(
                listOf("1.png", "2.png", "10.png", "ch2/2.png", "ch2/10.png", "ch10/1.png"),
                opened.toc.map { it.locator.href }
            )
            assertTrue((opened as? PagedReadingDirectionHint)?.preferRtlPageOrder == true)
        }

        val filesAfter = dir.listFiles()?.map { it.name }?.sorted()
        val cacheCountAfter = context.cacheDir?.walkTopDown()?.count() ?: 0
        assertEquals("CBZ open must not extract files alongside archive", filesBefore, filesAfter)
        assertEquals("CBZ open must not extract files into cacheDir", cacheCountBefore, cacheCountAfter)
    }

    @Test
    fun `cbz downsamples large images with inSampleSize and enforces max 3 decoded pages in memory`() = runTest {
        assertEquals(2, CbzDocumentEngine.computeSampleSize(2400, 3600, 720, 1280))
        assertEquals(4, CbzDocumentEngine.computeSampleSize(4000, 6000, 720, 1280))
        assertEquals(1, CbzDocumentEngine.computeSampleSize(360, 520, 720, 1280))

        val cbzFile = File(tempFolder.newFolder(), "twelve_pages.cbz").apply {
            writeBytes(SampleDocumentGenerator.generateCbzBytes())
        }
        val engine = CbzDocumentEngine(context)
        val source = BookSource(
            uri = cbzFile.toURI().toString(),
            fileHash = "hash_12_cbz",
            format = BookFormat.CBZ,
            displayName = "twelve_pages.cbz"
        )

        engine.open(source).use { opened ->
            val cbzDoc = opened as CbzDocumentEngine.CbzOpenedDocument
            assertEquals(12, cbzDoc.units)

            for (idx in 0..5) {
                val bmp = cbzDoc.renderPage(idx, maxWidthPx = 720, maxHeightPx = 1280)
                assertNotNull(bmp)
                assertTrue(
                    "Decoded cache size exceeded 3 at page $idx: ${cbzDoc.decodedPageCacheCount()}",
                    cbzDoc.decodedPageCacheCount() <= CbzDocumentEngine.MAX_DECODED_PAGES
                )
            }
            assertEquals(3, cbzDoc.decodedPageCacheCount())

            // Rendering thumbnails should not pollute or grow the full-resolution page cache beyond 3
            val thumb = cbzDoc.renderThumbnail(9, maxWidthPx = 140, maxHeightPx = 200)
            assertNotNull(thumb)
            assertTrue(cbzDoc.decodedPageCacheCount() <= 3)

            val ratio = cbzDoc.pageAspectRatio(0)
            assertNotNull(ratio)
            assertFalse(ratio!!.isNaN())
            assertTrue(ratio in 0.65f..0.75f)
        }
    }

    @Test
    fun `cbz open rejects an oversized ComicInfo entry with BookTooLargeException`() = runTest {
        val cbzFile = File(tempFolder.newFolder("cbz_oversized"), "oversized.cbz")
        cbzFile.outputStream().buffered().use { output ->
            ZipOutputStream(output).use { zip ->
                zip.putNextEntry(ZipEntry("1.png"))
                zip.write(createPngBytes(16, 16, Color.BLACK))
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("ComicInfo.xml"))
                val chunk = ByteArray(64 * 1024)
                var remaining = BoundedRead.MAX_ENTRY_BYTES + 1L
                while (remaining > 0L) {
                    val count = minOf(chunk.size.toLong(), remaining).toInt()
                    zip.write(chunk, 0, count)
                    remaining -= count
                }
                zip.closeEntry()
            }
        }
        val source = BookSource(
            uri = cbzFile.toURI().toString(),
            fileHash = "hash_oversized_cbz",
            format = BookFormat.CBZ,
            displayName = "oversized.cbz"
        )

        val failure = runCatching { CbzDocumentEngine(context).open(source) }.exceptionOrNull()

        assertTrue(
            "Expected BookTooLargeException but got $failure",
            failure is BookTooLargeException
        )
    }

    private fun createPngBytes(width: Int, height: Int, color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            bitmap.recycle()
            out.toByteArray()
        }
    }

    private fun buildZipBytes(entries: Map<String, ByteArray>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }
}
