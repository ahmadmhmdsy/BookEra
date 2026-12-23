package app.bookera.engines.docx

import android.content.Context
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.BookMetadata
import app.bookera.core.contracts.BookSource
import app.bookera.core.contracts.DocumentEngine
import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.Locator
import app.bookera.core.contracts.OpenedDocument
import app.bookera.core.contracts.TocEntry
import app.bookera.data.scan.BookFormatDetector
import app.bookera.domain.reader.AnchorLocation
import app.bookera.domain.reader.ReaderTextUtils
import app.bookera.domain.reader.ReflowAnchorProvider
import app.bookera.domain.reader.ReflowableBookProvider
import app.bookera.domain.reader.SearchOptionsAware
import app.bookera.domain.reader.TextSearchOptions
import app.bookera.engines.common.BookCorruptedException
import app.bookera.engines.common.BookFileUnavailableException
import app.bookera.engines.common.BookReadBudget
import app.bookera.engines.common.BookSourceOpener
import app.bookera.engines.common.BookTooLargeException
import app.bookera.engines.common.NaturalOrderComparator
import app.bookera.engines.common.OpenArchive
import app.bookera.engines.common.ZipSourceHelper
import app.bookera.engines.model.BlockAlignment
import app.bookera.engines.model.BlockDirection
import app.bookera.engines.model.BookBlock
import app.bookera.engines.model.BookDocument
import app.bookera.engines.model.BookModelText
import app.bookera.engines.model.BookUnit
import app.bookera.engines.model.TableCell
import app.bookera.engines.model.TableRow
import app.bookera.engines.model.TextSpan
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

