package app.bookera.data.local

import androidx.room.TypeConverter
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.Locator
import app.bookera.domain.model.AnnotationColorKey
import app.bookera.domain.model.AnnotationKind
import app.bookera.domain.model.PageRect
import app.bookera.domain.model.ReadingStatus
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class BookEraTypeConverters {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @TypeConverter
    fun locatorToJson(locator: Locator?): String? =
        locator?.let { json.encodeToString(it) }

    @TypeConverter
    fun jsonToLocator(raw: String?): Locator? =
        raw?.let { json.decodeFromString<Locator>(it) }

    @TypeConverter
    fun pageRectsToJson(rects: List<PageRect>?): String? =
        rects?.let { json.encodeToString(it) }

    @TypeConverter
    fun jsonToPageRects(raw: String?): List<PageRect>? =
        raw?.let { json.decodeFromString<List<PageRect>>(it) }

    @TypeConverter
    fun bookFormatToString(format: BookFormat?): String? = format?.name

    @TypeConverter
    fun stringToBookFormat(raw: String?): BookFormat? =
        raw?.let { value -> runCatching { BookFormat.valueOf(value) }.getOrDefault(BookFormat.UNKNOWN) }

    @TypeConverter
    fun readingStatusToString(status: ReadingStatus?): String? = status?.name

    @TypeConverter
    fun stringToReadingStatus(raw: String?): ReadingStatus? =
        raw?.let { value -> runCatching { ReadingStatus.valueOf(value) }.getOrDefault(ReadingStatus.NONE) }

    @TypeConverter
    fun annotationKindToString(kind: AnnotationKind?): String? = kind?.name

    @TypeConverter
    fun stringToAnnotationKind(raw: String?): AnnotationKind? =
        raw?.let { value -> runCatching { AnnotationKind.valueOf(value) }.getOrDefault(AnnotationKind.NOTE) }

    @TypeConverter
    fun annotationColorToString(color: AnnotationColorKey?): String? = color?.name

    @TypeConverter
    fun stringToAnnotationColor(raw: String?): AnnotationColorKey? =
        raw?.let { value -> runCatching { AnnotationColorKey.valueOf(value) }.getOrDefault(AnnotationColorKey.YELLOW) }
}
