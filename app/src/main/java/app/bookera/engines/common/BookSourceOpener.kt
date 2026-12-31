package app.bookera.engines.common

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import app.bookera.core.contracts.BookSource
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.net.URI
import java.util.Locale

object BookSourceOpener {

    private val imageExtensions = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp")

    fun resolveLocalFile(source: BookSource): File? {
        val raw = source.uri.trim()
        // File.toURI() writes file:/path, Uri.fromFile() writes file:///path.
        if (raw.startsWith("file:/", ignoreCase = true)) {
            return runCatching {
                val parsed = URI(raw)
                File(parsed)
            }.getOrNull() ?: Uri.parse(raw).path?.let(::File)
        }
        if (!raw.contains("://") && raw.startsWith("/")) {
            return File(raw)
        }
        return null
    }

    fun openInputStream(context: Context, source: BookSource): InputStream? {
        resolveLocalFile(source)?.let { file ->
            if (file.isFile && file.canRead()) {
                return FileInputStream(file)
            }
        }
        val uri = runCatching { Uri.parse(source.uri) }.getOrNull() ?: return null
        return runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
    }

    fun openFileDescriptor(context: Context, source: BookSource): ParcelFileDescriptor? {
        resolveLocalFile(source)?.let { file ->
            if (file.isFile && file.canRead()) {
                return runCatching {
                    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                }.getOrNull()
            }
        }
        val uri = runCatching { Uri.parse(source.uri) }.getOrNull() ?: return null
        return runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
    }

    fun isSourceAccessible(context: Context, source: BookSource): Boolean {
        val localFile = resolveLocalFile(source)
        if (localFile != null) {
            return localFile.isFile && localFile.canRead()
        }
        val uri = runCatching { Uri.parse(source.uri) }.getOrNull() ?: return false
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { true } ?: false
        }.getOrDefault(false)
    }

    fun isImageEntryName(entryName: String): Boolean {
        val normalized = entryName.replace('\\', '/')
        if (normalized.endsWith("/")) return false
        if (normalized.startsWith("__MACOSX/", ignoreCase = true)) return false
        val fileName = normalized.substringAfterLast('/')
        if (fileName.isBlank() || fileName.startsWith(".")) return false
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in imageExtensions
    }
}