class DocxDocumentEngine(
    private val appContext: Context
) : DocumentEngine {

    override val formats: Set<BookFormat> = setOf(BookFormat.DOCX)

    override suspend fun readMetadata(source: BookSource): BookMetadata = withContext(Dispatchers.IO) {
        val readBudget = BookReadBudget()
        val coreBytes = ZipSourceHelper.readEntryBytes(
            appContext,
            source,
            "docProps/core.xml",
            readBudget = readBudget
        )
        val (title, author) = if (coreBytes != null) {
            parseCoreXml(coreBytes)
        } else {
            null to null
        }

        val firstMediaEntry = ZipSourceHelper.listEntryNames(appContext, source)
            .filter { entry ->
                val norm = ZipSourceHelper.normalizeZipPath(entry)
                norm.startsWith("word/media/", ignoreCase = true) && BookSourceOpener.isImageEntryName(norm)
            }
            .minWithOrNull(NaturalOrderComparator)

        val coverBytes = firstMediaEntry?.let { entryName ->
            ZipSourceHelper.readEntryBytes(
                appContext,
                source,
                entryName,
                ignoreCaseFallback = false,
                readBudget = readBudget
            )
        }

        BookMetadata(
            title = title,
            author = author,
            series = null,
            seriesIndex = null,
            language = null,
            coverBytes = coverBytes
        )
    }

    override suspend fun open(source: BookSource): OpenedDocument = withContext(Dispatchers.IO) {
        if (!BookSourceOpener.isSourceAccessible(appContext, source)) {
            throw BookFileUnavailableException("DOCX source unavailable: ${source.displayName}")
        }
        val archive = OpenArchive.open(appContext, source) { ensureActive() }
            ?: throw BookCorruptedException("DOCX archive is corrupted or unreadable: ${source.displayName}")
        // Everything is read here, so the archive isn't needed afterwards.
        archive.use { readDocument(it.source) }
    }

    private fun readDocument(source: BookSource): OpenedDocument {
        val readBudget = BookReadBudget()
        val docBytes = ZipSourceHelper.readEntryBytes(
            appContext,
            source,
            "word/document.xml",
            readBudget = readBudget
        ) ?: throw BookCorruptedException("Missing word/document.xml in DOCX: ${source.displayName}")

        val coreBytes = ZipSourceHelper.readEntryBytes(
            appContext,
            source,
            "docProps/core.xml",
            readBudget = readBudget
        )
        val (coreTitle, _) = if (coreBytes != null) parseCoreXml(coreBytes) else null to null

        val rels = ZipSourceHelper.readEntryBytes(
            appContext,
            source,
            "word/_rels/document.xml.rels",
            readBudget = readBudget
        )?.let(::parseRelationships).orEmpty()

        val styles = ZipSourceHelper.readEntryBytes(
            appContext,
            source,
            "word/styles.xml",
            readBudget = readBudget
        )?.let(::parseStyles).orEmpty()

        val footnotes = ZipSourceHelper.readEntryBytes(
            appContext,
            source,
            "word/footnotes.xml",
            readBudget = readBudget
        )?.let(::parseFootnotes).orEmpty()

        val fallbackTitle = coreTitle ?: BookFormatDetector.titleFromDisplayName(source.displayName)
        val parsedBlocks = try {
            parseDocumentBlocks(
                source = source,
                bytes = docBytes,
                rels = rels,
                styles = styles,
                readBudget = readBudget
            )
        } catch (err: BookTooLargeException) {
            throw err
        } catch (err: Throwable) {
            throw BookCorruptedException("Corrupted DOCX XML in ${source.displayName}: ${err.message}", err)
        }

        val built = buildUnitsAndToc(
            fileHash = source.fileHash,
            parsedBlocks = parsedBlocks,
            footnotes = footnotes,
            fallbackTitle = fallbackTitle
        )
        if (built.bookDocument.units.isEmpty() || built.bookDocument.units.all { it.blocks.isEmpty() }) {
            throw BookCorruptedException("No readable content found in DOCX: ${source.displayName}")
        }

        return DocxOpenedDocument(
            fileHash = source.fileHash,
            bookDocument = built.bookDocument,
            toc = built.toc,
            anchors = built.anchors
        )
    }

    private data class DocxRel(
        val target: String,
        val isExternal: Boolean
    )

    private data class DocxStyleDef(
        val styleId: String,
        var name: String? = null,
        var basedOn: String? = null,
        var outlineLvl: Int? = null,
        var bidi: Boolean? = null,
        var alignment: BlockAlignment? = null,
        var bold: Boolean? = null,
        var italic: Boolean? = null,
        var underline: Boolean? = null
    )

    private data class ResolvedParagraphStyle(
        val headingLevel: Int? = null,
        val bidi: Boolean = false,
        val alignment: BlockAlignment? = null,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val underline: Boolean = false
    )

    private data class RunStyle(
        var bold: Boolean = false,
        var italic: Boolean = false,
        var underline: Boolean = false,
        var language: String? = null
    )

    private data class ParsedDocBlock(
        val block: BookBlock,
        val headingLevel: Int? = null,
        val headingTitle: String? = null,
        val referencedFootnoteIds: Set<String> = emptySet(),
        val anchors: Set<String> = emptySet(),
        val byteSize: Int = 0
    )

    private data class BuiltDocx(
        val bookDocument: BookDocument,
        val toc: List<TocEntry>,
        val anchors: Map<String, AnchorLocation>
    )

    private fun parseRelationships(bytes: ByteArray): Map<String, DocxRel> = runCatching {
        val parser = newPullParser(bytes)
        val map = HashMap<String, DocxRel>()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name.localXmlName() == "relationship") {
                val id = findAttr(parser, "id")?.trim()
                val target = findAttr(parser, "target")?.trim()
                val targetMode = findAttr(parser, "targetmode")?.trim()
                if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                    map[id] = DocxRel(
                        target = target,
                        isExternal = targetMode.equals("External", ignoreCase = true)
                    )
                }
            }
            event = parser.next()
        }
        map
    }.getOrDefault(emptyMap())

    private fun parseStyles(bytes: ByteArray): Map<String, DocxStyleDef> = runCatching {
        val parser = newPullParser(bytes)
        val map = LinkedHashMap<String, DocxStyleDef>()
        var current: DocxStyleDef? = null
        var inParaProps = false
        var inRunProps = false

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name.localXmlName()) {
                        "style" -> {
                            val id = findAttr(parser, "styleId")?.trim()
                            current = if (!id.isNullOrBlank()) DocxStyleDef(styleId = id) else null
                            inParaProps = false
                            inRunProps = false
                        }
                        "name" -> if (current != null) {
                            current.name = findAttr(parser, "val")?.trim()
                        }
                        "basedon" -> if (current != null) {
                            current.basedOn = findAttr(parser, "val")?.trim()
                        }
                        "ppr" -> if (current != null) inParaProps = true
                        "rpr" -> if (current != null) inRunProps = true
                        "outlinelvl" -> if (current != null && inParaProps) {
                            current.outlineLvl = findAttr(parser, "val")?.trim()?.toIntOrNull()
                        }
                        "bidi" -> if (current != null && inParaProps) {
                            val v = findAttr(parser, "val")
                            current.bidi = v == null || (v != "0" && !v.equals("false", ignoreCase = true))
                        }
                        "jc" -> if (current != null && inParaProps) {
                            current.alignment = parseJustification(findAttr(parser, "val"))
                        }
                        "b" -> if (current != null && inRunProps) {
                            val v = findAttr(parser, "val")
                            current.bold = v == null || (v != "0" && !v.equals("false", ignoreCase = true))
                        }
                        "i" -> if (current != null && inRunProps) {
                            val v = findAttr(parser, "val")
                            current.italic = v == null || (v != "0" && !v.equals("false", ignoreCase = true))
                        }
                        "u" -> if (current != null && inRunProps) {
                            val v = findAttr(parser, "val")?.lowercase(Locale.ROOT)
                            current.underline = v != "none"
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name.localXmlName()) {
                        "ppr" -> inParaProps = false
                        "rpr" -> inRunProps = false
                        "style" -> {
                            current?.let { map[it.styleId] = it }
                            current = null
                            inParaProps = false
                            inRunProps = false
                        }
                    }
                }
            }
            event = parser.next()
        }
        map
    }.getOrDefault(emptyMap())

    private fun resolveParagraphStyle(
        styleId: String?,
        explicitOutlineLvl: Int?,
        styles: Map<String, DocxStyleDef>
    ): ResolvedParagraphStyle {
        val visited = HashSet<String>()
        val chain = mutableListOf<DocxStyleDef>()
        var cursorId = styleId
        while (!cursorId.isNullOrBlank() && visited.add(cursorId)) {
            val def = styles[cursorId]
                ?: styles.values.firstOrNull { it.styleId.equals(cursorId, ignoreCase = true) }
                ?: break
            chain.add(def)
            cursorId = def.basedOn
        }
        // Apply from base -> derived
        var outlineLvl: Int? = null
        var styleNameHeading: Int? = null
        var bidi = false
        var alignment: BlockAlignment? = null
        var bold = false
        var italic = false
        var underline = false

        for (def in chain.asReversed()) {
            def.outlineLvl?.let { outlineLvl = it }
            (headingLevelForStyleName(def.name) ?: headingLevelForStyleName(def.styleId))
                ?.let { styleNameHeading = it }
            def.bidi?.let { bidi = it }
            def.alignment?.let { alignment = it }
            def.bold?.let { bold = it }
            def.italic?.let { italic = it }
            def.underline?.let { underline = it }
        }

        val fallbackDirectHeading = headingLevelForStyleName(styleId)
        val effectiveOutlineLvl = explicitOutlineLvl ?: outlineLvl
        val resolvedHeading = when {
            effectiveOutlineLvl != null && effectiveOutlineLvl in 0..5 -> effectiveOutlineLvl + 1
            explicitOutlineLvl == 9 -> null
            styleNameHeading != null -> styleNameHeading
            fallbackDirectHeading != null -> fallbackDirectHeading
            else -> null
        }

        return ResolvedParagraphStyle(
            headingLevel = resolvedHeading,
            bidi = bidi,
            alignment = alignment,
            bold = bold,
            italic = italic,
            underline = underline
        )
    }

    private fun parseDocumentBlocks(
        source: BookSource,
        bytes: ByteArray,
        rels: Map<String, DocxRel>,
        styles: Map<String, DocxStyleDef>,
        readBudget: BookReadBudget
    ): List<ParsedDocBlock> {
        val parser = newPullParser(bytes)
        val parsedBlocks = mutableListOf<ParsedDocBlock>()

        var sectPrDepth = 0
        var inParagraph = false
        var inParaProps = false
        var inTable = false
        var inRow = false
        var inRowProps = false
        var inCell = false
        var inRun = false
        var inRunProps = false

        var pStyle: String? = null
        var pOutlineLvl: Int? = null
        var pAlignment: BlockAlignment? = null
        var pExplicitDir: BlockDirection? = null
        var pHasBottomBorder = false
        var activeHyperlinkTarget: String? = null
        var activeRunStyle = RunStyle()
        var pendingAltText: String? = null

        val pendingAnchors = LinkedHashSet<String>()
        val paraSpans = mutableListOf<TextSpan>()
        val paraImages = mutableListOf<BookBlock.Image>()
        val paraFootnoteRefs = LinkedHashSet<String>()
        val tableFootnoteRefs = LinkedHashSet<String>()
        val tableRows = mutableListOf<TableRow>()
        var currentRowIsHeader = false
        val rowCells = mutableListOf<TableCell>()
        val cellSpans = mutableListOf<TextSpan>()

        fun appendSpan(target: MutableList<TextSpan>, span: TextSpan) {
            if (span.text.isEmpty()) return
            val last = target.lastOrNull()
            if (last != null &&
                last.bold == span.bold &&
                last.italic == span.italic &&
                last.underline == span.underline &&
                last.linkTarget == span.linkTarget &&
                last.footnoteRefId == span.footnoteRefId &&
                last.language == span.language
            ) {
                target[target.lastIndex] = last.copy(text = last.text + span.text)
            } else {
                target.add(span)
            }
        }

        fun trimSpans(spans: List<TextSpan>): List<TextSpan> {
            val out = spans.toMutableList()
            while (out.isNotEmpty()) {
                val t = out[0].text.trimStart()
                if (t.isEmpty()) out.removeAt(0) else {
                    out[0] = out[0].copy(text = t)
                    break
                }
            }
            while (out.isNotEmpty()) {
                val idx = out.lastIndex
                val t = out[idx].text.trimEnd()
                if (t.isEmpty()) out.removeAt(idx) else {
                    out[idx] = out[idx].copy(text = t)
                    break
                }
            }
            return out
        }

        fun resolveImage(embedOrRelId: String?, altOverride: String?): BookBlock.Image? {
            val rel = embedOrRelId?.let { rels[it] } ?: return null
            if (rel.isExternal) return null
            val cleanTarget = rel.target.trim().trimStart('/')
            val resolvedPath = if (cleanTarget.startsWith("word/", ignoreCase = true)) {
                ZipSourceHelper.normalizeZipPath(cleanTarget)
            } else {
                ZipSourceHelper.normalizeZipPath("word/$cleanTarget")
            }
            val imgBytes = ZipSourceHelper.readEntryBytes(
                appContext,
                source,
                resolvedPath,
                readBudget = readBudget
            )
            val fallbackAlt = resolvedPath.substringAfterLast('/')
            return BookBlock.Image(
                bytes = imgBytes,
                uri = resolvedPath,
                alt = altOverride?.takeIf { it.isNotBlank() } ?: fallbackAlt
            )
        }

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name.localXmlName()) {
                        "sectpr" -> sectPrDepth++
                        "bookmarkstart" -> {
                            val name = findAttr(parser, "name")?.trim()
                            if (!name.isNullOrBlank() && !name.equals("_GoBack", ignoreCase = true)) {
                                pendingAnchors.add(name)
                            }
                        }
                        "tbl" -> if (sectPrDepth == 0) {
                            inTable = true
                            tableRows.clear()
                            tableFootnoteRefs.clear()
                        }
                        "tr" -> if (inTable) {
                            inRow = true
                            currentRowIsHeader = false
                            rowCells.clear()
                        }
                        "trpr" -> if (inRow) inRowProps = true
                        "tblheader" -> if (inRowProps) currentRowIsHeader = true
                        "tc" -> if (inRow) {
                            inCell = true
                            cellSpans.clear()
                        }
                        "p" -> if (sectPrDepth == 0) {
                            inParagraph = true
                            inParaProps = false
                            pStyle = null
                            pOutlineLvl = null
                            pAlignment = null
                            pExplicitDir = null
                            pHasBottomBorder = false
                            pendingAltText = null
                            paraSpans.clear()
                            paraImages.clear()
                            paraFootnoteRefs.clear()
                        }
                        "ppr" -> if (inParagraph && !inRun && sectPrDepth == 0) {
                            inParaProps = true
                        }
                        "pstyle" -> if (inParaProps) {
                            pStyle = findAttr(parser, "val")?.trim()
                        }
                        "outlinelvl" -> if (inParaProps) {
                            pOutlineLvl = findAttr(parser, "val")?.trim()?.toIntOrNull()
                        }
                        "jc" -> if (inParaProps) {
                            pAlignment = parseJustification(findAttr(parser, "val"))
                        }
                        "bidi" -> if (inParaProps) {
                            val v = findAttr(parser, "val")
                            pExplicitDir = if (v == null || v == "1" || v.equals("true", ignoreCase = true)) {
                                BlockDirection.RTL
                            } else {
                                BlockDirection.LTR
                            }
                        }
                        "bottom" -> if (inParaProps) {
                            val bVal = findAttr(parser, "val")?.lowercase(Locale.ROOT)
                            if (bVal != null && bVal != "none" && bVal != "nil") {
                                pHasBottomBorder = true
                            }
                        }
                        "hyperlink" -> if (inParagraph) {
                            val rId = findAttr(parser, "id")
                            val anchor = findAttr(parser, "anchor")
                            activeHyperlinkTarget = when {
                                rId != null -> rels[rId]?.target
                                anchor != null -> "#$anchor"
                                else -> null
                            }
                        }
                        "r" -> if (inParagraph) {
                            inRun = true
                            val baseStyle = resolveParagraphStyle(pStyle, pOutlineLvl, styles)
                            activeRunStyle = RunStyle(
                                bold = baseStyle.bold,
                                italic = baseStyle.italic,
                                underline = baseStyle.underline
                            )
                        }
                        "rpr" -> if (inRun) {
                            inRunProps = true
                        }
                        "b" -> if (inRunProps) {
                            val v = findAttr(parser, "val")
                            activeRunStyle.bold = v == null || (v != "0" && !v.equals("false", ignoreCase = true))
                        }
                        "i" -> if (inRunProps) {
                            val v = findAttr(parser, "val")
                            activeRunStyle.italic = v == null || (v != "0" && !v.equals("false", ignoreCase = true))
                        }
                        "u" -> if (inRunProps) {
                            val v = findAttr(parser, "val")?.lowercase(Locale.ROOT)
                            activeRunStyle.underline = v != "none"
                        }
                        "lang" -> if (inRunProps) {
                            activeRunStyle.language = findAttr(parser, "bidi")
                                ?: findAttr(parser, "val")
                        }
                        "t", "deltext" -> if (inParagraph) {
                            val text = runCatching { parser.nextText() }.getOrDefault("")
                            if (text.isNotEmpty()) {
                                val span = TextSpan(
                                    text = text,
                                    bold = activeRunStyle.bold,
                                    italic = activeRunStyle.italic,
                                    underline = activeRunStyle.underline || activeHyperlinkTarget != null,
                                    linkTarget = activeHyperlinkTarget,
                                    language = activeRunStyle.language
                                )
                                appendSpan(if (inCell) cellSpans else paraSpans, span)
                            }
                        }
                        "tab" -> if (inParagraph) {
                            val span = TextSpan(text = "  ", language = activeRunStyle.language)
                            appendSpan(if (inCell) cellSpans else paraSpans, span)
                        }
                        "br" -> if (inParagraph) {
                            val span = TextSpan(text = "\n", language = activeRunStyle.language)
                            appendSpan(if (inCell) cellSpans else paraSpans, span)
                        }
                        "footnotereference" -> if (inParagraph) {
                            val refId = findAttr(parser, "id")?.trim()
                            if (!refId.isNullOrBlank()) {
                                if (inCell) {
                                    tableFootnoteRefs.add(refId)
                                } else {
                                    paraFootnoteRefs.add(refId)
                                }
                                val span = TextSpan(
                                    text = " [$refId]",
                                    footnoteRefId = refId,
                                    underline = true
                                )
                                appendSpan(if (inCell) cellSpans else paraSpans, span)
                            }
                        }
                        "docpr", "cnvpr" -> if (inParagraph && !inCell) {
                            val descr = findAttr(parser, "descr")?.trim()?.ifBlank { null }
                            val name = findAttr(parser, "name")?.trim()?.ifBlank { null }
                            pendingAltText = descr ?: pendingAltText ?: name
                        }
                        "blip" -> if (inParagraph && !inCell) {
                            val relId = findAttr(parser, "embed") ?: findAttr(parser, "link")
                            resolveImage(relId, pendingAltText)?.let { paraImages.add(it) }
                            pendingAltText = null
                        }
                        "imagedata" -> if (inParagraph && !inCell) {
                            val relId = findAttr(parser, "id") ?: findAttr(parser, "relid")
                            resolveImage(relId, pendingAltText)?.let { paraImages.add(it) }
                            pendingAltText = null
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name.localXmlName()) {
                        "sectpr" -> if (sectPrDepth > 0) sectPrDepth--
                        "trpr" -> inRowProps = false
                        "ppr" -> inParaProps = false
                        "rpr" -> inRunProps = false
                        "r" -> inRun = false
                        "hyperlink" -> activeHyperlinkTarget = null
                        "p" -> if (inParagraph && sectPrDepth == 0) {
                            if (inCell) {
                                val cleaned = trimSpans(paraSpans)
                                if (cleaned.isNotEmpty()) {
                                    if (cellSpans.isNotEmpty() && !cellSpans.last().text.endsWith(" ")) {
                                        cellSpans.add(TextSpan(text = " "))
                                    }
                                    cleaned.forEach { appendSpan(cellSpans, it) }
                                }
                            } else {
                                val cleaned = trimSpans(paraSpans)
                                val plain = cleaned.joinToString("") { it.text }.trim()
                                val resolvedStyle = resolveParagraphStyle(pStyle, pOutlineLvl, styles)
                                val alignment = pAlignment ?: resolvedStyle.alignment ?: BlockAlignment.START
                                val dir = pExplicitDir
                                    ?: if (resolvedStyle.bidi) BlockDirection.RTL else BlockDirection.AUTO

                                var anchorsForFirstBlock = pendingAnchors.toSet()
                                var refsForFirstBlock = paraFootnoteRefs.toSet()

                                if (plain.isNotEmpty()) {
                                    val headingLevel = resolvedStyle.headingLevel
                                    val block = if (headingLevel != null) {
                                        BookBlock.Heading(
                                            level = headingLevel,
                                            spans = cleaned.map { it.copy(bold = true) },
                                            alignment = alignment,
                                            dir = dir
                                        )
                                    } else {
                                        BookBlock.Paragraph(
                                            spans = cleaned,
                                            alignment = alignment,
                                            dir = dir
                                        )
                                    }
                                    parsedBlocks.add(
                                        ParsedDocBlock(
                                            block = block,
                                            headingLevel = headingLevel,
                                            headingTitle = if (headingLevel != null) plain else null,
                                            referencedFootnoteIds = refsForFirstBlock,
                                            anchors = anchorsForFirstBlock,
                                            byteSize = plain.toByteArray(Charsets.UTF_8).size + 2
                                        )
                                    )
                                    pendingAnchors.clear()
                                    anchorsForFirstBlock = emptySet()
                                    refsForFirstBlock = emptySet()
                                } else if (pHasBottomBorder && paraImages.isEmpty()) {
                                    parsedBlocks.add(
                                        ParsedDocBlock(
                                            block = BookBlock.Separator,
                                            anchors = anchorsForFirstBlock,
                                            byteSize = 4
                                        )
                                    )
                                    pendingAnchors.clear()
                                    anchorsForFirstBlock = emptySet()
                                }

                                for (img in paraImages) {
                                    parsedBlocks.add(
                                        ParsedDocBlock(
                                            block = img,
                                            referencedFootnoteIds = refsForFirstBlock,
                                            anchors = anchorsForFirstBlock,
                                            byteSize = (img.alt?.length ?: 0) + 4
                                        )
                                    )
                                    pendingAnchors.clear()
                                    anchorsForFirstBlock = emptySet()
                                    refsForFirstBlock = emptySet()
                                }
                            }
                            inParagraph = false
                            inParaProps = false
                        }
                        "tc" -> if (inCell) {
                            rowCells.add(TableCell(spans = trimSpans(cellSpans)))
                            inCell = false
                        }
                        "tr" -> if (inRow) {
                            if (rowCells.any { it.toPlainText().isNotBlank() }) {
                                tableRows.add(TableRow(cells = rowCells.toList(), isHeader = currentRowIsHeader))
                            }
                            inRow = false
                        }
                        "tbl" -> if (inTable) {
                            if (tableRows.isNotEmpty()) {
                                val normalizedRows = if (tableRows.any { it.isHeader }) {
                                    tableRows.toList()
                                } else {
                                    tableRows.mapIndexed { idx, row -> row.copy(isHeader = idx == 0) }
                                }
                                val tableBlock = BookBlock.Table(rows = normalizedRows)
                                val tableBytes = BookModelText.blockToPlainText(tableBlock)
                                    .toByteArray(Charsets.UTF_8).size + 2
                                parsedBlocks.add(
                                    ParsedDocBlock(
                                        block = tableBlock,
                                        referencedFootnoteIds = tableFootnoteRefs.toSet(),
                                        anchors = pendingAnchors.toSet(),
                                        byteSize = tableBytes
                                    )
                                )
                                pendingAnchors.clear()
                                tableFootnoteRefs.clear()
                            }
                            inTable = false
                        }
                    }
                }
            }
            event = parser.next()
        }

        return parsedBlocks
    }

    private fun buildUnitsAndToc(
        fileHash: String,
        parsedBlocks: List<ParsedDocBlock>,
        footnotes: Map<String, List<BookBlock>>,
        fallbackTitle: String
    ): BuiltDocx {
        data class MutableUnitDraft(
            var explicitTitle: String? = null,
            val items: MutableList<ParsedDocBlock> = mutableListOf(),
            var byteCount: Int = 0
        )

        val drafts = mutableListOf<MutableUnitDraft>()
        val hasHeading1 = parsedBlocks.any { it.headingLevel == 1 }

        if (hasHeading1) {
            var current = MutableUnitDraft()
            for (item in parsedBlocks) {
                if (item.headingLevel == 1 && current.items.isNotEmpty()) {
                    drafts.add(current)
                    current = MutableUnitDraft()
                }
                if (item.headingLevel == 1 && current.explicitTitle == null) {
                    current.explicitTitle = item.headingTitle
                } else if (item.headingLevel == 2 && current.explicitTitle == null) {
                    current.explicitTitle = item.headingTitle
                }
                current.items.add(item)
                current.byteCount += item.byteSize
            }
            if (current.items.isNotEmpty()) {
                drafts.add(current)
            }
        } else {
            // No Heading 1 anywhere -> split into ~50 KB units at block boundaries
            var current = MutableUnitDraft()
            for (item in parsedBlocks) {
                if (current.items.isNotEmpty() && current.byteCount + item.byteSize > MAX_UNIT_BYTES) {
                    drafts.add(current)
                    current = MutableUnitDraft()
                }
                if (item.headingLevel != null && current.explicitTitle == null) {
                    current.explicitTitle = item.headingTitle
                }
                current.items.add(item)
                current.byteCount += item.byteSize
            }
            if (current.items.isNotEmpty()) {
                drafts.add(current)
            }
        }

        if (drafts.isEmpty()) {
            drafts.add(MutableUnitDraft(explicitTitle = fallbackTitle))
        }

        val attachedFootnoteIds = HashSet<String>()
        val rawUnitsBlocks = mutableListOf<MutableList<BookBlock>>()
        val unitFootnoteIndices = mutableListOf<Map<String, Int>>()

        for (draft in drafts) {
            val blocks = draft.items.map { it.block }.toMutableList()
            val fnIndices = LinkedHashMap<String, Int>()
            val referencedInUnit = LinkedHashSet<String>()
            draft.items.forEach { referencedInUnit.addAll(it.referencedFootnoteIds) }
            for (fnId in referencedInUnit) {
                val fnBlocks = footnotes[fnId] ?: continue
                attachedFootnoteIds.add(fnId)
                fnIndices[fnId] = blocks.size
                blocks.add(BookBlock.Footnote(id = fnId, blocks = fnBlocks))
            }
            rawUnitsBlocks.add(blocks)
            unitFootnoteIndices.add(fnIndices)
        }

        val unattachedFootnotes = footnotes.filterKeys { it !in attachedFootnoteIds }
        if (unattachedFootnotes.isNotEmpty()) {
            val lastIdx = rawUnitsBlocks.lastIndex
            val lastBlocks = rawUnitsBlocks[lastIdx]
            if (lastBlocks.isNotEmpty()) {
                lastBlocks.add(BookBlock.Separator)
            }
            val fnMap = unitFootnoteIndices[lastIdx].toMutableMap()
            for ((fnId, fnBlocks) in unattachedFootnotes) {
                fnMap[fnId] = lastBlocks.size
                lastBlocks.add(BookBlock.Footnote(id = fnId, blocks = fnBlocks))
            }
            unitFootnoteIndices[lastIdx] = fnMap
        }

        val bookUnits = drafts.mapIndexed { idx, draft ->
            val href = "docx_section_$idx"
            val blocks = rawUnitsBlocks[idx]
            val unitTitle = draft.explicitTitle?.takeIf { it.isNotBlank() }
                ?: if (drafts.size > 1) "$fallbackTitle (${idx + 1})" else fallbackTitle
            val unitLang = blocks.firstNotNullOfOrNull { block ->
                when (block) {
                    is BookBlock.Heading -> block.spans.firstOrNull { !it.language.isNullOrBlank() }?.language
                    is BookBlock.Paragraph -> block.spans.firstOrNull { !it.language.isNullOrBlank() }?.language
                    else -> null
                }
            }
            BookUnit(
                id = href,
                href = href,
                title = unitTitle,
                blocks = blocks,
                language = unitLang
            )
        }

        val bookLang = bookUnits.firstNotNullOfOrNull { it.language }
            ?: if (ReaderTextUtils.containsPredominantlyArabic(
                    bookUnits.joinToString("\n") { it.toPlainText() }
                )
            ) "ar" else null

        val bookDocument = BookDocument(
            units = bookUnits,
            title = fallbackTitle,
            language = bookLang
        )

        // Build full TOC from all Heading1..Heading6 (and outline levels) even without a Word TOC,
        // plus anchor map for bookmarks & footnotes.
        val unitTextsAndRanges = bookUnits.map { BookModelText.unitBlockRanges(it) }
        val totalBookChars = unitTextsAndRanges.sumOf { it.first.length }.toDouble()
        val prefixChars = LongArray(bookUnits.size)
        var acc = 0L
        for (i in bookUnits.indices) {
            prefixChars[i] = acc
            acc += unitTextsAndRanges[i].first.length
        }

        val tocEntries = mutableListOf<TocEntry>()
        val anchors = LinkedHashMap<String, AnchorLocation>()

        bookUnits.forEachIndexed { unitIdx, unit ->
            val (unitText, ranges) = unitTextsAndRanges[unitIdx]
            anchors.putIfAbsent(unit.href, AnchorLocation(unitIdx, 0))

            drafts[unitIdx].items.forEachIndexed { blockIdx, parsedItem ->
                val blockOffset = ranges.getOrNull(blockIdx)?.startOffset
                    ?.coerceIn(0, unitText.length) ?: 0
                for (anchorName in parsedItem.anchors) {
                    anchors.putIfAbsent(anchorName, AnchorLocation(unitIdx, blockOffset))
                }
                val headingBlock = parsedItem.block as? BookBlock.Heading
                if (headingBlock != null && !parsedItem.headingTitle.isNullOrBlank()) {
                    val unitProg = if (unitText.isNotEmpty()) {
                        (blockOffset.toDouble() / unitText.length.toDouble()).coerceIn(0.0, 1.0)
                    } else {
                        0.0
                    }
                    val totalProg = if (totalBookChars > 0.0) {
                        ((prefixChars[unitIdx] + blockOffset).toDouble() / totalBookChars).coerceIn(0.0, 1.0)
                    } else if (bookUnits.size > 1) {
                        unitIdx.toDouble() / (bookUnits.size - 1).toDouble()
                    } else {
                        0.0
                    }
                    tocEntries.add(
                        TocEntry(
                            title = parsedItem.headingTitle,
                            locator = Locator(
                                fileHash = fileHash,
                                href = unit.href,
                                charOffset = blockOffset,
                                progression = unitProg,
                                totalProgression = totalProg
                            ),
                            level = (headingBlock.level - 1).coerceIn(0, 5)
                        )
                    )
                }
            }

            for ((fnId, fnBlockIdx) in unitFootnoteIndices[unitIdx]) {
                val fnOffset = ranges.getOrNull(fnBlockIdx)?.startOffset
                    ?.coerceIn(0, unitText.length) ?: 0
                anchors[fnId] = AnchorLocation(unitIdx, fnOffset)
            }
        }

        if (tocEntries.isEmpty()) {
            bookUnits.forEachIndexed { unitIdx, unit ->
                val totalProg = if (totalBookChars > 0.0) {
                    (prefixChars[unitIdx].toDouble() / totalBookChars).coerceIn(0.0, 1.0)
                } else if (bookUnits.size > 1) {
                    unitIdx.toDouble() / (bookUnits.size - 1).toDouble()
                } else {
                    0.0
                }
                tocEntries.add(
                    TocEntry(
                        title = unit.title ?: "$fallbackTitle (${unitIdx + 1})",
                        locator = Locator(
                            fileHash = fileHash,
                            href = unit.href,
                            charOffset = 0,
                            progression = 0.0,
                            totalProgression = totalProg
                        ),
                        level = 0
                    )
                )
            }
        }

        return BuiltDocx(
            bookDocument = bookDocument,
            toc = tocEntries,
            anchors = anchors
        )
    }

    private fun parseJustification(raw: String?): BlockAlignment = when (raw?.lowercase(Locale.ROOT)) {
        "center" -> BlockAlignment.CENTER
        "both", "distribute" -> BlockAlignment.JUSTIFY
        "right", "end" -> BlockAlignment.END
        else -> BlockAlignment.START
    }

    private fun headingLevelForStyleName(style: String?): Int? {
        if (style.isNullOrBlank()) return null
        val compact = style.trim().lowercase(Locale.ROOT).replace(" ", "")
        return when (compact) {
            "title", "heading1", "h1" -> 1
            "subtitle", "heading2", "h2" -> 2
            "heading3", "h3" -> 3
            "heading4", "h4" -> 4
            "heading5", "h5" -> 5
            "heading6", "h6" -> 6
            else -> null
        }
    }

    private fun parseFootnotes(bytes: ByteArray): Map<String, List<BookBlock>> = runCatching {
        val parser = newPullParser(bytes)
        val notes = LinkedHashMap<String, List<BookBlock>>()
        var currentId: String? = null
        var currentType: String? = null
        var inParagraph = false
        var inParaProps = false
        var inRun = false
        var inRunProps = false
        var pDirection = BlockDirection.AUTO
        var activeRunStyle = RunStyle()
        val paraSpans = mutableListOf<TextSpan>()
        val noteBlocks = mutableListOf<BookBlock>()

        fun appendFootnoteSpan(span: TextSpan) {
            if (span.text.isEmpty()) return
            val last = paraSpans.lastOrNull()
            if (last != null &&
                last.bold == span.bold &&
                last.italic == span.italic &&
                last.underline == span.underline
            ) {
                paraSpans[paraSpans.lastIndex] = last.copy(text = last.text + span.text)
            } else {
                paraSpans.add(span)
            }
        }

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name.localXmlName()) {
                        "footnote" -> {
                            currentId = findAttr(parser, "id")?.trim()
                            currentType = findAttr(parser, "type")?.trim()
                            noteBlocks.clear()
                        }
                        "p" -> if (currentId != null) {
                            inParagraph = true
                            inParaProps = false
                            pDirection = BlockDirection.AUTO
                            paraSpans.clear()
                        }
                        "ppr" -> if (inParagraph && !inRun) inParaProps = true
                        "bidi" -> if (inParaProps) {
                            val v = findAttr(parser, "val")
                            pDirection = if (v == null || v == "1" || v.equals("true", ignoreCase = true)) {
                                BlockDirection.RTL
                            } else {
                                BlockDirection.LTR
                            }
                        }
                        "r" -> if (inParagraph) {
                            inRun = true
                            activeRunStyle = RunStyle()
                        }
                        "rpr" -> if (inRun) inRunProps = true
                        "b" -> if (inRunProps) {
                            val v = findAttr(parser, "val")
                            activeRunStyle.bold = v == null || (v != "0" && !v.equals("false", ignoreCase = true))
                        }
                        "i" -> if (inRunProps) {
                            val v = findAttr(parser, "val")
                            activeRunStyle.italic = v == null || (v != "0" && !v.equals("false", ignoreCase = true))
                        }
                        "u" -> if (inRunProps) {
                            val v = findAttr(parser, "val")?.lowercase(Locale.ROOT)
                            activeRunStyle.underline = v != "none"
                        }
                        "t", "deltext" -> if (inParagraph) {
                            val txt = runCatching { parser.nextText() }.getOrDefault("")
                            if (txt.isNotEmpty()) {
                                appendFootnoteSpan(
                                    TextSpan(
                                        text = txt,
                                        bold = activeRunStyle.bold,
                                        italic = activeRunStyle.italic,
                                        underline = activeRunStyle.underline
                                    )
                                )
                            }
                        }
                        "tab" -> if (inParagraph) appendFootnoteSpan(TextSpan(text = "  "))
                        "br" -> if (inParagraph) appendFootnoteSpan(TextSpan(text = "\n"))
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name.localXmlName()) {
                        "ppr" -> inParaProps = false
                        "rpr" -> inRunProps = false
                        "r" -> inRun = false
                        "p" -> if (inParagraph) {
                            val trimmedSpans = paraSpans.toMutableList().apply {
                                while (isNotEmpty()) {
                                    val t = this[0].text.trimStart()
                                    if (t.isEmpty()) removeAt(0) else {
                                        this[0] = this[0].copy(text = t)
                                        break
                                    }
                                }
                                while (isNotEmpty()) {
                                    val idx = lastIndex
                                    val t = this[idx].text.trimEnd()
                                    if (t.isEmpty()) removeAt(idx) else {
                                        this[idx] = this[idx].copy(text = t)
                                        break
                                    }
                                }
                            }
                            val joined = trimmedSpans.joinToString("") { it.text }.trim()
                            if (joined.isNotEmpty()) {
                                val resolvedDir = if (pDirection != BlockDirection.AUTO) {
                                    pDirection
                                } else if (ReaderTextUtils.containsPredominantlyArabic(joined)) {
                                    BlockDirection.RTL
                                } else {
                                    BlockDirection.AUTO
                                }
                                noteBlocks.add(
                                    BookBlock.Paragraph(
                                        spans = trimmedSpans,
                                        dir = resolvedDir
                                    )
                                )
                            }
                            inParagraph = false
                            inParaProps = false
                        }
                        "footnote" -> {
                            val id = currentId
                            val isSeparator = currentType.equals("separator", ignoreCase = true) ||
                                currentType.equals("continuationSeparator", ignoreCase = true) ||
                                id == "-1" ||
                                id == "0"
                            if (id != null && !isSeparator && noteBlocks.isNotEmpty()) {
                                notes[id] = noteBlocks.toList()
                            }
                            currentId = null
                            currentType = null
                            noteBlocks.clear()
                        }
                    }
                }
            }
            event = parser.next()
        }
        notes
    }.getOrDefault(emptyMap())

    private fun parseCoreXml(bytes: ByteArray): Pair<String?, String?> = runCatching {
        val parser = newPullParser(bytes)
        var title: String? = null
        var author: String? = null

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name.localXmlName()) {
                    "title" -> if (title == null) {
                        title = runCatching { parser.nextText()?.trim()?.ifBlank { null } }.getOrNull()
                    }
                    "creator" -> if (author == null) {
                        author = runCatching { parser.nextText()?.trim()?.ifBlank { null } }.getOrNull()
                    }
                }
            }
            event = parser.next()
        }
        title to author
    }.getOrDefault(null to null)

    private fun newPullParser(bytes: ByteArray): XmlPullParser {
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = true
        }
        return factory.newPullParser().apply {
            setInput(ByteArrayInputStream(bytes), null)
        }
    }

    private fun findAttr(parser: XmlPullParser, name: String): String? {
        for (i in 0 until parser.attributeCount) {
            if (parser.getAttributeName(i).substringAfter(':').equals(name, ignoreCase = true)) {
                return parser.getAttributeValue(i)
            }
        }
        return null
    }

    private fun String.localXmlName(): String = substringAfter(':').lowercase(Locale.ROOT)

    companion object {
        const val MAX_UNIT_BYTES: Int = 50 * 1024
    }

    private class DocxOpenedDocument(
        private val fileHash: String,
        override val bookDocument: BookDocument,
        override val toc: List<TocEntry>,
        private val anchors: Map<String, AnchorLocation>
    ) : OpenedDocument, ReflowableBookProvider, ReflowAnchorProvider, SearchOptionsAware {

        private val unitTexts: List<String> = bookDocument.units.map { it.toPlainText() }
        override val unitHrefs: List<String> = bookDocument.units.map { it.href }

        override val layoutKind: LayoutKind = LayoutKind.REFLOWABLE
        override val units: Int = bookDocument.units.size

        override suspend fun unitDocument(index: Int): BookUnit =
            bookDocument.units.getOrElse(index) {
                BookUnit(id = "docx_empty_$index", href = "docx_empty_$index", title = null, blocks = emptyList())
            }

        override suspend fun unitText(index: Int): String =
            unitTexts.getOrElse(index) { "" }

        override fun resolveAnchor(target: String): AnchorLocation? {
            val trimmed = target.trim()
            if (trimmed.isEmpty()) return null
            val fragment = trimmed.substringAfter('#', "")
            if (fragment.isNotEmpty()) {
                anchors[fragment]?.let { return it }
            }
            anchors[trimmed]?.let { return it }
            val stripped = trimmed.removePrefix("#")
            return anchors[stripped]
        }

        override suspend fun search(query: String): List<Locator> = search(query, TextSearchOptions())

        override suspend fun search(query: String, options: TextSearchOptions): List<Locator> = withContext(Dispatchers.Default) {
            ReaderTextUtils.searchUnits(
                fileHash = fileHash,
                unitsCount = units,
                layoutKind = layoutKind,
                unitHref = { idx -> unitHrefs.getOrNull(idx) },
                unitTextProvider = { idx -> unitTexts.getOrElse(idx) { "" } },
                query = query,
                options = options
            )
        }

        override fun resolve(locator: Locator): Locator =
            ReaderTextUtils.resolveLocator(
                locator = locator,
                unitsCount = units,
                layoutKind = layoutKind,
                hrefToIndex = { href -> unitHrefs.indexOf(href).takeIf { it >= 0 } },
                unitTextProvider = { idx -> unitTexts.getOrElse(idx) { "" } }
            )

        override fun close() = Unit
    }
}
