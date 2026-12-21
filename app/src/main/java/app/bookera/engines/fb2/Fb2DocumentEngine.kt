package app.bookera.engines.fb2

import android.content.Context
import android.util.Base64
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
import app.bookera.engines.common.BookSourceOpener
import app.bookera.engines.model.BlockAlignment
import app.bookera.engines.model.BlockDirection
import app.bookera.engines.model.BookBlock
import app.bookera.engines.model.BookDocument
import app.bookera.engines.model.BookModelText
import app.bookera.engines.model.BookUnit
import app.bookera.engines.model.TableCell
import app.bookera.engines.model.TableRow
import app.bookera.engines.model.TextSpan
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.Charset
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

class Fb2DocumentEngine(
    private val appContext: Context
) : DocumentEngine {

    override val formats: Set<BookFormat> = setOf(BookFormat.FB2)

    override suspend fun readMetadata(source: BookSource): BookMetadata = withContext(Dispatchers.IO) {
        val stream = BookSourceOpener.openInputStream(appContext, source)
            ?: return@withContext emptyMetadata()

        stream.use { rawInput ->
            val buffered = BufferedInputStream(rawInput, 8192)
            if (looksLikeZip(buffered) || source.displayName.lowercase(Locale.ROOT).endsWith(".zip")) {
                parseFromZip(buffered) { xmlStream -> parseFb2Metadata(xmlStream) } ?: emptyMetadata()
            } else {
                parseFb2Metadata(buffered)
            }
        }
    }

    override suspend fun open(source: BookSource): OpenedDocument = withContext(Dispatchers.IO) {
        if (!BookSourceOpener.isSourceAccessible(appContext, source)) {
            throw BookFileUnavailableException("FB2 source unavailable: ${source.displayName}")
        }
        val stream = BookSourceOpener.openInputStream(appContext, source)
            ?: throw BookFileUnavailableException("Cannot open FB2 stream: ${source.uri}")

        val fallbackTitle = BookFormatDetector.titleFromDisplayName(source.displayName)
        val parsed = runCatching {
            stream.use { rawInput ->
                val buffered = BufferedInputStream(rawInput, 8192)
                if (looksLikeZip(buffered) || source.displayName.lowercase(Locale.ROOT).endsWith(".zip")) {
                    parseFromZip(buffered) { xmlStream ->
                        parseFb2BookDocument(xmlStream, fallbackTitle)
                    }
                } else {
                    parseFb2BookDocument(buffered, fallbackTitle)
                }
            }
        }.getOrElse { err ->
            throw BookCorruptedException("Corrupted FB2 document: ${source.displayName}", err)
        } ?: throw BookCorruptedException("No readable content found in FB2: ${source.displayName}")

        if (parsed.bookDocument.units.isEmpty() || parsed.bookDocument.units.all { it.blocks.isEmpty() }) {
            throw BookCorruptedException("No readable content found in FB2: ${source.displayName}")
        }

        val toc = buildToc(
            fileHash = source.fileHash,
            units = parsed.bookDocument.units,
            unitHeadings = parsed.unitHeadings,
            fallbackTitle = fallbackTitle
        )

        Fb2OpenedDocument(
            fileHash = source.fileHash,
            bookDocument = parsed.bookDocument,
            toc = toc,
            anchors = parsed.anchors
        )
    }

    private fun buildToc(
        fileHash: String,
        units: List<BookUnit>,
        unitHeadings: List<List<UnitTocHeading>>,
        fallbackTitle: String
    ): List<TocEntry> {
        val unitTextsAndRanges = units.map { BookModelText.unitBlockRanges(it) }
        val unitLengths = unitTextsAndRanges.map { it.first.length }
        val totalBookChars = unitLengths.sum().toDouble()

        val prefixChars = LongArray(units.size)
        var acc = 0L
        for (i in units.indices) {
            prefixChars[i] = acc
            acc += unitLengths[i]
        }

        val entries = mutableListOf<TocEntry>()
        units.forEachIndexed { unitIdx, unit ->
            val (unitText, ranges) = unitTextsAndRanges[unitIdx]
            val headings = unitHeadings.getOrNull(unitIdx).orEmpty()
            if (headings.isNotEmpty()) {
                for (h in headings) {
                    val charOffset = ranges.getOrNull(h.blockIndex)?.startOffset
                        ?.coerceIn(0, unitText.length) ?: 0
                    val unitProg = if (unitText.isNotEmpty()) {
                        (charOffset.toDouble() / unitText.length.toDouble()).coerceIn(0.0, 1.0)
                    } else {
                        0.0
                    }
                    val totalProg = if (totalBookChars > 0.0) {
                        ((prefixChars[unitIdx] + charOffset).toDouble() / totalBookChars).coerceIn(0.0, 1.0)
                    } else if (units.size > 1) {
                        unitIdx.toDouble() / (units.size - 1).toDouble()
                    } else {
                        0.0
                    }
                    entries.add(
                        TocEntry(
                            title = h.title,
                            locator = Locator(
                                fileHash = fileHash,
                                href = unit.href,
                                charOffset = charOffset,
                                progression = unitProg,
                                totalProgression = totalProg
                            ),
                            level = h.level
                        )
                    )
                }
            } else {
                val totalProg = if (totalBookChars > 0.0) {
                    (prefixChars[unitIdx].toDouble() / totalBookChars).coerceIn(0.0, 1.0)
                } else if (units.size > 1) {
                    unitIdx.toDouble() / (units.size - 1).toDouble()
                } else {
                    0.0
                }
                entries.add(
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
        return entries
    }

    private fun looksLikeZip(buffered: BufferedInputStream): Boolean {
        buffered.mark(4)
        val header = ByteArray(4)
        val read = buffered.read(header)
        buffered.reset()
        if (read < 4) return false
        return header[0] == 0x50.toByte() &&
            header[1] == 0x4B.toByte() &&
            ((header[2] == 0x03.toByte() && header[3] == 0x04.toByte()) ||
                (header[2] == 0x05.toByte() && header[3] == 0x06.toByte()))
    }

    private fun <T> parseFromZip(
        buffered: BufferedInputStream,
        block: (BufferedInputStream) -> T
    ): T? {
        return runCatching {
            ZipInputStream(buffered).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.lowercase(Locale.ROOT).endsWith(".fb2")) {
                        return@use block(BufferedInputStream(zip, 8192))
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
                null
            }
        }.getOrNull()
    }

    private fun parseFb2Metadata(buffered: BufferedInputStream): BookMetadata {
        val (charset, bomSkip) = detectXmlCharsetAndBom(buffered)
        if (bomSkip > 0) {
            buffered.skip(bomSkip.toLong())
        }

        return runCatching {
            val factory = XmlPullParserFactory.newInstance().apply {
                isNamespaceAware = true
            }
            val parser = factory.newPullParser().apply {
                setInput(InputStreamReader(buffered, charset))
            }

            var inDescription = false
            var inTitleInfo = false
            var inAuthor = false
            var inCoverpage = false

            var bookTitle: String? = null
            var language: String? = null
            var series: String? = null
            var seriesIndex: Float? = null
            var coverBinaryId: String? = null
            var coverBytes: ByteArray? = null

            val authors = LinkedHashSet<String>()
            var firstName: String? = null
            var middleName: String? = null
            var lastName: String? = null
            var nickname: String? = null

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val tag = parser.name.localXmlName()
                        when (tag) {
                            "description" -> inDescription = true
                            "title-info" -> if (inDescription) inTitleInfo = true
                            "author" -> if (inTitleInfo) {
                                inAuthor = true
                                firstName = null
                                middleName = null
                                lastName = null
                                nickname = null
                            }
                            "first-name" -> if (inAuthor) firstName = safeNextText(parser)
                            "middle-name" -> if (inAuthor) middleName = safeNextText(parser)
                            "last-name" -> if (inAuthor) lastName = safeNextText(parser)
                            "nickname" -> if (inAuthor) nickname = safeNextText(parser)
                            "book-title" -> if (inTitleInfo && bookTitle == null) {
                                bookTitle = safeNextText(parser)
                            }
                            "lang" -> if (inTitleInfo && language == null) {
                                language = safeNextText(parser)
                            }
                            "sequence" -> if (inTitleInfo && series == null) {
                                val seqName = findAttr(parser, "name")?.trim()?.ifBlank { null }
                                val seqNum = findAttr(parser, "number")
                                    ?.trim()
                                    ?.replace(',', '.')
                                    ?.toFloatOrNull()
                                if (seqName != null) {
                                    series = seqName
                                    seriesIndex = seqNum
                                }
                            }
                            "coverpage" -> if (inTitleInfo) inCoverpage = true
                            "image" -> if (inCoverpage && coverBinaryId == null) {
                                val href = findHrefAttr(parser)?.trim()
                                if (!href.isNullOrBlank()) {
                                    coverBinaryId = href.removePrefix("#")
                                }
                            }
                            "binary" -> if (coverBinaryId != null && coverBytes == null) {
                                val binId = findAttr(parser, "id")?.trim()
                                if (binId == coverBinaryId) {
                                    val encoded = safeNextTextRaw(parser)
                                    if (!encoded.isNullOrBlank()) {
                                        coverBytes = runCatching {
                                            Base64.decode(encoded, Base64.DEFAULT)
                                        }.getOrNull()
                                    }
                                    break
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        when (parser.name.localXmlName()) {
                            "author" -> if (inAuthor) {
                                inAuthor = false
                                val fullName = listOfNotNull(firstName, middleName, lastName)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" ")
                                    .ifBlank { nickname.orEmpty() }
                                    .trim()
                                if (fullName.isNotEmpty()) {
                                    authors.add(fullName)
                                }
                            }
                            "coverpage" -> inCoverpage = false
                            "title-info" -> inTitleInfo = false
                            "description" -> {
                                inDescription = false
                                if (coverBinaryId == null) {
                                    break
                                }
                            }
                        }
                    }
                }
                event = parser.next()
            }

            BookMetadata(
                title = bookTitle,
                author = authors.takeIf { it.isNotEmpty() }?.joinToString(", "),
                series = series,
                seriesIndex = seriesIndex,
                language = language,
                coverBytes = coverBytes
            )
        }.getOrElse { emptyMetadata() }
    }

    private data class UnitTocHeading(
        val title: String,
        val level: Int,
        val blockIndex: Int
    )

    private data class RawFb2Section(
        val id: String?,
        val title: String?,
        val blocks: List<BookBlock>,
        val referencedNoteIds: Set<String>,
        val isNotesBody: Boolean,
        val headings: List<UnitTocHeading>,
        val anchorBlockIndices: Map<String, Int>
    )

    private data class ParsedFb2Document(
        val bookDocument: BookDocument,
        val unitHeadings: List<List<UnitTocHeading>>,
        val anchors: Map<String, AnchorLocation>
    )

    private data class NoteSectionFrame(
        val id: String?,
        var title: String? = null,
        val blocks: MutableList<BookBlock> = mutableListOf(),
        val referencedNoteIds: MutableSet<String> = LinkedHashSet(),
        val headings: MutableList<UnitTocHeading> = mutableListOf(),
        val anchorBlockIndices: MutableMap<String, Int> = LinkedHashMap()
    )

    private data class InlineFrame(
        val bold: Boolean = false,
        val italic: Boolean = false,
        val underline: Boolean = false,
        val linkTarget: String? = null,
        val footnoteRefId: String? = null
    )

    private fun parseFb2BookDocument(
        buffered: BufferedInputStream,
        fallbackTitle: String
    ): ParsedFb2Document {
        val (charset, bomSkip) = detectXmlCharsetAndBom(buffered)
        if (bomSkip > 0) {
            buffered.skip(bomSkip.toLong())
        }

        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = true
        }
        val parser = factory.newPullParser().apply {
            setInput(InputStreamReader(buffered, charset))
        }

        var bookTitle: String? = null
        var bookLanguage: String? = null
        var inDescription = false
        var inTitleInfo = false

        var inBody = false
        var isNotesBody = false
        var sectionDepth = 0
        var topSectionId: String? = null
        var currentTitle: String? = null
        var inSectionTitle = false
        var sectionTitleLevel = 1
        var sectionTitleStartBlock = 0
        var inPoemTitle = false
        var inSubtitle = false
        var inParagraph = false
        var inVerse = false
        var inTextAuthorOrDate = false
        var epigraphDepth = 0
        var citeDepth = 0
        var inPoem = false
        var inStanza = false
        var inTable = false
        var inRow = false
        var inCell = false
        var currentRowHeader = false
        var pendingParagraphAnchorId: String? = null

        val rawSections = mutableListOf<RawFb2Section>()
        val binaries = HashMap<String, ByteArray>()

        val currentBlocks = mutableListOf<BookBlock>()
        val referencedNoteIds = LinkedHashSet<String>()
        val currentHeadings = mutableListOf<UnitTocHeading>()
        val anchorBlockIndices = LinkedHashMap<String, Int>()
        val notesFrameStack = ArrayDeque<NoteSectionFrame>()

        val titleParts = mutableListOf<String>()
        val paraSpans = mutableListOf<TextSpan>()
        val paraImages = mutableListOf<BookBlock.Image>()
        val stanzaSpans = mutableListOf<TextSpan>()
        val tableRows = mutableListOf<TableRow>()
        val currentRowCells = mutableListOf<TableCell>()
        val inlineStack = ArrayDeque<InlineFrame>().apply { addLast(InlineFrame()) }

        fun activeBlocksList(): MutableList<BookBlock> =
            if (isNotesBody && notesFrameStack.isNotEmpty()) {
                notesFrameStack.last().blocks
            } else {
                currentBlocks
            }

        fun activeNoteRefSet(): MutableSet<String> =
            if (isNotesBody && notesFrameStack.isNotEmpty()) {
                notesFrameStack.last().referencedNoteIds
            } else {
                referencedNoteIds
            }

        fun addBlock(block: BookBlock, anchorId: String? = null): Int {
            val list = activeBlocksList()
            val idx = list.size
            list.add(block)
            if (!isNotesBody && !anchorId.isNullOrBlank()) {
                anchorBlockIndices.putIfAbsent(anchorId, idx)
            }
            return idx
        }

        fun appendSpan(target: MutableList<TextSpan>, text: String) {
            val normalized = text.replace(Regex("""\s+"""), " ")
            if (normalized.isEmpty()) return
            val frame = inlineStack.last()
            val forcedItalic = epigraphDepth > 0 || citeDepth > 0 || inTextAuthorOrDate
            val span = TextSpan(
                text = normalized,
                bold = frame.bold,
                italic = frame.italic || forcedItalic,
                underline = frame.underline,
                linkTarget = frame.linkTarget,
                footnoteRefId = frame.footnoteRefId,
                language = bookLanguage
            )
            val prev = target.lastOrNull()
            if (prev != null &&
                prev.bold == span.bold &&
                prev.italic == span.italic &&
                prev.underline == span.underline &&
                prev.linkTarget == span.linkTarget &&
                prev.footnoteRefId == span.footnoteRefId &&
                prev.language == span.language
            ) {
                target[target.lastIndex] = prev.copy(text = prev.text + span.text)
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

        fun flushSection() {
            val trimmedBlocks = currentBlocks.dropLastWhile { it is BookBlock.Separator }
            if (trimmedBlocks.isNotEmpty()) {
                rawSections.add(
                    RawFb2Section(
                        id = topSectionId,
                        title = currentTitle,
                        blocks = trimmedBlocks,
                        referencedNoteIds = referencedNoteIds.toSet(),
                        isNotesBody = isNotesBody,
                        headings = currentHeadings.toList(),
                        anchorBlockIndices = anchorBlockIndices.toMap()
                    )
                )
            }
            currentBlocks.clear()
            referencedNoteIds.clear()
            currentHeadings.clear()
            anchorBlockIndices.clear()
            currentTitle = null
            topSectionId = null
        }

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.localXmlName()
                    when (tag) {
                        "description" -> inDescription = true
                        "title-info" -> if (inDescription) inTitleInfo = true
                        "book-title" -> if (inTitleInfo && bookTitle == null) {
                            bookTitle = safeNextText(parser)
                        }
                        "lang" -> if (inTitleInfo && bookLanguage == null) {
                            bookLanguage = safeNextText(parser)
                        }
                        "body" -> {
                            inBody = true
                            val bodyName = findAttr(parser, "name")?.trim()
                            isNotesBody = bodyName.equals("notes", ignoreCase = true)
                            sectionDepth = 0
                            notesFrameStack.clear()
                        }
                        "section" -> if (inBody) {
                            val secId = findAttr(parser, "id")?.trim()?.ifBlank { null }
                            if (isNotesBody) {
                                notesFrameStack.addLast(NoteSectionFrame(id = secId))
                            } else {
                                if (sectionDepth == 0) {
                                    currentBlocks.clear()
                                    referencedNoteIds.clear()
                                    currentHeadings.clear()
                                    anchorBlockIndices.clear()
                                    currentTitle = null
                                    topSectionId = secId
                                }
                                if (secId != null) {
                                    anchorBlockIndices.putIfAbsent(secId, currentBlocks.size)
                                }
                            }
                            sectionDepth++
                        }
                        "epigraph" -> if (inBody) {
                            epigraphDepth++
                        }
                        "cite" -> if (inBody) {
                            citeDepth++
                        }
                        "poem" -> if (inBody) {
                            inPoem = true
                        }
                        "stanza" -> if (inBody && inPoem) {
                            inStanza = true
                            stanzaSpans.clear()
                        }
                        "title" -> if (inBody && sectionDepth > 0) {
                            if (inPoem) {
                                inPoemTitle = true
                            } else {
                                inSectionTitle = true
                                sectionTitleLevel = sectionDepth.coerceIn(1, 6)
                                sectionTitleStartBlock = activeBlocksList().size
                                titleParts.clear()
                            }
                        }
                        "subtitle" -> if (inBody && sectionDepth > 0) {
                            inSubtitle = true
                            inParagraph = true
                            pendingParagraphAnchorId = findAttr(parser, "id")?.trim()?.ifBlank { null }
                            paraSpans.clear()
                            paraImages.clear()
                        }
                        "v" -> if (inBody) {
                            inVerse = true
                            inParagraph = true
                            pendingParagraphAnchorId = findAttr(parser, "id")?.trim()?.ifBlank { null }
                            paraSpans.clear()
                            paraImages.clear()
                        }
                        "text-author", "date" -> if (inBody) {
                            inTextAuthorOrDate = (tag == "text-author")
                            inParagraph = true
                            pendingParagraphAnchorId = findAttr(parser, "id")?.trim()?.ifBlank { null }
                            paraSpans.clear()
                            paraImages.clear()
                        }
                        "p" -> if (inBody) {
                            inParagraph = true
                            pendingParagraphAnchorId = findAttr(parser, "id")?.trim()?.ifBlank { null }
                            paraSpans.clear()
                            paraImages.clear()
                        }
                        "table" -> if (inBody && !inSectionTitle) {
                            inTable = true
                            tableRows.clear()
                        }
                        "tr" -> if (inTable) {
                            inRow = true
                            currentRowCells.clear()
                            currentRowHeader = false
                        }
                        "th", "td" -> if (inRow) {
                            if (tag == "th") currentRowHeader = true
                            inCell = true
                            inParagraph = true
                            paraSpans.clear()
                        }
                        "empty-line" -> if (inBody && sectionDepth > 0) {
                            val list = activeBlocksList()
                            if (list.isNotEmpty() && list.lastOrNull() !is BookBlock.Separator) {
                                addBlock(BookBlock.Separator)
                            }
                        }
                        "image" -> if (inBody) {
                            val href = findHrefAttr(parser)?.trim()
                            val alt = findAttr(parser, "alt", "title")?.trim()?.ifBlank { null }
                            val imgId = findAttr(parser, "id")?.trim()?.ifBlank { null }
                            if (!href.isNullOrBlank()) {
                                val img = BookBlock.Image(
                                    bytes = null,
                                    uri = href,
                                    alt = alt
                                )
                                if (inParagraph && !inCell) {
                                    paraImages.add(img)
                                } else {
                                    addBlock(img, imgId)
                                }
                            }
                        }
                        "strong" -> if (inParagraph || inSectionTitle || inPoemTitle) {
                            val top = inlineStack.last()
                            inlineStack.addLast(top.copy(bold = true))
                        }
                        "emphasis" -> if (inParagraph || inSectionTitle || inPoemTitle) {
                            val top = inlineStack.last()
                            inlineStack.addLast(top.copy(italic = true))
                        }
                        "a" -> if (inParagraph || inSectionTitle || inPoemTitle) {
                            val top = inlineStack.last()
                            val href = findHrefAttr(parser)?.trim()
                            val type = findAttr(parser, "type")?.trim()?.lowercase(Locale.ROOT)
                            val noteId = if (type == "note" && !href.isNullOrBlank()) {
                                href.removePrefix("#").also { activeNoteRefSet().add(it) }
                            } else {
                                top.footnoteRefId
                            }
                            inlineStack.addLast(
                                top.copy(
                                    underline = true,
                                    linkTarget = href ?: top.linkTarget,
                                    footnoteRefId = noteId
                                )
                            )
                        }
                        "sup", "sub", "code", "strikethrough" -> if (inParagraph || inSectionTitle || inPoemTitle) {
                            inlineStack.addLast(inlineStack.last())
                        }
                        "binary" -> {
                            val binId = findAttr(parser, "id")?.trim()
                            val encoded = safeNextTextRaw(parser)
                            if (!binId.isNullOrBlank() && !encoded.isNullOrBlank()) {
                                runCatching { Base64.decode(encoded, Base64.DEFAULT) }
                                    .getOrNull()
                                    ?.let { binaries[binId] = it }
                            }
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    val txt = parser.text
                    if (!txt.isNullOrEmpty() && inParagraph) {
                        appendSpan(paraSpans, txt)
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name.localXmlName()) {
                        "strong", "emphasis", "a", "sup", "sub", "code", "strikethrough" -> {
                            if (inlineStack.size > 1) inlineStack.removeLast()
                        }
                        "th", "td" -> if (inCell) {
                            val cleaned = trimSpans(paraSpans)
                            currentRowCells.add(TableCell(spans = cleaned, alignment = BlockAlignment.START))
                            inCell = false
                            inParagraph = false
                        }
                        "tr" -> if (inRow) {
                            if (currentRowCells.any { it.toPlainText().isNotBlank() }) {
                                tableRows.add(TableRow(cells = currentRowCells.toList(), isHeader = currentRowHeader))
                            }
                            inRow = false
                        }
                        "table" -> if (inTable) {
                            if (tableRows.isNotEmpty()) {
                                addBlock(BookBlock.Table(rows = tableRows.toList()))
                            }
                            inTable = false
                        }
                        "p", "subtitle", "v", "text-author", "date" -> if (inParagraph && !inCell) {
                            val cleaned = trimSpans(paraSpans)
                            if (inVerse && inStanza) {
                                if (cleaned.isNotEmpty()) {
                                    if (stanzaSpans.isNotEmpty()) {
                                        stanzaSpans.add(TextSpan(text = "\n", language = bookLanguage))
                                    }
                                    stanzaSpans.addAll(cleaned)
                                }
                            } else {
                                if (cleaned.isNotEmpty()) {
                                    val plain = cleaned.joinToString("") { it.text }
                                    val dir = directionFor(plain)
                                    val blockAlign = if (epigraphDepth > 0 || inTextAuthorOrDate) {
                                        BlockAlignment.END
                                    } else {
                                        BlockAlignment.START
                                    }
                                    when {
                                        inSectionTitle -> {
                                            titleParts.add(plain)
                                            addBlock(
                                                BookBlock.Heading(
                                                    level = sectionTitleLevel,
                                                    spans = cleaned,
                                                    alignment = BlockAlignment.START,
                                                    dir = dir
                                                ),
                                                pendingParagraphAnchorId
                                            )
                                        }
                                        inPoemTitle -> {
                                            addBlock(
                                                BookBlock.Heading(
                                                    level = (sectionDepth + 1).coerceIn(2, 6),
                                                    spans = cleaned,
                                                    alignment = blockAlign,
                                                    dir = dir
                                                ),
                                                pendingParagraphAnchorId
                                            )
                                        }
                                        inSubtitle -> {
                                            addBlock(
                                                BookBlock.Heading(
                                                    level = (sectionDepth + 1).coerceIn(2, 6),
                                                    spans = cleaned,
                                                    alignment = blockAlign,
                                                    dir = dir
                                                ),
                                                pendingParagraphAnchorId
                                            )
                                        }
                                        else -> {
                                            addBlock(
                                                BookBlock.Paragraph(
                                                    spans = cleaned,
                                                    alignment = blockAlign,
                                                    dir = dir
                                                ),
                                                pendingParagraphAnchorId
                                            )
                                        }
                                    }
                                }
                                for (img in paraImages) {
                                    addBlock(img)
                                }
                            }
                            inParagraph = false
                            inSubtitle = false
                            inVerse = false
                            inTextAuthorOrDate = false
                            pendingParagraphAnchorId = null
                        }
                        "stanza" -> if (inStanza) {
                            val cleanedStanza = trimSpans(stanzaSpans)
                            if (cleanedStanza.isNotEmpty()) {
                                val plain = cleanedStanza.joinToString("") { it.text }
                                val blockAlign = if (epigraphDepth > 0) {
                                    BlockAlignment.END
                                } else {
                                    BlockAlignment.START
                                }
                                addBlock(
                                    BookBlock.Paragraph(
                                        spans = cleanedStanza,
                                        alignment = blockAlign,
                                        dir = directionFor(plain)
                                    )
                                )
                            }
                            stanzaSpans.clear()
                            inStanza = false
                        }
                        "poem" -> inPoem = false
                        "cite" -> if (citeDepth > 0) citeDepth--
                        "epigraph" -> if (epigraphDepth > 0) epigraphDepth--
                        "title" -> {
                            if (inPoemTitle) {
                                inPoemTitle = false
                            } else if (inSectionTitle) {
                                val t = titleParts.joinToString(" ")
                                    .replace(Regex("""\s+"""), " ")
                                    .trim()
                                if (t.isNotEmpty()) {
                                    if (isNotesBody && notesFrameStack.isNotEmpty()) {
                                        val frame = notesFrameStack.last()
                                        if (frame.title == null) frame.title = t
                                    } else {
                                        if (sectionTitleLevel == 1 && currentTitle == null) {
                                            currentTitle = t
                                        }
                                        currentHeadings.add(
                                            UnitTocHeading(
                                                title = t,
                                                level = (sectionTitleLevel - 1).coerceIn(0, 5),
                                                blockIndex = sectionTitleStartBlock
                                            )
                                        )
                                    }
                                }
                                titleParts.clear()
                                inSectionTitle = false
                            }
                        }
                        "section" -> if (inBody && sectionDepth > 0) {
                            sectionDepth--
                            if (isNotesBody) {
                                val frame = if (notesFrameStack.isNotEmpty()) notesFrameStack.removeLast() else null
                                if (frame != null) {
                                    val trimmed = frame.blocks.dropLastWhile { it is BookBlock.Separator }
                                    if (trimmed.isNotEmpty() && (frame.id != null || sectionDepth == 0)) {
                                        rawSections.add(
                                            RawFb2Section(
                                                id = frame.id,
                                                title = frame.title,
                                                blocks = trimmed,
                                                referencedNoteIds = frame.referencedNoteIds,
                                                isNotesBody = true,
                                                headings = emptyList(),
                                                anchorBlockIndices = emptyMap()
                                            )
                                        )
                                    }
                                }
                            } else if (sectionDepth == 0) {
                                flushSection()
                            }
                        }
                        "body" -> {
                            if (!isNotesBody && currentBlocks.isNotEmpty()) flushSection()
                            inBody = false
                            isNotesBody = false
                            notesFrameStack.clear()
                        }
                        "title-info" -> inTitleInfo = false
                        "description" -> inDescription = false
                    }
                }
            }
            event = parser.next()
        }

        // Separate notes body sections from main content sections
        val notesById = LinkedHashMap<String, RawFb2Section>()
        val mainSections = mutableListOf<RawFb2Section>()
        for (sec in rawSections) {
            if (sec.isNotesBody && sec.id != null) {
                notesById[sec.id] = sec
            } else {
                mainSections.add(sec)
            }
        }

        val attachedNoteIds = HashSet<String>()
        val finalUnits = mutableListOf<BookUnit>()
        val finalHeadings = mutableListOf<List<UnitTocHeading>>()
        val anchorLocations = LinkedHashMap<String, AnchorLocation>()

        fun resolveImagesInBlocks(blocks: List<BookBlock>): List<BookBlock> =
            blocks.map { block ->
                when (block) {
                    is BookBlock.Image -> {
                        val key = block.uri?.removePrefix("#")
                        val resolvedBytes = key?.let { binaries[it] } ?: block.bytes
                        block.copy(bytes = resolvedBytes)
                    }
                    is BookBlock.Footnote -> block.copy(blocks = resolveImagesInBlocks(block.blocks))
                    else -> block
                }
            }

        // Promote any internal anchor link (#noteId) targeting a known note section into a footnoteRefId
        fun promoteNoteLinks(
            blocks: List<BookBlock>,
            noteRefSink: MutableSet<String>
        ): List<BookBlock> {
            if (notesById.isEmpty()) return blocks
            fun promoteSpans(spans: List<TextSpan>): List<TextSpan> =
                spans.map { sp ->
                    val target = sp.linkTarget?.trim()
                    if (sp.footnoteRefId == null && target != null && target.startsWith("#")) {
                        val candidateId = target.removePrefix("#")
                        if (candidateId in notesById) {
                            noteRefSink.add(candidateId)
                            sp.copy(footnoteRefId = candidateId)
                        } else sp
                    } else sp
                }

            return blocks.map { block ->
                when (block) {
                    is BookBlock.Heading -> block.copy(spans = promoteSpans(block.spans))
                    is BookBlock.Paragraph -> block.copy(spans = promoteSpans(block.spans))
                    is BookBlock.Table -> block.copy(
                        rows = block.rows.map { row ->
                            row.copy(
                                cells = row.cells.map { cell ->
                                    cell.copy(spans = promoteSpans(cell.spans))
                                }
                            )
                        }
                    )
                    else -> block
                }
            }
        }

        val targetSections = mainSections.ifEmpty { rawSections }
        targetSections.forEachIndexed { index, sec ->
            val extraReferencedNotes = LinkedHashSet(sec.referencedNoteIds)
            val resolvedBlocks = resolveImagesInBlocks(
                promoteNoteLinks(sec.blocks, extraReferencedNotes)
            ).toMutableList()

            val footnoteBlockIndices = LinkedHashMap<String, Int>()
            for (noteId in extraReferencedNotes) {
                val noteSec = notesById[noteId] ?: continue
                attachedNoteIds.add(noteId)
                // Omit redundant numeric/label title heading matching note title inside footnote block
                val noteInnerBlocks = resolveImagesInBlocks(
                    noteSec.blocks.filterNot {
                        it is BookBlock.Heading &&
                            it.spans.joinToString("") { s -> s.text }.trim() == noteSec.title
                    }
                )
                if (noteInnerBlocks.isNotEmpty()) {
                    val fnIdx = resolvedBlocks.size
                    resolvedBlocks.add(BookBlock.Footnote(id = noteId, blocks = noteInnerBlocks))
                    footnoteBlockIndices[noteId] = fnIdx
                }
            }
            val href = "fb2_section_$index"
            val unitTitle = sec.title?.takeIf { it.isNotBlank() } ?: "$fallbackTitle (${index + 1})"
            val unitLang = bookLanguage ?: if (
                ReaderTextUtils.containsPredominantlyArabic(resolvedBlocks.joinToString(" ") {
                    when (it) {
                        is BookBlock.Heading -> it.spans.joinToString("") { s -> s.text }
                        is BookBlock.Paragraph -> it.spans.joinToString("") { s -> s.text }
                        else -> ""
                    }
                })
            ) "ar" else null

            val unit = BookUnit(
                id = href,
                href = href,
                title = unitTitle,
                blocks = resolvedBlocks,
                language = unitLang
            )
            finalUnits.add(unit)
            finalHeadings.add(sec.headings)

            val (_, ranges) = BookModelText.unitBlockRanges(unit)
            anchorLocations.putIfAbsent(href, AnchorLocation(index, 0))
            for ((anchorId, blockIdx) in sec.anchorBlockIndices) {
                val offset = ranges.getOrNull(blockIdx)?.startOffset ?: 0
                anchorLocations.putIfAbsent(anchorId, AnchorLocation(index, offset))
            }
            for ((noteId, blockIdx) in footnoteBlockIndices) {
                val offset = ranges.getOrNull(blockIdx)?.startOffset ?: 0
                anchorLocations[noteId] = AnchorLocation(index, offset)
            }
        }

        // Include any unattached notes sections if main sections exist
        val unattachedNotes = rawSections.filter { it.isNotesBody && (it.id == null || it.id !in attachedNoteIds) }
        if (mainSections.isNotEmpty() && unattachedNotes.isNotEmpty()) {
            val notesBlocks = mutableListOf<BookBlock>()
            val unattachedNoteIndices = LinkedHashMap<String, Int>()
            for (sec in unattachedNotes) {
                val inner = resolveImagesInBlocks(sec.blocks)
                if (sec.id != null) {
                    unattachedNoteIndices[sec.id] = notesBlocks.size
                    notesBlocks.add(BookBlock.Footnote(id = sec.id, blocks = inner))
                } else {
                    notesBlocks.addAll(inner)
                }
            }
            if (notesBlocks.isNotEmpty()) {
                val notesUnitIdx = finalUnits.size
                val href = "fb2_section_$notesUnitIdx"
                val notesUnit = BookUnit(
                    id = href,
                    href = href,
                    title = "Notes",
                    blocks = notesBlocks,
                    language = bookLanguage
                )
                finalUnits.add(notesUnit)
                finalHeadings.add(
                    listOf(UnitTocHeading(title = "Notes", level = 0, blockIndex = 0))
                )
                val (_, ranges) = BookModelText.unitBlockRanges(notesUnit)
                anchorLocations.putIfAbsent(href, AnchorLocation(notesUnitIdx, 0))
                for ((noteId, blockIdx) in unattachedNoteIndices) {
                    val offset = ranges.getOrNull(blockIdx)?.startOffset ?: 0
                    anchorLocations[noteId] = AnchorLocation(notesUnitIdx, offset)
                }
            }
        }

        return ParsedFb2Document(
            bookDocument = BookDocument(
                units = finalUnits,
                title = bookTitle ?: fallbackTitle,
                language = bookLanguage
            ),
            unitHeadings = finalHeadings,
            anchors = anchorLocations
        )
    }

    private fun directionFor(@Suppress("UNUSED_PARAMETER") text: String): BlockDirection =
        BlockDirection.AUTO

    internal fun detectXmlCharsetAndBom(buffered: InputStream): Pair<Charset, Int> {
        buffered.mark(2048)
        val probe = ByteArray(1024)
        var totalRead = 0
        while (totalRead < probe.size) {
            val n = buffered.read(probe, totalRead, probe.size - totalRead)
            if (n <= 0) break
            totalRead += n
        }
        buffered.reset()

        if (totalRead >= 3 &&
            probe[0] == 0xEF.toByte() &&
            probe[1] == 0xBB.toByte() &&
            probe[2] == 0xBF.toByte()
        ) {
            return Charsets.UTF_8 to 3
        }
        if (totalRead >= 2 && probe[0] == 0xFE.toByte() && probe[1] == 0xFF.toByte()) {
            return Charsets.UTF_16BE to 2
        }
        if (totalRead >= 2 && probe[0] == 0xFF.toByte() && probe[1] == 0xFE.toByte()) {
            return Charsets.UTF_16LE to 2
        }

        val asciiHeader = String(probe, 0, totalRead, Charsets.US_ASCII)
        val match = ENCODING_REGEX.find(asciiHeader)
        val declared = match?.groupValues?.getOrNull(1)?.trim()
        if (!declared.isNullOrBlank()) {
            val resolved = resolveCharsetName(declared)
            if (resolved != null) {
                return resolved to 0
            }
        }
        return Charsets.UTF_8 to 0
    }

    private fun resolveCharsetName(rawName: String): Charset? {
        val normalized = when (rawName.lowercase(Locale.ROOT)) {
            "utf8", "utf-8" -> "UTF-8"
            "cp1251", "win1251", "windows1251", "windows-1251" -> "windows-1251"
            "cp1252", "windows-1252" -> "windows-1252"
            "cp1256", "windows-1256" -> "windows-1256"
            else -> rawName
        }
        return runCatching { Charset.forName(normalized) }.getOrNull()
    }

    private fun safeNextText(parser: XmlPullParser): String? {
        return runCatching { parser.nextText()?.trim()?.ifBlank { null } }.getOrNull()
    }

    private fun safeNextTextRaw(parser: XmlPullParser): String? {
        return runCatching { parser.nextText() }.getOrNull()
    }

    private fun findAttr(parser: XmlPullParser, vararg names: String): String? {
        for (name in names) {
            for (i in 0 until parser.attributeCount) {
                if (parser.getAttributeName(i).equals(name, ignoreCase = true)) {
                    return parser.getAttributeValue(i)
                }
            }
        }
        return null
    }

    private fun findHrefAttr(parser: XmlPullParser): String? {
        for (i in 0 until parser.attributeCount) {
            val attrName = parser.getAttributeName(i).lowercase(Locale.ROOT)
            if (attrName == "href" || attrName.endsWith(":href")) {
                return parser.getAttributeValue(i)
            }
        }
        return null
    }

    private fun String.localXmlName(): String = substringAfter(':').lowercase(Locale.ROOT)

    private fun emptyMetadata(): BookMetadata = BookMetadata(
        title = null,
        author = null,
        series = null,
        seriesIndex = null,
        language = null,
        coverBytes = null
    )

    companion object {
        private val ENCODING_REGEX = Regex(
            """<\?xml[^>]*encoding\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
    }

    private class Fb2OpenedDocument(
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
                BookUnit(id = "fb2_empty_$index", href = "fb2_empty_$index", title = null, blocks = emptyList())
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
