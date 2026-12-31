package app.bookera.data.debug

import app.bookera.data.diagnostics.RingBufferLogger
import java.io.ByteArrayInputStream
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DebugToolsTest {

    @Test
    fun `ring buffer logger retains only last 200 lines`() {
        val logger = RingBufferLogger(capacity = 200)
        for (i in 1..250) {
            logger.i("TestTag", "Message #$i")
        }
        val lines = logger.lastLines(200)
        assertEquals(200, lines.size)
        assertTrue(lines.first().contains("Message #51"))
        assertTrue(lines.last().contains("Message #250"))
    }

    @Test
    fun `sample generator creates all 10 valid test fixtures`() {
        val generated = SampleDocumentGenerator.generateAll().associateBy { it.fileName }
        assertEquals(10, generated.size)

        val english = generated.getValue("english.txt").bytes
        assertTrue("english.txt should be ~300 KB", english.size >= 300_000)
        assertTrue(String(english, Charsets.UTF_8).contains("Chapter 1:"))

        val duplicate = generated.getValue("duplicate-of-english.txt").bytes
        assertArrayEquals(english, duplicate)

        val arabic = generated.getValue("arabic.txt").bytes
        assertTrue("arabic.txt should be ~100 KB", arabic.size >= 100_000)
        val arabicStr = String(arabic, Charsets.UTF_8)
        assertTrue(arabicStr.contains("\u064E") || arabicStr.contains("\u0651"))

        val win1256 = generated.getValue("arabic-windows1256.txt").bytes
        val decodedWin1256 = String(win1256, Charset.forName("windows-1256"))
        assertTrue(decodedWin1256.contains("Windows-1256"))
        assertFalse(String(win1256, Charsets.UTF_8).contains("مقدمة"))

        val fb2 = String(generated.getValue("sample.fb2").bytes, Charsets.UTF_8)
        assertTrue(fb2.contains("<FictionBook"))
        assertTrue(fb2.contains("<body name=\"notes\">"))
        assertTrue(fb2.contains("<binary id=\"cover.png\""))
        assertTrue(fb2.contains("الفصل الثاني"))

        val docxEntries = readZipEntries(generated.getValue("sample.docx").bytes)
        assertTrue(docxEntries.containsKey("word/document.xml"))
        assertTrue(docxEntries.containsKey("word/styles.xml"))
        assertTrue(docxEntries.containsKey("word/footnotes.xml"))
        assertTrue(docxEntries.containsKey("word/media/image1.png"))
        val docxXml = String(docxEntries.getValue("word/document.xml").second, Charsets.UTF_8)
        assertTrue(docxXml.contains("Heading1"))
        assertTrue(docxXml.contains("Heading2"))
        assertTrue(docxXml.contains("<w:tbl>"))
        assertTrue(docxXml.contains("footnoteReference"))

        val epubEntries = readZipEntries(generated.getValue("sample.epub").bytes)
        val firstEntry = epubEntries.entries.first()
        assertEquals("mimetype", firstEntry.key)
        assertEquals(ZipEntry.STORED, firstEntry.value.first)
        assertEquals("application/epub+zip", String(firstEntry.value.second, Charsets.US_ASCII))
        assertTrue(epubEntries.containsKey("META-INF/container.xml"))
        assertTrue(epubEntries.containsKey("OEBPS/content.opf"))
        assertTrue(epubEntries.containsKey("OEBPS/nav.xhtml"))
        assertTrue(epubEntries.containsKey("OEBPS/images/cover.png"))
        assertTrue(epubEntries.containsKey("OEBPS/chapter1.xhtml"))
        assertTrue(epubEntries.containsKey("OEBPS/chapter2.xhtml"))
        assertTrue(epubEntries.containsKey("OEBPS/chapter3.xhtml"))
        assertTrue(String(epubEntries.getValue("OEBPS/chapter3.xhtml").second, Charsets.UTF_8).contains("<table>"))

        val arabicEpubEntries = readZipEntries(generated.getValue("arabic.epub").bytes)
        assertTrue(arabicEpubEntries.containsKey("OEBPS/chapter1.xhtml"))
        assertTrue(arabicEpubEntries.containsKey("OEBPS/chapter2.xhtml"))
        assertTrue(String(arabicEpubEntries.getValue("OEBPS/content.opf").second, Charsets.UTF_8).contains("<dc:language>ar</dc:language>"))
        assertTrue(String(arabicEpubEntries.getValue("OEBPS/content.opf").second, Charsets.UTF_8).contains("page-progression-direction=\"rtl\""))
        assertTrue(String(arabicEpubEntries.getValue("OEBPS/chapter2.xhtml").second, Charsets.UTF_8).contains("<table>"))

        val cbzEntries = readZipEntries(generated.getValue("sample.cbz").bytes)
        assertEquals((1..12).map { "$it.png" }, cbzEntries.keys.toList())
        val pngHeader = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        cbzEntries.values.forEach { (_, bytes) ->
            assertArrayEquals(pngHeader, bytes.copyOfRange(0, 4))
        }

        val pdfBytes = generated.getValue("sample.pdf").bytes
        assertTrue(pdfBytes.size > 100)
        assertEquals("%PDF-", String(pdfBytes, 0, 5, Charsets.US_ASCII))
        assertTrue(String(pdfBytes, Charsets.US_ASCII).contains("/Count 5"))
    }

    private fun readZipEntries(zipBytes: ByteArray): LinkedHashMap<String, Pair<Int, ByteArray>> {
        val entries = linkedMapOf<String, Pair<Int, ByteArray>>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entries[entry.name] = entry.method to zis.readBytes()
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return entries
    }
}
