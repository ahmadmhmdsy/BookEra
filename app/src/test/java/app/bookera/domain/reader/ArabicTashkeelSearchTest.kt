package app.bookera.domain.reader

import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.Locator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ArabicTashkeelSearchTest {

    // Default and unvowelled-only queries stay broad: forms 6 (كِتَاب) and 7 (كَاتِب)
    // do not contain the ك-ت-ب sequence after stripping marks.
    private val broadKataba = listOf(0, 1, 2, 3, 4, 5, 8, 9, 10)

    @Test
    fun `default search and unvowelled queries stay broad`() = runTest {
        assertEquals(broadKataba, matchIndices("كتب", matchTypedTashkeel = false))
        assertEquals(broadKataba, matchIndices("كَتَبَ", matchTypedTashkeel = false))
        assertEquals(broadKataba, matchIndices("كتب", matchTypedTashkeel = true))
        assertEquals(broadKataba, matchIndices("كـتـب", matchTypedTashkeel = true))
    }

    @Test
    fun `match typed tashkeel requires only the marks typed in the query`() = runTest {
        // Full fatha on ك ت ب, substring match: كَتَبَ inside وَكَتَبَ and كَتَبَتْ.
        assertEquals(listOf(1, 8, 9), matchIndices("كَتَبَ", matchTypedTashkeel = true))

        // No final mark typed: كُتُبٌ and الْكُتُبِ are accepted despite their extra
        // final case marks; كَتَبَ and مَكْتَبَة/يَكْتُبُ are rejected by the typed dammas.
        assertEquals(listOf(2, 3, 10), matchIndices("كُتُب", matchTypedTashkeel = true))

        // Typed final dammatan is required: only كُتُبٌ matches.
        assertEquals(listOf(2), matchIndices("كُتُبٌ", matchTypedTashkeel = true))

        // Tatweel is still stripped inside a vowelled query.
        assertEquals(listOf(1, 8, 9), matchIndices("كَتَـبَ", matchTypedTashkeel = true))
    }

    @Test
    fun `letter folding is unchanged when typed tashkeel matching is on`() = runTest {
        assertEquals(listOf(11, 12), matchIndices("اَكَلَ", matchTypedTashkeel = true))
        assertEquals(listOf(11, 12), matchIndices("أَكَلَ", matchTypedTashkeel = true))
    }

    @Test
    fun `typed tashkeel matches keep raw offsets, marks, and surrounding context`() = runTest {
        val results = search("كَتَبَ", matchTypedTashkeel = true)
        assertEquals(listOf(1, 8, 9), results.map { unitIndex(it) })

        val exact = results[0]
        assertEquals(0, exact.charOffset)
        assertEquals("كَتَبَ", exact.highlight)

        val inWaKataba = results[1]
        assertEquals("وَكَتَبَ", ArabicTashkeelSearchFixture.FORMS[8])
        assertEquals(2, inWaKataba.charOffset)
        assertEquals("كَتَبَ", inWaKataba.highlight)
        assertEquals("وَ", inWaKataba.textBefore)

        val inKatabat = results[2]
        assertEquals(0, inKatabat.charOffset)
        assertEquals("كَتَبَ", inKatabat.highlight)
        assertEquals("تْ", inKatabat.textAfter)
    }

    private suspend fun matchIndices(query: String, matchTypedTashkeel: Boolean): List<Int> =
        search(query, matchTypedTashkeel).map(::unitIndex)

    private suspend fun search(query: String, matchTypedTashkeel: Boolean): List<Locator> =
        ReaderTextUtils.searchUnits(
            fileHash = "hash_arabic_tashkeel_fixture",
            unitsCount = ArabicTashkeelSearchFixture.FORMS.size,
            layoutKind = LayoutKind.REFLOWABLE,
            unitHref = { index -> "unit_$index" },
            unitTextProvider = { index -> ArabicTashkeelSearchFixture.FORMS[index] },
            query = query,
            options = TextSearchOptions(matchTypedTashkeel = matchTypedTashkeel)
        )

    private fun unitIndex(locator: Locator): Int =
        locator.href.orEmpty().removePrefix("unit_").toInt()
}
