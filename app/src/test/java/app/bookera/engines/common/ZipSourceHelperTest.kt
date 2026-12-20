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
import org.junit.Assert.assertThrows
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
