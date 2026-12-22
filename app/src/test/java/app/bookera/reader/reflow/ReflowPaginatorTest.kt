package app.bookera.reader.reflow

import android.graphics.Color
import android.graphics.Typeface
import android.text.Layout
import android.text.TextDirectionHeuristics
import app.bookera.domain.model.ReaderAlignment
import app.bookera.engines.model.BlockDirection
import app.bookera.engines.model.BookBlock
import app.bookera.engines.model.BookUnit
import app.bookera.engines.model.TextSpan
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReflowPaginatorTest {

    private fun sampleSettings(textSizePx: Float = 36f): ReflowSettings = ReflowSettings(
        viewportWidthPx = 720,
        viewportHeightPx = 900,
        marginHorizontalPx = 40,
        marginVerticalPx = 32,
        fontKey = "literata",
        typeface = Typeface.SERIF,
        textSizePx = textSizePx,
        lineSpacingMultiplier = 1.4f,
        alignment = ReaderAlignment.START,
        hyphenation = true,
        textColor = Color.BLACK,
        mutedColor = Color.DKGRAY,
        linkColor = Color.BLUE
    )

    @Test
    fun `paginator uses FIRSTSTRONG_LTR per paragraph, never letter-spaces Arabic, and caches by unit and settingsHash`() = runTest {
        val paginator = ReflowPaginator()
        val mixedUnit = BookUnit(
            id = "mixed_unit",
            title = "Mixed Direction",
            blocks = listOf(
                BookBlock.Heading(
                    level = 1,
                    spans = listOf(TextSpan("Chapter One", bold = true))
                ),
                BookBlock.Paragraph(
                    spans = listOf(
                        TextSpan("English paragraph with "),
                        TextSpan("bold", bold = true),
                        TextSpan(" and "),
                        TextSpan("italic", italic = true),
                        TextSpan(" words inside an English book.")
                    ),
                    dir = BlockDirection.AUTO
                ),
                BookBlock.Paragraph(
                    spans = listOf(
                        TextSpan("بِسْمِ اللَّهِ الرَّحْمَٰنِ الرَّحِيمِ. هذه فقرة عربية داخل كتاب إنجليزي يجب أن تُعرض من اليمين إلى اليسار.")
                    ),
                    dir = BlockDirection.AUTO
                ),
                BookBlock.Separator
            )
        )

        val settings = sampleSettings(36f)
        assertFalse(paginator.isCached(mixedUnit, settings))

        val paginated = paginator.paginate(mixedUnit, settings)
        assertTrue(paginator.isCached(mixedUnit, settings))
        assertEquals(1, paginator.cachedEntryCount())

        // Cache hit on identical settings
        val second = paginator.paginate(mixedUnit, settings)
        assertTrue(paginated === second)
        assertEquals(1, paginator.cachedEntryCount())

        // Changing text size creates distinct settingsHash and cache entry
        val larger = paginator.paginate(mixedUnit, sampleSettings(48f))
        assertFalse(paginated === larger)
        assertEquals(2, paginator.cachedEntryCount())

        // Verify FIRSTSTRONG_LTR gives LTR for English paragraph and RTL for Arabic paragraph
        val textSlices = paginated.pages.flatMap { it.elements }.filterIsInstance<PageElement.TextSlice>()
        val englishSlice = textSlices.first { it.layout.text.toString().contains("English paragraph") }
        val arabicSlice = textSlices.first { it.layout.text.toString().contains("فقرة عربية") }
        assertEquals(Layout.DIR_LEFT_TO_RIGHT, englishSlice.layout.getParagraphDirection(0))
        assertEquals(Layout.DIR_RIGHT_TO_LEFT, arabicSlice.layout.getParagraphDirection(0))

        // Verify Arabic paint never carries letter-spacing
        val paint = paginator.createTextPaint(settings)
        assertEquals(0f, paint.letterSpacing, 0f)
        assertEquals(TextDirectionHeuristics.FIRSTSTRONG_LTR, paginator.resolveDirectionHeuristic(BlockDirection.AUTO))
    }

    @Test
    fun `charOffset maps bidirectionally across pages and stays on screen when font size changes`() = runTest {
        val paginator = ReflowPaginator()
        val blocks = (1..25).map { idx ->
            BookBlock.Paragraph(
                spans = listOf(
                    TextSpan("Paragraph $idx: Readers trace margins with patient attention, turning pages in unhurried silence while afternoon light shifts across wooden tables.")
                )
            )
        }
        val longUnit = BookUnit(
            id = "long_unit",
            title = "Long Chapter",
            blocks = blocks
        )

        val smallSettings = sampleSettings(textSizePx = 28f)
        val largeSettings = sampleSettings(textSizePx = 54f)

        val smallPaginated = paginator.paginate(longUnit, smallSettings)
        val largePaginated = paginator.paginate(longUnit, largeSettings)

        assertTrue(smallPaginated.pageCount >= 2)
        assertTrue(largePaginated.pageCount > smallPaginated.pageCount)

        // Pick a mid-book charOffset from small pagination page 1
        val targetOffset = smallPaginated.charOffsetForPage(1)
        assertTrue(targetOffset > 0)

        // Round-trip in small layout
        assertEquals(1, smallPaginated.pageForCharOffset(targetOffset))

        // After font size change, targetOffset must remain inside the resolved page's range
        val newPage = largePaginated.pageForCharOffset(targetOffset)
        val page = largePaginated.pages[newPage]
        assertTrue(
            "Expected charOffset $targetOffset within [${page.startCharOffset}, ${page.endCharOffset}]",
            targetOffset in page.startCharOffset..page.endCharOffset
        )
    }

    @Test
    fun `mid-paragraph page boundaries where page end equals next page start round-trip to the next page`() {
        val pages = listOf(
            ReflowPage(pageIndex = 0, startCharOffset = 0, endCharOffset = 1450, elements = emptyList()),
            ReflowPage(pageIndex = 1, startCharOffset = 1450, endCharOffset = 2900, elements = emptyList()),
            ReflowPage(pageIndex = 2, startCharOffset = 2900, endCharOffset = 4100, elements = emptyList())
        )
        val unit = PaginatedUnit(
            unitId = "contiguous",
            settingsHash = "hash",
            plainText = "a".repeat(4100),
            spanned = android.text.SpannedString("a".repeat(4100)),
            pages = pages,
            totalHeightPx = 2700f
        )

        for (p in pages.indices) {
            val offset = unit.charOffsetForPage(p)
            assertEquals("Page $p charOffset $offset should resolve back to page $p", p, unit.pageForCharOffset(offset))
        }
    }

    @Test
    fun `images scale to fit content width and height and are never split across pages`() = runTest {
        val paginator = ReflowPaginator()
        val wideTallBitmap = android.graphics.Bitmap.createBitmap(1600, 2000, android.graphics.Bitmap.Config.ARGB_8888)
        wideTallBitmap.eraseColor(Color.RED)
        val imageBytes = java.io.ByteArrayOutputStream().use { out ->
            wideTallBitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            wideTallBitmap.recycle()
            out.toByteArray()
        }

        val introParagraphs = (1..8).map { idx ->
            BookBlock.Paragraph(
                spans = listOf(TextSpan("Intro paragraph $idx taking vertical space before the full-width illustration appears below."))
            )
        }
        val unit = BookUnit(
            id = "img_unit",
            title = "Illustrations",
            blocks = introParagraphs + listOf(
                BookBlock.Image(bytes = imageBytes, alt = "Large diagram"),
                BookBlock.Paragraph(spans = listOf(TextSpan("Caption after image.")))
            )
        )

        val settings = sampleSettings(textSizePx = 38f)
        val paginated = paginator.paginate(unit, settings)

        val imageElements = paginated.pages.flatMap { page ->
            page.elements.filterIsInstance<PageElement.ImageElement>()
        }
        assertEquals("Image must appear intact as a single PageElement without splitting", 1, imageElements.size)

        val img = imageElements.first()
        assertTrue("Image width ${img.widthPx} must fit contentWidthPx ${settings.contentWidthPx}", img.widthPx <= settings.contentWidthPx + 0.5f)
        assertTrue("Image height ${img.heightPx} must fit contentHeightPx ${settings.contentHeightPx}", img.heightPx <= settings.contentHeightPx + 0.5f)

        val imgPage = paginated.pages.first { it.elements.contains(img) }
        assertTrue(
            "Image bottom must not overflow page bottom",
            img.topPx + img.heightPx <= settings.marginVerticalPx + settings.contentHeightPx + 0.5f
        )
        assertTrue("Expected image pushed onto a subsequent page or cleanly bounded on page", imgPage.pageIndex >= 1 || paginated.pageCount == 1)
    }

    @Test
    fun `laid out chapters with large pictures do not all stay in memory`() = runTest {
        val paginator = ReflowPaginator()
        val settings = sampleSettings()
        val picture = pngBytes(1200, 1600)
        val units = (1..12).map { idx ->
            BookUnit(id = "picture_$idx", title = null, blocks = listOf(BookBlock.Image(bytes = picture, alt = "Picture $idx")))
        }
        units.forEach { paginator.paginate(it, settings) }

        assertTrue("The newest chapter should be reused", paginator.isCached(units.last(), settings))
        assertTrue("The chapter before it should be reused", paginator.isCached(units[10], settings))
        assertTrue("Every picture was still held", paginator.cachedEntryCount() < units.size)
        assertTrue("The oldest chapter should be dropped first", !paginator.isCached(units.first(), settings))
    }

    @Test
    fun `a picture repeated in one chapter is decoded once`() = runTest {
        val picture = pngBytes(300, 200)
        val unit = BookUnit(id = "repeated", title = null, blocks = List(20) { BookBlock.Image(bytes = picture, alt = null) })

        val bitmaps = ReflowPaginator().paginate(unit, sampleSettings()).pages
            .flatMap { it.elements }
            .filterIsInstance<PageElement.ImageElement>()
            .map { it.bitmap }
        assertEquals(20, bitmaps.size)
        bitmaps.forEach { assertTrue("The picture was decoded again", it === bitmaps.first()) }
    }

    private fun pngBytes(width: Int, height: Int): ByteArray {
        val bitmap = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.RED)
        return java.io.ByteArrayOutputStream().use { out ->
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            bitmap.recycle()
            out.toByteArray()
        }
    }

    @Test
    fun `hit tester detects tapped footnote reference and link targets on paginated page`() = runTest {
        val paginator = ReflowPaginator()
        val unit = BookUnit(
            id = "spans_unit",
            title = "Spans",
            blocks = listOf(
                BookBlock.Paragraph(
                    spans = listOf(
                        TextSpan("Read "),
                        TextSpan("[1]", footnoteRefId = "fn1"),
                        TextSpan(" and visit "),
                        TextSpan("Chapter2", linkTarget = "#ch2"),
                        TextSpan(".")
                    )
                )
            )
        )

        val settings = sampleSettings(textSizePx = 36f)
        val paginated = paginator.paginate(unit, settings)
        val page0 = paginated.pages.first()
        val slice = page0.elements.filterIsInstance<PageElement.TextSlice>().first()
        val layout = slice.layout
        val spanned = layout.text as android.text.Spanned
        val targets = spanned.getSpans(0, spanned.length, BookSpanTarget::class.java)

        val fnSpan = targets.first { it.footnoteRefId == "fn1" }
        val fnMidOffset = (spanned.getSpanStart(fnSpan) + spanned.getSpanEnd(fnSpan)) / 2
        val fnLine = layout.getLineForOffset(fnMidOffset)
        val fnTapX = slice.leftPx + layout.getPrimaryHorizontal(fnMidOffset)
        val fnTapY = slice.topPx + (layout.getLineTop(fnLine) + layout.getLineBottom(fnLine)) / 2f

        val fnHit = ReflowPageHitTester.findInteractiveTargetAt(page0, fnTapX, fnTapY)
        assertEquals("fn1", fnHit?.footnoteRefId)

        val linkSpan = targets.first { it.linkTarget == "#ch2" }
        val linkMidOffset = (spanned.getSpanStart(linkSpan) + spanned.getSpanEnd(linkSpan)) / 2
        val linkLine = layout.getLineForOffset(linkMidOffset)
        val linkTapX = slice.leftPx + layout.getPrimaryHorizontal(linkMidOffset)
        val linkTapY = slice.topPx + (layout.getLineTop(linkLine) + layout.getLineBottom(linkLine)) / 2f

        val linkHit = ReflowPageHitTester.findInteractiveTargetAt(page0, linkTapX, linkTapY)
        assertEquals("#ch2", linkHit?.linkTarget)
    }

    @Test
    fun `font weight, paragraph indent, paragraph spacing, and Latin-only hyphenation affect pagination accurately`() = runTest {
        val paginator = ReflowPaginator()
        val latinUnit = BookUnit(
            id = "latin_style",
            title = "Latin",
            blocks = listOf(
                BookBlock.Paragraph(spans = listOf(TextSpan("Internationalization opportunities illuminate extraordinary typography across generations."))),
                BookBlock.Paragraph(spans = listOf(TextSpan("Second paragraph with distinct spacing above it.")))
            )
        )
        val arabicUnit = BookUnit(
            id = "arabic_style",
            title = "Arabic",
            blocks = listOf(
                BookBlock.Paragraph(spans = listOf(TextSpan("المحاذاة والخط العربي لا يستخدمان الواصلة التلقائية أبداً مهما طال السطر.")))
            )
        )

        val baseSettings = sampleSettings(36f).copy(
            fontWeight = app.bookera.domain.model.ReaderFontWeight.REGULAR,
            paragraphIndentEm = 0f,
            paragraphSpacingEm = 0.2f,
            hyphenation = true
        )
        val styledSettings = baseSettings.copy(
            fontWeight = app.bookera.domain.model.ReaderFontWeight.BOLD,
            paragraphIndentEm = 1.5f,
            paragraphSpacingEm = 1.2f
        )

        assertFalse(baseSettings.settingsHash() == styledSettings.settingsHash())

        val basePaginated = paginator.paginate(latinUnit, baseSettings)
        val styledPaginated = paginator.paginate(latinUnit, styledSettings)

        // Larger paragraph spacing increases vertical height of slices
        assertTrue(styledPaginated.totalHeightPx > basePaginated.totalHeightPx)

        // Paragraph indent adds LeadingMarginSpan.Standard on styled output
        val styledSlice = styledPaginated.pages.first().elements
            .filterIsInstance<PageElement.TextSlice>().first()
        val spanned = styledSlice.layout.text as android.text.Spanned
        val indents = spanned.getSpans(0, spanned.length, android.text.style.LeadingMarginSpan.Standard::class.java)
        assertTrue("Expected LeadingMarginSpan.Standard when paragraphIndentEm > 0", indents.isNotEmpty())

        // Latin layout enables hyphenation when hyphenation=true, Arabic disables hyphenation even when hyphenation=true
        val latinLayout = paginator.buildStaticLayout(
            spanned = "Extraordinary internationalization",
            paint = paginator.createTextPaint(baseSettings),
            widthPx = 400,
            alignment = app.bookera.engines.model.BlockAlignment.START,
            dir = BlockDirection.AUTO,
            settings = baseSettings
        )
        val arabicLayout = paginator.buildStaticLayout(
            spanned = "مرحبا بالعالم العربي الجميل",
            paint = paginator.createTextPaint(baseSettings),
            widthPx = 400,
            alignment = app.bookera.engines.model.BlockAlignment.START,
            dir = BlockDirection.AUTO,
            settings = baseSettings
        )
        assertEquals(Layout.HYPHENATION_FREQUENCY_NORMAL, latinLayout.hyphenationFrequency)
        assertEquals(Layout.HYPHENATION_FREQUENCY_NONE, arabicLayout.hyphenationFrequency)

        val arabicPaginated = paginator.paginate(arabicUnit, baseSettings)
        assertTrue(arabicPaginated.pageCount >= 1)
    }
}
