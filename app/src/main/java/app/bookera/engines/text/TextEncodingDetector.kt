package app.bookera.engines.text

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

data class DetectedTextEncoding(
    val charset: Charset,
    val bomLength: Int,
    val likelyArabic: Boolean
)

object TextEncodingDetector {

    private val WINDOWS_1256: Charset = Charset.forName("windows-1256")
    private val WINDOWS_1252: Charset = Charset.forName("windows-1252")

    fun detect(sample: ByteArray, isTruncatedSample: Boolean = false): DetectedTextEncoding {
        if (sample.size >= 3 &&
            sample[0] == 0xEF.toByte() &&
            sample[1] == 0xBB.toByte() &&
            sample[2] == 0xBF.toByte()
        ) {
            val preview = String(sample, 3, sample.size - 3, Charsets.UTF_8)
            return DetectedTextEncoding(
                charset = Charsets.UTF_8,
                bomLength = 3,
                likelyArabic = containsSubstantialArabic(preview)
            )
        }

        if (sample.size >= 2 && sample[0] == 0xFF.toByte() && sample[1] == 0xFE.toByte()) {
            val evenLen = ((sample.size - 2) / 2) * 2
            val preview = String(sample, 2, evenLen, Charsets.UTF_16LE)
            return DetectedTextEncoding(
                charset = Charsets.UTF_16LE,
                bomLength = 2,
                likelyArabic = containsSubstantialArabic(preview)
            )
        }

        if (sample.size >= 2 && sample[0] == 0xFE.toByte() && sample[1] == 0xFF.toByte()) {
            val evenLen = ((sample.size - 2) / 2) * 2
            val preview = String(sample, 2, evenLen, Charsets.UTF_16BE)
            return DetectedTextEncoding(
                charset = Charsets.UTF_16BE,
                bomLength = 2,
                likelyArabic = containsSubstantialArabic(preview)
            )
        }

        val utf8CheckLen = trimTrailingIncompleteUtf8(sample, isTruncatedSample)
        if (isValidUtf8(sample, utf8CheckLen)) {
            val preview = String(sample, 0, utf8CheckLen, Charsets.UTF_8)
            return DetectedTextEncoding(
                charset = Charsets.UTF_8,
                bomLength = 0,
                likelyArabic = containsSubstantialArabic(preview)
            )
        }

        // Legacy 8-bit fallback: Windows-1256 if Arabic letter patterns are present, else Windows-1252
        val win1256Preview = String(sample, WINDOWS_1256)
        if (looksLikeWindows1256Arabic(sample, win1256Preview)) {
            return DetectedTextEncoding(
                charset = WINDOWS_1256,
                bomLength = 0,
                likelyArabic = true
            )
        }

        return DetectedTextEncoding(
            charset = WINDOWS_1252,
            bomLength = 0,
            likelyArabic = false
        )
    }

    private fun trimTrailingIncompleteUtf8(bytes: ByteArray, isTruncatedSample: Boolean): Int {
        if (!isTruncatedSample || bytes.isEmpty()) return bytes.size
        var end = bytes.size
        var contCount = 0
        while (end > 0 && contCount < 3 && (bytes[end - 1].toInt() and 0xC0) == 0x80) {
            end--
            contCount++
        }
        if (end > 0) {
            val lead = bytes[end - 1].toInt() and 0xFF
            val expectedSeqLen = when {
                (lead and 0xE0) == 0xC0 -> 2
                (lead and 0xF0) == 0xE0 -> 3
                (lead and 0xF8) == 0xF0 -> 4
                else -> 1
            }
            if (expectedSeqLen > 1 && (contCount + 1) < expectedSeqLen) {
                return end - 1
            }
        }
        return bytes.size
    }

    private fun isValidUtf8(bytes: ByteArray, length: Int): Boolean {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes, 0, length))
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun looksLikeWindows1256Arabic(raw: ByteArray, decoded1256: String): Boolean {
        var highBytes = 0
        for (b in raw) {
            if ((b.toInt() and 0x80) != 0) highBytes++
        }
        if (highBytes == 0) return false

        var arabicLetters = 0
        var consecutiveArabicPairs = 0
        var prevArabic = false
        for (ch in decoded1256) {
            val isArabicLetter = ch in '\u0621'..'\u064A'
            if (isArabicLetter) {
                arabicLetters++
                if (prevArabic) consecutiveArabicPairs++
            }
            prevArabic = isArabicLetter
        }

        if (arabicLetters < 2) return false
        return consecutiveArabicPairs >= 1 || arabicLetters * 10 >= highBytes * 4
    }

    private fun containsSubstantialArabic(text: String): Boolean {
        var arabicLetters = 0
        for (ch in text) {
            if (ch in '\u0621'..'\u064A') {
                arabicLetters++
                if (arabicLetters >= 3) return true
            }
        }
        return false
    }
}
