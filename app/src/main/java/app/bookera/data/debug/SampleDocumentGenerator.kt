package app.bookera.data.debug

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class GeneratedSampleFile(
    val fileName: String,
    val mimeType: String,
    val bytes: ByteArray
)

object SampleDocumentGenerator {

    fun generateAll(): List<GeneratedSampleFile> {
        val englishBytes = generateEnglishTxtBytes()
        return listOf(
            GeneratedSampleFile("english.txt", "text/plain", englishBytes),
            GeneratedSampleFile("arabic.txt", "text/plain", generateArabicTxtBytes()),
            GeneratedSampleFile("arabic-windows1256.txt", "text/plain", generateArabicWindows1256Bytes()),
            GeneratedSampleFile("sample.fb2", "application/x-fictionbook+xml", generateFb2Bytes()),
            GeneratedSampleFile(
                "sample.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                generateDocxBytes()
            ),
            GeneratedSampleFile("sample.epub", "application/epub+zip", generateEpubBytes()),
            GeneratedSampleFile("arabic.epub", "application/epub+zip", generateArabicEpubBytes()),
            GeneratedSampleFile("sample.pdf", "application/pdf", generatePdfBytes()),
            GeneratedSampleFile("sample.cbz", "application/vnd.comicbook+zip", generateCbzBytes()),
            GeneratedSampleFile("duplicate-of-english.txt", "text/plain", englishBytes.copyOf())
        )
    }

