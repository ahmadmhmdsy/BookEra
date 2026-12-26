package app.bookera.data.backup

import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.Locator
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.AnnotationKind
import app.bookera.domain.model.PageRect
import app.bookera.domain.model.AppLanguage
import app.bookera.domain.model.AppSettings
import app.bookera.domain.model.LibrarySortOption
import app.bookera.domain.model.LibraryViewMode
import app.bookera.domain.model.PageTurnDirection
import app.bookera.domain.model.ReaderAlignment
import app.bookera.domain.model.ReaderColorMode
import app.bookera.domain.model.ReaderFont
import app.bookera.domain.model.ReaderFontWeight
import app.bookera.domain.model.ReaderOrientation
import app.bookera.domain.model.ReadingStatus
import app.bookera.domain.model.ShellThemePreset
import app.bookera.domain.model.StorageAccessTier
import kotlinx.serialization.Serializable

object BackupSchema {
    const val CURRENT_SCHEMA_VERSION = 1
    const val ENTRY_BACKUP_JSON = "backup.json"
    const val ENTRY_SETTINGS_JSON = "settings.json"
    const val FONTS_DIR_PREFIX = "fonts/"
}

@Serializable
data class BookEraBackupArchive(
    val schemaVersion: Int,
    val appVersionName: String,
    val appVersionCode: Int = 1,
    val exportedAt: Long,
    val exportDate: String,
    val books: List<BackupBookRecord> = emptyList(),
    val readingProgress: List<BackupProgressRecord> = emptyList(),
    val annotations: List<BackupAnnotationRecord> = emptyList(),
    val collections: List<BackupCollectionRecord> = emptyList(),
    val pageViews: List<BackupPageViewRecord> = emptyList(),
    val readerRoutes: List<BackupReaderRouteRecord> = emptyList()
)

@Serializable
data class BackupBookRecord(
    val fileHash: String,
    val title: String,
    val author: String? = null,
    val format: BookFormat = BookFormat.UNKNOWN,
    val status: ReadingStatus = ReadingStatus.NONE,
    val favorite: Boolean = false,
    val inTrash: Boolean = false,
    val lastOpenedAt: Long? = null,
    val addedAt: Long = 0L,
    val updatedAt: Long = 0L
)

@Serializable
data class BackupProgressRecord(
    val fileHash: String,
    val locator: Locator,
    val totalProgression: Double,
    val updatedAt: Long
)

@Serializable
data class BackupPageViewRecord(
    val fileHash: String,
    val marginLeft: Float = 0f,
    val marginTop: Float = 0f,
    val marginRight: Float = 0f,
    val marginBottom: Float = 0f,
    val splitSpreads: Boolean = false,
    val updatedAt: Long = 0L
)

@Serializable
data class BackupReaderRouteRecord(
    val fileHash: String,
    val engine: String,
    val updatedAt: Long = 0L
)

@Serializable
data class BackupAnnotationRecord(
    val fileHash: String,
    val kind: AnnotationKind,
    val locator: Locator,
    val endLocator: Locator? = null,
    val quotedText: String? = null,
    val noteText: String? = null,
    val colorKey: AnnotationColorKey = AnnotationColorKey.YELLOW,
    val bookTitleSnapshot: String = "",
    val isOrphaned: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val rects: List<PageRect>? = null
)

@Serializable
data class BackupCollectionRecord(
    val name: String,
    val createdAt: Long = 0L,
    val bookFileHashes: List<String> = emptyList()
)

@Serializable
data class BackupImportedFontRecord(
    val id: String,
    val displayName: String,
    val fileName: String,
    val archivePath: String
)

