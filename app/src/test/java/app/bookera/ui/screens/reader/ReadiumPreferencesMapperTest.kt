package app.bookera.ui.screens.reader

import app.bookera.domain.model.AppSettings
import app.bookera.domain.model.PageTurnDirection
import app.bookera.domain.model.ReaderAlignment
import app.bookera.domain.model.ReaderColorMode
import app.bookera.domain.model.ReaderFont
import app.bookera.domain.model.ReaderFontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.navigator.preferences.ReadingProgression as R2ReadingProgression
import org.readium.r2.navigator.preferences.Spread
import org.readium.r2.navigator.preferences.TextAlign as R2TextAlign
import org.readium.r2.navigator.preferences.Theme as R2Theme
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReadiumPreferencesMapperTest {

    @Test
    fun `effective RTL prefers explicit direction then metadata then language`() {
        assertFalse(ReadiumPreferencesMapper.effectiveRtl(PageTurnDirection.AUTO, metadataRtl = false, languageTag = "en"))
        assertTrue(ReadiumPreferencesMapper.effectiveRtl(PageTurnDirection.AUTO, metadataRtl = false, languageTag = "ar"))
        assertTrue(ReadiumPreferencesMapper.effectiveRtl(PageTurnDirection.AUTO, metadataRtl = false, languageTag = "ar-EG"))
        assertTrue(ReadiumPreferencesMapper.effectiveRtl(PageTurnDirection.AUTO, metadataRtl = true, languageTag = "en"))
        assertFalse(ReadiumPreferencesMapper.effectiveRtl(PageTurnDirection.LTR, metadataRtl = true, languageTag = "ar"))
        assertTrue(ReadiumPreferencesMapper.effectiveRtl(PageTurnDirection.RTL, metadataRtl = false, languageTag = "en"))
    }

    @Test
    fun `maps font, weight, spacing, margins, alignment and theme`() {
        val settings = AppSettings(
            readerColorMode = ReaderColorMode.SEPIA,
            readerFont = ReaderFont.PLUS_JAKARTA_SANS,
            fontSizeSp = 24f,
            fontWeight = ReaderFontWeight.BOLD,
            lineSpacing = 1.8f,
            marginHorizontalDp = 30,
            paragraphIndentEm = 1.5f,
            paragraphSpacingEm = 0.9f,
            alignment = ReaderAlignment.JUSTIFY,
            hyphenation = false
        )
        val prefs = ReadiumPreferencesMapper.map(settings, isArabicBook = false, isFixedLayout = false)
        assertEquals(R2Theme.SEPIA, prefs.theme)
        assertEquals("BookEra plus_jakarta_sans", prefs.fontFamily?.name)
        assertEquals(24.0 / 18.0, prefs.fontSize ?: 0.0, 0.0001)
        assertEquals(1.75, prefs.fontWeight ?: 0.0, 0.0001)
        assertEquals(1.8, prefs.lineHeight ?: 0.0, 0.0001)
        assertEquals(1.5, prefs.pageMargins ?: 0.0, 0.0001)
        assertEquals(1.5, prefs.paragraphIndent ?: 0.0, 0.0001)
        assertEquals(0.9, prefs.paragraphSpacing ?: 0.0, 0.0001)
        assertEquals(R2TextAlign.JUSTIFY, prefs.textAlign)
        assertEquals(false, prefs.hyphens)
        assertNull(prefs.readingProgression)
    }

    @Test
    fun `Arabic book uses Arabic alignment and Arabic font family name`() {
        val settings = AppSettings(
            readerFont = ReaderFont.NOTO_NASKH_ARABIC,
            alignment = ReaderAlignment.START,
            arabicAlignment = ReaderAlignment.CENTER
        )
        val prefs = ReadiumPreferencesMapper.map(settings, isArabicBook = true, isFixedLayout = false)
        assertEquals(R2TextAlign.CENTER, prefs.textAlign)
        assertEquals("BookEra noto_naskh_arabic", prefs.fontFamily?.name)
    }

    @Test
    fun `custom imported font is selected when active`() {
        val settings = AppSettings(
            activeCustomFontId = "font-123",
            importedFonts = listOf(
                app.bookera.domain.model.ImportedFont("font-123", "My Font", "my.ttf", "/tmp/my.ttf")
            )
        )
        val prefs = ReadiumPreferencesMapper.map(settings, isArabicBook = false, isFixedLayout = false)
        assertEquals("BookEra Custom font-123", prefs.fontFamily?.name)
    }

    @Test
    fun `explicit page turn direction sets reading progression and fixed layout disables scroll`() {
        val rtl = ReadiumPreferencesMapper.map(
            AppSettings(pageTurnDirection = PageTurnDirection.RTL, continuousScroll = true),
            isArabicBook = true,
            isFixedLayout = false
        )
        assertEquals(R2ReadingProgression.RTL, rtl.readingProgression)
        assertEquals(true, rtl.scroll)
        assertEquals(1.0, rtl.fontWeight ?: 0.0, 0.0001)

        val ltrFixed = ReadiumPreferencesMapper.map(
            AppSettings(pageTurnDirection = PageTurnDirection.LTR, continuousScroll = true),
            isArabicBook = false,
            isFixedLayout = true
        )
        assertEquals(R2ReadingProgression.LTR, ltrFixed.readingProgression)
        assertEquals(false, ltrFixed.scroll)
        assertEquals(Spread.NEVER, ltrFixed.spread)

        val night = ReadiumPreferencesMapper.map(
            AppSettings(readerColorMode = ReaderColorMode.NIGHT),
            isArabicBook = false,
            isFixedLayout = false
        )
        assertEquals(R2Theme.DARK, night.theme)
    }
}
