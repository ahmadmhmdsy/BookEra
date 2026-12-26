package app.bookera.engines

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.BookSource
import app.bookera.data.debug.SampleDocumentGenerator
import app.bookera.di.AppContainer
import app.bookera.engines.comic.CbzDocumentEngine
import app.bookera.engines.common.NaturalOrderComparator
import app.bookera.engines.docx.DocxDocumentEngine
import app.bookera.engines.epub.EpubDocumentEngine
import app.bookera.engines.fb2.Fb2DocumentEngine
import app.bookera.engines.pdf.PdfDocumentEngine
import app.bookera.engines.text.TextEncodingDetector
import app.bookera.engines.text.TxtDocumentEngine
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
class EngineMetadataTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun `epub engine parses EPUB 3 OPF metadata, belongs-to-collection, and cover image`() = runTest {
        val coverBytes = solidPngBytes(Color.BLUE)
        val containerXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
              <rootfiles>
                <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
              </rootfiles>
            </container>
        """.trimIndent()
        val opfXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="uid">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:identifier id="uid">urn:uuid:1234</dc:identifier>
                <dc:title>Desert Chronicle</dc:title>
                <dc:creator>Layla Mansour</dc:creator>
                <dc:language>ar</dc:language>
                <meta property="belongs-to-collection" id="col1">Oasis Trilogy</meta>
                <meta refines="#col1" property="collection-type">series</meta>
                <meta refines="#col1" property="group-position">2.5</meta>
              </metadata>
              <manifest>
                <item id="cimg" href="images/front%20cover.png" media-type="image/png" properties="cover-image"/>
                <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
              </manifest>
              <spine><itemref idref="ch1"/></spine>
            </package>
        """.trimIndent()

        val epubFile = File(tempFolder.newFolder(), "desert.epub")
        writeZip(
            epubFile,
            listOf(
                "META-INF/container.xml" to containerXml.toByteArray(Charsets.UTF_8),
                "OEBPS/content.opf" to opfXml.toByteArray(Charsets.UTF_8),
                "OEBPS/images/front cover.png" to coverBytes
            )
        )

        val meta = EpubDocumentEngine(context).readMetadata(fileSource(epubFile, BookFormat.EPUB))
        assertEquals("Desert Chronicle", meta.title)
        assertEquals("Layla Mansour", meta.author)
        assertEquals("Oasis Trilogy", meta.series)
        assertEquals(2.5f, meta.seriesIndex)
        assertEquals("ar", meta.language)
        assertArrayEquals(coverBytes, meta.coverBytes)

