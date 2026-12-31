package app.bookera.engines.readium

import app.bookera.domain.reader.ArabicTashkeelSearchFixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.services.search.SearchService

@OptIn(ExperimentalReadiumApi::class)
class BookEraSearchAlgorithmTest {

    private val algorithm = BookEraSearchAlgorithm()

    @Test
    fun `defaults are case-insensitive, diacritic-insensitive and not whole-word`() {
        assertFalse(algorithm.options.caseSensitive == true)
        assertFalse(algorithm.options.diacriticSensitive == true)
        assertFalse(algorithm.options.wholeWord == true)
    }

    @Test
    fun `broad Arabic search folds tashkeel, tatweel and letter variants`() {
        val text = "الكتب | " + ArabicTashkeelSearchFixture.FORMS.joinToString(" | ")
        val ranges = runBlockingFind("الكتب", text, SearchService.Options())
        // One plain occurrence plus the fully vowelled fixture form; broad search finds both.
        assertEquals(2, ranges.size)
        assertTrue(ranges.all { text.substring(it.first, it.last + 1) in setOf("الكتب", "الْكُتُبِ") })
    }

    @Test
    fun `typed tashkeel mode matches only the mark-exact form and broad mode finds both`() {
        val text = "الكتب أولاً ثم الْكُتُبِ في الفصل"
        val strict = runBlockingFind(
            "الْكُتُبِ",
            text,
            SearchService.Options(diacriticSensitive = true)
        )
        assertEquals(1, strict.size)
        assertEquals("الْكُتُبِ", text.substring(strict.single().first, strict.single().last + 1))

        val broad = runBlockingFind("الْكُتُبِ", text, SearchService.Options(diacriticSensitive = false))
        assertEquals(2, broad.size)
    }

    @Test
    fun `range offsets map to the original text including diacritics`() {
        val text = "مقدمة الْكُتُبِ وخاتمة"
        val range = runBlockingFind("الكتب", text, SearchService.Options()).single()
        assertEquals("الْكُتُبِ", text.substring(range.first, range.last + 1))
        assertEquals(text.indexOf("الْكُتُبِ"), range.first)
    }

    @Test
    fun `case sensitivity is honoured when requested`() {
        val text = "Book book BOOK"
        val insensitive = runBlockingFind("book", text, SearchService.Options())
        assertEquals(3, insensitive.size)
        val sensitive = runBlockingFind("book", text, SearchService.Options(caseSensitive = true))
        assertEquals(1, sensitive.size)
        assertEquals("book", text.substring(sensitive.single().first, sensitive.single().last + 1))
    }

    private fun runBlockingFind(
        query: String,
        text: String,
        options: SearchService.Options
    ): List<IntRange> = kotlinx.coroutines.runBlocking {
        algorithm.findRanges(query, options, text, java.util.Locale.ROOT)
    }
}
