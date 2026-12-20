package app.bookera.data.fonts

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import app.bookera.domain.model.ImportedFont
import app.bookera.engines.common.BookTooLargeException
import app.bookera.engines.common.readBounded
import java.io.File
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class CustomFontImporter(
    private val appContext: Context,
    private val fontsDir: File = File(appContext.filesDir, "imported_fonts"),
    private val maxFontBytes: Long = MAX_FONT_BYTES.toLong()
) {
    companion object {
        private const val MAX_FONT_BYTES = 25 * 1024 * 1024 // 25 MB

        internal fun hasValidFontHeader(bytes: ByteArray): Boolean {
            if (bytes.size < 12) return false
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            val b2 = bytes[2].toInt() and 0xFF
            val b3 = bytes[3].toInt() and 0xFF
            // TrueType 1.0 (0x00010000)
            if (b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00) return true
            val tag = String(bytes, 0, 4, Charsets.US_ASCII)
            return tag == "OTTO" || tag == "true" || tag == "typ1" || tag == "ttcf"
        }

        internal fun inferExtension(displayName: String?, bytes: ByteArray): String {
            val lower = displayName?.lowercase(Locale.ROOT).orEmpty()
            if (lower.endsWith(".otf")) return "otf"
            if (lower.endsWith(".ttf")) return "ttf"
            if (bytes.size >= 4 && String(bytes, 0, 4, Charsets.US_ASCII) == "OTTO") {
                return "otf"
            }
            return "ttf"
        }

        internal fun cleanDisplayName(rawName: String?): String {
            val trimmed = rawName?.trim()?.substringAfterLast('/')?.substringAfterLast('\\').orEmpty()
            val withoutExt = trimmed
                .replace(Regex("""\.(ttf|otf)$""", RegexOption.IGNORE_CASE), "")
                .replace('_', ' ')
                .replace('-', ' ')
                .trim()
            return withoutExt.ifEmpty { "Custom Font" }
        }
    }

    suspend fun importFromUri(uri: Uri): Result<ImportedFont> = withContext(Dispatchers.IO) {
        runCatching {
            val rawName = resolveDisplayName(uri)
            val bytes = appContext.contentResolver.openInputStream(uri)?.use { stream ->
                try {
                    stream.readBounded(maxFontBytes)
                } catch (err: BookTooLargeException) {
                    val limitMb = maxFontBytes / (1024L * 1024L)
                    throw IOException("Font file exceeds $limitMb MB limit", err)
                }
            } ?: throw IOException("Unable to read selected font file")

            if (!hasValidFontHeader(bytes)) {
                throw IllegalArgumentException("Selected file is not a valid .ttf or .otf font")
            }

            if (!fontsDir.exists()) {
                fontsDir.mkdirs()
            }

            val id = UUID.randomUUID().toString().replace("-", "").take(12)
            val ext = inferExtension(rawName, bytes)
            val destFileName = "$id.$ext"
            val destFile = File(fontsDir, destFileName)

            try {
                destFile.writeBytes(bytes)
                val typeface = Typeface.createFromFile(destFile)
                    ?: throw IllegalArgumentException("System Typeface could not load font")
                // Keep reference read to confirm object creation succeeds without exception
                typeface.style

                ImportedFont(
                    id = id,
                    displayName = cleanDisplayName(rawName),
                    fileName = rawName?.takeIf { it.isNotBlank() } ?: destFileName,
                    filePath = destFile.absolutePath
                )
            } catch (t: Throwable) {
                runCatching { destFile.delete() }
                throw t
            }
        }
    }

    suspend fun restoreFontFromBytes(
        id: String,
        displayName: String,
        fileName: String,
        bytes: ByteArray,
        validateSystemTypeface: Boolean = true
    ): ImportedFont? = withContext(Dispatchers.IO) {
        if (bytes.isEmpty() || bytes.size.toLong() > maxFontBytes || !hasValidFontHeader(bytes)) {
            return@withContext null
        }
        val safeId = id.replace(Regex("[^A-Za-z0-9_-]"), "").take(24).ifEmpty {
            UUID.randomUUID().toString().replace("-", "").take(12)
        }
        val ext = inferExtension(fileName, bytes)
        if (!fontsDir.exists()) {
            fontsDir.mkdirs()
        }
        // Validate a private temp file first. An existing font with the same id is
        // never overwritten or deleted; a collision is written under a new id.
        val tempFile = File(fontsDir, ".restore-${UUID.randomUUID()}.tmp")
        try {
            tempFile.writeBytes(bytes)
            if (validateSystemTypeface) {
                val tf = Typeface.createFromFile(tempFile)
                    ?: throw IllegalArgumentException("Invalid typeface")
                tf.style
            }
            var attempt = 1
            while (true) {
                val candidateId = if (attempt == 1) safeId else "${safeId.take(16)}_$attempt"
                val destFile = File(fontsDir, "$candidateId.$ext")
                if (destFile.exists()) {
                    if (destFile.isFile &&
                        destFile.length() == bytes.size.toLong() &&
                        destFile.readBytes().contentEquals(bytes)
                    ) {
                        runCatching { Files.deleteIfExists(tempFile.toPath()) }
                        return@withContext ImportedFont(
                            id = candidateId,
                            displayName = displayName.ifBlank { cleanDisplayName(fileName) },
                            fileName = fileName.ifBlank { destFile.name },
                            filePath = destFile.absolutePath
                        )
                    }
                    attempt++
                    continue
                }
                try {
                    Files.move(tempFile.toPath(), destFile.toPath())
                    return@withContext ImportedFont(
                        id = candidateId,
                        displayName = displayName.ifBlank { cleanDisplayName(fileName) },
                        fileName = fileName.ifBlank { destFile.name },
                        filePath = destFile.absolutePath
                    )
                } catch (_: FileAlreadyExistsException) {
                    attempt++
                }
            }
            @Suppress("UNREACHABLE_CODE")
            null
        } catch (_: Throwable) {
            runCatching { Files.deleteIfExists(tempFile.toPath()) }
            null
        }
    }

    suspend fun deleteFontFile(font: ImportedFont) = withContext(Dispatchers.IO) {
        val target = File(font.filePath)
        val canonicalParent = runCatching { fontsDir.canonicalFile }.getOrNull()
        val canonicalTarget = runCatching { target.canonicalFile }.getOrNull()
        if (canonicalParent != null &&
            canonicalTarget != null &&
            canonicalTarget.path.startsWith(canonicalParent.path + File.separator)
        ) {
            runCatching { canonicalTarget.delete() }
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        if (uri.scheme == "file") {
            return uri.lastPathSegment
        }
        return runCatching {
            appContext.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull() ?: uri.lastPathSegment
    }
}
