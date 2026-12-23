package app.bookera.engines.common

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.BookSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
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
class ZipSourceHelperTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun `local over-cap entry gives BookTooLargeException`() {
        val zipFile = File(tempFolder.newFolder(), "oversized.epub")
        writeZipWithZeros(
            file = zipFile,
            entries = linkedMapOf("huge.bin" to (BoundedRead.MAX_ENTRY_BYTES + 1L))
        )
        val source = BookSource(
            uri = zipFile.toURI().toString(),
            fileHash = "hash_oversized_zip",
            format = BookFormat.EPUB,
            displayName = "oversized.epub"
        )

        assertThrows(BookTooLargeException::class.java) {
            ZipSourceHelper.readEntryBytes(context, source, "huge.bin")
        }
    }

    @Test
    fun `remote over-cap entry gives BookTooLargeException instead of null`() {
        val zipBytes = buildZipWithSizes(linkedMapOf("large.bin" to 4096L))
        val uri = Uri.parse("content://bookera.test/remote.zip")
        Shadows.shadowOf(context.contentResolver).registerInputStreamSupplier(uri) {
            ByteArrayInputStream(zipBytes)
        }
        val source = BookSource(
            uri = uri.toString(),
            fileHash = "hash_remote_zip",
            format = BookFormat.EPUB,
            displayName = "remote.zip"
        )
        val budget = BookReadBudget(maxBytes = 1024L)

        assertThrows(BookTooLargeException::class.java) {
            ZipSourceHelper.readEntryBytes(context, source, "large.bin", readBudget = budget)
        }
    }

    @Test
    fun `remote valid zip passes archive validation`() {
        val zipBytes = buildZipWithText(
            linkedMapOf(
                "mimetype" to "application/epub+zip",
                "META-INF/container.xml" to "<container/>",
                "OEBPS/content.opf" to "<package/>"
            )
        )
        val uri = Uri.parse("content://bookera.test/valid.epub")
        Shadows.shadowOf(context.contentResolver).registerInputStreamSupplier(uri) {
            ByteArrayInputStream(zipBytes)
        }
        val source = BookSource(
            uri = uri.toString(),
            fileHash = "hash_valid_remote_zip",
            format = BookFormat.EPUB,
            displayName = "valid.epub"
        )

        assertTrue(ZipSourceHelper.isValidZipArchive(context, source))
    }

    @Test
    fun `an open remote zip is read from a local file until it is closed`() {
        val uri = Uri.parse("content://bookera.test/open.epub")
        val zipBytes = buildZipWithText(linkedMapOf("a.txt" to "first", "b.txt" to "second"))
        Shadows.shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(zipBytes) }
        val source = BookSource(uri.toString(), "hash_open_zip", BookFormat.EPUB, "open.epub")

        val archive = OpenArchive.open(context, source)!!
        val copy = BookSourceOpener.resolveLocalFile(archive.source)
        assertTrue("Reads must go to a seekable file, not ${archive.source.uri}", copy?.isFile == true)
        assertEquals("second", ZipSourceHelper.readEntryBytes(context, archive.source, "b.txt")?.decodeToString())

        archive.close()
        assertFalse(copy!!.exists())
        assertEquals("Reads go back to the original once the copy is gone", source, archive.source)
    }

    @Test
    fun `remote truncated zip is rejected even when its local entries are readable`() {
        val zipBytes = buildZipWithText(
            linkedMapOf(
                "mimetype" to "application/epub+zip",
                "META-INF/container.xml" to "<container/>",
                "OEBPS/content.opf" to "<package/>"
            )
        )
        // Drop only the end-of-central-directory record: the entries stay readable
        // by ZipInputStream, which is why the old streaming validation accepted it.
        val truncated = zipBytes.copyOf(zipBytes.size - 22)
        val uri = Uri.parse("content://bookera.test/truncated.epub")
        Shadows.shadowOf(context.contentResolver).registerInputStreamSupplier(uri) {
            ByteArrayInputStream(truncated)
        }
        val source = BookSource(
            uri = uri.toString(),
            fileHash = "hash_truncated_remote_zip",
            format = BookFormat.EPUB,
            displayName = "truncated.epub"
        )

        assertFalse(ZipSourceHelper.isValidZipArchive(context, source))
    }

    private fun buildZipWithText(entries: Map<String, String>): ByteArray =
        ByteArrayOutputStream().use { out ->
            ZipOutputStream(out).use { zip ->
                entries.forEach { (name, text) ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(text.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
            }
            out.toByteArray()
        }

    private fun writeZipWithZeros(file: File, entries: Map<String, Long>) {
        file.outputStream().buffered().use { output ->
            ZipOutputStream(output).use { zip ->
                entries.forEach { (name, size) ->
                    zip.putNextEntry(ZipEntry(name))
                    val chunk = ByteArray(64 * 1024)
                    var remaining = size
                    while (remaining > 0L) {
                        val count = minOf(chunk.size.toLong(), remaining).toInt()
                        zip.write(chunk, 0, count)
                        remaining -= count
                    }
                    zip.closeEntry()
                }
            }
        }
    }

    private fun buildZipWithSizes(entries: Map<String, Long>): ByteArray =
        ByteArrayOutputStream().use { out ->
            ZipOutputStream(out).use { zip ->
                entries.forEach { (name, size) ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(ByteArray(size.toInt()))
                    zip.closeEntry()
                }
            }
            out.toByteArray()
        }
}
