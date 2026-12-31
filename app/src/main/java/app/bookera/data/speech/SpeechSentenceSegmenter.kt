package app.bookera.data.speech

import java.util.Locale

data class SpokenSentence(
    val index: Int,
    val unitIndex: Int,
    val text: String,
    val startOffset: Int,
    val endOffset: Int,
    val locale: Locale
)

object SpeechSentenceSegmenter {

    private val closingWrapperChars = charArrayOf('"', '\'', '”', '’', '»', ')', ']', '}')
    // Languages also written in other letters (ku, pa, ms) count only when their tag says Arabic script.
    private val arabicScriptLanguages = setOf("ar", "fa", "ur", "ps", "ckb", "sd", "ug", "ks")
    private val sentenceDelimiterChars = charArrayOf('.', '!', '?', '؟', '؛', '،', '…')

    fun normalizeExplicitLocale(languageTag: String?): Locale? {
        val raw = languageTag?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val lower = raw.lowercase(Locale.ROOT)
        if (lower == "und" || lower == "unknown" || lower == "none") return null
        val normalized = raw.replace('_', '-')
        val locale = Locale.forLanguageTag(normalized)
        val lang = locale.language.lowercase(Locale.ROOT)
        if (lang.isBlank() || lang == "und") return null
        return locale
    }

    fun detectParagraphLocale(text: String): Locale {
        val (arabic, other) = countLetters(text)
        return if (arabic > 0 && arabic >= other) Locale.forLanguageTag("ar") else Locale.ENGLISH
    }

    /** Arabic letters and digits, and the letters of every other script. */
    private fun countLetters(text: String): Pair<Int, Int> {
        var arabic = 0
        var other = 0
        for (ch in text) {
            val code = ch.code
            val isArabic = code in 0x0600..0x06FF ||
                code in 0x0750..0x077F ||
                code in 0x08A0..0x08FF ||
                code in 0xFB50..0xFDFF ||
                code in 0xFE70..0xFEFF
            when {
                isArabic && ch.isLetterOrDigit() -> arabic++
                !isArabic && ch.isLetter() -> other++
            }
        }
        return arabic to other
    }

    fun resolveLocale(
        paragraphText: String,
        bookLanguage: String?,
        unitLanguage: String?
    ): Locale {
        val explicit = normalizeExplicitLocale(unitLanguage) ?: normalizeExplicitLocale(bookLanguage)
            ?: return detectParagraphLocale(paragraphText)
        // A voice for another script skips Arabic text without a sound, so a mostly Arabic paragraph
        // wins over the book's tag. A quoted Arabic word doesn't.
        val readsArabic = explicit.language in arabicScriptLanguages || explicit.script == "Arab"
        val (arabic, other) = countLetters(paragraphText)
        return if (readsArabic || arabic <= other) explicit else Locale.forLanguageTag("ar")
    }

    fun segmentUnit(
        unitText: String,
        unitIndex: Int,
        bookLanguage: String? = null,
        unitLanguage: String? = null,
        maxChunkLength: Int = 3500
    ): List<SpokenSentence> {
        if (unitText.isBlank()) return emptyList()
        val safeMaxChunk = maxChunkLength.coerceAtLeast(100)
        val result = mutableListOf<SpokenSentence>()

        var cursor = 0
        val totalLen = unitText.length
        while (cursor < totalLen) {
            while (cursor < totalLen && (unitText[cursor] == '\n' || unitText[cursor] == '\r')) {
                cursor++
            }
            if (cursor >= totalLen) break

            val paraStart = cursor
            while (cursor < totalLen && unitText[cursor] != '\n' && unitText[cursor] != '\r') {
                cursor++
            }
            val paraEnd = cursor
            val paraRaw = unitText.substring(paraStart, paraEnd)
            if (paraRaw.isBlank()) continue

            val paraLocale = resolveLocale(paraRaw, bookLanguage, unitLanguage)
            splitParagraphIntoSentences(
                fullText = unitText,
                paraStart = paraStart,
                paraEnd = paraEnd,
                unitIndex = unitIndex,
                locale = paraLocale,
                maxChunkLength = safeMaxChunk,
                out = result
            )
        }

        return result.mapIndexed { idx, item -> item.copy(index = idx) }
    }

    fun findSentenceIndexForOffset(sentences: List<SpokenSentence>, charOffset: Int): Int {
        if (sentences.isEmpty()) return 0
        val clamped = charOffset.coerceAtLeast(0)
        val direct = sentences.indexOfFirst { clamped in it.startOffset..it.endOffset }
        if (direct >= 0) return direct
        val upcoming = sentences.indexOfFirst { it.startOffset >= clamped }
        return if (upcoming >= 0) upcoming else sentences.lastIndex
    }

