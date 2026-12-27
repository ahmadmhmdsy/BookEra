package app.bookera.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import app.bookera.core.contracts.BookFormat
import app.bookera.domain.model.ReaderColorMode
import java.util.Locale
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WCAG 2.2 AA text contrast (>= 4.5:1) for every colour pair the reader modes and shell themes
 * use for text, plus 3:1 for the non-text top-bar accent. Colours live in AppThemeTokens; this
 * test is the regression net for T23b.
 */
class ThemeContrastTest {

    private fun contrastRatio(foreground: Color, background: Color): Double {
        // Composite translucent foregrounds (none of the AA pairs are translucent today, but this
        // keeps the helper honest if a token becomes semi-transparent).
        val effective = foreground.compositeOver(background)
        val lighter = maxOf(effective.luminance(), background.luminance()) + 0.05
        val darker = minOf(effective.luminance(), background.luminance()) + 0.05
        return lighter / darker
    }

    private fun assertAA(label: String, foreground: Color, background: Color) {
        val ratio = contrastRatio(foreground, background)
        assertTrue(
            String.format(
                Locale.ROOT,
                "%s must meet WCAG AA 4.5:1 but was %.2f:1 (fg=%s, bg=%s)",
                label,
                ratio,
                foreground.toHex(),
                background.toHex()
            ),
            ratio >= 4.5
        )
    }

    private fun assertNonText(label: String, foreground: Color, background: Color, minimum: Double = 3.0) {
        val ratio = contrastRatio(foreground, background)
        assertTrue(
            String.format(
                Locale.ROOT,
                "%s must meet %.1f:1 non-text contrast but was %.2f:1 (fg=%s, bg=%s)",
                label,
                minimum,
                ratio,
                foreground.toHex(),
                background.toHex()
            ),
            ratio >= minimum
        )
    }

    private fun Color.toHex(): String = String.format(
        Locale.ROOT,
        "#%02X%02X%02X",
        (red * 255f + 0.5f).toInt(),
        (green * 255f + 0.5f).toInt(),
        (blue * 255f + 0.5f).toInt()
    )

    @Test
    fun `reader text muted text and accents meet WCAG AA in all five color modes`() {
        for (mode in ReaderColorMode.entries) {
            val tokens = mode.toTokens()
            assertAA("${mode.name} body text on background", tokens.text, tokens.background)
            assertAA("${mode.name} muted text on background", tokens.mutedText, tokens.background)
            assertAA("${mode.name} accent text on background", tokens.accent, tokens.background)
        }
    }

    @Test
    fun `classic light shell text pairs meet WCAG AA`() {
        assertShellTextPairs("classic", ClassicTealWarmPaperTokens)
    }

    @Test
    fun `slate dark shell text pairs meet WCAG AA`() {
        assertShellTextPairs("slate", SlateDarkTokens)
    }

    private fun assertShellTextPairs(name: String, tokens: AppThemeTokens) {
        assertAA("$name onBackground on background", tokens.onBackground, tokens.background)
        assertAA("$name onSurface on surface", tokens.onSurface, tokens.surface)
        assertAA("$name onSurfaceVariant on surface", tokens.onSurfaceVariant, tokens.surface)
        assertAA("$name onSurfaceVariant on background", tokens.onSurfaceVariant, tokens.background)
        assertAA("$name onSurfaceVariant on surfaceVariant", tokens.onSurfaceVariant, tokens.surfaceVariant)
        assertAA("$name onTopBarContainer on topBarContainer", tokens.onTopBarContainer, tokens.topBarContainer)
        assertAA(
            "$name onTopBarContainerMuted on topBarContainer",
            tokens.onTopBarContainerMuted,
            tokens.topBarContainer
        )
        assertAA("$name primary on surface", tokens.primary, tokens.surface)
        assertAA("$name primary on background", tokens.primary, tokens.background)
        assertAA("$name primary on surfaceVariant", tokens.primary, tokens.surfaceVariant)
        assertAA("$name onPrimary on primary", tokens.onPrimary, tokens.primary)
        assertAA("$name onPrimaryContainer on primaryContainer", tokens.onPrimaryContainer, tokens.primaryContainer)
        assertAA(
            "$name drawerSelectedContent on drawerSelectedContainer",
            tokens.drawerSelectedContent,
            tokens.drawerSelectedContainer
        )
        assertAA("$name secondaryAccent on surface", tokens.secondaryAccent, tokens.surface)
        assertAA("$name secondaryAccent on background", tokens.secondaryAccent, tokens.background)
        assertAA("$name secondaryAccent on surfaceVariant", tokens.secondaryAccent, tokens.surfaceVariant)
        // Active read-aloud icon and scan progress are drawn on the dark top bar; aim for AA-level
        // visibility, not just the 3:1 non-text minimum.
        assertNonText("$name topBarAccent on topBarContainer", tokens.topBarAccent, tokens.topBarContainer)
        assertAA("$name topBarAccent on topBarContainer", tokens.topBarAccent, tokens.topBarContainer)
    }

    @Test
    fun `format badge labels meet WCAG AA on their containers in both palettes`() {
        val palettes = listOf(
            "classic" to ClassicTealWarmPaperTokens.formatBadgePalette,
            "slate" to SlateDarkTokens.formatBadgePalette
        )
        for ((paletteName, palette) in palettes) {
            for (format in BookFormat.entries) {
                val badge = palette.colorsFor(format)
                assertAA(
                    "$paletteName format badge ${format.name}",
                    badge.content,
                    badge.container
                )
            }
        }
        // Guard against a palette entry that is never reached because colorsFor maps it to the
        // "coming soon" bucket.
        for ((paletteName, palette) in palettes) {
            for ((badgeName, badge) in listOf(
                "epub" to palette.epub,
                "pdf" to palette.pdf,
                "txt" to palette.txt,
                "fb2" to palette.fb2,
                "docx" to palette.docx,
                "cbz" to palette.cbz,
                "comingSoon" to palette.comingSoon,
                "unknown" to palette.unknown
            )) {
                assertAA("$paletteName $badgeName badge", badge.content, badge.container)
            }
        }
    }
}
