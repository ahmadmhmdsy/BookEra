package app.bookera.ui.screens.reader

import android.graphics.Bitmap
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.Locator
import app.bookera.core.contracts.SpeechState
import app.bookera.core.contracts.TocEntry
import app.bookera.data.speech.SpeechSessionState
import app.bookera.domain.model.AppSettings
import app.bookera.domain.model.BookAnnotation
import app.bookera.domain.reader.PageRegion
import app.bookera.domain.reader.PageSlot
import app.bookera.domain.reader.PageSlots
import app.bookera.domain.reader.PageText
import app.bookera.domain.reader.PageView
import app.bookera.reader.reflow.PaginatedUnit

enum class TapZone {
    LEFT,
    CENTER,
    RIGHT
}

data class ViewportMetrics(
    val widthPx: Int = 1080,
    val heightPx: Int = 1800,
    val density: Float = 2.75f,
    val scaledDensity: Float = 2.75f
)

data class ActiveFootnote(
    val id: String,
    val text: String,
    val targetLocator: Locator? = null
)

enum class ReaderErrorKind {
    BOOK_NOT_FOUND,
    FILE_UNAVAILABLE,
    FILE_DISAPPEARED,
    CORRUPTED_FILE,
    TOO_LARGE,
    PASSWORD_NEEDED,
    PASSWORD_WRONG,
    EMPTY_CONTENT,
    UNKNOWN
}

sealed interface ReaderContentState {
    data object Loading : ReaderContentState
    data class ComingSoon(val format: BookFormat) : ReaderContentState
    data class Error(
        val message: String? = null,
        val kind: ReaderErrorKind = ReaderErrorKind.UNKNOWN
    ) : ReaderContentState
    data class Ready(
        val layoutKind: LayoutKind,
        val currentUnitIndex: Int,
        val totalUnits: Int,
        val toc: List<TocEntry>,
        val unitTitle: String?,
        val currentPageInUnit: Int,
        val totalPagesInUnit: Int,
        val currentCharOffset: Int,
        val totalProgression: Double,
        val isRtlContent: Boolean,
        val isRtlPageTurn: Boolean,
        val paginatedUnit: PaginatedUnit?,
        val pageBitmap: Bitmap?,
        val pagedBitmaps: Map<Int, Bitmap> = emptyMap(),
        val pagedAspectRatios: Map<Int, Float> = emptyMap(),
        val pagedThumbnails: Map<Int, Bitmap> = emptyMap(),
        /** Text of the pages that needed it so far; a scanned page never gets an entry. */
        val pagedTexts: Map<Int, PageText> = emptyMap(),
        val isLoadingUnit: Boolean,
        /** Comics have no text to search. */
        val canSearch: Boolean = layoutKind == LayoutKind.REFLOWABLE,
        /** How the pages of this book are cropped and split. */
        val pageView: PageView = PageView(),
        /** The pages in the order they are shown; a split spread takes two places. */
        val pageSlots: PageSlots = PageSlots(totalUnits),
        /** 0 for a whole page or the first half of a spread, 1 for the second half. */
        val currentHalf: Int = 0
    ) : ReaderContentState {
        val currentSlot: Int get() = pageSlots.indexOf(currentUnitIndex, currentHalf)

        val currentRegion: PageRegion
            get() = pageSlots.regionOf(PageSlot(currentUnitIndex, currentHalf), isRtlPageTurn)
    }
}

data class ReaderUiState(
    val bookTitle: String = "",
    val bookAuthor: String? = null,
    val bookLanguage: String? = null,
    val isCurrentBookArabic: Boolean = false,
    val format: BookFormat = BookFormat.UNKNOWN,
    val contentState: ReaderContentState = ReaderContentState.Loading,
    val settings: AppSettings = AppSettings(),
    val activeBrightnessFollowSystem: Boolean = true,
    val activeManualBrightness: Float = 0.7f,
    val isBrightnessGestureActive: Boolean = false,
    val isImportingFont: Boolean = false,
    val fontImportError: String? = null,
    val areBarsVisible: Boolean = true,
    val isSearchVisible: Boolean = false,
    val searchQuery: String = "",
    val isSearching: Boolean = false,
    val searchResults: List<Locator> = emptyList(),
    val activeSearchResultIndex: Int = -1,
    /** Grows each time the reader is sent to a match. A finished search alone must not move the page. */
    val searchJumpCount: Int = 0,
    /** After a jump the panel shrinks to one row, so that the match can be seen on the page. */
    val isSearchPanelCollapsed: Boolean = false,
    val matchTypedTashkeel: Boolean = false,
    val searchSubmittedQuery: String? = null,
    val currentUnitSearchMatches: List<SearchRenderRange> = emptyList(),
    val bookmarks: List<BookAnnotation> = emptyList(),
    val quotesAndNotes: List<BookAnnotation> = emptyList(),
    val currentUnitHighlights: List<HighlightRenderRange> = emptyList(),
    val activeSelection: TextRangeSelection? = null,
    val selectedText: String = "",
    val showNoteDialogForSelection: Boolean = false,
    val editingAnnotation: BookAnnotation? = null,
    val isCurrentPositionBookmarked: Boolean = false,
    val activeFootnote: ActiveFootnote? = null,
    /** A link that leaves the book, waiting for the reader to confirm it. */
    val pendingExternalLink: String? = null,
    val canNavigateBackInHistory: Boolean = false,
    val isBackChipVisible: Boolean = false,
    val speechState: SpeechState = SpeechState(),
    val speechSessionState: SpeechSessionState = SpeechSessionState(),
    val spokenSentenceRange: TextRangeSelection? = null
)
