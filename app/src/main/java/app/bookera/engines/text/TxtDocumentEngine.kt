package app.bookera.engines.text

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
import app.bookera.domain.reader.ReaderTextUtils
import app.bookera.domain.reader.ReflowableBookProvider
import app.bookera.domain.reader.SearchOptionsAware
import app.bookera.domain.reader.TextSearchOptions
import app.bookera.engines.common.BookCorruptedException
import app.bookera.engines.common.BookFileUnavailableException
import app.bookera.engines.common.BookSourceOpener
import app.bookera.engines.model.BlockDirection
import app.bookera.engines.model.BookBlock
import app.bookera.engines.model.BookDocument
import app.bookera.engines.model.BookUnit
import app.bookera.engines.model.TextSpan
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStreamReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class TxtDocumentEngine(
    private val appContext: Context
) : DocumentEngine {

    companion object {
        private const val SAMPLE_SIZE_BYTES = 64 * 1024
        const val MAX_UNIT_BYTES = 50 * 1024

        private val HEADING_LINE_REGEX = Regex(
            """^(?:Chapter\s+(?:\d+|[IVXLCDM]+|One|Two|Three|Four|Five|Six|Seven|Eight|Nine|Ten|Eleven|Twelve)\b.*|CHAPTER\s+(?:\d+|[IVXLCDM]+)\b.*|Part\s+(?:\d+|[IVXLCDM]+)\b.*|Prologue\b.*|Epilogue\b.*|الفصل\s+(?:\d+|[\u0660-\u0669]+|الأول|الثاني|الثالث|الرابع|الخامس|السادس|السابع|الثامن|التاسع|العاشر|الحادي\s+عشر|الثاني\s+عشر|الأخير)(?=$|[\s:\-–—]).*|الباب\s+(?:\d+|[\u0660-\u0669]+|الأول|الثاني|الثالث|الرابع|الخامس|السادس|السابع|الثامن|التاسع|العاشر)(?=$|[\s:\-–—]).*|الجزء\s+(?:\d+|[\u0660-\u0669]+|الأول|الثاني|الثالث|الرابع|الخامس)(?=$|[\s:\-–—]).*)$""",
            RegexOption.IGNORE_CASE
        )

        private val SEPARATOR_LINE_REGEX = Regex("""^(?:[-*_]{3,}|(?:\*\s+){2,}\*)$""")
        private val BLANK_LINE_RUN_REGEX = Regex("""\n(?:[ \t]*\n){2,}""")
    }

    override val formats: Set<BookFormat> = setOf(BookFormat.TXT)

    override suspend fun readMetadata(source: BookSource): BookMetadata = withContext(Dispatchers.IO) {
        val title = BookFormatDetector.titleFromDisplayName(source.displayName)
        val detected = detectEncoding(source)
        BookMetadata(
            title = title,
            author = null,
            series = null,
            seriesIndex = null,
            language = if (detected?.likelyArabic == true) "ar" else null,
            coverBytes = null
        )
    }

    suspend fun detectEncoding(source: BookSource): DetectedTextEncoding? = withContext(Dispatchers.IO) {
        val stream = BookSourceOpener.openInputStream(appContext, source) ?: return@withContext null
        stream.use { input ->
            val buffer = ByteArray(4096)
            val out = ByteArrayOutputStream()
            var isTruncated = false
            while (out.size() < SAMPLE_SIZE_BYTES + 1) {
                val maxToRead = minOf(buffer.size, SAMPLE_SIZE_BYTES + 1 - out.size())
                val n = input.read(buffer, 0, maxToRead)
                if (n <= 0) break
                out.write(buffer, 0, n)
            }
            val raw = out.toByteArray()
            val sample = if (raw.size > SAMPLE_SIZE_BYTES) {
                isTruncated = true
                raw.copyOf(SAMPLE_SIZE_BYTES)
            } else {
                raw
            }
            TextEncodingDetector.detect(sample, isTruncatedSample = isTruncated)
        }
    }

    override suspend fun open(source: BookSource): OpenedDocument = withContext(Dispatchers.IO) {
        if (!BookSourceOpener.isSourceAccessible(appContext, source)) {
            throw BookFileUnavailableException("Text document unavailable: ${source.uri}")
        }
        val detected = detectEncoding(source)
            ?: throw BookFileUnavailableException("Cannot open text document: ${source.uri}")
        val rawText = BookSourceOpener.openInputStream(appContext, source)?.use { rawInput ->
            var remaining = detected.bomLength.toLong()
            while (remaining > 0L) {
                val skipped = rawInput.skip(remaining)
                if (skipped <= 0L) {
                    if (rawInput.read() < 0) break
                    remaining--
                } else {
                    remaining -= skipped
                }
            }
            InputStreamReader(rawInput, detected.charset).use { reader ->
                reader.readText()
            }
        } ?: throw BookFileUnavailableException("Cannot read text stream: ${source.uri}")

        val normalized = rawText.replace("\r\n", "\n").replace('\r', '\n')
        if (normalized.isBlank()) {
            throw BookCorruptedException("Text document is empty: ${source.displayName}")
        }
        val docTitle = BookFormatDetector.titleFromDisplayName(source.displayName)
        val rawSections = splitIntoRawSections(normalized, docTitle)
        val docLang = if (detected.likelyArabic || ReaderTextUtils.containsPredominantlyArabic(normalized)) {
            "ar"
        } else {
            null
        }

        val bookUnits = rawSections.mapIndexed { index, (title, body) ->
            val href = "txt_unit_$index"
            val blocks = parseSectionBlocks(body, docLang)
            BookUnit(
                id = href,
                href = href,
                title = title,
                blocks = blocks,
                language = docLang
            )
        }

        val bookDocument = BookDocument(
            units = bookUnits,
            title = docTitle,
            language = docLang
        )

        val tocEntries = bookUnits.mapIndexed { index, unit ->
            val prog = if (bookUnits.size > 1) index.toDouble() / (bookUnits.size - 1).toDouble() else 0.0
            TocEntry(
                title = unit.title ?: "$docTitle (${index + 1})",
                locator = Locator(
                    fileHash = source.fileHash,
                    href = unit.href,
                    charOffset = 0,
                    progression = 0.0,
                    totalProgression = prog
                ),
                level = 0
            )
        }

        TxtOpenedDocument(
            fileHash = source.fileHash,
            bookDocument = bookDocument,
            toc = tocEntries
        )
    }

    internal fun splitIntoRawSections(text: String, fallbackTitle: String): List<Pair<String, String>> {
        if (text.isBlank()) {
            return listOf(fallbackTitle to "")
        }

        // 1. Try splitting by detected chapter headings
        val headingSplit = splitByChapterHeadings(text, fallbackTitle)
        if (headingSplit != null) {
            return headingSplit
        }

        // 2. Try splitting by blank-line runs (3+ consecutive newlines / 2+ blank lines)
        val blankRunSplit = splitByBlankLineRuns(text, fallbackTitle)
        if (blankRunSplit != null) {
            return blankRunSplit
        }

        // 3. Fallback: 50 KB units at paragraph boundaries
        return splitIntoFixedByteUnits(text, fallbackTitle, MAX_UNIT_BYTES)
    }

    private fun splitByChapterHeadings(text: String, fallbackTitle: String): List<Pair<String, String>>? {
        val lines = text.split('\n')
        val headingIndices = mutableListOf<Int>()
        for (i in lines.indices) {
            val trimmed = lines[i].trim()
            if (trimmed.length in 1..120 && HEADING_LINE_REGEX.matches(trimmed)) {
                headingIndices.add(i)
            }
        }
        if (headingIndices.isEmpty()) return null

        // Require either multiple headings or content before the single heading
        val hasPreamble = headingIndices.first() > 0 &&
            lines.subList(0, headingIndices.first()).any { it.isNotBlank() }
        if (headingIndices.size < 2 && !hasPreamble) {
            return null
        }

        val sections = mutableListOf<Pair<String, String>>()
        if (hasPreamble) {
            val preambleText = lines.subList(0, headingIndices.first()).joinToString("\n").trim()
            if (preambleText.isNotEmpty()) {
                sections.add("$fallbackTitle (1)" to preambleText)
            }
        }

        for (hPos in headingIndices.indices) {
            val startLine = headingIndices[hPos]
            val endLine = if (hPos + 1 < headingIndices.size) headingIndices[hPos + 1] else lines.size
            val sectionText = lines.subList(startLine, endLine).joinToString("\n").trim()
            if (sectionText.isNotEmpty()) {
                val headingTitle = lines[startLine].trim()
                sections.add(headingTitle to sectionText)
            }
        }

        return sections.takeIf { it.size >= 2 }
    }

    private fun splitByBlankLineRuns(text: String, fallbackTitle: String): List<Pair<String, String>>? {
        val trimmedText = text.trim()
        val parts = BLANK_LINE_RUN_REGEX.split(trimmedText)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (parts.size < 2) return null

        return parts.mapIndexed { idx, part ->
            val firstLine = part.lineSequence().firstOrNull()?.trim().orEmpty()
            val title = if (firstLine.length in 2..70 && !firstLine.endsWith('.')) {
                firstLine
            } else {
                "$fallbackTitle (${idx + 1})"
            }
            title to part
        }
    }

    private fun splitIntoFixedByteUnits(
        text: String,
        fallbackTitle: String,
        maxUnitBytes: Int
    ): List<Pair<String, String>> {
        val paragraphs = text.trim()
            .split(Regex("""\n[ \t]*\n"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        if (paragraphs.isEmpty()) return listOf(fallbackTitle to "")

        val units = mutableListOf<Pair<String, String>>()
        val current = StringBuilder()
        var currentBytes = 0

        fun flush() {
            val content = current.toString().trim()
            if (content.isNotEmpty()) {
                val idx = units.size + 1
                units.add("$fallbackTitle ($idx)" to content)
            }
            current.clear()
            currentBytes = 0
        }

        for (para in paragraphs) {
            val paraBytes = para.toByteArray(Charsets.UTF_8).size
            val separatorBytes = if (current.isNotEmpty()) 2 else 0

            if (paraBytes > maxUnitBytes) {
                if (current.isNotEmpty()) flush()
                // Split an oversized single paragraph on single newlines or hard byte boundary
                val lines = para.split('\n')
                for (line in lines) {
                    val lineBytes = line.toByteArray(Charsets.UTF_8).size
                    val sep = if (current.isNotEmpty()) 1 else 0
                    if (current.isNotEmpty() && currentBytes + sep + lineBytes > maxUnitBytes) {
                        flush()
                    }
                    if (lineBytes > maxUnitBytes) {
                        // Split long line safely on char boundary
                        val subChunks = chunkByUtf8Bytes(line, maxUnitBytes)
                        for (chunk in subChunks) {
                            if (current.isNotEmpty()) flush()
                            current.append(chunk)
                            currentBytes = chunk.toByteArray(Charsets.UTF_8).size
                            flush()
                        }
                    } else {
                        if (current.isNotEmpty()) {
                            current.append('\n')
                            currentBytes += 1
                        }
                        current.append(line)
                        currentBytes += lineBytes
                    }
                }
                continue
            }

            if (current.isNotEmpty() && currentBytes + separatorBytes + paraBytes > maxUnitBytes) {
                flush()
            }

            if (current.isNotEmpty()) {
                current.append("\n\n")
                currentBytes += 2
            }
            current.append(para)
            currentBytes += paraBytes
        }
        flush()

        return if (units.isEmpty()) listOf(fallbackTitle to text.trim()) else units
    }

    private fun chunkByUtf8Bytes(text: String, maxBytes: Int): List<String> {
        val result = mutableListOf<String>()
        val sb = StringBuilder()
        var bytes = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val charCount = Character.charCount(cp)
            val piece = text.substring(i, i + charCount)
            val pieceBytes = piece.toByteArray(Charsets.UTF_8).size
            if (sb.isNotEmpty() && bytes + pieceBytes > maxBytes) {
                result.add(sb.toString())
                sb.clear()
                bytes = 0
            }
            sb.append(piece)
            bytes += pieceBytes
            i += charCount
        }
        if (sb.isNotEmpty()) result.add(sb.toString())
        return result
    }

    private fun parseSectionBlocks(body: String, language: String?): List<BookBlock> {
        if (body.isBlank()) return emptyList()
        val rawParagraphs = body.trim().split(Regex("""\n[ \t]*\n"""))
        val blocks = mutableListOf<BookBlock>()

        for ((index, rawPara) in rawParagraphs.withIndex()) {
            val trimmed = rawPara.trim()
            if (trimmed.isEmpty()) continue

            if (SEPARATOR_LINE_REGEX.matches(trimmed)) {
                blocks.add(BookBlock.Separator)
                continue
            }

            val lines = trimmed.split('\n').map { it.trimEnd() }
            val firstLine = lines.firstOrNull()?.trim().orEmpty()
            if (index == 0 && firstLine.length in 1..120 && HEADING_LINE_REGEX.matches(firstLine)) {
                val headingDir = directionFor(firstLine)
                blocks.add(
                    BookBlock.Heading(
                        level = 1,
                        spans = listOf(TextSpan(text = firstLine, bold = true, language = language)),
                        dir = headingDir
                    )
                )
                val remainder = lines.drop(1).joinToString("\n").trim()
                if (remainder.isNotEmpty()) {
                    blocks.add(
                        BookBlock.Paragraph(
                            spans = listOf(TextSpan(text = remainder, language = language)),
                            dir = directionFor(remainder)
                        )
                    )
                }
            } else {
                blocks.add(
                    BookBlock.Paragraph(
                        spans = listOf(TextSpan(text = trimmed, language = language)),
                        dir = directionFor(trimmed)
                    )
                )
            }
        }
        return blocks
    }

    private fun directionFor(@Suppress("UNUSED_PARAMETER") text: String): BlockDirection =
        BlockDirection.AUTO

    private class TxtOpenedDocument(
        private val fileHash: String,
        override val bookDocument: BookDocument,
        override val toc: List<TocEntry>
    ) : OpenedDocument, ReflowableBookProvider, SearchOptionsAware {

        private val unitTexts: List<String> = bookDocument.units.map { it.toPlainText() }
        override val unitHrefs: List<String> = bookDocument.units.map { it.href }

        override val layoutKind: LayoutKind = LayoutKind.REFLOWABLE
        override val units: Int = bookDocument.units.size

        override suspend fun unitDocument(index: Int): BookUnit =
            bookDocument.units.getOrElse(index) {
                BookUnit(id = "txt_empty_$index", href = "txt_empty_$index", title = null, blocks = emptyList())
            }

        override suspend fun unitText(index: Int): String =
            unitTexts.getOrElse(index) { "" }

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
