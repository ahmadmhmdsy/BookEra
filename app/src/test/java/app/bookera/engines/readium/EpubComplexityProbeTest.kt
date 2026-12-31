package app.bookera.engines.readium

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.BookSource
import app.bookera.data.debug.SampleDocumentGenerator
import app.bookera.domain.reader.EpubProbeOutcome
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
class EpubComplexityProbeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun `sample EPUB with a table is complex because of the table`() = runTest {
        val file = File(tempFolder.newFolder(), "sample.epub").apply {
            writeBytes(SampleDocumentGenerator.generateEpubBytes())
        }
        val outcome = EpubComplexityProbe(context).probe(source(file))
        assertTrue("Expected Complex but was $outcome", outcome is EpubProbeOutcome.Complex)
        assertTrue((outcome as EpubProbeOutcome.Complex).reason.contains("table"))
    }

    @Test
    fun `Arabic RTL EPUB with a table is complex`() = runTest {
        val file = File(tempFolder.newFolder(), "arabic.epub").apply {
            writeBytes(SampleDocumentGenerator.generateArabicEpubBytes())
        }
        val outcome = EpubComplexityProbe(context).probe(source(file))
        assertEquals(EpubProbeOutcome.Complex("table"), outcome)
    }

    @Test
    fun `simple EPUB with paragraphs only is simple`() = runTest {
        val file = epubFile("simple.epub", body = "<p>Hello world.</p>")
        assertEquals(EpubProbeOutcome.Simple, EpubComplexityProbe(context).probe(source(file)))
    }

    @Test
    fun `SVG, MathML, script and media content route to Readium`() = runTest {
        val cases = mapOf(
            "<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>" to "svg",
            "<math xmlns=\"http://www.w3.org/1998/Math/MathML\"></math>" to "mathml",
            "<script>alert(1)</script>" to "script",
            "<video src=\"clip.mp4\"></video>" to "media",
            "<iframe src=\"x.xhtml\"></iframe>" to "iframe"
        )
        for ((body, expected) in cases) {
            val file = epubFile("case-$expected.epub", body = body)
            val outcome = EpubComplexityProbe(context).probe(source(file))
            assertTrue("Expected Complex($expected) but was $outcome", outcome is EpubProbeOutcome.Complex)
            assertEquals(expected, (outcome as EpubProbeOutcome.Complex).reason)
        }
    }

    @Test
    fun `fixed layout metadata is detected before content scanning`() = runTest {
        val file = epubFile(
            "fixed.epub",
            body = "<p>Fixed</p>",
            extraMetadata = "<meta property=\"rendition:layout\">pre-paginated</meta>"
        )
        val outcome = EpubComplexityProbe(context).probe(source(file))
        assertEquals(EpubProbeOutcome.Complex("fixed-layout"), outcome)
    }

    @Test
    fun `CSS flex and absolute positioning route to Readium`() = runTest {
        val flex = epubFile("flex.epub", body = "<p>Flex</p>", css = "div { display: flex; }")
        assertEquals(EpubProbeOutcome.Complex("css:flex-grid"), EpubComplexityProbe(context).probe(source(flex)))

        val positioned = epubFile("abs.epub", body = "<p>Abs</p>", css = ".x { position: absolute; }")
        assertEquals(EpubProbeOutcome.Complex("css:position"), EpubComplexityProbe(context).probe(source(positioned)))
    }

    @Test
    fun `missing container xml falls back to an OPF entry`() = runTest {
        val file = epubFile("no-container.epub", body = "<p>No container</p>", includeContainer = false)
        assertEquals(EpubProbeOutcome.Simple, EpubComplexityProbe(context).probe(source(file)))
    }

    @Test
    fun `non zip source fails the probe`() = runTest {
        val file = File(tempFolder.newFolder(), "broken.epub").apply { writeText("not a zip") }
        assertTrue(EpubComplexityProbe(context).probe(source(file)) is EpubProbeOutcome.Failed)
    }

    private fun source(file: File): BookSource = BookSource(
        uri = file.toURI().toString(),
        fileHash = "hash_${file.name}",
        format = BookFormat.EPUB,
        displayName = file.name
    )

    private fun epubFile(
        name: String,
        body: String,
        css: String = "body { margin: 0; }",
        includeContainer: Boolean = true,
        extraMetadata: String = ""
    ): File {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.write("mimetype", "application/epub+zip")
            if (includeContainer) {
                zip.write(
                    "META-INF/container.xml",
                    """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>"""
                )
            }
            zip.write(
                "OEBPS/content.opf",
                """<?xml version="1.0" encoding="UTF-8"?>
                <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                    <dc:identifier id="id">urn:test</dc:identifier>
                    <dc:title>Test</dc:title>
                    <dc:language>en</dc:language>
                    $extraMetadata
                  </metadata>
                  <manifest>
                    <item id="ch1" href="chapter1.xhtml" media-type="application/xhtml+xml"/>
                    <item id="css" href="styles.css" media-type="text/css"/>
                  </manifest>
                  <spine><itemref idref="ch1"/></spine>
                </package>""".trimIndent()
            )
            zip.write(
                "OEBPS/chapter1.xhtml",
                """<?xml version="1.0" encoding="UTF-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>T</title><link rel="stylesheet" href="styles.css"/></head><body>$body</body></html>"""
            )
            zip.write("OEBPS/styles.css", css)
        }
        return File(tempFolder.newFolder(), name).apply { writeBytes(out.toByteArray()) }
    }

    private fun ZipOutputStream.write(name: String, text: String) {
        putNextEntry(ZipEntry(name))
        write(text.toByteArray(Charsets.UTF_8))
        closeEntry()
    }
}