    fun generateEnglishTxtBytes(targetBytes: Int = 307_200): ByteArray {
        val paragraphs = listOf(
            "In quiet coastal libraries, shelves of well-worn paperbacks stand beside hand-bound journals. Readers trace margins with patient attention, turning pages in unhurried silence while afternoon light shifts across wooden tables.",
            "Typography shapes how long we stay inside a sentence. Generous line spacing, balanced margins, and steady contrast reduce eye strain across hundreds of pages without calling attention to themselves.",
            "An offline reader respects ownership: files remain in their original folders, progress follows the content hash rather than a temporary path, and bookmarks survive whenever a book is moved across directories.",
            "Search indexes normalize accents and punctuation so a reader looking up a remembered phrase finds the exact passage in milliseconds, whether the work is a technical manual or a nineteenth-century novel."
        )
        val sb = StringBuilder(targetBytes + 2048)
        var chapter = 1
        while (sb.length < targetBytes) {
            sb.append("Chapter ").append(chapter).append(": On Quiet Reading and Margins\n\n")
            for (i in 0 until 6) {
                sb.append(paragraphs[(chapter + i) % paragraphs.size]).append("\n\n")
            }
            chapter++
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    fun generateArabicTxtBytes(targetBytes: Int = 102_400): ByteArray {
        val plainParagraphs = listOf(
            "تبدأ رحلة القراءة الهادئة حين يجد القارئ نصاً واضحاً متناسق الأسطر، يحترم جمال الحرف العربي وامتداده، ويوفر له مساحة مريحة للتأمل والتركيز دون أي تشتيت.",
            "في المكتبات الرقمية المنظمة، تبقى الكتب في مجلداتها الأصلية على الجهاز، بينما تُحفظ الفواصل والملاحظات والتظليلات مرتبطة ببصمة الملف لتبقى آمنة مهما تغير مسار التخزين."
        )
        val tashkeelParagraphs = listOf(
            "بِسْمِ اللَّهِ الرَّحْمَٰنِ الرَّحِيمِ، الْعِلْمُ نُورٌ يُضِيءُ دُرُوبَ الْبَاحِثِينَ عَنِ الْحَقِيقَةِ، وَالْقِرَاءَةُ الْمُتَأَنِّيَةُ تَصْقُلُ الْفِكْرَ وَتُوسِّعُ الْمَدَارِكَ فِي كُلِّ زَمَانٍ وَمَكَانٍ.",
            "إِنَّ تَدْوِينَ الْفَوَائِدِ وَحِفْظَ الشَّوَاهِدِ فِي هَوَامِشِ الْكُتُبِ عَادَةٌ أَصِيلَةٌ تُعِينُ الطَّالِبَ وَالْبَاحِثَ عَلَى اسْتِرْجَاعِ الْمَعَانِي الدَّقِيقَةِ بِكُلِّ يُسْرٍ وَسُهُولَةٍ."
        )
        val sb = StringBuilder(targetBytes + 2048)
        var chapter = 1
        while (sb.toString().toByteArray(Charsets.UTF_8).size < targetBytes) {
            sb.append("الفصل ").append(chapter).append(": في آداب القراءة والتأمل\n\n")
            sb.append(tashkeelParagraphs[chapter % tashkeelParagraphs.size]).append("\n\n")
            sb.append(plainParagraphs[chapter % plainParagraphs.size]).append("\n\n")
            sb.append(tashkeelParagraphs[(chapter + 1) % tashkeelParagraphs.size]).append("\n\n")
            chapter++
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    fun generateArabicWindows1256Bytes(): ByteArray {
        val sampleText = buildString {
            append("مقدمة في القراءة الرقمية\r\n")
            append("هذا ملف نصي عربي بترميز Windows-1256 لاختبار اكتشاف الترميز تلقائياً.\r\n")
            append("القراءة الهادئة تمنح الفكر صفاءً واتساعاً، والكتاب الجيد رفيق دائم.\r\n")
        }
        return sampleText.toByteArray(Charset.forName("windows-1256"))
    }

    fun generateFb2Bytes(): ByteArray {
        val coverPng = renderCoverPng(
            title = "BookEra",
            subtitle = "FB2 Sample",
            bgColor = Color.rgb(0, 105, 92)
        )
        val coverBase64 = Base64.encodeToString(coverPng, Base64.NO_WRAP)
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0" xmlns:l="http://www.w3.org/1999/xlink">
              <description>
                <title-info>
                  <genre>nonfiction</genre>
                  <author>
                    <first-name>BookEra</first-name>
                    <last-name>Fixtures</last-name>
                  </author>
                  <book-title>Bilingual FictionBook Sample</book-title>
                  <coverpage>
                    <image l:href="#cover.png"/>
                  </coverpage>
                  <lang>en</lang>
                </title-info>
                <document-info>
                  <author><nickname>BookEra</nickname></author>
                  <program-used>BookEra Test Seeder</program-used>
                  <id>bookera-sample-fb2-001</id>
                  <version>1.0</version>
                </document-info>
              </description>
              <body>
                <section>
                  <title><p>Chapter 1: English Section</p></title>
                  <p>Welcome to the FictionBook 2.0 fixture generated locally by BookEra. This paragraph includes an inline footnote reference<a l:href="#note1" type="note">[1]</a> to verify note navigation.</p>
                  <p>Second paragraph in English demonstrating clean reflowable structure and paragraph separation.</p>
                </section>
                <section>
                  <title><p>الفصل الثاني: القسم العربي</p></title>
                  <p>مَرْحَباً بِكُمْ فِي النَّصِّ الْعَرَبِيِّ الْمُضَمَّنِ دَاخِلَ مِلَفِّ FictionBook لاخْتِبَارِ اتِّجَاهِ الْكِتَابَةِ وَالْخُطُوطِ الْعَرَبِيَّةِ.</p>
                  <p>هذا القسم يتحقق من عرض النصوص العربية مع التشكيل الكامل وبدون تشكيل ضمن المستند نفسه.</p>
                </section>
              </body>
              <body name="notes">
                <section id="note1">
                  <title><p>1</p></title>
                  <p>Footnote 1: FictionBook notes live in a dedicated notes body linked by anchor ID.</p>
                </section>
              </body>
              <binary id="cover.png" content-type="image/png">$coverBase64</binary>
            </FictionBook>
        """.trimIndent()
        return xml.toByteArray(Charsets.UTF_8)
    }

    fun generateDocxBytes(): ByteArray {
        val imagePng = renderNumberedPng(
            pageNumber = 1,
            width = 320,
            height = 180,
            bgColor = Color.rgb(214, 238, 232),
            label = "DOCX Figure"
        )

        val contentTypes = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
              <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
              <Default Extension="xml" ContentType="application/xml"/>
              <Default Extension="png" ContentType="image/png"/>
              <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
              <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
              <Override PartName="/word/footnotes.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.footnotes+xml"/>
            </Types>
        """.trimIndent()

        val rootRels = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
            </Relationships>
        """.trimIndent()

        val docRels = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rIdStyles" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
              <Relationship Id="rIdFootnotes" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footnotes" Target="footnotes.xml"/>
              <Relationship Id="rIdImage1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/image1.png"/>
            </Relationships>
        """.trimIndent()

        val stylesXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:style w:type="paragraph" w:default="1" w:styleId="Normal">
                <w:name w:val="Normal"/>
              </w:style>
              <w:style w:type="paragraph" w:styleId="Heading1">
                <w:name w:val="heading 1"/>
                <w:basedOn w:val="Normal"/>
                <w:rPr><w:b/><w:sz w:val="36"/></w:rPr>
              </w:style>
              <w:style w:type="paragraph" w:styleId="Heading2">
                <w:name w:val="heading 2"/>
                <w:basedOn w:val="Normal"/>
                <w:rPr><w:b/><w:sz w:val="28"/></w:rPr>
              </w:style>
              <w:style w:type="character" w:styleId="FootnoteReference">
                <w:name w:val="footnote reference"/>
                <w:rPr><w:vertAlign w:val="superscript"/></w:rPr>
              </w:style>
            </w:styles>
        """.trimIndent()

        val footnotesXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:footnotes xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:footnote w:type="separator" w:id="-1"><w:p><w:r><w:separator/></w:r></w:p></w:footnote>
              <w:footnote w:type="continuationSeparator" w:id="0"><w:p><w:r><w:continuationSeparator/></w:r></w:p></w:footnote>
              <w:footnote w:id="1">
                <w:p>
                  <w:r><w:t>This footnote verifies OOXML footnote parsing in BookEra.</w:t></w:r>
                </w:p>
              </w:footnote>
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
                <w:p>
                  <w:pPr><w:pStyle w:val="Heading1"/></w:pPr>
                  <w:r><w:t>BookEra DOCX Test Document</w:t></w:r>
                </w:p>
                <w:p>
                  <w:r><w:t xml:space="preserve">This paragraph contains </w:t></w:r>
                  <w:r><w:rPr><w:b/></w:rPr><w:t>bold text</w:t></w:r>
                  <w:r><w:t xml:space="preserve"> and </w:t></w:r>
                  <w:r><w:rPr><w:i/></w:rPr><w:t>italic text</w:t></w:r>
                  <w:r><w:t xml:space="preserve"> plus a footnote reference</w:t></w:r>
                  <w:r><w:rPr><w:rStyle w:val="FootnoteReference"/></w:rPr><w:footnoteReference w:id="1"/></w:r>
                  <w:r><w:t>.</w:t></w:r>
                </w:p>
                <w:p>
                  <w:pPr><w:pStyle w:val="Heading2"/></w:pPr>
                  <w:r><w:t>Sample Table</w:t></w:r>
                </w:p>
                <w:tbl>
                  <w:tr>
                    <w:tc><w:p><w:r><w:rPr><w:b/></w:rPr><w:t>Format</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:rPr><w:b/></w:rPr><w:t>Layout</w:t></w:r></w:p></w:tc>
                  </w:tr>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>DOCX</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>Reflowable</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>
                <w:p>
                  <w:pPr><w:pStyle w:val="Heading2"/></w:pPr>
                  <w:r><w:t>Embedded Figure</w:t></w:r>
                </w:p>
                <w:p>
                  <w:r>
                    <w:drawing>
                      <wp:inline distT="0" distB="0" distL="0" distR="0">
                        <wp:extent cx="2438400" cy="1371600"/>
                        <wp:docPr id="1" name="Picture 1"/>
                        <a:graphic>
                          <a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">
                            <pic:pic>
                              <pic:nvPicPr>
                                <pic:cNvPr id="0" name="image1.png"/>
                                <pic:cNvPicPr/>
                              </pic:nvPicPr>
                              <pic:blipFill>
                                <a:blip r:embed="rIdImage1"/>
                                <a:stretch><a:fillRect/></a:stretch>
                              </pic:blipFill>
                              <pic:spPr>
                                <a:xfrm><a:off x="0" y="0"/><a:ext cx="2438400" cy="1371600"/></a:xfrm>
                                <a:prstGeom prst="rect"><a:avLst/></a:prstGeom>
                              </pic:spPr>
                            </pic:pic>
                          </a:graphicData>
                        </a:graphic>
                      </wp:inline>
                    </w:drawing>
                  </w:r>
                </w:p>
                <w:sectPr/>
              </w:body>
            </w:document>
        """.trimIndent()

        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.writeTextEntry("[Content_Types].xml", contentTypes)
            zip.writeTextEntry("_rels/.rels", rootRels)
            zip.writeTextEntry("word/_rels/document.xml.rels", docRels)
            zip.writeTextEntry("word/styles.xml", stylesXml)
            zip.writeTextEntry("word/footnotes.xml", footnotesXml)
            zip.writeTextEntry("word/document.xml", documentXml)
            zip.writeBinaryEntry("word/media/image1.png", imagePng)
        }
        return out.toByteArray()
    }

    fun generateEpubBytes(): ByteArray {
        val coverPng = renderCoverPng(
            title = "BookEra",
            subtitle = "EPUB 3 Sample",
            bgColor = Color.rgb(0, 105, 92)
        )

        val containerXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
              <rootfiles>
                <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
              </rootfiles>
            </container>
        """.trimIndent()

        val contentOpf = """
            <?xml version="1.0" encoding="UTF-8"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="bookid">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:identifier id="bookid">urn:uuid:bookera-sample-epub-001</dc:identifier>
                <dc:title>BookEra EPUB 3 Sample</dc:title>
                <dc:creator>BookEra Fixtures</dc:creator>
                <dc:language>en</dc:language>
                <meta property="dcterms:modified">2026-01-01T00:00:00Z</meta>
              </metadata>
              <manifest>
                <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                <item id="cover-image" href="images/cover.png" media-type="image/png" properties="cover-image"/>
                <item id="cover" href="cover.xhtml" media-type="application/xhtml+xml"/>
                <item id="css" href="styles.css" media-type="text/css"/>
                <item id="ch1" href="chapter1.xhtml" media-type="application/xhtml+xml"/>
                <item id="ch2" href="chapter2.xhtml" media-type="application/xhtml+xml"/>
                <item id="ch3" href="chapter3.xhtml" media-type="application/xhtml+xml"/>
              </manifest>
              <spine>
                <itemref idref="cover"/>
                <itemref idref="ch1"/>
                <itemref idref="ch2"/>
                <itemref idref="ch3"/>
              </spine>
            </package>
        """.trimIndent()

        val navXhtml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE html>
            <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" lang="en">
              <head><title>Table of Contents</title></head>
              <body>
                <nav epub:type="toc" id="toc">
                  <h1>Contents</h1>
                  <ol>
                    <li><a href="chapter1.xhtml">Chapter 1: Foundations</a></li>
                    <li><a href="chapter2.xhtml">Chapter 2: Arabic Typography</a></li>
                    <li><a href="chapter3.xhtml">Chapter 3: Annotations &amp; Locators</a></li>
                  </ol>
                </nav>
              </body>
            </html>
        """.trimIndent()

        val coverXhtml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE html>
            <html xmlns="http://www.w3.org/1999/xhtml" lang="en">
              <head><title>Cover</title><link rel="stylesheet" type="text/css" href="styles.css"/></head>
              <body>
                <div class="cover"><img src="images/cover.png" alt="BookEra EPUB 3 Sample Cover"/></div>
              </body>
            </html>
        """.trimIndent()

        val stylesCss = """
            body { line-height: 1.5; margin: 1.2em; }
            .cover { text-align: center; }
            .cover img { max-width: 100%; height: auto; }
        """.trimIndent()

        fun chapterXhtml(
            title: String,
            lang: String,
            dir: String,
            bodyParagraphs: List<String>,
            extraHtml: String = ""
        ): String {
            val paras = bodyParagraphs.joinToString("\n") { "    <p>$it</p>" }
            val extra = if (extraHtml.isBlank()) "" else "\n$extraHtml"
            return """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE html>
                <html xmlns="http://www.w3.org/1999/xhtml" lang="$lang" dir="$dir">
                  <head><title>$title</title><link rel="stylesheet" type="text/css" href="styles.css"/></head>
                  <body>
                    <h1>$title</h1>
                $paras$extra
                  </body>
                </html>
            """.trimIndent()
        }

        val ch1 = chapterXhtml(
            title = "Chapter 1: Foundations",
            lang = "en",
            dir = "ltr",
            bodyParagraphs = listOf(
                "This EPUB 3 package is synthesized purely in code without network access.",
                "It includes OPF 3.0 metadata, a semantic navigation document, a cover image, and three spine chapters."
            )
        )
        val ch2 = chapterXhtml(
            title = "الفصل الثاني: الخط العربي",
            lang = "ar",
            dir = "rtl",
            bodyParagraphs = listOf(
                "بِسْمِ اللَّهِ الرَّحْمَٰنِ الرَّحِيمِ. يُعْرَضُ هَذَا الْفَصْلُ بِاتِّجَاهٍ مِنَ الْيَمِينِ إِلَى الْيَسَارِ.",
                "الخطوط المدمجة تضمن وضوح الحروف العربية وتكامل التشكيل أثناء القراءة."
            )
        )
        val ch3 = chapterXhtml(
            title = "Chapter 3: Annotations and Locators",
            lang = "en",
            dir = "ltr",
            bodyParagraphs = listOf(
                "Reading progress and highlights are stored by fileHash so books keep their state when moved.",
                "End of sample EPUB 3 fixture."
            ),
            extraHtml = """
                <table>
                  <thead><tr><th>Engine</th><th>Use</th></tr></thead>
                  <tbody>
                    <tr><td>BookEra</td><td>Simple flowing EPUB</td></tr>
                    <tr><td>Readium</td><td>Tables, fixed layout, media and scripts</td></tr>
                  </tbody>
                </table>
            """.trimIndent()
        )

        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            val mimetypeBytes = "application/epub+zip".toByteArray(Charsets.US_ASCII)
            val crc = CRC32().apply { update(mimetypeBytes) }
            val mimetypeEntry = ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mimetypeBytes.size.toLong()
                compressedSize = mimetypeBytes.size.toLong()
                this.crc = crc.value
            }
            zip.putNextEntry(mimetypeEntry)
            zip.write(mimetypeBytes)
            zip.closeEntry()

            zip.writeTextEntry("META-INF/container.xml", containerXml)
            zip.writeTextEntry("OEBPS/content.opf", contentOpf)
            zip.writeTextEntry("OEBPS/nav.xhtml", navXhtml)
            zip.writeTextEntry("OEBPS/styles.css", stylesCss)
            zip.writeBinaryEntry("OEBPS/images/cover.png", coverPng)
            zip.writeTextEntry("OEBPS/cover.xhtml", coverXhtml)
            zip.writeTextEntry("OEBPS/chapter1.xhtml", ch1)
            zip.writeTextEntry("OEBPS/chapter2.xhtml", ch2)
            zip.writeTextEntry("OEBPS/chapter3.xhtml", ch3)
        }
        return out.toByteArray()
    }

    fun generateArabicEpubBytes(): ByteArray {
        val containerXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
              <rootfiles>
                <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
              </rootfiles>
            </container>
        """.trimIndent()

        val contentOpf = """
            <?xml version="1.0" encoding="UTF-8"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="bookid">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:identifier id="bookid">urn:uuid:bookera-arabic-epub-001</dc:identifier>
                <dc:title>عينة EPUB عربية</dc:title>
                <dc:creator>BookEra Fixtures</dc:creator>
                <dc:language>ar</dc:language>
                <meta property="dcterms:modified">2026-01-01T00:00:00Z</meta>
              </metadata>
              <manifest>
                <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                <item id="css" href="styles.css" media-type="text/css"/>
                <item id="ch1" href="chapter1.xhtml" media-type="application/xhtml+xml"/>
                <item id="ch2" href="chapter2.xhtml" media-type="application/xhtml+xml"/>
              </manifest>
              <spine page-progression-direction="rtl">
                <itemref idref="ch1"/>
                <itemref idref="ch2"/>
              </spine>
            </package>
        """.trimIndent()

        val navXhtml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE html>
            <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" lang="ar" dir="rtl">
              <head><title>جدول المحتويات</title></head>
              <body>
                <nav epub:type="toc" id="toc">
                  <h1>المحتويات</h1>
                  <ol>
                    <li><a href="chapter1.xhtml">الفصل الأول: في آداب القراءة</a></li>
                    <li>
                      <a href="chapter2.xhtml">الفصل الثاني: الجداول والملاحظات</a>
                      <ol>
                        <li><a href="chapter2.xhtml#notes">ملاحظات ختامية</a></li>
                      </ol>
                    </li>
                  </ol>
                </nav>
              </body>
            </html>
        """.trimIndent()

        val paragraphs = listOf(
            "تبدأ رحلة القراءة الهادئة حين يجد القارئ نصاً واضحاً متناسق الأسطر، يحترم جمال الحرف العربي وامتداده، ويوفر له مساحة مريحة للتأمل والتركيز دون أي تشتيت.",
            "إِنَّ تَدْوِينَ الْفَوَائِدِ وَحِفْظَ الشَّوَاهِدِ فِي هَوَامِشِ الْكُتُبِ عَادَةٌ أَصِيلَةٌ تُعِينُ الطَّالِبَ وَالْبَاحِثَ عَلَى اسْتِرْجَاعِ الْمَعَانِي الدَّقِيقَةِ بِكُلِّ يُسْرٍ وَسُهُولَةٍ.",
            "في المكتبات الرقمية المنظمة، تبقى الكتب في مجلداتها الأصلية على الجهاز، بينما تُحفظ الفواصل والملاحظات والتظليلات مرتبطة ببصمة الملف لتبقى آمنة مهما تغير مسار التخزين.",
            "الْقِرَاءَةُ الْمُتَأَنِّيَةُ تَصْقُلُ الْفِكْرَ وَتُوسِّعُ الْمَدَارِكَ، وَالْكِتَابُ الْجَيِّدُ رَفِيقٌ دَائِمٌ يُرَافِقُ الْإِنْسَانَ فِي حِلِّهِ وَتَرْحَالِهِ.",
            "عندما تتوفر مساحة بيضاء متوازنة وحجم خط مريح، يصبح الانتقال بين الصفحات سهلاً، ويستطيع القارئ متابعة المعنى دون إجهاد العين.",
            "إِنَّ الْعِلْمَ نُورٌ يُضِيءُ دُرُوبَ الْبَاحِثِينَ عَنِ الْحَقِيقَةِ، وَالْقِرَاءَةُ الْمُتَأَنِّيَةُ تَصْقُلُ الْفِكْرَ وَتُوسِّعُ الْمَدَارِكَ فِي كُلِّ زَمَانٍ وَمَكَانٍ.",
            "تُعرض هذه الصفحة وفق اتجاه القراءة من اليمين إلى اليسار، فتكون الصفحة التالية إلى اليسار، ويجب أن تستجيب مناطق اللمس لهذا الاتجاه.",
            "حِفْظُ مَوْضِعِ الْقِرَاءَةِ يَتِمُّ بِبَصْمَةِ الْمِلَفِّ، فَإِذَا نُقِلَ الْكِتَابُ إِلَى مَجْلَدٍ آخَرَ بَقِيَ الْمَوْضِعُ وَالْمُلَاحَظَاتُ كَمَا هِيَ.",
            "الخطوط المدمجة في التطبيق مصممة لتقديم الحروف العربية والتشكيل بوضوح، مع بدائل مناسبة للخطوط اللاتينية عند الحاجة.",
            "القراءة في الوضع الليلي تخفف إجهاد العين في الإضاءة المنخفضة، مع الحفاظ على تباين كافٍ بين النص والخلفية.",
            "يُستحسن أن يختار القارئ حجم الخط المناسب له، وأن يضبط تباعد الأسطر والهوامش بما يلائم طبيعة الكتاب الذي يقرؤه.",
            "وفي نهاية هذا الفصل، نصل إلى خلاصة مفادها أن القراءة الهادئة عادة تُبنى بالتكرار، وأن الأدوات الجيدة تختفي خلف النص ولا تلفت الانتباه عن الكتاب."
        )
        val chapter1Paras = paragraphs.joinToString("\n") { "    <p>$it</p>" }
        val chapter1Xhtml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE html>
            <html xmlns="http://www.w3.org/1999/xhtml" lang="ar" dir="rtl">
              <head><title>الفصل الأول: في آداب القراءة</title><link rel="stylesheet" type="text/css" href="styles.css"/></head>
              <body>
                <h1>الفصل الأول: في آداب القراءة</h1>
$chapter1Paras
              </body>
            </html>
        """.trimIndent()

        val chapter2Xhtml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE html>
            <html xmlns="http://www.w3.org/1999/xhtml" lang="ar" dir="rtl">
              <head><title>الفصل الثاني: الجداول والملاحظات</title><link rel="stylesheet" type="text/css" href="styles.css"/></head>
              <body>
                <h1>الفصل الثاني: الجداول والملاحظات</h1>
                <p>يحتوي هذا الفصل على جدول بسيط، لذلك يفتحه التطبيق بمحرك Readium بدلاً من القارئ المدمج.</p>
                <p>تبقى الجداول منسقة وتُقرأ بسهولة دون فقدان اتجاه الأعمدة.</p>
                <table>
                  <thead><tr><th>الميزة</th><th>الاستخدام</th></tr></thead>
                  <tbody>
                    <tr><td>القارئ المدمج</td><td>كتب EPUB البسيطة</td></tr>
                    <tr><td>محرك Readium</td><td>الجداول والتخطيط الثابت والوسائط</td></tr>
                  </tbody>
                </table>
                <h2 id="notes">ملاحظات ختامية</h2>
                <p>تُحفظ الملاحظات والتظليلات مرتبطة ببصمة الملف، ويمكن الرجوع إليها من قائمة الملاحظات في شريط القارئ.</p>
              </body>
            </html>
        """.trimIndent()

        val stylesCss = """
            body { line-height: 1.8; margin: 1.2em; }
            h1 { line-height: 1.4; }
            table { border-collapse: collapse; width: 100%; margin-top: 1em; }
            th, td { border: 1px solid #888; padding: 0.4em 0.6em; text-align: start; }
        """.trimIndent()

        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            val mimetypeBytes = "application/epub+zip".toByteArray(Charsets.US_ASCII)
            val crc = CRC32().apply { update(mimetypeBytes) }
            val mimetypeEntry = ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mimetypeBytes.size.toLong()
                compressedSize = mimetypeBytes.size.toLong()
                this.crc = crc.value
            }
            zip.putNextEntry(mimetypeEntry)
            zip.write(mimetypeBytes)
            zip.closeEntry()

            zip.writeTextEntry("META-INF/container.xml", containerXml)
            zip.writeTextEntry("OEBPS/content.opf", contentOpf)
            zip.writeTextEntry("OEBPS/nav.xhtml", navXhtml)
            zip.writeTextEntry("OEBPS/styles.css", stylesCss)
            zip.writeTextEntry("OEBPS/chapter1.xhtml", chapter1Xhtml)
            zip.writeTextEntry("OEBPS/chapter2.xhtml", chapter2Xhtml)
        }
        return out.toByteArray()
    }

    fun generatePdfBytes(): ByteArray {
        val androidPdf = runCatching { generatePdfBytesWithAndroidPdfDocument() }
        if (androidPdf.isSuccess) {
            return androidPdf.getOrThrow()
        }
        val err = androidPdf.exceptionOrNull()
        if (err is IllegalStateException || err is UnsatisfiedLinkError) {
            return buildMinimalFivePagePdfBytes()
        }
        throw err ?: IllegalStateException("PDF generation failed")
    }

    private fun generatePdfBytesWithAndroidPdfDocument(): ByteArray {
        val document = PdfDocument()
        try {
            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(0, 105, 92)
                textSize = 22f
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            }
            val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(30, 34, 32)
                textSize = 14f
                typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
            }
            val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.GRAY
                textSize = 11f
            }

            val pageWidth = 595
            val pageHeight = 842
            val margin = 48

            val pageBodies = listOf(
                "Page 1 introduces the locally synthesized PDF fixture generated with android.graphics.pdf.PdfDocument. Every page includes selectable vector-drawn text and consistent margins.",
                "Page 2 tests multi-page navigation and page numbering inside BookEra's paged reader contract. Progress is tracked with 0-based page indices.",
                "Page 3 includes bilingual text: القراءة الهادئة في BookEra تدعم النصوص العربية والإنجليزية دون اتصال.",
                "Page 4 verifies search indexing and plain text extraction across paged document units.",
                "Page 5 concludes the five-page sample PDF document."
            )

            for (index in 0 until 5) {
                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, index + 1).create()
                val page = document.startPage(pageInfo)
                val canvas = page.canvas
                canvas.drawColor(Color.WHITE)

                canvas.drawText(
                    "BookEra PDF Fixture — Page ${index + 1} of 5",
                    margin.toFloat(),
                    76f,
                    titlePaint
                )

                val layout = StaticLayout.Builder
                    .obtain(
                        pageBodies[index],
                        0,
                        pageBodies[index].length,
                        bodyPaint,
                        pageWidth - margin * 2
                    )
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(4f, 1.35f)
                    .build()
                canvas.save()
                canvas.translate(margin.toFloat(), 112f)
                layout.draw(canvas)
                canvas.restore()

                canvas.drawText(
                    "BookEra • Offline Sample PDF",
                    margin.toFloat(),
                    (pageHeight - 36).toFloat(),
                    footerPaint
                )
                document.finishPage(page)
            }

            val out = ByteArrayOutputStream()
            document.writeTo(out)
            return out.toByteArray()
        } finally {
            runCatching { document.close() }
        }
    }

    /**
     * Valid minimal 5-page PDF 1.4 generator used only when native PdfDocument is unavailable
     * (for example in JVM Robolectric test environments).
     */
    private fun buildMinimalFivePagePdfBytes(): ByteArray {
        val objects = mutableListOf<String>()
        // 1: Catalog
        objects += "1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n"
        // 2: Pages (5 pages: object ids 4, 6, 8, 10, 12)
        val pageRefs = (0 until 5).joinToString(" ") { idx -> "${4 + idx * 2} 0 R" }
        objects += "2 0 obj\n<< /Type /Pages /Kids [$pageRefs] /Count 5 >>\nendobj\n"
        // 3: Standard Type1 Font
        objects += "3 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n"

        for (index in 0 until 5) {
            val pageObjId = 4 + index * 2
            val contentObjId = pageObjId + 1
            val text = "BookEra Sample PDF - Page ${index + 1} of 5"
            val stream = "BT /F1 16 Tf 72 740 Td ($text) Tj ET"
            objects += "$pageObjId 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 3 0 R >> >> /Contents $contentObjId 0 R >>\nendobj\n"
            objects += "$contentObjId 0 obj\n<< /Length ${stream.length} >>\nstream\n$stream\nendstream\nendobj\n"
        }

        val sb = StringBuilder()
        sb.append("%PDF-1.4\n")
        val offsets = mutableListOf(0)
        for (obj in objects) {
            offsets += sb.length
            sb.append(obj)
        }
        val xrefStart = sb.length
        sb.append("xref\n")
        sb.append("0 ${offsets.size}\n")
        sb.append("0000000000 65535 f \n")
        for (i in 1 until offsets.size) {
            sb.append(String.format(Locale.US, "%010d 00000 n \n", offsets[i]))
        }
        sb.append("trailer\n<< /Size ${offsets.size} /Root 1 0 R >>\n")
        sb.append("startxref\n$xrefStart\n%%EOF\n")
        return sb.toString().toByteArray(Charsets.US_ASCII)
    }

    fun generateCbzBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        val palette = listOf(
            Color.rgb(250, 248, 243),
            Color.rgb(232, 242, 239),
            Color.rgb(244, 236, 216),
            Color.rgb(236, 238, 248)
        )
        ZipOutputStream(out).use { zip ->
            for (page in 1..12) {
                val png = renderNumberedPng(
                    pageNumber = page,
                    width = 360,
                    height = 520,
                    bgColor = palette[(page - 1) % palette.size],
                    label = "Page $page"
                )
                zip.writeBinaryEntry("$page.png", png)
            }
        }
        return out.toByteArray()
    }

    private fun renderCoverPng(title: String, subtitle: String, bgColor: Int): ByteArray {
        val width = 320
        val height = 460
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(bgColor)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(244, 185, 66)
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        canvas.drawRoundRect(RectF(18f, 18f, width - 18f, height - 18f), 16f, 16f, borderPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(250, 248, 243)
            textSize = 36f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(220, 238, 234)
            textSize = 20f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        canvas.drawText(title, width / 2f, height * 0.45f, titlePaint)
        canvas.drawText(subtitle, width / 2f, height * 0.54f, subtitlePaint)

        return bitmap.toPngBytes().also { bitmap.recycle() }
    }

    private fun renderNumberedPng(
        pageNumber: Int,
        width: Int,
        height: Int,
        bgColor: Int,
        label: String
    ): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(bgColor)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0, 105, 92)
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        canvas.drawRect(10f, 10f, width - 10f, height - 10f, borderPaint)

        val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0, 105, 92)
            textSize = 64f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(60, 72, 69)
            textSize = 20f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(pageNumber.toString(), width / 2f, height * 0.48f, numPaint)
        canvas.drawText(label, width / 2f, height * 0.62f, labelPaint)

        return bitmap.toPngBytes().also { bitmap.recycle() }
    }

    private fun Bitmap.toPngBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        compress(Bitmap.CompressFormat.PNG, 100, out)
        return out.toByteArray()
    }

    private fun ZipOutputStream.writeTextEntry(name: String, content: String) {
        writeBinaryEntry(name, content.toByteArray(Charsets.UTF_8))
    }

    private fun ZipOutputStream.writeBinaryEntry(name: String, bytes: ByteArray) {
        putNextEntry(ZipEntry(name))
        write(bytes)
        closeEntry()
    }
}
