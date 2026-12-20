package app.bookera.engines.epub

import android.text.Html
import app.bookera.engines.common.BookTooLargeException
import app.bookera.engines.common.ZipSourceHelper
import app.bookera.engines.model.BlockAlignment
import app.bookera.engines.model.BlockDirection
import app.bookera.engines.model.BookBlock
import app.bookera.engines.model.BookUnit
import app.bookera.engines.model.TableCell
import app.bookera.engines.model.TableRow
import app.bookera.engines.model.TextSpan
import java.io.StringReader
import java.net.URLDecoder
import java.nio.charset.Charset
import java.util.Locale
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

internal object EpubXhtmlParser {

    private data class StyleFrame(
        val tag: String,
        val bold: Boolean,
        val italic: Boolean,
        val underline: Boolean,
        val linkTarget: String?,
        val footnoteRefId: String?,
        val language: String?,
        val dir: BlockDirection,
        val alignment: BlockAlignment,
        val isPre: Boolean
    )

    private class PendingBlock(
        val kind: Kind,
        val level: Int = 1,
        val alignment: BlockAlignment = BlockAlignment.START,
        val dir: BlockDirection = BlockDirection.AUTO,
        val spans: MutableList<TextSpan> = mutableListOf()
    ) {
        enum class Kind { HEADING, PARAGRAPH }
    }

    fun parseUnit(
        bytes: ByteArray,
        entryPath: String,
        title: String?,
        defaultLanguage: String?,
        imageLoader: (resolvedZipPath: String) -> ByteArray?
    ): BookUnit {
        val rawHtml = decodeXhtmlBytes(bytes)
        val sanitizedXml = preprocessHtmlEntities(rawHtml)
        val entryDir = entryPath.substringBeforeLast('/', "")

        val parsed = try {
            parseWithXmlPull(
                xml = sanitizedXml,
                entryDir = entryDir,
                defaultLanguage = defaultLanguage,
                imageLoader = imageLoader
            )
        } catch (err: BookTooLargeException) {
            throw err
        } catch (_: Throwable) {
            null
        }

        val (blocks, detectedUnitLang) = if (parsed != null && parsed.first.isNotEmpty()) {
            parsed
        } else {
            fallbackHtmlBlocks(rawHtml, defaultLanguage) to defaultLanguage
        }

        return BookUnit(
            id = entryPath,
            href = entryPath,
            title = title,
            blocks = blocks,
            language = detectedUnitLang ?: defaultLanguage
        )
    }

    private fun parseWithXmlPull(
        xml: String,
        entryDir: String,
        defaultLanguage: String?,
        imageLoader: (String) -> ByteArray?
    ): Pair<List<BookBlock>, String?> {
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = false
        }
        val parser = factory.newPullParser().apply {
            setInput(StringReader(xml))
        }

        val rootBlocks = mutableListOf<BookBlock>()
        var inBody = false
        var skippedSubtreeDepth = 0
        var detectedDocLang: String? = null

        val styleStack = ArrayDeque<StyleFrame>()
        styleStack.addLast(
            StyleFrame(
                tag = "root",
                bold = false,
                italic = false,
                underline = false,
                linkTarget = null,
                footnoteRefId = null,
                language = defaultLanguage,
                dir = BlockDirection.AUTO,
                alignment = BlockAlignment.START,
                isPre = false
            )
        )

        var activeBlock: PendingBlock? = null
        var activeFootnoteId: String? = null
        var activeFootnoteDepth = -1
        var footnoteBlocks: MutableList<BookBlock>? = null

        var inTable = false
        var tableDepth = -1
        var tableRows: MutableList<TableRow>? = null
        var currentRowCells: MutableList<TableCell>? = null
        var currentRowHeader = false
        var currentCellSpans: MutableList<TextSpan>? = null
        var currentCellAlignment = BlockAlignment.START
        var currentDepth = 0

        fun targetBlockList(): MutableList<BookBlock> =
            footnoteBlocks ?: rootBlocks

