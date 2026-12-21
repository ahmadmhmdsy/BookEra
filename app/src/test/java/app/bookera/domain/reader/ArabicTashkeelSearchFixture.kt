package app.bookera.domain.reader

/**
 * Minimal-pair fixture for typed-tashkeel search. Kept separate from the T10
 * sample fixture so the T10 evidence and data stay untouched. Every entry is
 * searched as its own unit, which lets tests name exactly which forms match.
 */
object ArabicTashkeelSearchFixture {
    val FORMS: List<String> = listOf(
        "كتب",       // 0  unvowelled
        "كَتَبَ",     // 1  kataba
        "كُتُبٌ",     // 2  kutubun
        "الْكُتُبِ",   // 3  al-kutubi
        "مَكْتَبَة",   // 4  maktabah (not kataba)
        "يَكْتُبُ",    // 5  yaktubu
        "كِتَاب",     // 6  kitab (not kataba)
        "كَاتِب",     // 7  katib (not kataba)
        "وَكَتَبَ",    // 8  wa-kataba
        "كَتَبَتْ",    // 9  katabat
        "كُتُب",      // 10 kutub (no final mark)
        "أَكَلَ",     // 11 akala with hamza
        "اَكَلَ"      // 12 akala with bare alef
    )
}