@Serializable
data class BackupSettingsRecord(
    val schemaVersion: Int = BackupSchema.CURRENT_SCHEMA_VERSION,
    val shellThemePreset: String = ShellThemePreset.CLASSIC_TEAL_WARM_PAPER.storageKey,
    val languageTag: String? = null,
    val readerColorMode: String = ReaderColorMode.DAY.storageKey,
    val readerFont: String = ReaderFont.LITERATA.storageKey,
    val activeCustomFontId: String? = null,
    val importedFonts: List<BackupImportedFontRecord> = emptyList(),
    val fontSizeSp: Float = 18f,
    val fontWeight: String = ReaderFontWeight.REGULAR.storageKey,
    val lineSpacing: Float = 1.45f,
    val marginHorizontalDp: Int = 20,
    val marginVerticalDp: Int = 16,
    val paragraphIndentEm: Float = 0f,
    val paragraphSpacingEm: Float = 0.65f,
    val alignment: String = ReaderAlignment.START.storageKey,
    val arabicAlignment: String = ReaderAlignment.START.storageKey,
    val hyphenation: Boolean = true,
    val pageTurnDirection: String = PageTurnDirection.AUTO.storageKey,
    val continuousScroll: Boolean = false,
    val brightnessFollowSystem: Boolean = true,
    val manualBrightness: Float = 0.7f,
    val readerOrientation: String = ReaderOrientation.AUTO.storageKey,
    val keepScreenOn: Boolean = true,
    val volumeKeysTurnPages: Boolean = false,
    val ttsSpeechRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val libraryViewMode: String = LibraryViewMode.LIST.storageKey,
    val librarySortOption: String = LibrarySortOption.LAST_OPENED.storageKey,
    val librarySortAscending: Boolean = false,
    val storageAccessTier: String = StorageAccessTier.UNSET.storageKey,
    val excludedFolders: Set<String> = emptySet()
) {
    fun toAppSettings(): AppSettings = AppSettings(
        shellThemePreset = ShellThemePreset.fromKey(shellThemePreset),
        language = AppLanguage.fromTag(languageTag),
        readerColorMode = ReaderColorMode.fromKey(readerColorMode),
        readerFont = ReaderFont.fromKey(readerFont),
        activeCustomFontId = activeCustomFontId,
        importedFonts = emptyList(),
        fontSizeSp = fontSizeSp,
        fontWeight = ReaderFontWeight.fromKey(fontWeight),
        lineSpacing = lineSpacing,
        marginHorizontalDp = marginHorizontalDp,
        marginVerticalDp = marginVerticalDp,
        paragraphIndentEm = paragraphIndentEm,
        paragraphSpacingEm = paragraphSpacingEm,
        alignment = ReaderAlignment.fromKey(alignment),
        arabicAlignment = ReaderAlignment.fromKey(arabicAlignment),
        hyphenation = hyphenation,
        pageTurnDirection = PageTurnDirection.fromKey(pageTurnDirection),
        continuousScroll = continuousScroll,
        brightnessFollowSystem = brightnessFollowSystem,
        manualBrightness = manualBrightness,
        readerOrientation = ReaderOrientation.fromKey(readerOrientation),
        keepScreenOn = keepScreenOn,
        volumeKeysTurnPages = volumeKeysTurnPages,
        ttsSpeechRate = ttsSpeechRate,
        ttsPitch = ttsPitch,
        libraryViewMode = LibraryViewMode.fromKey(libraryViewMode),
        librarySortOption = LibrarySortOption.fromKey(librarySortOption),
        librarySortAscending = librarySortAscending,
        storageAccessTier = StorageAccessTier.fromKey(storageAccessTier),
        excludedFolders = excludedFolders
    )
}

data class BackupPreviewSummary(
    val schemaVersion: Int,
    val appVersionName: String,
    val exportDate: String,
    val bookCount: Int,
    val progressCount: Int,
    val annotationCount: Int,
    val collectionCount: Int,
    val hasSettings: Boolean,
    val fontCount: Int
)

data class BackupExportResult(
    val bookCount: Int,
    val progressCount: Int,
    val annotationCount: Int,
    val collectionCount: Int,
    val fontCount: Int
)

data class BackupImportResult(
    val booksUpdated: Int,
    val progressApplied: Int,
    val annotationsAdded: Int,
    val annotationsUpdated: Int,
    val collectionsMerged: Int,
    val fontsRestored: Int,
    val settingsApplied: Boolean,
    val partial: Boolean = false,
    val failedParts: List<String> = emptyList()
)