    private fun splitParagraphIntoSentences(
        fullText: String,
        paraStart: Int,
        paraEnd: Int,
        unitIndex: Int,
        locale: Locale,
        maxChunkLength: Int,
        out: MutableList<SpokenSentence>
    ) {
        var segStart = paraStart
        var i = paraStart
        while (i < paraEnd) {
            val ch = fullText[i]
            val isDelimiter = ch in sentenceDelimiterChars && shouldBreakAtPunctuation(fullText, i, paraEnd)
            if (isDelimiter) {
                var splitEnd = i + 1
                while (splitEnd < paraEnd && fullText[splitEnd] in sentenceDelimiterChars) {
                    splitEnd++
                }
                while (splitEnd < paraEnd && fullText[splitEnd] in closingWrapperChars) {
                    splitEnd++
                }
                appendTrimmedRanges(
                    fullText = fullText,
                    rawStart = segStart,
                    rawEnd = splitEnd,
                    unitIndex = unitIndex,
                    locale = locale,
                    maxChunkLength = maxChunkLength,
                    out = out
                )
                segStart = splitEnd
                i = splitEnd
            } else {
                i++
            }
        }
        if (segStart < paraEnd) {
            appendTrimmedRanges(
                fullText = fullText,
                rawStart = segStart,
                rawEnd = paraEnd,
                unitIndex = unitIndex,
                locale = locale,
                maxChunkLength = maxChunkLength,
                out = out
            )
        }
    }

    private fun shouldBreakAtPunctuation(text: String, index: Int, paraEnd: Int): Boolean {
        val ch = text[index]
        if (ch == '.') {
            val prev = if (index > 0) text[index - 1] else null
            val next = if (index + 1 < paraEnd) text[index + 1] else null
            // Avoid splitting decimal numbers like 3.14 or domains/identifiers without following space
            if (prev != null && prev.isDigit() && next != null && next.isDigit()) {
                return false
            }
            if (next != null && !next.isWhitespace() && next !in closingWrapperChars && next !in sentenceDelimiterChars) {
                return false
            }
        }
        return true
    }

    private fun appendTrimmedRanges(
        fullText: String,
        rawStart: Int,
        rawEnd: Int,
        unitIndex: Int,
        locale: Locale,
        maxChunkLength: Int,
        out: MutableList<SpokenSentence>
    ) {
        var start = rawStart
        var end = rawEnd
        while (start < end && fullText[start].isWhitespace()) start++
        while (end > start && fullText[end - 1].isWhitespace()) end--
        if (end <= start) return

        val slice = fullText.substring(start, end)
        if (!slice.any { Character.isLetterOrDigit(it) }) return

        if (end - start <= maxChunkLength) {
            out.add(
                SpokenSentence(
                    index = out.size,
                    unitIndex = unitIndex,
                    text = slice,
                    startOffset = start,
                    endOffset = end,
                    locale = locale
                )
            )
            return
        }

        // Split oversized sentence on whitespace preserving exact offsets
        var chunkStart = start
        while (chunkStart < end) {
            val maxEnd = (chunkStart + maxChunkLength).coerceAtMost(end)
            var splitAt = maxEnd
            if (maxEnd < end) {
                var back = maxEnd
                while (back > chunkStart && !fullText[back].isWhitespace()) {
                    back--
                }
                if (back > chunkStart) {
                    splitAt = back
                }
            }
            var trimmedStart = chunkStart
            var trimmedEnd = splitAt
            while (trimmedStart < trimmedEnd && fullText[trimmedStart].isWhitespace()) trimmedStart++
            while (trimmedEnd > trimmedStart && fullText[trimmedEnd - 1].isWhitespace()) trimmedEnd--
            if (trimmedEnd > trimmedStart) {
                val sub = fullText.substring(trimmedStart, trimmedEnd)
                if (sub.any { Character.isLetterOrDigit(it) }) {
                    out.add(
                        SpokenSentence(
                            index = out.size,
                            unitIndex = unitIndex,
                            text = sub,
                            startOffset = trimmedStart,
                            endOffset = trimmedEnd,
                            locale = locale
                        )
                    )
                }
            }
            chunkStart = splitAt
            while (chunkStart < end && fullText[chunkStart].isWhitespace()) {
                chunkStart++
            }
        }
    }
}
