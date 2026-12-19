package app.bookera.data.cache

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

class CoverCacheManager(
    appContext: Context
) {
    companion object {
        const val MAX_COVER_HEIGHT_PX = 600
        private const val WEBP_QUALITY = 82
        private const val COVERS_DIR_NAME = "covers"
    }

    private val coversDir: File = File(appContext.cacheDir, COVERS_DIR_NAME)

    fun coverFileFor(fileHash: String): File {
        val safeHash = fileHash.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(coversDir, "$safeHash.webp")
    }

    fun existingCoverPath(fileHash: String): String? {
        if (fileHash.isBlank()) return null
        val file = coverFileFor(fileHash)
        return if (file.isFile && file.length() > 0L) file.absolutePath else null
    }

    fun cacheCover(fileHash: String, coverBytes: ByteArray): String? {
        if (fileHash.isBlank() || coverBytes.isEmpty()) return null
        if (!coversDir.exists()) {
            coversDir.mkdirs()
        }
        val targetFile = coverFileFor(fileHash)
        if (targetFile.isFile && targetFile.length() > 0L) {
            return targetFile.absolutePath
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(coverBytes, 0, coverBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outHeight, MAX_COVER_HEIGHT_PX)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(coverBytes, 0, coverBytes.size, decodeOptions)
            ?: return null

        var workingBitmap = decoded
        try {
            if (decoded.height > MAX_COVER_HEIGHT_PX) {
                val scale = MAX_COVER_HEIGHT_PX.toDouble() / decoded.height.toDouble()
                val targetWidth = (decoded.width * scale).roundToInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(decoded, targetWidth, MAX_COVER_HEIGHT_PX, true)
                if (scaled !== decoded) {
                    decoded.recycle()
                    workingBitmap = scaled
                }
            }

            val tempFile = File(coversDir, "${targetFile.name}.${System.nanoTime()}.tmp")
            val format = preferredWebpFormat()

            val compressed = FileOutputStream(tempFile).use { out ->
                workingBitmap.compress(format, WEBP_QUALITY, out)
            }
            if (!compressed || tempFile.length() <= 0L) {
                tempFile.delete()
                return null
            }

            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            return if (targetFile.isFile && targetFile.length() > 0L) {
                targetFile.absolutePath
            } else {
                null
            }
        } finally {
            if (!workingBitmap.isRecycled) {
                workingBitmap.recycle()
            }
        }
    }

    internal fun preferredWebpFormat(): Bitmap.CompressFormat {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
    }

    private fun calculateInSampleSize(rawHeight: Int, maxHeight: Int): Int {
        var inSampleSize = 1
        if (rawHeight > maxHeight * 2) {
            val halfHeight = rawHeight / 2
            while ((halfHeight / inSampleSize) >= maxHeight) {
                inSampleSize *= 2
            }
        }
        return inSampleSize.coerceAtLeast(1)
    }
}
