package app.bookera.engines.model

import app.bookera.domain.reader.ReaderTextUtils

enum class BlockAlignment {
    START,
    CENTER,
    END,
    JUSTIFY
}

enum class BlockDirection {
    AUTO,
    LTR,
    RTL
}

data class TextSpan(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val linkTarget: String? = null,
    val footnoteRefId: String? = null,
    val language: String? = null
)

data class TableCell(
    val spans: List<TextSpan>,
    val alignment: BlockAlignment = BlockAlignment.START
) {
    fun toPlainText(): String = spans.joinToString(separator = "") { it.text }
}

data class TableRow(
    val cells: List<TableCell>,
    val isHeader: Boolean = false
) {
    fun toPlainText(): String =
        cells.joinToString(separator = " | ") { it.toPlainText().trim() }
}

sealed interface BookBlock {
    data class Heading(
        val level: Int,
        val spans: List<TextSpan>,
        val alignment: BlockAlignment = BlockAlignment.START,
        val dir: BlockDirection = BlockDirection.AUTO
    ) : BookBlock

    data class Paragraph(
        val spans: List<TextSpan>,
        val alignment: BlockAlignment = BlockAlignment.START,
        val dir: BlockDirection = BlockDirection.AUTO
    ) : BookBlock

    data class Image(
        val bytes: ByteArray? = null,
        val uri: String? = null,
        val alt: String? = null
    ) : BookBlock {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Image) return false
            if (bytes != null) {
                if (other.bytes == null || !bytes.contentEquals(other.bytes)) return false
            } else if (other.bytes != null) {
                return false
            }
            return uri == other.uri && alt == other.alt
        }

        override fun hashCode(): Int {
            var result = bytes?.contentHashCode() ?: 0
            result = 31 * result + (uri?.hashCode() ?: 0)
            result = 31 * result + (alt?.hashCode() ?: 0)
            return result
        }
    }

    data class Table(
        val rows: List<TableRow>
    ) : BookBlock

    data class Footnote(
        val id: String,
        val blocks: List<BookBlock>
    ) : BookBlock

    data object Separator : BookBlock
}

data class BookUnit(
    val id: String,
    val href: String = id,
    val title: String? = null,
    val blocks: List<BookBlock>,
    val language: String? = null
) {
    fun toPlainText(): String = BookModelText.unitToPlainText(this)
}

data class BookDocument(
    val units: List<BookUnit>,
    val title: String? = null,
    val language: String? = null
) {
    fun toPlainText(): String = units.joinToString(separator = "\n\n") { it.toPlainText() }

    fun isPredominantlyRtl(): Boolean {
        val lang = language?.lowercase()
        if (lang != null && (lang == "ar" || lang.startsWith("ar-") || lang.startsWith("ar_"))) {
            return true
        }
        val sample = buildString {
            for (unit in units) {
                append(unit.toPlainText())
                if (length >= 4000) break
            }
        }
        return ReaderTextUtils.containsPredominantlyArabic(sample)
    }
}

data class BlockTextRange(
    val blockIndex: Int,
    val startOffset: Int,
    val endOffset: Int,
    val text: String
)

object BookModelText {
    private const val BLOCK_SEPARATOR = "\n\n"

    fun blockToPlainText(block: BookBlock): String = when (block) {
        is BookBlock.Heading -> block.spans.joinToString(separator = "") { it.text }
        is BookBlock.Paragraph -> block.spans.joinToString(separator = "") { it.text }
        is BookBlock.Image -> {
            val altText = block.alt?.trim().orEmpty()
            if (altText.isNotEmpty()) "[$altText]" else ""
        }
        is BookBlock.Table -> block.rows
            .map { it.toPlainText().trim() }
            .filter { it.isNotEmpty() }
            .joinToString(separator = "\n")
        is BookBlock.Footnote -> {
            val inner = block.blocks
                .map { blockToPlainText(it).trim() }
                .filter { it.isNotEmpty() }
                .joinToString(separator = "\n")
            if (inner.isNotEmpty()) "[${block.id}] $inner" else ""
        }
        BookBlock.Separator -> "---"
    }

    fun unitBlockRanges(unit: BookUnit): Pair<String, List<BlockTextRange>> {
        val sb = StringBuilder()
        val ranges = ArrayList<BlockTextRange>(unit.blocks.size)
        unit.blocks.forEachIndexed { index, block ->
            val text = blockToPlainText(block)
            if (text.isNotEmpty()) {
                if (sb.isNotEmpty()) {
                    sb.append(BLOCK_SEPARATOR)
                }
                val start = sb.length
                sb.append(text)
                val end = sb.length
                ranges.add(BlockTextRange(index, start, end, text))
            } else {
                val pos = sb.length
                ranges.add(BlockTextRange(index, pos, pos, ""))
            }
        }
        return sb.toString() to ranges
    }

    fun unitToPlainText(unit: BookUnit): String = unitBlockRanges(unit).first
}
