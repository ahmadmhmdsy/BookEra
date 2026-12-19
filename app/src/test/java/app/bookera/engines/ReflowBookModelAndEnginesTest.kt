package app.bookera.engines

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.BookSource
import app.bookera.data.debug.SampleDocumentGenerator
import app.bookera.domain.reader.ReflowableBookProvider
import app.bookera.engines.docx.DocxDocumentEngine
import app.bookera.engines.epub.EpubDocumentEngine
import app.bookera.engines.fb2.Fb2DocumentEngine
import app.bookera.engines.model.BookBlock
import app.bookera.engines.text.TxtDocumentEngine
import java.io.File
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
class ReflowBookModelAndEnginesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun `txt engine splits by English and Arabic chapter headings, blank-line runs, and 50KB paragraph fallback`() = runTest {
        val engine = TxtDocumentEngine(context)

        // 1. English chapter headings
        val enChaptersText = buildString {
            append("Chapter 1: Morning\n\nFirst paragraph in chapter one.\n\nSecond paragraph.\n\n")
            append("Chapter 2: Evening\n\nFirst paragraph in chapter two.\n\n")
            append("---\n\nClosing note.")
        }
        val enFile = File(tempFolder.newFolder(), "en_chapters.txt").apply {
            writeText(enChaptersText, Charsets.UTF_8)
        }
        engine.open(fileSource(enFile)).use { doc ->
            val provider = doc as ReflowableBookProvider
            assertEquals(2, doc.units)
            val u0 = provider.unitDocument(0)
            val u1 = provider.unitDocument(1)
            assertEquals("Chapter 1: Morning", u0.title)
            assertTrue(u0.blocks.first() is BookBlock.Heading)
            assertEquals("Chapter 2: Evening", u1.title)
            assertTrue(u1.blocks.any { it is BookBlock.Separator })
        }

        // 2. Arabic ordinal chapter headings ("الفصل الأول", "الفصل الثاني")
        val arChaptersText = buildString {
            append("الفصل الأول\n\nهذا نص الفقرة الأولى في الفصل الأول.\n\n")
            append("الفصل الثاني\n\nهذا نص الفقرة الثانية في الفصل الثاني.")
        }
        val arFile = File(tempFolder.newFolder(), "ar_chapters.txt").apply {
            writeText(arChaptersText, Charsets.UTF_8)
        }
        engine.open(fileSource(arFile)).use { doc ->
            val provider = doc as ReflowableBookProvider
            assertEquals(2, doc.units)
            assertEquals("الفصل الأول", provider.unitDocument(0).title)
            assertEquals("الفصل الثاني", provider.unitDocument(1).title)
            assertEquals("ar", provider.bookDocument.language)
        }

        // 3. Blank-line runs (3+ newlines separating sections)
        val blankRunText = "Section Alpha\nFirst thought.\n\n\n\nSection Beta\nSecond thought."
        val blankFile = File(tempFolder.newFolder(), "blank_runs.txt").apply {
            writeText(blankRunText, Charsets.UTF_8)
        }
        engine.open(fileSource(blankFile)).use { doc ->
            assertEquals(2, doc.units)
            assertTrue(doc.unitText(0).contains("Section Alpha"))
            assertTrue(doc.unitText(1).contains("Section Beta"))
        }

        // 4. Fallback 50 KB splitting at paragraph boundaries
        val para = "This is a steady paragraph of plain prose designed to test fifty kilobyte unit splitting without headings. ".repeat(4).trim()
        val bigText = (1..260).joinToString("\n\n") { "Paragraph $it: $para" }
        val bigBytes = bigText.toByteArray(Charsets.UTF_8)
        assertTrue("Fixture should exceed 50 KB", bigBytes.size > TxtDocumentEngine.MAX_UNIT_BYTES * 2)

