package app.bookera.data.backup

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.bookera.data.fonts.CustomFontImporter
import app.bookera.data.local.BookEraDatabase
import app.bookera.data.local.entity.ReaderRouteEntity
import app.bookera.data.repository.SettingsRepository
import app.bookera.testsupport.CloseAppDataRule
import app.bookera.testsupport.TestRuleOrder
import app.bookera.testsupport.closeWhenIdle
import java.io.File
import java.util.zip.ZipFile
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReaderRouteBackupTest {

    @get:Rule(order = TestRuleOrder.TEMP_FILES)
    val tempFolder = TemporaryFolder()

    @get:Rule(order = TestRuleOrder.CLOSE_APP_DATA)
    val closeAppDataRule = CloseAppDataRule { closeWhenIdle(dbs) }

    private lateinit var context: Context
    private val dbs = mutableListOf<BookEraDatabase>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun newDb(): BookEraDatabase =
        Room.inMemoryDatabaseBuilder(context, BookEraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
            .also { dbs.add(it) }

    @Test
    fun `reader routes are exported, merged by newest updatedAt, and unknown engines are skipped`() = runTest {
        val ioDispatcher = UnconfinedTestDispatcher(testScheduler)
        val sourceDb = newDb()
        sourceDb.readerRouteDao().upsert(ReaderRouteEntity("hash1", "readium", 100L))
        sourceDb.readerRouteDao().upsert(ReaderRouteEntity("hash2", "built_in", 200L))
        sourceDb.readerRouteDao().upsert(ReaderRouteEntity("hash3", "pdfium", 300L))
        sourceDb.readerRouteDao().upsert(ReaderRouteEntity("hash4", "readium", 400L))

        val backupZip = File(tempFolder.newFolder(), "routes-backup.zip")
        val sourceManager = BackupManager(
            appContext = context,
            database = sourceDb,
            settingsRepository = settings("source_routes"),
            customFontImporter = CustomFontImporter(context),
            ioDispatcher = ioDispatcher,
            validateImportedTypefaceWithSystem = false
        )
        sourceManager.exportToUri(Uri.fromFile(backupZip), nowMs = 1_765_843_200_000L).getOrThrow()

        ZipFile(backupZip).use { zip ->
            val json = zip.getInputStream(zip.getEntry(BackupSchema.ENTRY_BACKUP_JSON))
                .bufferedReader()
                .use { it.readText() }
            assertTrue(json.contains("\"readerRoutes\""))
            assertTrue(json.contains("\"hash4\""))
        }

        val targetDb = newDb()
        targetDb.readerRouteDao().upsert(ReaderRouteEntity("hash1", "built_in", 50L))
        targetDb.readerRouteDao().upsert(ReaderRouteEntity("hash2", "readium", 300L))
        val targetManager = BackupManager(
            appContext = context,
            database = targetDb,
            settingsRepository = settings("target_routes"),
            customFontImporter = CustomFontImporter(context),
            ioDispatcher = ioDispatcher,
            validateImportedTypefaceWithSystem = false
        )
        targetManager.importFromUri(Uri.fromFile(backupZip))

        assertEquals("readium", targetDb.readerRouteDao().getByFileHash("hash1")?.engine)
        assertEquals(100L, targetDb.readerRouteDao().getByFileHash("hash1")?.updatedAt)
        assertEquals("readium", targetDb.readerRouteDao().getByFileHash("hash2")?.engine)
        assertEquals(300L, targetDb.readerRouteDao().getByFileHash("hash2")?.updatedAt)
        assertNull(targetDb.readerRouteDao().getByFileHash("hash3"))
        assertEquals("readium", targetDb.readerRouteDao().getByFileHash("hash4")?.engine)
    }

    private fun settings(name: String): SettingsRepository = SettingsRepository(
        PreferenceDataStoreFactory.create(
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            produceFile = { File(tempFolder.newFolder(), "$name.preferences_pb") }
        )
    )
}
