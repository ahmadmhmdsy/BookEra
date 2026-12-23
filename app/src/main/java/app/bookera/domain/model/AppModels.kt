package app.bookera.domain.model

import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.Locator
import kotlinx.serialization.Serializable

enum class ShellThemePreset(val storageKey: String) {
    CLASSIC_TEAL_WARM_PAPER("classic_teal_warm_paper"),
    SLATE_DARK("slate_dark"),
    SYSTEM_DYNAMIC("system_dynamic");

    companion object {
        fun fromKey(key: String?): ShellThemePreset =
            entries.firstOrNull { it.storageKey == key } ?: CLASSIC_TEAL_WARM_PAPER
    }
}

enum class ReaderColorMode(val storageKey: String) {
    DAY("day"),
    NIGHT("night"),
    SEPIA("sepia"),
    TWILIGHT("twilight"),
    CONSOLE("console");

    companion object {
        fun fromKey(key: String?): ReaderColorMode =
            entries.firstOrNull { it.storageKey == key } ?: DAY
    }
}

enum class AppLanguage(val languageTag: String?) {
    SYSTEM(null),
    ENGLISH("en"),
    ARABIC("ar");

    companion object {
        fun fromTag(tag: String?): AppLanguage = when {
            tag.isNullOrBlank() -> SYSTEM
            tag.startsWith("ar", ignoreCase = true) -> ARABIC
            tag.startsWith("en", ignoreCase = true) -> ENGLISH
            else -> SYSTEM
        }
    }
}

enum class ReaderFont(val storageKey: String) {
    LITERATA("literata"),
    SOURCE_SERIF_4("source_serif_4"),
    PLUS_JAKARTA_SANS("plus_jakarta_sans"),
    JETBRAINS_MONO("jetbrains_mono"),
    OPEN_DYSLEXIC("opendyslexic"),
    NOTO_NASKH_ARABIC("noto_naskh_arabic"),
    IBM_PLEX_SANS_ARABIC("ibm_plex_sans_arabic");

    companion object {
        fun fromKey(key: String?): ReaderFont =
            entries.firstOrNull { it.storageKey == key } ?: LITERATA
    }
}

enum class ReadingStatus {
    NONE,
    READING_NOW,
    TO_READ,
    HAVE_READ
}

enum class AnnotationKind {
    HIGHLIGHT,
    NOTE,
    BOOKMARK
}

enum class AnnotationColorKey {
    YELLOW,
    GREEN,
    BLUE,
    PINK,
    ORANGE
}

enum class ReaderAlignment(val storageKey: String) {
    START("start"),
    JUSTIFY("justify"),
    CENTER("center");

    companion object {
        fun fromKey(key: String?): ReaderAlignment =
            entries.firstOrNull { it.storageKey == key } ?: START
    }
}

enum class ReaderFontWeight(val storageKey: String, val numericWeight: Int) {
    REGULAR("regular", 400),
    MEDIUM("medium", 500),
    BOLD("bold", 700);

    companion object {
        fun fromKey(key: String?): ReaderFontWeight =
            entries.firstOrNull { it.storageKey == key } ?: REGULAR
    }
}

enum class ReaderOrientation(val storageKey: String) {
    AUTO("auto"),
    PORTRAIT("portrait"),
    LANDSCAPE("landscape"),
    LOCKED("locked");

    companion object {
        fun fromKey(key: String?): ReaderOrientation =
            entries.firstOrNull { it.storageKey == key } ?: AUTO
    }
}

@Serializable
data class ImportedFont(
    val id: String,
    val displayName: String,
    val fileName: String,
    val filePath: String
)

enum class PageTurnDirection(val storageKey: String) {
    AUTO("auto"),
    LTR("ltr"),
    RTL("rtl");

    companion object {
        fun fromKey(key: String?): PageTurnDirection =
            entries.firstOrNull { it.storageKey == key } ?: AUTO
    }
}

enum class LibraryViewMode(val storageKey: String) {
    LIST("list"),
    GRID("grid");

    companion object {
        fun fromKey(key: String?): LibraryViewMode =
            entries.firstOrNull { it.storageKey == key } ?: LIST
    }
}

enum class LibrarySortOption(val storageKey: String) {
    LAST_OPENED("last_opened"),
    TITLE("title"),
    AUTHOR("author"),
    SIZE("size"),
    PROGRESS("progress"),
    ADDED("added");

    companion object {
        fun fromKey(key: String?): LibrarySortOption =
            entries.firstOrNull { it.storageKey == key } ?: LAST_OPENED
    }
}

data class LibraryFilter(
    val status: ReadingStatus? = null,
    val onlyFavorites: Boolean = false,
    val format: BookFormat? = null,
    val author: String? = null,
    val series: String? = null,
    val folderPath: String? = null,
    val collectionId: Long? = null,
    val onlyDuplicates: Boolean = false,
    val inTrash: Boolean = false,
    val searchQuery: String = ""
)

