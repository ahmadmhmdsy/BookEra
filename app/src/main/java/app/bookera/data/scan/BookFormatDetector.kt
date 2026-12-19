package app.bookera.data.scan

import app.bookera.core.contracts.BookFormat
import java.io.InputStream
import java.nio.charset.Charset
import java.util.Locale
import java.util.zip.ZipInputStream

val COMING_SOON_FORMATS: Set<BookFormat> = setOf(
    BookFormat.MOBI,
    BookFormat.AZW3,
    BookFormat.DJVU,
    BookFormat.DOC,
    BookFormat.RTF,
    BookFormat.ODT,
    BookFormat.CHM,
    BookFormat.CBR
)

fun BookFormat.isComingSoon(): Boolean = this in COMING_SOON_FORMATS

object BookFormatDetector {

    private val supportedExtensions = setOf(
        "epub", "pdf", "txt", "fb2", "docx", "cbz",
        "mobi", "azw3", "azw", "prc", "kf8",
        "djvu", "djv", "doc", "rtf", "odt", "chm", "cbr"
    )

    private val nonBookExtensions = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "svg", "heic", "ico",
        "mp3", "m4a", "aac", "wav", "flac", "ogg", "opus",
        "mp4", "mkv", "avi", "mov", "webm", "3gp",
        "apk", "aab", "apks", "xapk", "so", "dex", "jar", "class",
        "db", "sqlite", "sqlite-wal", "sqlite-shm", "realm",
        "nomedia", "tmp", "bak", "part", "crdownload", "download",
        "json", "yaml", "yml", "ini", "cfg", "conf", "properties", "log",
        "html", "htm", "css", "js", "ts", "xml",
        "ttf", "otf", "woff", "woff2"
    )

    fun isCandidateFileName(displayName: String, allowAnyExtension: Boolean = false): Boolean {
        if (displayName.isBlank() || displayName.startsWith(".")) return false
        val lower = displayName.lowercase(Locale.ROOT)
        if (lower.endsWith(".fb2.zip")) return true
        val ext = extensionOf(lower) ?: return true // extensionless files inspected via magic bytes
        if (ext in supportedExtensions || ext == "zip") return true
        if (allowAnyExtension) return true
        return ext !in nonBookExtensions
    }

    fun detectFormat(
        displayName: String,
        headerBytes: ByteArray,
        openStream: (() -> InputStream?)? = null
    ): BookFormat {
        val lowerName = displayName.lowercase(Locale.ROOT)
        val compoundFb2Zip = lowerName.endsWith(".fb2.zip")
        val ext = if (compoundFb2Zip) "fb2.zip" else extensionOf(lowerName)

        detectByNonZipMagic(headerBytes, ext)?.let { return it }

        if (isZipHeader(headerBytes)) {
            detectZipSubtype(headerBytes, ext, openStream)?.let { return it }
            // Valid ZIP container with recognized document extension fallback
            formatFromExtension(ext)?.let { return it }
            return BookFormat.UNKNOWN
        }

        // Plain text and non-ZIP fallback by extension when no conflicting binary magic was found
        if (ext != null && ext != "zip") {
            formatFromExtension(ext)?.let { return it }
        }

        return BookFormat.UNKNOWN
    }

    fun formatFromExtension(ext: String?): BookFormat? = when (ext?.lowercase(Locale.ROOT)) {
        "epub" -> BookFormat.EPUB
        "pdf" -> BookFormat.PDF
        "txt" -> BookFormat.TXT
        "fb2", "fb2.zip" -> BookFormat.FB2
        "docx" -> BookFormat.DOCX
        "cbz" -> BookFormat.CBZ
        "mobi", "prc", "azw" -> BookFormat.MOBI
        "azw3", "kf8" -> BookFormat.AZW3
        "djvu", "djv" -> BookFormat.DJVU
        "doc" -> BookFormat.DOC
        "rtf" -> BookFormat.RTF
        "odt" -> BookFormat.ODT
        "chm" -> BookFormat.CHM
        "cbr" -> BookFormat.CBR
        else -> null
    }

    fun titleFromDisplayName(displayName: String): String {
        val lower = displayName.lowercase(Locale.ROOT)
        val stem = when {
            lower.endsWith(".fb2.zip") -> displayName.dropLast(".fb2.zip".length)
            '.' in displayName -> displayName.substringBeforeLast('.')
            else -> displayName
        }.trim()
        return stem.ifEmpty { displayName }
    }

    private fun extensionOf(lowerName: String): String? {
        val dot = lowerName.lastIndexOf('.')
        if (dot <= 0 || dot == lowerName.lastIndex) return null
        return lowerName.substring(dot + 1)
    }

    private fun detectByNonZipMagic(header: ByteArray, ext: String?): BookFormat? {
        if (header.size >= 5 && startsWithAscii(header, 0, "%PDF-")) {
            return BookFormat.PDF
        }
        if (header.size >= 16 &&
            startsWithAscii(header, 0, "AT&TFORM") &&
            (startsWithAscii(header, 12, "DJVU") ||
                startsWithAscii(header, 12, "DJVM") ||
                startsWithAscii(header, 12, "PM44") ||
                startsWithAscii(header, 12, "BM44"))
        ) {
            return BookFormat.DJVU
        }
        if (header.size >= 4 && startsWithAscii(header, 0, "ITSF")) {
            return BookFormat.CHM
        }
        if (header.size >= 7 &&
            header[0] == 0x52.toByte() &&
            header[1] == 0x61.toByte() &&
            header[2] == 0x72.toByte() &&
            header[3] == 0x21.toByte() &&
            header[4] == 0x1A.toByte() &&
            header[5] == 0x07.toByte()
        ) {
            return BookFormat.CBR
        }
        if (header.size >= 8 &&
            header[0] == 0xD0.toByte() &&
            header[1] == 0xCF.toByte() &&
            header[2] == 0x11.toByte() &&
            header[3] == 0xE0.toByte() &&
            header[4] == 0xA1.toByte() &&
            header[5] == 0xB1.toByte() &&
            header[6] == 0x1A.toByte() &&
            header[7] == 0xE1.toByte()
        ) {
            return BookFormat.DOC
        }
        if (startsWithRtf(header)) {
            return BookFormat.RTF
        }
        if (header.size >= 68 &&
            (startsWithAscii(header, 60, "BOOKMOBI") || startsWithAscii(header, 60, "TEXtREAd"))
        ) {
            return classifyPalmBook(header, ext)
        }
        if (looksLikeFictionBookXml(header)) {
            return BookFormat.FB2
        }
        return null
    }

    private fun classifyPalmBook(header: ByteArray, ext: String?): BookFormat {
        if (ext == "azw3" || ext == "kf8") return BookFormat.AZW3
        if (ext == "mobi" || ext == "prc") return BookFormat.MOBI

        // Inspect record 0 MOBI header if present within headerBytes
        if (header.size >= 82) {
            val record0Offset = readUInt32BE(header, 78).toInt()
            if (record0Offset in 68 until (header.size - 40) &&
                startsWithAscii(header, record0Offset + 16, "MOBI")
            ) {
                val mobiVersion = readUInt32BE(header, record0Offset + 36)
                if (mobiVersion >= 8L) return BookFormat.AZW3
            }
        }
        return BookFormat.MOBI
    }

    private fun detectZipSubtype(
        header: ByteArray,
        ext: String?,
        openStream: (() -> InputStream?)?
    ): BookFormat? {
        // Explicit known ZIP-backed book extensions
        when (ext) {
            "epub" -> return BookFormat.EPUB
            "fb2.zip" -> return BookFormat.FB2
            "docx" -> return BookFormat.DOCX
            "odt" -> return BookFormat.ODT
            "cbz" -> return BookFormat.CBZ
        }

        // Fast check for uncompressed EPUB/ODT mimetype inside first ZIP local header
        val asciiSnippet = String(header, 0, minOf(header.size, 512), Charsets.US_ASCII)
        if (asciiSnippet.contains("application/epub+zip")) return BookFormat.EPUB
        if (asciiSnippet.contains("application/vnd.oasis.opendocument.text")) return BookFormat.ODT
        if (asciiSnippet.contains("word/document.xml")) return BookFormat.DOCX

        // Deeper inspection for .zip or extensionless ZIP archives
        val stream = openStream?.invoke() ?: return null
        return runCatching {
            stream.use { input ->
                ZipInputStream(input).use { zip ->
                    var entriesChecked = 0
                    var hasFb2 = false
                    var hasImages = false
                    var entry = zip.nextEntry
                    while (entry != null && entriesChecked < 64) {
                        val name = entry.name.lowercase(Locale.ROOT)
                        when {
                            name == "mimetype" -> {
                                val bytes = readUpTo(zip, 128)
                                val mime = String(bytes, Charsets.US_ASCII).trim()
                                if (mime == "application/epub+zip") return@use BookFormat.EPUB
                                if (mime == "application/vnd.oasis.opendocument.text") return@use BookFormat.ODT
                            }
                            name == "meta-inf/container.xml" -> return@use BookFormat.EPUB
                            name == "word/document.xml" -> return@use BookFormat.DOCX
                            name.endsWith(".fb2") -> hasFb2 = true
                            name.endsWith(".png") || name.endsWith(".jpg") ||
                                name.endsWith(".jpeg") || name.endsWith(".webp") ||
                                name.endsWith(".gif") -> hasImages = true
                        }
                        entriesChecked++
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                    when {
                        hasFb2 -> BookFormat.FB2
                        hasImages && ext == "cbz" -> BookFormat.CBZ
                        else -> null
                    }
                }
            }
        }.getOrNull()
    }

    private fun isZipHeader(header: ByteArray): Boolean {
        if (header.size < 4) return false
        return header[0] == 0x50.toByte() &&
            header[1] == 0x4B.toByte() &&
            ((header[2] == 0x03.toByte() && header[3] == 0x04.toByte()) ||
                (header[2] == 0x05.toByte() && header[3] == 0x06.toByte()))
    }

    private fun startsWithRtf(header: ByteArray): Boolean {
        var offset = 0
        if (header.size >= 3 &&
            header[0] == 0xEF.toByte() &&
            header[1] == 0xBB.toByte() &&
            header[2] == 0xBF.toByte()
        ) {
            offset = 3
        }
        while (offset < header.size && header[offset].toInt().toChar().isWhitespace()) {
            offset++
        }
        return startsWithAscii(header, offset, "{\\rtf")
    }

    private fun looksLikeFictionBookXml(header: ByteArray): Boolean {
        if (header.isEmpty()) return false
        val text = decodeXmlPrefix(header)
        return text.contains("<FictionBook", ignoreCase = true)
    }

    private fun decodeXmlPrefix(header: ByteArray): String {
        val len = minOf(header.size, 2048)
        return when {
            len >= 2 && header[0] == 0xFE.toByte() && header[1] == 0xFF.toByte() ->
                String(header, 2, len - 2, Charsets.UTF_16BE)
            len >= 2 && header[0] == 0xFF.toByte() && header[1] == 0xFE.toByte() ->
                String(header, 2, len - 2, Charsets.UTF_16LE)
            len >= 3 && header[0] == 0xEF.toByte() && header[1] == 0xBB.toByte() && header[2] == 0xBF.toByte() ->
                String(header, 3, len - 3, Charsets.UTF_8)
            else -> String(header, 0, len, Charset.forName("UTF-8"))
        }
    }

    private fun startsWithAscii(bytes: ByteArray, offset: Int, ascii: String): Boolean {
        if (offset < 0 || offset + ascii.length > bytes.size) return false
        for (i in ascii.indices) {
            if (bytes[offset + i] != ascii[i].code.toByte()) return false
        }
        return true
    }

    private fun readUInt32BE(bytes: ByteArray, offset: Int): Long {
        return ((bytes[offset].toLong() and 0xFFL) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 8) or
            (bytes[offset + 3].toLong() and 0xFFL)
    }

    private fun readUpTo(input: InputStream, maxBytes: Int): ByteArray {
        val buffer = ByteArray(maxBytes)
        var offset = 0
        while (offset < maxBytes) {
            val read = input.read(buffer, offset, maxBytes - offset)
            if (read <= 0) break
            offset += read
        }
        return if (offset == maxBytes) buffer else buffer.copyOf(offset)
    }
}