        fun flushActiveBlock() {
            val block = activeBlock ?: return
            activeBlock = null
            val cleaned = cleanSpans(block.spans)
            if (cleaned.isEmpty()) return
            val built = when (block.kind) {
                PendingBlock.Kind.HEADING -> BookBlock.Heading(
                    level = block.level.coerceIn(1, 6),
                    spans = cleaned,
                    alignment = block.alignment,
                    dir = block.dir
                )
                PendingBlock.Kind.PARAGRAPH -> BookBlock.Paragraph(
                    spans = cleaned,
                    alignment = block.alignment,
                    dir = block.dir
                )
            }
            targetBlockList().add(built)
        }

        fun appendInlineText(text: String) {
            if (text.isEmpty()) return
            val top = styleStack.last()
            val normalized = if (top.isPre) text else text.replace(Regex("""\s+"""), " ")
            if (normalized.isEmpty()) return

            val span = TextSpan(
                text = normalized,
                bold = top.bold,
                italic = top.italic,
                underline = top.underline,
                linkTarget = top.linkTarget,
                footnoteRefId = top.footnoteRefId,
                language = top.language
            )

            val cellSpans = currentCellSpans
            if (cellSpans != null) {
                mergeOrAppendSpan(cellSpans, span)
                return
            }

            if (activeBlock == null) {
                if (normalized.isBlank()) return
                activeBlock = PendingBlock(
                    kind = PendingBlock.Kind.PARAGRAPH,
                    alignment = top.alignment,
                    dir = top.dir
                )
            }
            activeBlock?.let { mergeOrAppendSpan(it.spans, span) }
        }

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    currentDepth++
                    val tag = parser.name.localName()
                    if (skippedSubtreeDepth > 0) {
                        event = parser.next()
                        continue
                    }
                    if (tag in SKIPPED_TAGS) {
                        skippedSubtreeDepth = currentDepth
                        event = parser.next()
                        continue
                    }

                    val parent = styleStack.last()
                    val langAttr = findAttr(parser, "lang", "xml:lang")?.trim()?.ifBlank { null }
                    if (tag == "html" && langAttr != null && detectedDocLang == null) {
                        detectedDocLang = langAttr
                    }
                    val dirAttr = parseDirection(findAttr(parser, "dir")) ?: parent.dir
                    val alignAttr = parseAlignment(findAttr(parser, "align"), findAttr(parser, "style"))
                        ?: parent.alignment

                    val epubType = findAttr(parser, "epub:type", "type", "role")?.lowercase(Locale.ROOT)
                    val classAttr = findAttr(parser, "class")?.lowercase(Locale.ROOT)
                    val idAttr = findAttr(parser, "id")?.trim()?.ifBlank { null }
                    val hrefAttr = findAttr(parser, "href")?.trim()?.ifBlank { null }

                    val isNoteRef = tag == "a" && (
                        epubType?.contains("noteref") == true ||
                            classAttr?.contains("noteref") == true ||
                            parent.tag == "sup"
                        )
                    val noteRefId = when {
                        isNoteRef -> hrefAttr?.substringAfter('#')?.ifBlank { null } ?: idAttr ?: "note"
                        else -> parent.footnoteRefId
                    }

                    val frame = StyleFrame(
                        tag = tag,
                        bold = parent.bold || tag == "b" || tag == "strong",
                        italic = parent.italic || tag == "i" || tag == "em" || tag == "cite",
                        underline = parent.underline || tag == "u" || tag == "ins" || tag == "a",
                        linkTarget = if (tag == "a" && hrefAttr != null) hrefAttr else parent.linkTarget,
                        footnoteRefId = noteRefId,
                        language = langAttr ?: parent.language,
                        dir = dirAttr,
                        alignment = alignAttr,
                        isPre = parent.isPre || tag == "pre"
                    )
                    styleStack.addLast(frame)

