package app.bookera.engines.readium

import app.bookera.domain.reader.ReaderTextUtils
import java.util.Locale
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.services.search.SearchService
import org.readium.r2.shared.publication.services.search.StringSearchService

/**
 * Readium search algorithm backed by the same Arabic normalization and tashkeel rules as
 * BookEra's built-in reader. Readium's diacritic-sensitive option maps to "match typed
 * tashkeel"; its case-sensitive option maps to a case-sensitive Latin/Arabic search.
 */
@OptIn(ExperimentalReadiumApi::class)
internal class BookEraSearchAlgorithm : StringSearchService.Algorithm {

    override val options: SearchService.Options = SearchService.Options(
        caseSensitive = false,
        diacriticSensitive = false,
        wholeWord = false
    )

    override suspend fun findRanges(
        query: String,
        options: SearchService.Options,
        text: String,
        locale: Locale
    ): List<IntRange> = ReaderTextUtils.findSearchRanges(
        query = query,
        text = text,
        matchTypedTashkeel = options.diacriticSensitive == true,
        caseSensitive = options.caseSensitive == true
    )
}
