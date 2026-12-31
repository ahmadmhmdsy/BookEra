package app.bookera.ui.screens.reader

import androidx.compose.ui.graphics.toArgb
import app.bookera.domain.model.AppSettings
import app.bookera.domain.model.PageTurnDirection
import app.bookera.domain.model.ReaderAlignment
import app.bookera.domain.model.ReaderColorMode
import app.bookera.engines.readium.ReadiumFonts
import app.bookera.ui.theme.toTokens
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.preferences.Color as R2Color
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.navigator.preferences.ReadingProgression as R2ReadingProgression
import org.readium.r2.navigator.preferences.Spread
import org.readium.r2.navigator.preferences.TextAlign as R2TextAlign
import org.readium.r2.navigator.preferences.Theme as R2Theme
import org.readium.r2.shared.ExperimentalReadiumApi

/** Maps BookEra reader settings to Readium's EPUB preferences. */
internal object ReadiumPreferencesMapper {

    private val RTL_LANGUAGE_PREFIXES = setOf(
        "ar", "he", "iw", "fa", "ur", "ps", "sd", "ug", "yi", "dv", "ckb", "ku", "syr", "arc", "nqo"
    )

    fun isRtlLanguage(languageTag: String?): Boolean {
        val code = languageTag?.trim()?.substringBefore('-')?.substringBefore('_')?.lowercase()
        return code != null && code in RTL_LANGUAGE_PREFIXES
    }

    fun effectiveRtl(
        direction: PageTurnDirection,
        metadataRtl: Boolean,
        languageTag: String?
    ): Boolean = when (direction) {
        PageTurnDirection.RTL -> true
        PageTurnDirection.LTR -> false
        PageTurnDirection.AUTO -> metadataRtl || isRtlLanguage(languageTag)
    }

    @OptIn(ExperimentalReadiumApi::class)
    fun map(
        settings: AppSettings,
        isArabicBook: Boolean,
        isFixedLayout: Boolean
    ): EpubPreferences {
        val tokens = settings.readerColorMode.toTokens()
        val theme = when (settings.readerColorMode) {
            ReaderColorMode.DAY -> R2Theme.LIGHT
            ReaderColorMode.SEPIA -> R2Theme.SEPIA
            ReaderColorMode.NIGHT, ReaderColorMode.TWILIGHT, ReaderColorMode.CONSOLE -> R2Theme.DARK
        }
        val colorMode = if (isArabicBook) settings.arabicAlignment else settings.alignment
        return EpubPreferences(
            backgroundColor = R2Color(tokens.background.toArgb()),
            textColor = R2Color(tokens.text.toArgb()),
            theme = theme,
            fontFamily = FontFamily(ReadiumFonts.selectedFamily(settings)),
            fontSize = (settings.fontSizeSp / 18.0).coerceIn(0.5, 3.0),
            fontWeight = (settings.fontWeight.numericWeight / 400.0).coerceIn(0.5, 2.5),
            lineHeight = settings.lineSpacing.toDouble().coerceIn(1.0, 2.5),
            hyphens = settings.hyphenation,
            pageMargins = (settings.marginHorizontalDp / 20.0).coerceIn(0.0, 2.0),
            paragraphIndent = settings.paragraphIndentEm.toDouble().coerceAtLeast(0.0),
            paragraphSpacing = settings.paragraphSpacingEm.toDouble().coerceAtLeast(0.0),
            textAlign = when (colorMode) {
                ReaderAlignment.START -> R2TextAlign.START
                ReaderAlignment.JUSTIFY -> R2TextAlign.JUSTIFY
                ReaderAlignment.CENTER -> R2TextAlign.CENTER
            },
            readingProgression = when (settings.pageTurnDirection) {
                PageTurnDirection.AUTO -> null
                PageTurnDirection.LTR -> R2ReadingProgression.LTR
                PageTurnDirection.RTL -> R2ReadingProgression.RTL
            },
            scroll = !isFixedLayout && settings.continuousScroll,
            spread = if (isFixedLayout) Spread.NEVER else null
        )
    }
}