                    if (tag == "body") {
                        inBody = true
                    } else if (inBody) {
                        val isFootnoteContainer = (tag == "aside" || tag == "section" || tag == "div") &&
                            activeFootnoteId == null &&
                            (
                                epubType?.contains("footnote") == true ||
                                    epubType?.contains("endnote") == true ||
                                    epubType?.contains("rearnote") == true ||
                                    classAttr?.contains("footnote") == true
                                )

                        if (isFootnoteContainer) {
                            flushActiveBlock()
                            activeFootnoteId = idAttr ?: "note"
                            activeFootnoteDepth = currentDepth
                            footnoteBlocks = mutableListOf()
                        } else if (!inTable) {
                            when (tag) {
                                "h1", "h2", "h3", "h4", "h5", "h6" -> {
                                    flushActiveBlock()
                                    activeBlock = PendingBlock(
                                        kind = PendingBlock.Kind.HEADING,
                                        level = tag.drop(1).toIntOrNull() ?: 1,
                                        alignment = frame.alignment,
                                        dir = frame.dir
                                    )
                                }
                                "p", "blockquote", "pre" -> {
                                    flushActiveBlock()
                                    activeBlock = PendingBlock(
                                        kind = PendingBlock.Kind.PARAGRAPH,
                                        alignment = frame.alignment,
                                        dir = frame.dir
                                    )
                                }
                                "li" -> {
                                    flushActiveBlock()
                                    activeBlock = PendingBlock(
                                        kind = PendingBlock.Kind.PARAGRAPH,
                                        alignment = frame.alignment,
                                        dir = frame.dir
                                    ).apply {
                                        spans.add(TextSpan(text = "• ", language = frame.language))
                                    }
                                }
                                "div" -> {
                                    flushActiveBlock()
                                }
                                "br" -> appendInlineText("\n")
                                "hr" -> {
                                    flushActiveBlock()
                                    targetBlockList().add(BookBlock.Separator)
                                }
                                "img", "image" -> {
                                    val src = findAttr(parser, "src", "xlink:href", "href")?.trim()
                                    val alt = findAttr(parser, "alt", "title")?.trim()?.ifBlank { null }
                                    if (!src.isNullOrBlank()) {
                                        flushActiveBlock()
                                        val resolvedPath = resolveRelativeHref(entryDir, src)
                                        val imgBytes = imageLoader(resolvedPath)
                                        targetBlockList().add(
                                            BookBlock.Image(
                                                bytes = imgBytes,
                                                uri = resolvedPath,
                                                alt = alt
                                            )
                                        )
                                    }
                                }
                                "table" -> {
                                    flushActiveBlock()
                                    inTable = true
                                    tableDepth = currentDepth
                                    tableRows = mutableListOf()
                                }
                            }
                        } else {
                            when (tag) {
                                "tr" -> {
                                    currentRowCells = mutableListOf()
                                    currentRowHeader = false
                                }
                                "th", "td" -> {
                                    if (tag == "th") currentRowHeader = true
                                    currentCellSpans = mutableListOf()
                                    currentCellAlignment = frame.alignment
                                }
                                "br" -> appendInlineText("\n")
                            }
                        }
                    }
                }

                XmlPullParser.TEXT -> {
                    if (skippedSubtreeDepth == 0 && inBody) {
                        val txt = parser.text
                        if (!txt.isNullOrEmpty()) {
                            appendInlineText(txt)
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    val tag = parser.name.localName()
                    if (skippedSubtreeDepth > 0) {
                        if (currentDepth == skippedSubtreeDepth) {
                            skippedSubtreeDepth = 0
                        }
                        currentDepth--
                        event = parser.next()
                        continue
                    }

                    if (inBody) {
                        if (inTable) {
                            when (tag) {
                                "th", "td" -> {
                                    val spans = cleanSpans(currentCellSpans.orEmpty())
                                    currentRowCells?.add(TableCell(spans = spans, alignment = currentCellAlignment))
                                    currentCellSpans = null
                                }
                                "tr" -> {
                                    val cells = currentRowCells.orEmpty()
                                    if (cells.any { it.toPlainText().isNotBlank() }) {
                                        tableRows?.add(TableRow(cells = cells, isHeader = currentRowHeader))
                                    }
                                    currentRowCells = null
                                }
                                "table" -> if (currentDepth == tableDepth) {
                                    val rows = tableRows.orEmpty()
                                    if (rows.isNotEmpty()) {
                                        targetBlockList().add(BookBlock.Table(rows = rows))
                                    }
                                    inTable = false
                                    tableDepth = -1
                                    tableRows = null
                                }
                            }
                        } else {
                            when (tag) {
                                "h1", "h2", "h3", "h4", "h5", "h6", "p", "blockquote", "pre", "li", "div" -> {
                                    flushActiveBlock()
                                }
                                "body" -> {
                                    flushActiveBlock()
                                    inBody = false
                                }
                            }
                        }

                        if (activeFootnoteId != null && currentDepth == activeFootnoteDepth) {
                            flushActiveBlock()
                            val inner = footnoteBlocks.orEmpty()
                            if (inner.isNotEmpty()) {
                                rootBlocks.add(BookBlock.Footnote(id = activeFootnoteId, blocks = inner))
                            }
                            activeFootnoteId = null
                            activeFootnoteDepth = -1
                            footnoteBlocks = null
                        }
                    }

                    if (styleStack.size > 1) {
                        styleStack.removeLast()
                    }
                    currentDepth--
                }
            }
            event = parser.next()
        }

        flushActiveBlock()
        return rootBlocks to detectedDocLang
    }

    private fun mergeOrAppendSpan(list: MutableList<TextSpan>, span: TextSpan) {
        val last = list.lastOrNull()
        if (last != null &&
            last.bold == span.bold &&
            last.italic == span.italic &&
            last.underline == span.underline &&
            last.linkTarget == span.linkTarget &&
            last.footnoteRefId == span.footnoteRefId &&
            last.language == span.language
        ) {
            list[list.lastIndex] = last.copy(text = last.text + span.text)
        } else {
            list.add(span)
        }
    }

    private fun cleanSpans(spans: List<TextSpan>): List<TextSpan> {
        if (spans.isEmpty()) return emptyList()
        val result = spans.toMutableList()
        // Trim leading whitespace on first span
        while (result.isNotEmpty()) {
            val trimmed = result[0].text.trimStart()
            if (trimmed.isEmpty()) {
                result.removeAt(0)
            } else {
                result[0] = result[0].copy(text = trimmed)
                break
            }
        }
        // Trim trailing whitespace on last span
        while (result.isNotEmpty()) {
            val lastIdx = result.lastIndex
            val trimmed = result[lastIdx].text.trimEnd()
            if (trimmed.isEmpty()) {
                result.removeAt(lastIdx)
            } else {
                result[lastIdx] = result[lastIdx].copy(text = trimmed)
                break
            }
        }
        return result
    }

    private fun fallbackHtmlBlocks(rawHtml: String, defaultLanguage: String?): List<BookBlock> {
        val bodyOnly = Regex("""<body\b[^>]*>(.*)</body>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(rawHtml)?.groupValues?.getOrNull(1) ?: rawHtml
        val stripped = bodyOnly
            .replace(Regex("""<head\b[^>]*>.*?</head>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
            .replace(Regex("""<style\b[^>]*>.*?</style>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
            .replace(Regex("""<script\b[^>]*>.*?</script>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
            .replace(Regex("""<img\b[^>]*alt\s*=\s*["']([^"']+)["'][^>]*>""", RegexOption.IGNORE_CASE)) { m ->
                val alt = m.groupValues[1].trim()
                if (alt.isNotEmpty()) "\n[$alt]\n" else ""
            }
        val plain = runCatching {
            Html.fromHtml(stripped, Html.FROM_HTML_MODE_COMPACT).toString()
        }.getOrElse {
            stripped
                .replace(Regex("""</?(p|div|h[1-6]|li|tr|blockquote|br)\b[^>]*>""", RegexOption.IGNORE_CASE), "\n")
                .replace(Regex("""<[^>]+>"""), "")
        }
            .replace('\uFFFC', ' ')
            .replace("\r\n", "\n")
            .replace(Regex("""[ \t]+\n"""), "\n")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()

        if (plain.isEmpty()) return emptyList()
        return plain.split(Regex("""\n{2,}"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { para ->
                BookBlock.Paragraph(
                    spans = listOf(TextSpan(text = para, language = defaultLanguage)),
                    dir = BlockDirection.AUTO
                )
            }
    }

    private fun decodeXhtmlBytes(bytes: ByteArray): String {
        val prefix = String(bytes, 0, minOf(bytes.size, 512), Charsets.US_ASCII)
        val encMatch = Regex("""encoding\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(prefix)
        val charset = encMatch?.groupValues?.getOrNull(1)
            ?.let { runCatching { Charset.forName(it) }.getOrNull() }
            ?: Charsets.UTF_8
        return String(bytes, charset)
    }

    private fun preprocessHtmlEntities(raw: String): String {
        val trimmed = raw.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        val withoutDoctype = trimmed.replace(Regex("""<!DOCTYPE\b[^>]*>""", RegexOption.IGNORE_CASE), "")
            .trimStart()
        return withoutDoctype
            .replace("&nbsp;", "&#160;")
            .replace("&mdash;", "&#8212;")
            .replace("&ndash;", "&#8211;")
            .replace("&rsquo;", "&#8217;")
            .replace("&lsquo;", "&#8216;")
            .replace("&rdquo;", "&#8221;")
            .replace("&ldquo;", "&#8220;")
            .replace("&hellip;", "&#8230;")
            .replace("&copy;", "&#169;")
            .replace("&laquo;", "&#171;")
            .replace("&raquo;", "&#187;")
    }

    private fun resolveRelativeHref(baseDir: String, rawHref: String): String {
        val withoutFragment = rawHref.substringBefore('#').trim()
        val decoded = if ('%' in withoutFragment) {
            runCatching { URLDecoder.decode(withoutFragment, "UTF-8") }.getOrDefault(withoutFragment)
        } else {
            withoutFragment
        }
        val combined = if (baseDir.isBlank()) decoded else "$baseDir/$decoded"
        return ZipSourceHelper.normalizeZipPath(combined)
    }

    private fun parseDirection(raw: String?): BlockDirection? = when (raw?.trim()?.lowercase(Locale.ROOT)) {
        "rtl" -> BlockDirection.RTL
        "ltr" -> BlockDirection.LTR
        "auto" -> BlockDirection.AUTO
        else -> null
    }

    private fun parseAlignment(alignAttr: String?, styleAttr: String?): BlockAlignment? {
        val styleAlign = styleAttr?.let {
            Regex("""text-align\s*:\s*(left|right|center|justify|start|end)""", RegexOption.IGNORE_CASE)
                .find(it)?.groupValues?.getOrNull(1)
        }
        return when ((styleAlign ?: alignAttr)?.trim()?.lowercase(Locale.ROOT)) {
            "center" -> BlockAlignment.CENTER
            "justify" -> BlockAlignment.JUSTIFY
            "right", "end" -> BlockAlignment.END
            "left", "start" -> BlockAlignment.START
            else -> null
        }
    }

    private fun findAttr(parser: XmlPullParser, vararg names: String): String? {
        for (target in names) {
            for (i in 0 until parser.attributeCount) {
                val attrName = parser.getAttributeName(i)
                if (attrName.equals(target, ignoreCase = true) ||
                    attrName.substringAfter(':').equals(target.substringAfter(':'), ignoreCase = true)
                ) {
                    return parser.getAttributeValue(i)
                }
            }
        }
        return null
    }

    private fun String.localName(): String = substringAfter(':').lowercase(Locale.ROOT)

    private val SKIPPED_TAGS = setOf("head", "style", "script", "title")
}
