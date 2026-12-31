package app.bookera.data.scan

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.Locator
import app.bookera.data.diagnostics.RingBufferLogger
import app.bookera.data.diagnostics.ScanStatsTracker
import app.bookera.data.local.BookEraDatabase
import app.bookera.data.local.entity.AnnotationEntity
import app.bookera.data.local.entity.ReadingProgressEntity
import app.bookera.data.repository.DefaultEngineRegistry
import app.bookera.data.repository.SettingsRepository
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.AnnotationKind
import app.bookera.domain.model.ReadingStatus
import app.bookera.domain.model.StorageAccessTier
import app.bookera.testsupport.CloseAppDataRule
import app.bookera.testsupport.TestRuleOrder
import app.bookera.testsupport.closeWhenIdle
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BookDiscoveryTest {

    @get:Rule(order = TestRuleOrder.TEMP_FILES)
    val tempFolder = TemporaryFolder()

    @get:Rule(order = TestRuleOrder.CLOSE_APP_DATA)
    val closeAppDataRule = CloseAppDataRule { closeWhenIdle(listOf(database)) }

    private lateinit var context: Context
    private lateinit var database: BookEraDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, BookEraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @Test
    fun `format detector recognizes all 15 supported and coming-soon formats by extension and magic`() {
        assertEquals(BookFormat.PDF, BookFormatDetector.detectFormat("book.pdf", "%PDF-1.7\n".toByteArray()))
        assertEquals(BookFormat.PDF, BookFormatDetector.detectFormat("misnamed.txt", "%PDF-1.4\n".toByteArray()))
        assertEquals(BookFormat.TXT, BookFormatDetector.detectFormat("story.txt", "Hello world".toByteArray()))
        assertEquals(BookFormat.RTF, BookFormatDetector.detectFormat("notes.rtf", "{\\rtf1\\ansi hello}".toByteArray()))
        assertEquals(BookFormat.CHM, BookFormatDetector.detectFormat("help.chm", "ITSF\u0003\u0000\u0000\u0000".toByteArray()))
        assertEquals(
            BookFormat.DJVU,
            BookFormatDetector.detectFormat("scan.djvu", "AT&TFORM\u0000\u0000\u0000\u0010DJVU".toByteArray())
        )
        assertEquals(
            BookFormat.DOC,
            BookFormatDetector.detectFormat(
                "legacy.doc",
                byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte())
            )
        )
        assertEquals(
            BookFormat.CBR,
            BookFormatDetector.detectFormat("comic.cbr", byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00))
        )
        assertEquals(
            BookFormat.FB2,
            BookFormatDetector.detectFormat("novel.fb2", "<?xml version=\"1.0\"?><FictionBook>".toByteArray())
        )

        val palmHeader = ByteArray(80).apply {
            "BOOKMOBI".toByteArray(Charsets.US_ASCII).copyInto(this, destinationOffset = 60)
        }
        assertEquals(BookFormat.MOBI, BookFormatDetector.detectFormat("kindle.mobi", palmHeader))
        assertEquals(BookFormat.AZW3, BookFormatDetector.detectFormat("kindle.azw3", palmHeader))

        val epubBytes = zipWithEntries("mimetype" to "application/epub+zip".toByteArray())
        assertEquals(
            BookFormat.EPUB,
            BookFormatDetector.detectFormat("renamed.zip", epubBytes) { ByteArrayInputStream(epubBytes) }
        )

        val fb2ZipBytes = zipWithEntries("story.fb2" to "<FictionBook/>".toByteArray())
        assertEquals(
            BookFormat.FB2,
            BookFormatDetector.detectFormat("book.fb2.zip", fb2ZipBytes) { ByteArrayInputStream(fb2ZipBytes) }
        )
        assertEquals(
            BookFormat.FB2,
            BookFormatDetector.detectFormat("archive.zip", fb2ZipBytes) { ByteArrayInputStream(fb2ZipBytes) }
        )

        val docxBytes = zipWithEntries("word/document.xml" to "<w:document/>".toByteArray())
        assertEquals(
            BookFormat.DOCX,
            BookFormatDetector.detectFormat("paper.docx", docxBytes) { ByteArrayInputStream(docxBytes) }
        )

        val odtBytes = zipWithEntries("mimetype" to "application/vnd.oasis.opendocument.text".toByteArray())
        assertEquals(
            BookFormat.ODT,
            BookFormatDetector.detectFormat("report.odt", odtBytes) { ByteArrayInputStream(odtBytes) }
        )

        val cbzBytes = zipWithEntries("1.png" to byteArrayOf(1, 2, 3))
        assertEquals(
            BookFormat.CBZ,
            BookFormatDetector.detectFormat("issue.cbz", cbzBytes) { ByteArrayInputStream(cbzBytes) }
        )

        assertTrue(BookFormat.MOBI.isComingSoon())
        assertTrue(BookFormat.AZW3.isComingSoon())
        assertTrue(BookFormat.DJVU.isComingSoon())
        assertTrue(BookFormat.DOC.isComingSoon())
        assertTrue(BookFormat.RTF.isComingSoon())
        assertTrue(BookFormat.ODT.isComingSoon())
        assertTrue(BookFormat.CHM.isComingSoon())
        assertTrue(BookFormat.CBR.isComingSoon())
        assertFalse(BookFormat.EPUB.isComingSoon())
        assertFalse(BookFormat.PDF.isComingSoon())
        assertFalse(BookFormat.TXT.isComingSoon())
        assertFalse(BookFormat.FB2.isComingSoon())
        assertFalse(BookFormat.DOCX.isComingSoon())
        assertFalse(BookFormat.CBZ.isComingSoon())
    }

    @Test
    fun `file hasher produces identical SHA-256 over size plus head 64KB plus tail 64KB`() {
        // 200 KB file so head 64 KB and tail 64 KB do not touch the middle region
        val data = ByteArray(200_000) { idx -> (idx % 251).toByte() }
        val file = File(tempFolder.newFolder(), "large.txt").apply { writeBytes(data) }

        val hashFromBytes = FileHasher.computeHashFromBytes(data)
        val hashFromFile = FileHasher.computeHashFromFile(file)
        val hashFromStream = FileHasher.computeHashFromStream(ByteArrayInputStream(data))

        assertEquals(64, hashFromBytes.length)
        assertEquals(hashFromBytes, hashFromFile)
        assertEquals(hashFromBytes, hashFromStream)

        // Mutating the middle (outside first/last 64 KB) leaves hash unchanged
        val mutatedMiddle = data.copyOf()
        mutatedMiddle[100_000] = (mutatedMiddle[100_000] + 1).toByte()
        assertEquals(hashFromBytes, FileHasher.computeHashFromBytes(mutatedMiddle))

        // Mutating head or tail changes the hash
        val mutatedHead = data.copyOf()
        mutatedHead[12] = (mutatedHead[12] + 1).toByte()
        assertNotEquals(hashFromBytes, FileHasher.computeHashFromBytes(mutatedHead))

        val mutatedTail = data.copyOf()
        mutatedTail[data.lastIndex - 5] = (mutatedTail[data.lastIndex - 5] + 1).toByte()
        assertNotEquals(hashFromBytes, FileHasher.computeHashFromBytes(mutatedTail))

        // Medium file (< 128 KB, > 64 KB) matches across file and stream
        val medium = ByteArray(90_000) { idx -> (idx % 199).toByte() }
        val mediumFile = File(tempFolder.newFolder(), "medium.txt").apply { writeBytes(medium) }
        assertEquals(FileHasher.computeHashFromFile(mediumFile), FileHasher.computeHashFromStream(ByteArrayInputStream(medium)))

        // Small file (< 64 KB) matches across file and stream
        val small = "BookEra small text".toByteArray()
        val smallFile = File(tempFolder.newFolder(), "small.txt").apply { writeBytes(small) }
        assertEquals(FileHasher.computeHashFromFile(smallFile), FileHasher.computeHashFromStream(ByteArrayInputStream(small)))
    }

    @Test
    fun `local storage walker skips Android data, Android obb, hidden, and excluded folders`() = runTest {
        val root = tempFolder.newFolder("shared_storage")
        File(root, "Books/novel.txt").apply { parentFile?.mkdirs(); writeText("Hello") }
        File(root, "Books/excluded/skip.txt").apply { parentFile?.mkdirs(); writeText("Skip") }
        File(root, "Android/data/com.app/cache.txt").apply { parentFile?.mkdirs(); writeText("Android data") }
        File(root, "Android/obb/com.game/assets.txt").apply { parentFile?.mkdirs(); writeText("Android obb") }
        File(root, ".hidden/secret.txt").apply { parentFile?.mkdirs(); writeText("Hidden dir") }
        File(root, "Books/.hidden_book.txt").writeText("Hidden file")

        val excluded = setOf(File(root, "Books/excluded").absolutePath)
        val result = LocalStorageWalker().walk(
            rootDir = root,
            excludedFolders = excluded,
            shouldSkipHashing = { _, _, _ -> false }
        )

        assertEquals(listOf("novel.txt"), result.candidatesToHash.map { it.displayName })
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `scan reconciles moves, duplicates, disappearance without deleting progress, and throttles 5 minutes`() = runTest {
        val root = tempFolder.newFolder("scan_root")
        val downloadTest = File(root, "Download/BookEra-test").apply { mkdirs() }
        val englishFile = File(downloadTest, "english.txt").apply {
            writeText("BookEra offline reading chapter 1 ".repeat(50))
            setLastModified(1_700_000_000_000L)
        }
        val duplicateFile = File(downloadTest, "duplicate-of-english.txt").apply {
            writeBytes(englishFile.readBytes())
            setLastModified(1_700_000_000_000L)
        }
        val mobiFile = File(downloadTest, "guide.mobi").apply {
            val bytes = ByteArray(80)
            "BOOKMOBI".toByteArray(Charsets.US_ASCII).copyInto(bytes, 60)
            writeBytes(bytes)
            setLastModified(1_700_000_000_000L)
        }

        val dataStoreFile = File(tempFolder.newFolder(), "scan_test_prefs.preferences_pb")
        val settingsRepo = SettingsRepository(
            PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { dataStoreFile })
        )
        settingsRepo.setStorageAccessTier(StorageAccessTier.ALL_FILES)

        var fakeClock = 1_000_000_000L
        val logger = RingBufferLogger()
        val statsTracker = ScanStatsTracker()
        val coordinator = LibraryScanCoordinator(
            appContext = context,
            bookDao = database.bookDao(),
            watchedFolderDao = database.watchedFolderDao(),
            settingsRepository = settingsRepo,
            engineRegistry = DefaultEngineRegistry(emptyList()),
            logger = logger,
            scanStatsTracker = statsTracker,
            localStorageRootProvider = { root },
            hasAllFilesAccessProvider = { true },
            clockMs = { fakeClock },
            ioDispatcher = UnconfinedTestDispatcher(testScheduler)
        )

        // 1. Auto scan on start runs immediately
        assertTrue(coordinator.runAutoScanIfDue())
        val initialBooks = database.bookDao().getAllBooks()
        assertEquals(3, initialBooks.size)

        // Verify duplicate detection for the 2 identical copies
        val duplicates = database.bookDao().observeDuplicates().first()
        assertEquals(1, duplicates.size)
        assertEquals(2, duplicates.first().count)

        val englishRow = initialBooks.first { it.displayName == "english.txt" }
        val mobiRow = initialBooks.first { it.displayName == "guide.mobi" }
        assertEquals(BookFormat.MOBI, mobiRow.format)

        // Attach reading status, favorite, progress, and annotation to englishRow & mobiRow
        database.bookDao().updateReadingStatus(englishRow.id, ReadingStatus.READING_NOW)
        database.bookDao().setFavorite(englishRow.id, true)
        database.readingProgressDao().upsert(
            ReadingProgressEntity(
                fileHash = englishRow.fileHash,
                locatorJson = Locator(fileHash = englishRow.fileHash, totalProgression = 0.5),
                totalProgression = 0.5,
                updatedAt = fakeClock
            )
        )
        database.annotationDao().insert(
            AnnotationEntity(
                fileHash = mobiRow.fileHash,
                kind = AnnotationKind.BOOKMARK,
                locatorJson = Locator(fileHash = mobiRow.fileHash, page = 0),
                colorKey = AnnotationColorKey.YELLOW,
                bookTitleSnapshot = mobiRow.title,
                createdAt = fakeClock,
                updatedAt = fakeClock
            )
        )

        // 2. Throttle prevents auto-scan before 5 minutes
        fakeClock += 4 * 60 * 1000L
        assertFalse(coordinator.runAutoScanIfDue())

        // 3. Re-running at +5 min 1 ms skips unchanged files cleanly
        fakeClock += 60 * 1000L + 1L
        assertTrue(coordinator.runAutoScanIfDue())

        // 4. Move english.txt -> moved/english.txt, and delete guide.mobi
        val movedDir = File(downloadTest, "moved").apply { mkdirs() }
        val movedEnglish = File(movedDir, "english.txt")
        assertTrue(englishFile.renameTo(movedEnglish))
        assertTrue(mobiFile.delete())

        val moveScanResult = coordinator.triggerManualScanAndAwait("test_move_and_delete")
        assertNotNull(moveScanResult)
        assertEquals(1, moveScanResult!!.moved)
        assertEquals(1, moveScanResult.markedUnavailable)

        // Verify moved row kept its id, status, favorite, and updated URI while duplicate remained intact
        val afterMoveBooks = database.bookDao().getAllBooks()
        assertEquals(3, afterMoveBooks.size)

        val updatedMovedRow = database.bookDao().getById(englishRow.id)!!
        // Uri.fromFile keeps Windows separators as %5C on a Windows test JVM.
        assertTrue(updatedMovedRow.uri.replace("%5C", "/").endsWith("/Download/BookEra-test/moved/english.txt"))
        assertTrue(updatedMovedRow.isAvailable)
        assertEquals(ReadingStatus.READING_NOW, updatedMovedRow.readingStatus)
        assertTrue(updatedMovedRow.isFavorite)
        assertNotNull(database.readingProgressDao().getByFileHash(englishRow.fileHash))

        // Duplicate still available at original path
        assertTrue(duplicateFile.exists())
        assertEquals(1, database.bookDao().observeDuplicates().first().size)

        // Missing file was marked isAvailable = false, NOT deleted, and its annotation survived
        val unavailableMobi = database.bookDao().getById(mobiRow.id)!!
        assertFalse(unavailableMobi.isAvailable)
        assertEquals(1, database.annotationDao().observeByFileHash(mobiRow.fileHash).first().size)

        // Diagnostics logger and stats tracker received scan duration logs
        assertNotNull(statsTracker.stats.value.lastScanDurationMs)
        assertTrue(logger.lastLines(200).any { it.contains("BookScanner") && it.contains("ms:") })
    }

    @Test
    fun `saf storage walker queries DocumentsContract children without DocumentFile and skips hidden dirs`() = runTest {
        val backingDir = tempFolder.newFolder("saf_backing")
        val pdfFile = File(backingDir, "sample.pdf").apply { writeBytes("%PDF-1.4\nhello".toByteArray()) }

        val authority = "app.bookera.test.documents"
        FakeDocumentsProvider.backingFiles = mapOf(
            "root" to listOf(
                FakeDocRow("sub_dir", "SubFolder", DocumentsContract.Document.MIME_TYPE_DIR, 0L, 100L),
                FakeDocRow(".hidden", ".hidden", DocumentsContract.Document.MIME_TYPE_DIR, 0L, 100L)
            ),
            "sub_dir" to listOf(
                FakeDocRow("doc_1", "sample.pdf", "application/pdf", pdfFile.length(), 200L, pdfFile)
            ),
            ".hidden" to listOf(
                FakeDocRow("doc_hidden", "secret.pdf", "application/pdf", pdfFile.length(), 200L, pdfFile)
            )
        )

        Robolectric.buildContentProvider(FakeDocumentsProvider::class.java).create(authority)

        val treeUri = DocumentsContract.buildTreeDocumentUri(authority, "root")
        val result = SafStorageWalker(context.contentResolver).walkTree(
            treeUri = treeUri,
            rootDisplayName = "MyBooks",
            excludedFolders = emptySet(),
            shouldSkipHashing = { _, _, _ -> false }
        )

        assertEquals(1, result.candidatesToHash.size)
        val candidate = result.candidatesToHash.first()
        assertEquals("sample.pdf", candidate.displayName)
        assertEquals(BookFormat.PDF, candidate.format)
        assertEquals("MyBooks/SubFolder", candidate.folderPath)
        assertEquals(treeUri.toString(), candidate.treeUri)
    }

    private fun zipWithEntries(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, data) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
}