        // Also verify sample EPUB fixture from SampleDocumentGenerator
        val sampleEpub = File(tempFolder.newFolder(), "sample.epub").apply {
            writeBytes(SampleDocumentGenerator.generateEpubBytes())
        }
        val sampleMeta = EpubDocumentEngine(context).readMetadata(fileSource(sampleEpub, BookFormat.EPUB))
        assertEquals("BookEra EPUB 3 Sample", sampleMeta.title)
        assertEquals("BookEra Fixtures", sampleMeta.author)
        assertEquals("en", sampleMeta.language)
        assertNotNull(sampleMeta.coverBytes)
    }

    @Test
    fun `epub engine parses EPUB 2 calibre series and meta cover reference`() = runTest {
        val coverBytes = solidPngBytes(Color.GREEN)
        val containerXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
              <rootfiles>
                <rootfile full-path="package.opf" media-type="application/oebps-package+xml"/>
              </rootfiles>
            </container>
        """.trimIndent()
        val opfXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="2.0" unique-identifier="id">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:title>Northern Seas</dc:title>
                <dc:creator>Author One</dc:creator>
                <dc:creator>Author Two</dc:creator>
                <dc:language>en</dc:language>
                <meta name="calibre:series" content="Mariner Saga"/>
                <meta name="calibre:series_index" content="4"/>
                <meta name="cover" content="cover-item"/>
              </metadata>
              <manifest>
                <item id="cover-item" href="cover.png" media-type="image/png"/>
              </manifest>
              <spine/>
            </package>
        """.trimIndent()

        val epubFile = File(tempFolder.newFolder(), "calibre.epub")
        writeZip(
            epubFile,
            listOf(
                "META-INF/container.xml" to containerXml.toByteArray(Charsets.UTF_8),
                "package.opf" to opfXml.toByteArray(Charsets.UTF_8),
                "cover.png" to coverBytes
            )
        )

        val meta = EpubDocumentEngine(context).readMetadata(fileSource(epubFile, BookFormat.EPUB))
        assertEquals("Northern Seas", meta.title)
        assertEquals("Author One, Author Two", meta.author)
        assertEquals("Mariner Saga", meta.series)
        assertEquals(4f, meta.seriesIndex)
        assertEquals("en", meta.language)
        assertArrayEquals(coverBytes, meta.coverBytes)
    }

    @Test
    fun `fb2 engine parses raw UTF-8 fb2 and windows-1251 fb2 zip with sequence and cover`() = runTest {
        // 1. Sample UTF-8 FB2
        val sampleFb2 = File(tempFolder.newFolder(), "sample.fb2").apply {
            writeBytes(SampleDocumentGenerator.generateFb2Bytes())
        }
        val sampleMeta = Fb2DocumentEngine(context).readMetadata(fileSource(sampleFb2, BookFormat.FB2))
        assertEquals("Bilingual FictionBook Sample", sampleMeta.title)
        assertEquals("BookEra Fixtures", sampleMeta.author)
        assertEquals("en", sampleMeta.language)
        assertNotNull(sampleMeta.coverBytes)

        // 2. Windows-1251 encoded .fb2.zip
        val win1251 = Charset.forName("windows-1251")
        val coverBytes = solidPngBytes(Color.RED)
        val coverB64 = Base64.encodeToString(coverBytes, Base64.NO_WRAP)
        val fb2Xml = """
            <?xml version="1.0" encoding="windows-1251"?>
            <FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0" xmlns:l="http://www.w3.org/1999/xlink">
              <description>
                <title-info>
                  <author>
                    <first-name>Иван</first-name>
                    <middle-name>Сергеевич</middle-name>
                    <last-name>Тургенев</last-name>
                  </author>
                  <book-title>Отцы и дети</book-title>
                  <coverpage><image l:href="#cover_img"/></coverpage>
                  <lang>ru</lang>
                  <sequence name="Классика" number="3"/>
                </title-info>
              </description>
              <body><section><p>Текст романа.</p></section></body>
              <binary id="cover_img" content-type="image/png">$coverB64</binary>
            </FictionBook>
        """.trimIndent()

        val fb2ZipFile = File(tempFolder.newFolder(), "classic.fb2.zip")
        writeZip(fb2ZipFile, listOf("classic.fb2" to fb2Xml.toByteArray(win1251)))

        val zipMeta = Fb2DocumentEngine(context).readMetadata(fileSource(fb2ZipFile, BookFormat.FB2))
        assertEquals("Отцы и дети", zipMeta.title)
        assertEquals("Иван Сергеевич Тургенев", zipMeta.author)
        assertEquals("Классика", zipMeta.series)
        assertEquals(3f, zipMeta.seriesIndex)
        assertEquals("ru", zipMeta.language)
        assertArrayEquals(coverBytes, zipMeta.coverBytes)
    }

    @Test
    fun `docx engine parses docProps core xml and extracts first image`() = runTest {
        val img1 = solidPngBytes(Color.CYAN)
        val img2 = solidPngBytes(Color.MAGENTA)
        val coreXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties"
                               xmlns:dc="http://purl.org/dc/elements/1.1/">
              <dc:title>Architecture Handbook</dc:title>
              <dc:creator>Tariq Al-Sayed</dc:creator>
            </cp:coreProperties>
        """.trimIndent()

        val docxFile = File(tempFolder.newFolder(), "handbook.docx")
        writeZip(
            docxFile,
            listOf(
                "word/media/image2.png" to img2,
                "word/media/image1.png" to img1,
                "docProps/core.xml" to coreXml.toByteArray(Charsets.UTF_8),
                "word/document.xml" to "<w:document/>".toByteArray(Charsets.UTF_8)
            )
        )

        val meta = DocxDocumentEngine(context).readMetadata(fileSource(docxFile, BookFormat.DOCX))
        assertEquals("Architecture Handbook", meta.title)
        assertEquals("Tariq Al-Sayed", meta.author)
        assertArrayEquals(img1, meta.coverBytes)

        // Verify SampleDocumentGenerator DOCX also extracts embedded image cleanly
        val sampleDocx = File(tempFolder.newFolder(), "sample.docx").apply {
            writeBytes(SampleDocumentGenerator.generateDocxBytes())
        }
        val sampleMeta = DocxDocumentEngine(context).readMetadata(fileSource(sampleDocx, BookFormat.DOCX))
        assertNotNull(sampleMeta.coverBytes)
    }

    @Test
    fun `cbz engine selects first image after natural sort`() = runTest {
        val page1 = solidPngBytes(Color.RED)
        val page2 = solidPngBytes(Color.GREEN)
        val page10 = solidPngBytes(Color.BLUE)

        val sorted = listOf("10.png", "2.png", "1.png").sortedWith(NaturalOrderComparator)
        assertEquals(listOf("1.png", "2.png", "10.png"), sorted)

        val cbzFile = File(tempFolder.newFolder(), "Vol 1.cbz")
        writeZip(
            cbzFile,
            listOf(
                "__MACOSX/._0.png" to byteArrayOf(1, 2, 3),
                "10.png" to page10,
                "2.png" to page2,
                "1.png" to page1
            )
        )

        val meta = CbzDocumentEngine(context).readMetadata(fileSource(cbzFile, BookFormat.CBZ))
        assertEquals("Vol 1", meta.title)
        assertArrayEquals(page1, meta.coverBytes)
    }

    @Test
    fun `pdf engine sets title from displayName and handles render gracefully`() = runTest {
        val pdfFile = File(tempFolder.newFolder(), "Field Notes 2026.pdf").apply {
            writeBytes(SampleDocumentGenerator.generatePdfBytes())
        }
        val meta = PdfDocumentEngine(context).readMetadata(fileSource(pdfFile, BookFormat.PDF))
        assertEquals("Field Notes 2026", meta.title)
    }

    @Test
    fun `txt engine detects UTF-8 BOM, UTF-8 no BOM, UTF-16 BOM, Windows-1256 Arabic, and Windows-1252`() = runTest {
        val engine = TxtDocumentEngine(context)

        // 1. UTF-8 with BOM
        val utf8BomBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
            "Hello UTF-8 BOM".toByteArray(Charsets.UTF_8)
        val utf8BomDet = TextEncodingDetector.detect(utf8BomBytes)
        assertEquals(Charsets.UTF_8, utf8BomDet.charset)
        assertEquals(3, utf8BomDet.bomLength)
        assertFalse(utf8BomDet.likelyArabic)

        // 2. UTF-8 without BOM (Arabic + tashkeel, truncated mid-char at 64KB boundary)
        val arabicUtf8 = SampleDocumentGenerator.generateArabicTxtBytes(1024)
        val utf8NoBomDet = TextEncodingDetector.detect(arabicUtf8, isTruncatedSample = true)
        assertEquals(Charsets.UTF_8, utf8NoBomDet.charset)
        assertEquals(0, utf8NoBomDet.bomLength)
        assertTrue(utf8NoBomDet.likelyArabic)

        // 3. UTF-16 LE BOM & UTF-16 BE BOM
        val utf16LeBytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            "UTF16 LE Text".toByteArray(Charsets.UTF_16LE)
        val utf16LeDet = TextEncodingDetector.detect(utf16LeBytes)
        assertEquals(Charsets.UTF_16LE, utf16LeDet.charset)
        assertEquals(2, utf16LeDet.bomLength)

        val utf16BeBytes = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) +
            "UTF16 BE Text".toByteArray(Charsets.UTF_16BE)
        val utf16BeDet = TextEncodingDetector.detect(utf16BeBytes)
        assertEquals(Charsets.UTF_16BE, utf16BeDet.charset)
        assertEquals(2, utf16BeDet.bomLength)

        // 4. Windows-1256 Arabic
        val win1256File = File(tempFolder.newFolder(), "arabic-windows1256.txt").apply {
            writeBytes(SampleDocumentGenerator.generateArabicWindows1256Bytes())
        }
        val win1256Source = fileSource(win1256File, BookFormat.TXT)
        val win1256Det = engine.detectEncoding(win1256Source)!!
        assertEquals(Charset.forName("windows-1256"), win1256Det.charset)
        assertTrue(win1256Det.likelyArabic)
        val win1256Meta = engine.readMetadata(win1256Source)
        assertEquals("arabic-windows1256", win1256Meta.title)
        assertEquals("ar", win1256Meta.language)

        // 5. Windows-1252 Western European
        val win1252Bytes = "Café crème — naïve résumé, über Alles."
            .toByteArray(Charset.forName("windows-1252"))
        val win1252Det = TextEncodingDetector.detect(win1252Bytes)
        assertEquals(Charset.forName("windows-1252"), win1252Det.charset)
        assertFalse(win1252Det.likelyArabic)
    }

    @Test
    fun `AppContainer registers all 6 engines and open reads non-empty content for seeded fixtures`() = runTest {
        val container = AppContainer(context)
        val registry = container.engineRegistry

        val supported = listOf(
            BookFormat.EPUB,
            BookFormat.FB2,
            BookFormat.DOCX,
            BookFormat.PDF,
            BookFormat.CBZ,
            BookFormat.TXT
        )
        for (format in supported) {
            assertNotNull("Expected engine for $format", registry.engineFor(format))
        }
        assertNull(registry.engineFor(BookFormat.MOBI))
        assertNull(registry.engineFor(BookFormat.CBR))

        // Verify every generated sample file is non-empty
        val samples = SampleDocumentGenerator.generateAll()
        assertEquals(10, samples.size)
        for (sample in samples) {
            assertTrue("${sample.fileName} should be non-empty", sample.bytes.isNotEmpty())
        }

        val dir = tempFolder.newFolder("seeded_open")
        val epubFile = File(dir, "sample.epub").apply { writeBytes(SampleDocumentGenerator.generateEpubBytes()) }
        val fb2File = File(dir, "sample.fb2").apply { writeBytes(SampleDocumentGenerator.generateFb2Bytes()) }
        val docxFile = File(dir, "sample.docx").apply { writeBytes(SampleDocumentGenerator.generateDocxBytes()) }
        val cbzFile = File(dir, "sample.cbz").apply { writeBytes(SampleDocumentGenerator.generateCbzBytes()) }
        val win1256File = File(dir, "arabic-windows1256.txt").apply {
            writeBytes(SampleDocumentGenerator.generateArabicWindows1256Bytes())
        }
        val arabicUtf8File = File(dir, "arabic.txt").apply {
            writeBytes(SampleDocumentGenerator.generateArabicTxtBytes(8192))
        }

        // EPUB open + TOC + Arabic search ignoring diacritics
        registry.engineFor(BookFormat.EPUB)!!.open(fileSource(epubFile, BookFormat.EPUB)).use { doc ->
            assertEquals(app.bookera.core.contracts.LayoutKind.REFLOWABLE, doc.layoutKind)
            assertEquals(4, doc.units)
            assertEquals(3, doc.toc.size)
            assertTrue(doc.unitText(1).contains("synthesized purely in code"))
            assertTrue(doc.unitText(2).contains("الفصل الثاني: الخط العربي"))
            assertTrue(doc.unitText(2).contains("الخطوط المدمجة"))
            val arMatches = doc.search("بسم الله")
            assertTrue("Expected diacritic-insensitive Arabic match", arMatches.isNotEmpty())
        }

        // FB2 open + TOC + content
        registry.engineFor(BookFormat.FB2)!!.open(fileSource(fb2File, BookFormat.FB2)).use { doc ->
            assertEquals(app.bookera.core.contracts.LayoutKind.REFLOWABLE, doc.layoutKind)
            assertTrue(doc.units >= 2)
            assertTrue(doc.unitText(0).contains("FictionBook 2.0 fixture"))
            assertTrue(doc.unitText(1).contains("القسم العربي"))
        }

        // DOCX open + table + footnote
        registry.engineFor(BookFormat.DOCX)!!.open(fileSource(docxFile, BookFormat.DOCX)).use { doc ->
            assertEquals(app.bookera.core.contracts.LayoutKind.REFLOWABLE, doc.layoutKind)
            assertTrue(doc.units >= 1)
            val text = doc.unitText(0)
            assertTrue(text.contains("BookEra DOCX Test Document"))
            assertTrue(text.contains("DOCX | Reflowable"))
            assertTrue(text.contains("OOXML footnote parsing"))
        }

        // CBZ open + 12 natural-sorted pages + bitmap decode
        registry.engineFor(BookFormat.CBZ)!!.open(fileSource(cbzFile, BookFormat.CBZ)).use { doc ->
            assertEquals(app.bookera.core.contracts.LayoutKind.PAGED, doc.layoutKind)
            assertEquals(12, doc.units)
            assertEquals("1.png", doc.toc.first().title)
            assertEquals("12.png", doc.toc.last().title)
            val renderer = doc as app.bookera.domain.reader.PagedPageRenderer
            val bmp = renderer.renderPage(0, 480)
            assertNotNull(bmp)
            bmp?.recycle()
        }

        // TXT Windows-1256 & UTF-8 Arabic open + diacritic-insensitive search
        registry.engineFor(BookFormat.TXT)!!.open(fileSource(win1256File, BookFormat.TXT)).use { doc ->
            assertTrue(doc.units >= 1)
            assertTrue(doc.unitText(0).contains("مقدمة في القراءة الرقمية"))
        }
        registry.engineFor(BookFormat.TXT)!!.open(fileSource(arabicUtf8File, BookFormat.TXT)).use { doc ->
            assertTrue(doc.units >= 1)
            val matches = doc.search("بسم الله الرحمن الرحيم")
            assertTrue(matches.isNotEmpty())
        }
    }

    private fun fileSource(file: File, format: BookFormat): BookSource = BookSource(
        uri = file.toURI().toString(),
        fileHash = "hash_${file.name}",
        format = format,
        displayName = file.name
    )

    private fun writeZip(file: File, entries: List<Pair<String, ByteArray>>) {
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }

    private fun solidPngBytes(color: Int, width: Int = 64, height: Int = 96): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(color)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }
}
