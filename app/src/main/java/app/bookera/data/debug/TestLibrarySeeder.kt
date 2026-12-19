package app.bookera.data.debug

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import app.bookera.data.diagnostics.RingBufferLogger
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface SeedLibraryResult {
    data class Success(val count: Int, val folderDisplayPath: String) : SeedLibraryResult
    data class Error(val message: String) : SeedLibraryResult
}

sealed interface MoveTestFileResult {
    data class Moved(val destinationPath: String) : MoveTestFileResult
    data object SourceNotFound : MoveTestFileResult
    data class Error(val message: String) : MoveTestFileResult
}

class TestLibrarySeeder(
    private val context: Context,
    private val logger: RingBufferLogger
) {
    companion object {
        const val TEST_FOLDER_RELATIVE = "Download/BookEra-test/"
        const val MOVED_FOLDER_RELATIVE = "Download/BookEra-test/moved/"
        const val MOVED_TARGET_FILE = "english.txt"
    }

    suspend fun seedTestLibrary(): SeedLibraryResult = withContext(Dispatchers.IO) {
        runCatching {
            val files = SampleDocumentGenerator.generateAll()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                files.forEach { sample ->
                    writeViaMediaStore(sample, TEST_FOLDER_RELATIVE)
                }
            } else {
                @Suppress("DEPRECATION")
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "BookEra-test"
                )
                dir.mkdirs()
                files.forEach { sample ->
                    File(dir, sample.fileName).writeBytes(sample.bytes)
                }
            }
            logger.i("TestSeeder", "Seeded ${files.size} test files to $TEST_FOLDER_RELATIVE")
            SeedLibraryResult.Success(count = files.size, folderDisplayPath = TEST_FOLDER_RELATIVE)
        }.getOrElse { error ->
            logger.e("TestSeeder", "Failed seeding test library: ${error.message}")
            SeedLibraryResult.Error(error.message ?: "Unknown error")
        }
    }

    suspend fun moveEnglishTestFile(): MoveTestFileResult = withContext(Dispatchers.IO) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                moveViaMediaStore()
            } else {
                @Suppress("DEPRECATION")
                val baseDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "BookEra-test"
                )
                val source = File(baseDir, MOVED_TARGET_FILE)
                if (!source.exists()) {
                    MoveTestFileResult.SourceNotFound
                } else {
                    val movedDir = File(baseDir, "moved").apply { mkdirs() }
                    val dest = File(movedDir, MOVED_TARGET_FILE)
                    source.copyTo(dest, overwrite = true)
                    source.delete()
                    logger.i("TestSeeder", "Moved $MOVED_TARGET_FILE to $MOVED_FOLDER_RELATIVE")
                    MoveTestFileResult.Moved(MOVED_FOLDER_RELATIVE + MOVED_TARGET_FILE)
                }
            }
        }.getOrElse { error ->
            logger.e("TestSeeder", "Failed moving $MOVED_TARGET_FILE: ${error.message}")
            MoveTestFileResult.Error(error.message ?: "Unknown error")
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun writeViaMediaStore(sample: GeneratedSampleFile, relativePath: String) {
        require(sample.bytes.isNotEmpty()) { "Generated sample ${sample.fileName} was empty" }
        val resolver = context.contentResolver
        deleteExistingMediaStoreItem(relativePath, sample.fileName)

        // When All-Files access is granted, also remove any leftover file from a previous install
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()) {
            @Suppress("DEPRECATION")
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val subPath = relativePath.removePrefix("Download/").trim('/')
            val targetDir = if (subPath.isEmpty()) downloadsDir else File(downloadsDir, subPath)
            val existingFile = File(targetDir, sample.fileName)
            if (existingFile.exists()) {
                existingFile.delete()
            }
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, sample.fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, sample.mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("MediaStore insert returned null for ${sample.fileName}")

        resolver.openOutputStream(uri, "w")?.use { out ->
            out.write(sample.bytes)
            out.flush()
        } ?: error("Could not open output stream for ${sample.fileName}")

        val publishValues = ContentValues().apply {
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }
        resolver.update(uri, publishValues, null, null)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun moveViaMediaStore(): MoveTestFileResult {
        val resolver = context.contentResolver
        val sourceUri = findMediaStoreItem(TEST_FOLDER_RELATIVE, MOVED_TARGET_FILE)
            ?: return MoveTestFileResult.SourceNotFound

        deleteExistingMediaStoreItem(MOVED_FOLDER_RELATIVE, MOVED_TARGET_FILE)

        val updateValues = ContentValues().apply {
            put(MediaStore.MediaColumns.RELATIVE_PATH, MOVED_FOLDER_RELATIVE)
        }
        val updatedRows = runCatching {
            resolver.update(sourceUri, updateValues, null, null)
        }.getOrDefault(0)

        if (updatedRows > 0) {
            logger.i("TestSeeder", "Moved $MOVED_TARGET_FILE to $MOVED_FOLDER_RELATIVE")
            return MoveTestFileResult.Moved(MOVED_FOLDER_RELATIVE + MOVED_TARGET_FILE)
        }

        // Fallback: copy bytes into destination MediaStore entry and delete source
        val bytes = resolver.openInputStream(sourceUri)?.use { it.readBytes() }
            ?: return MoveTestFileResult.Error("Unable to read $MOVED_TARGET_FILE")
        writeViaMediaStore(
            GeneratedSampleFile(MOVED_TARGET_FILE, "text/plain", bytes),
            MOVED_FOLDER_RELATIVE
        )
        runCatching { resolver.delete(sourceUri, null, null) }
        logger.i("TestSeeder", "Moved $MOVED_TARGET_FILE to $MOVED_FOLDER_RELATIVE")
        return MoveTestFileResult.Moved(MOVED_FOLDER_RELATIVE + MOVED_TARGET_FILE)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun findMediaStoreItem(relativePath: String, displayName: String): Uri? {
        val normalizedNoSlash = relativePath.trimEnd('/')
        val selection =
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND (${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} = ?)"
        val selectionArgs = arrayOf(displayName, "$normalizedNoSlash/", normalizedNoSlash)
        val projection = arrayOf(MediaStore.MediaColumns._ID)

        val queryUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            MediaStore.setIncludePending(MediaStore.Downloads.EXTERNAL_CONTENT_URI)
        } else {
            MediaStore.Downloads.EXTERNAL_CONTENT_URI
        }

        context.contentResolver.query(
            queryUri,
            projection,
            selection,
            selectionArgs,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(0)
                return ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
            }
        }
        return null
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun deleteExistingMediaStoreItem(relativePath: String, displayName: String) {
        val existingUri = findMediaStoreItem(relativePath, displayName) ?: return
        runCatching {
            context.contentResolver.delete(existingUri, null, null)
        }
    }
}