        val bigFile = File(tempFolder.newFolder(), "big_plain.txt").apply {
            writeBytes(bigBytes)
        }
        engine.open(fileSource(bigFile)).use { doc ->
            val provider = doc as ReflowableBookProvider
            assertTrue("Expected at least 3 units for >110 KB file, got ${doc.units}", doc.units >= 3)
            for (i in 0 until doc.units) {
                val unitBytes = provider.unitDocument(i).toPlainText().toByteArray(Charsets.UTF_8).size
                assertTrue("Unit $i size $unitBytes should be <= 50 KB", unitBytes <= TxtDocumentEngine.MAX_UNIT_BYTES)
            }
        }
    }

    @Test
    fun `epub fb2 and docx engines produce BookDocument with rich blocks and spans`() = runTest {
        val dir = tempFolder.newFolder("rich_engines")

        // EPUB
        val epubFile = File(dir, "sample.epub").apply {
            writeBytes(SampleDocumentGenerator.generateEpubBytes())
        }
        EpubDocumentEngine(context).open(fileSource(epubFile, BookFormat.EPUB)).use { doc ->
            val provider = doc as ReflowableBookProvider
            val coverUnit = provider.unitDocument(0)
            assertTrue(coverUnit.blocks.any { it is BookBlock.Image && it.bytes != null })
            val ch1 = provider.unitDocument(1)
            assertTrue(ch1.blocks.any { it is BookBlock.Heading })
            assertTrue(ch1.blocks.any { it is BookBlock.Paragraph })
            val ch2 = provider.unitDocument(2)
            assertEquals("ar", ch2.language)
        }

        // FB2
        val fb2File = File(dir, "sample.fb2").apply {
            writeBytes(SampleDocumentGenerator.generateFb2Bytes())
        }
        Fb2DocumentEngine(context).open(fileSource(fb2File, BookFormat.FB2)).use { doc ->
            val provider = doc as ReflowableBookProvider
            val sec0 = provider.unitDocument(0)
            assertTrue(sec0.blocks.any { it is BookBlock.Heading })
            assertTrue(sec0.blocks.any { it is BookBlock.Footnote && it.id == "note1" })
            val hasFootnoteRef = sec0.blocks.filterIsInstance<BookBlock.Paragraph>()
                .flatMap { it.spans }
                .any { it.footnoteRefId == "note1" }
            assertTrue(hasFootnoteRef)
        }

        // DOCX
        val docxFile = File(dir, "sample.docx").apply {
            writeBytes(SampleDocumentGenerator.generateDocxBytes())
        }
        DocxDocumentEngine(context).open(fileSource(docxFile, BookFormat.DOCX)).use { doc ->
            val provider = doc as ReflowableBookProvider
            val unit0 = provider.unitDocument(0)
            assertTrue(unit0.blocks.any { it is BookBlock.Heading })
            assertTrue(unit0.blocks.any { it is BookBlock.Table && it.rows.size >= 2 })
            assertTrue(unit0.blocks.any { it is BookBlock.Image && it.bytes != null })
            assertTrue(unit0.blocks.any { it is BookBlock.Footnote && it.id == "1" })
            val spans = unit0.blocks.filterIsInstance<BookBlock.Paragraph>().flatMap { it.spans }
            assertTrue(spans.any { it.bold })
            assertTrue(spans.any { it.italic })
            assertTrue(spans.any { it.footnoteRefId == "1" })
        }
    }

    @Test
    fun `fb2 engine parses nested section TOC, epigraphs, poems, binary images, notes body, and anchor links`() = runTest {
        val pngBase64 = android.util.Base64.encodeToString(
            createTinyPngBytes(),
            android.util.Base64.NO_WRAP
        )
        val fb2Xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0" xmlns:l="http://www.w3.org/1999/xlink">
              <description>
                <title-info>
                  <book-title>Nested Poems &amp; Notes</book-title>
                  <author><first-name>Ada</first-name><last-name>Lovelace</last-name></author>
                  <lang>en</lang>
                </title-info>
              </description>
              <body>
                <section id="sec1">
                  <title><p>Part I</p></title>
                  <epigraph>
                    <p>To read is to voyage.</p>
                    <text-author>Traveler</text-author>
                  </epigraph>
                  <p>Opening prose with <emphasis>emphasis</emphasis>, <strong>strong</strong>, and note<a l:href="#n1" type="note">[1]</a> plus internal <a l:href="#sec1_1">sublink</a>.</p>
                  <poem>
                    <title><p>Morning Verse</p></title>
                    <stanza>
                      <v>First bright line</v>
                      <v>Second quiet line</v>
                    </stanza>
                  </poem>
                  <p><image l:href="#cover.png" alt="Sample pic"/></p>
                  <section id="sec1_1">
                    <title><p>Section 1.1</p></title>
                    <p>Deeper text inside subsection.</p>
                    <section id="sec1_1_1">
                      <title><p>Subsection 1.1.1</p></title>
                      <p>Level three content.</p>
                    </section>
                  </section>
                </section>
              </body>
              <body name="notes">
                <section id="n1">
                  <title><p>1</p></title>
                  <p>Detailed explanatory footnote.</p>
                </section>
              </body>
              <binary id="cover.png" content-type="image/png">$pngBase64</binary>
            </FictionBook>
        """.trimIndent()

        val fb2File = File(tempFolder.newFolder(), "nested.fb2").apply {
            writeText(fb2Xml, Charsets.UTF_8)
        }

        Fb2DocumentEngine(context).open(fileSource(fb2File, BookFormat.FB2)).use { doc ->
            val provider = doc as ReflowableBookProvider
            val anchorProvider = doc as app.bookera.domain.reader.ReflowAnchorProvider

            // Nested TOC entries with levels 0, 1, 2 and increasing charOffset
            val partEntry = doc.toc.first { it.title == "Part I" }
            val subEntry = doc.toc.first { it.title == "Section 1.1" }
            val subSubEntry = doc.toc.first { it.title == "Subsection 1.1.1" }
            assertEquals(0, partEntry.level)
            assertEquals(1, subEntry.level)
            assertEquals(2, subSubEntry.level)
            assertTrue((subEntry.locator.charOffset ?: 0) > 0)
            assertTrue((subSubEntry.locator.charOffset ?: 0) > (subEntry.locator.charOffset ?: 0))

            // Verify blocks inside main unit + notes unit
            val unit0 = provider.unitDocument(0)
            val paragraphs = unit0.blocks.filterIsInstance<BookBlock.Paragraph>()
            val epigraph = paragraphs.first { it.spans.any { s -> s.text.contains("To read is to voyage.") } }
            assertEquals(app.bookera.engines.model.BlockAlignment.END, epigraph.alignment)
            assertTrue(epigraph.spans.all { it.italic })

            val poemStanza = paragraphs.first { it.spans.any { s -> s.text.contains("First bright line") } }
            val verseJoined = poemStanza.spans.joinToString("") { it.text }
            assertTrue(verseJoined.contains("First bright line\nSecond quiet line"))

            val allSpans = paragraphs.flatMap { it.spans }
            assertTrue(allSpans.any { it.italic && it.text == "emphasis" })
            assertTrue(allSpans.any { it.bold && it.text == "strong" })
            assertTrue(allSpans.any { it.footnoteRefId == "n1" })
            assertTrue(allSpans.any { it.linkTarget == "#sec1_1" })

            assertTrue(unit0.blocks.any { it is BookBlock.Image && it.bytes != null && it.alt == "Sample pic" })

            // Footnotes unit from <body name="notes">
            val allFootnotes = (0 until doc.units).flatMap { provider.unitDocument(it).blocks }
                .filterIsInstance<BookBlock.Footnote>()
            val note1 = allFootnotes.firstOrNull { it.id == "n1" }
            assertTrue(note1 != null)
            assertTrue(note1!!.blocks.any { app.bookera.engines.model.BookModelText.blockToPlainText(it).contains("Detailed explanatory footnote.") })

            // Anchor resolution for #sec1_1 and #n1
            val resolvedSub = anchorProvider.resolveAnchor("#sec1_1")
            assertEquals(0, resolvedSub?.unitIndex)
            assertTrue((resolvedSub?.charOffset ?: 0) > 0)
            assertTrue(anchorProvider.resolveAnchor("#n1") != null)
        }
    }

    @Test
    fun `docx engine parses styles Heading1-6 and outlineLvl into TOC, bidi RTL, underline, tables, images, footnotes, and 50KB splits`() = runTest {
        val pngBytes = createTinyPngBytes()
        val relsXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rIdImg1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/img1.png"/>
              <Relationship Id="rIdFn" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footnotes" Target="footnotes.xml"/>
            </Relationships>
        """.trimIndent()
        val stylesXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:style w:type="paragraph" w:styleId="CustomTitle">
                <w:name w:val="heading 1"/>
                <w:pPr><w:outlineLvl w:val="0"/></w:pPr>
              </w:style>
              <w:style w:type="paragraph" w:styleId="CustomSub">
                <w:basedOn w:val="Normal"/>
                <w:pPr><w:outlineLvl w:val="2"/></w:pPr>
              </w:style>
            </w:styles>
        """.trimIndent()
        val footnotesXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:footnotes xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:footnote w:type="separator" w:id="0"><w:p/></w:footnote>
              <w:footnote w:id="5"><w:p><w:r><w:t>Custom DOCX footnote five.</w:t></w:r></w:p></w:footnote>
            </w:footnotes>
        """.trimIndent()
        val documentXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"
                        xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
                        xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
                        xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture">
              <w:body>
                <w:p><w:pPr><w:pStyle w:val="CustomTitle"/></w:pPr><w:r><w:t>Unit One</w:t></w:r></w:p>
                <w:p>
                  <w:r><w:rPr><w:b/><w:i/><w:u w:val="single"/></w:rPr><w:t>Styled</w:t></w:r>
                  <w:r><w:footnoteReference w:id="5"/></w:r>
                </w:p>
                <w:p><w:pPr><w:bidi/></w:pPr><w:r><w:t>فقرة عربية</w:t></w:r></w:p>
                <w:p><w:pPr><w:pStyle w:val="CustomSub"/></w:pPr><w:r><w:t>Outline Level 3 Heading</w:t></w:r></w:p>
                <w:p><w:pPr><w:outlineLvl w:val="3"/></w:pPr><w:r><w:t>Direct Outline Level 4</w:t></w:r></w:p>
                <w:p><w:r><w:drawing><wp:inline><wp:docPr id="1" name="Diagram"/><a:graphic><a:graphicData><pic:pic><pic:blipFill><a:blip r:embed="rIdImg1"/></pic:blipFill></pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>
                <w:tbl><w:tr><w:tc><w:p><w:r><w:t>A1</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>B1</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
                <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Unit Two</w:t></w:r></w:p>
                <w:p><w:r><w:t>Second unit body text.</w:t></w:r></w:p>
              </w:body>
            </w:document>
        """.trimIndent()

        val docxFile = File(tempFolder.newFolder(), "rich_headings.docx").apply {
            writeBytes(
                buildZipBytes(
                    mapOf(
                        "word/document.xml" to documentXml.toByteArray(Charsets.UTF_8),
                        "word/_rels/document.xml.rels" to relsXml.toByteArray(Charsets.UTF_8),
                        "word/styles.xml" to stylesXml.toByteArray(Charsets.UTF_8),
                        "word/footnotes.xml" to footnotesXml.toByteArray(Charsets.UTF_8),
                        "word/media/img1.png" to pngBytes
                    )
                )
            )
        }

        DocxDocumentEngine(context).open(fileSource(docxFile, BookFormat.DOCX)).use { doc ->
            val provider = doc as ReflowableBookProvider
            assertEquals(2, doc.units)

            // TOC built from Heading1, styles.xml outlineLvl, and direct outlineLvl without a Word TOC
            assertEquals(4, doc.toc.size)
            assertEquals("Unit One", doc.toc[0].title)
            assertEquals(0, doc.toc[0].level)
            assertEquals("Outline Level 3 Heading", doc.toc[1].title)
            assertEquals(2, doc.toc[1].level)
            assertEquals("Direct Outline Level 4", doc.toc[2].title)
            assertEquals(3, doc.toc[2].level)
            assertEquals("Unit Two", doc.toc[3].title)
            assertEquals(0, doc.toc[3].level)

            val u0 = provider.unitDocument(0)
            val paragraphs = u0.blocks.filterIsInstance<BookBlock.Paragraph>()
            val styledSpan = paragraphs.flatMap { it.spans }.first { it.text == "Styled" }
            assertTrue(styledSpan.bold)
            assertTrue(styledSpan.italic)
            assertTrue(styledSpan.underline)
            assertTrue(paragraphs.flatMap { it.spans }.any { it.footnoteRefId == "5" })

            val rtlPara = paragraphs.first { it.spans.any { s -> s.text.contains("فقرة عربية") } }
            assertEquals(app.bookera.engines.model.BlockDirection.RTL, rtlPara.dir)

            assertTrue(u0.blocks.any { it is BookBlock.Image && it.bytes != null && it.alt == "Diagram" })
            assertTrue(u0.blocks.any { it is BookBlock.Table && it.rows.first().cells.size == 2 })
            assertTrue(u0.blocks.any { it is BookBlock.Footnote && it.id == "5" })
        }

        // Verify 50 KB splitting when DOCX has no Heading 1
        val longParaText = "Steady paragraph without heading one for fifty kilobyte DOCX splitting verification. ".repeat(5)
        val noHeadingDocXml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>""")
            for (i in 1..280) {
                append("<w:p><w:r><w:t>Para $i: $longParaText</w:t></w:r></w:p>")
            }
            append("</w:body></w:document>")
        }
        val bigDocxFile = File(tempFolder.newFolder(), "no_headings_big.docx").apply {
            writeBytes(buildZipBytes(mapOf("word/document.xml" to noHeadingDocXml.toByteArray(Charsets.UTF_8))))
        }
        DocxDocumentEngine(context).open(fileSource(bigDocxFile, BookFormat.DOCX)).use { doc ->
            assertTrue("Expected >= 3 units for >110KB DOCX without Heading 1, got ${doc.units}", doc.units >= 3)
            assertEquals(doc.units, doc.toc.size)
        }
    }

    private fun buildZipBytes(entries: Map<String, ByteArray>): ByteArray {
        val baos = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(baos).use { zos ->
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(java.util.zip.ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    private fun createTinyPngBytes(): ByteArray {
        val bmp = android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888)
        bmp.eraseColor(android.graphics.Color.BLUE)
        return java.io.ByteArrayOutputStream().use { out ->
            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            bmp.recycle()
            out.toByteArray()
        }
    }

    private fun fileSource(file: File, format: BookFormat = BookFormat.TXT): BookSource = BookSource(
        uri = file.toURI().toString(),
        fileHash = "hash_${file.name}",
        format = format,
        displayName = file.name
    )
}