data class LibrarySortConfig(
    val option: LibrarySortOption = LibrarySortOption.LAST_OPENED,
    val ascending: Boolean = false
)

data class AnnotationFilter(
    val fileHash: String? = null,
    val colorKey: AnnotationColorKey? = null,
    val kind: AnnotationKind? = null
)

enum class StorageAccessTier(val storageKey: String) {
    UNSET("unset"),
    ALL_FILES("all_files"),
    SCOPED_SAF("scoped_saf");

    companion object {
        fun fromKey(key: String?): StorageAccessTier =
            entries.firstOrNull { it.storageKey == key } ?: UNSET
    }
}

data class AppSettings(
    val shellThemePreset: ShellThemePreset = ShellThemePreset.CLASSIC_TEAL_WARM_PAPER,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val readerColorMode: ReaderColorMode = ReaderColorMode.DAY,
    val readerFont: ReaderFont = ReaderFont.LITERATA,
    val activeCustomFontId: String? = null,
    val importedFonts: List<ImportedFont> = emptyList(),
    val fontSizeSp: Float = 18f,
    val fontWeight: ReaderFontWeight = ReaderFontWeight.REGULAR,
    val lineSpacing: Float = 1.45f,
    val marginHorizontalDp: Int = 20,
    val marginVerticalDp: Int = 16,
    val paragraphIndentEm: Float = 0f,
    val paragraphSpacingEm: Float = 0.65f,
    val alignment: ReaderAlignment = ReaderAlignment.START,
    val arabicAlignment: ReaderAlignment = ReaderAlignment.START,
    val hyphenation: Boolean = true,
    val pageTurnDirection: PageTurnDirection = PageTurnDirection.AUTO,
    val continuousScroll: Boolean = false,
    val brightnessFollowSystem: Boolean = true,
    val manualBrightness: Float = 0.7f,
    val readerOrientation: ReaderOrientation = ReaderOrientation.AUTO,
    val keepScreenOn: Boolean = true,
    val volumeKeysTurnPages: Boolean = false,
    val ttsSpeechRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val libraryViewMode: LibraryViewMode = LibraryViewMode.LIST,
    val librarySortOption: LibrarySortOption = LibrarySortOption.LAST_OPENED,
    val librarySortAscending: Boolean = false,
    val storageAccessTier: StorageAccessTier = StorageAccessTier.UNSET,
    val excludedFolders: Set<String> = emptySet(),
    val standaloneDocumentUris: Set<String> = emptySet(),
    val activeReaderFileHash: String? = null
) {
    val activeFontKey: String
        get() = activeCustomFontId?.let { "custom:$it" } ?: readerFont.storageKey
}

data class LibraryBook(
    val id: Long = 0L,
    val uri: String,
    val treeUri: String? = null,
    val fileHash: String,
    val displayName: String,
    val title: String,
    val author: String? = null,
    val series: String? = null,
    val seriesIndex: Float? = null,
    val language: String? = null,
    val format: BookFormat,
    val coverPath: String? = null,
    val fileSizeBytes: Long = 0L,
    val lastModifiedMs: Long = 0L,
    val folderPath: String? = null,
    val readingStatus: ReadingStatus = ReadingStatus.NONE,
    val isFavorite: Boolean = false,
    val isAvailable: Boolean = true,
    val isInTrash: Boolean = false,
    val addedAt: Long = System.currentTimeMillis(),
    val lastOpenedAt: Long? = null,
    val updatedAt: Long = addedAt,
    val progress: Double = 0.0
)

data class ReadingProgress(
    val fileHash: String,
    val locator: Locator,
    val totalProgression: Double,
    val updatedAt: Long
)

data class BookAnnotation(
    val id: Long = 0L,
    val fileHash: String,
    val kind: AnnotationKind,
    val locator: Locator,
    val endLocator: Locator? = null,
    val quotedText: String? = null,
    val noteText: String? = null,
    val colorKey: AnnotationColorKey = AnnotationColorKey.YELLOW,
    val bookTitleSnapshot: String,
    val isOrphaned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /** Where the text stands on its page. Only for books with fixed pages. */
    val rects: List<PageRect> = emptyList()
)

data class BookCollection(
    val id: Long = 0L,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
    val bookCount: Int = 0
)

data class WatchedFolder(
    val treeUri: String,
    val displayName: String,
    val lastScannedAt: Long = System.currentTimeMillis(),
    val bookCount: Int = 0
)

data class NameCount(
    val name: String,
    val count: Int
)

data class FormatCount(
    val format: BookFormat,
    val count: Int
)

data class FolderCount(
    val folderPath: String,
    val count: Int
)

data class DuplicateGroup(
    val fileHash: String,
    val count: Int,
    val sampleTitle: String
)
