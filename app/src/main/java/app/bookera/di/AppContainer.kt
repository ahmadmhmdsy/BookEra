package app.bookera.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import app.bookera.core.contracts.EngineRegistry
import app.bookera.core.contracts.SpeechController
import app.bookera.data.cache.CoverCacheManager
import app.bookera.data.debug.TestLibrarySeeder
import app.bookera.data.diagnostics.RingBufferLogger
import app.bookera.data.diagnostics.ScanStatsTracker
import app.bookera.data.local.BookEraDatabase
import app.bookera.data.repository.AnnotationRepository
import app.bookera.data.repository.DefaultEngineRegistry
import app.bookera.data.repository.LibraryRepository
import app.bookera.data.repository.ReaderRouteRepository
import app.bookera.data.repository.SettingsRepository
import app.bookera.data.scan.LibraryScanCoordinator
import app.bookera.data.scan.MetadataExtractionCoordinator
import app.bookera.data.speech.DefaultSpeechController
import app.bookera.data.speech.SpeechMediaSessionHost
import app.bookera.domain.usecase.ObserveLibraryUseCase
import app.bookera.engines.comic.CbzDocumentEngine
import app.bookera.engines.docx.DocxDocumentEngine
import app.bookera.engines.epub.EpubDocumentEngine
import app.bookera.engines.fb2.Fb2DocumentEngine
import app.bookera.engines.pdf.PdfDocumentEngine
import app.bookera.engines.text.TxtDocumentEngine

class AppContainer(
    context: Context,
    settingsDataStore: DataStore<Preferences>? = null
) {
    private val appContext = context.applicationContext

    val logger: RingBufferLogger by lazy {
        RingBufferLogger(capacity = 200).apply {
            i("AppContainer", "Initialized BookEra offline container")
        }
    }

    val scanStatsTracker: ScanStatsTracker by lazy {
        ScanStatsTracker()
    }

    val testLibrarySeeder: TestLibrarySeeder by lazy {
        TestLibrarySeeder(appContext, logger)
    }

    val settingsRepository: SettingsRepository by lazy {
        settingsDataStore?.let(::SettingsRepository) ?: SettingsRepository(appContext)
    }

    val customFontImporter: app.bookera.data.fonts.CustomFontImporter by lazy {
        app.bookera.data.fonts.CustomFontImporter(appContext)
    }

    val backupManager: app.bookera.data.backup.BackupManager by lazy {
        app.bookera.data.backup.BackupManager(
            appContext = appContext,
            database = database,
            settingsRepository = settingsRepository,
            customFontImporter = customFontImporter
        )
    }

    val database: BookEraDatabase by lazy {
        Room.databaseBuilder(
            appContext,
            BookEraDatabase::class.java,
            "bookera.db"
        )
            .addMigrations(
                BookEraDatabase.MIGRATION_1_2,
                BookEraDatabase.MIGRATION_2_3,
                BookEraDatabase.MIGRATION_3_4,
                BookEraDatabase.MIGRATION_4_5,
                BookEraDatabase.MIGRATION_5_6,
                BookEraDatabase.MIGRATION_6_7
            )
            .build()
    }

    val libraryRepository: LibraryRepository by lazy {
        LibraryRepository(
            bookDao = database.bookDao(),
            readingProgressDao = database.readingProgressDao(),
            collectionDao = database.collectionDao(),
            watchedFolderDao = database.watchedFolderDao(),
            pageViewDao = database.pageViewDao()
        )
    }

    val annotationRepository: AnnotationRepository by lazy {
        AnnotationRepository(
            annotationDao = database.annotationDao()
        )
    }

    val readerRouteRepository: ReaderRouteRepository by lazy {
        ReaderRouteRepository(
            readerRouteDao = database.readerRouteDao()
        )
    }

    val observeLibraryUseCase: ObserveLibraryUseCase by lazy {
        ObserveLibraryUseCase(libraryRepository)
    }

    val engineRegistry: EngineRegistry by lazy {
        DefaultEngineRegistry(
            listOf(
                EpubDocumentEngine(appContext),
                Fb2DocumentEngine(appContext),
                DocxDocumentEngine(appContext),
                PdfDocumentEngine(appContext),
                CbzDocumentEngine(appContext),
                TxtDocumentEngine(appContext)
            )
        )
    }

    val coverCacheManager: CoverCacheManager by lazy {
        CoverCacheManager(appContext)
    }

    val metadataExtractor: MetadataExtractionCoordinator by lazy {
        MetadataExtractionCoordinator(
            appContext = appContext,
            bookDao = database.bookDao(),
            engineRegistry = engineRegistry,
            coverCacheManager = coverCacheManager,
            logger = logger
        )
    }

    val scanCoordinator: LibraryScanCoordinator by lazy {
        LibraryScanCoordinator(
            appContext = appContext,
            bookDao = database.bookDao(),
            watchedFolderDao = database.watchedFolderDao(),
            settingsRepository = settingsRepository,
            engineRegistry = engineRegistry,
            logger = logger,
            scanStatsTracker = scanStatsTracker,
            coverCacheManager = coverCacheManager,
            metadataExtractor = metadataExtractor
        )
    }

    val speechController: SpeechController by lazy {
        DefaultSpeechController(
            context = appContext,
            sessionHost = SpeechMediaSessionHost(appContext)
        )
    }
}
