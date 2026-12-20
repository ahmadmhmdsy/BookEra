package app.bookera.data.fonts

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
class CustomFontImporterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun `importFromUri rejects an over-cap stream after cap plus one byte`() = runBlocking {
        val fontsDir = tempFolder.newFolder("fonts_cap")
        val cap = 1024L
        val importer = CustomFontImporter(context, fontsDir = fontsDir, maxFontBytes = cap)
        val counting = CountingInputStream(ByteArrayInputStream(ByteArray(50_000) { 0x42 }))
        val uri = Uri.parse("content://bookera.test/fonts/large.ttf")
        Shadows.shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { counting }

        val result = importer.importFromUri(uri)

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IOException)
        assertEquals(cap + 1L, counting.bytesRead)
        assertTrue(fontsDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `restoreFontFromBytes keeps a colliding id and writes the new font under another id`() = runBlocking {
        val fontsDir = tempFolder.newFolder("fonts_collision")
        val importer = CustomFontImporter(context, fontsDir = fontsDir)
        val oldBytes = fontBytes(0x11)
        val newBytes = fontBytes(0x22)
        val oldFile = File(fontsDir, "font_one.ttf").apply { writeBytes(oldBytes) }

        val restored = importer.restoreFontFromBytes(
            id = "font_one",
            displayName = "Incoming Font",
            fileName = "incoming.ttf",
            bytes = newBytes,
            validateSystemTypeface = false
        )

        assertTrue(restored != null)
        restored!!
        assertNotEquals("font_one", restored.id)
        assertArrayEquals(oldBytes, oldFile.readBytes())
        val newFile = File(restored.filePath)
        assertTrue(newFile.isFile)
        assertNotEquals(oldFile.absolutePath, newFile.absolutePath)
        assertArrayEquals(newBytes, newFile.readBytes())
        assertEquals(2, fontsDir.listFiles().orEmpty().size)
        assertTrue(fontsDir.listFiles().orEmpty().none { it.name.startsWith(".restore-") })
    }

    private fun fontBytes(seed: Int): ByteArray =
        byteArrayOf(0x00, 0x01, 0x00, 0x00, 0x00, 0x0A) + ByteArray(64) { seed.toByte() }

    private class CountingInputStream(delegate: InputStream) : FilterInputStream(delegate) {
        var bytesRead: Long = 0L
            private set

        override fun read(): Int {
            val value = super.read()
            if (value >= 0) bytesRead++
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = super.read(b, off, len)
            if (count > 0) bytesRead += count
            return count
        }
    }
}