data class FakeDocRow(
    val docId: String,
    val displayName: String,
    val mimeType: String,
    val size: Long,
    val lastModified: Long,
    val file: File? = null
)

class FakeDocumentsProvider : ContentProvider() {
    companion object {
        var backingFiles: Map<String, List<FakeDocRow>> = emptyMap()
    }

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val cols = projection ?: arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        val cursor = MatrixCursor(cols)
        val segments = uri.pathSegments
        // /tree/{treeId}/document/{docId}/children
        val childrenIdx = segments.indexOf("children")
        if (childrenIdx >= 2) {
            val parentId = segments[childrenIdx - 1]
            for (row in backingFiles[parentId].orEmpty()) {
                val rowValues = Array<Any?>(cols.size) { index ->
                    when (cols[index]) {
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID -> row.docId
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME -> row.displayName
                        DocumentsContract.Document.COLUMN_MIME_TYPE -> row.mimeType
                        DocumentsContract.Document.COLUMN_SIZE -> row.size
                        DocumentsContract.Document.COLUMN_LAST_MODIFIED -> row.lastModified
                        else -> null
                    }
                }
                cursor.addRow(rowValues)
            }
        }
        return cursor
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val docId = uri.lastPathSegment ?: return null
        val row = backingFiles.values.flatten().firstOrNull { it.docId == docId } ?: return null
        val file = row.file ?: return null
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
