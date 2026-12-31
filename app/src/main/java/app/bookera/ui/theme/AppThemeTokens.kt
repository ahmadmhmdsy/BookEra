package app.bookera.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import app.bookera.core.contracts.BookFormat
import app.bookera.domain.model.ReaderColorMode
import app.bookera.domain.model.ShellThemePreset

@Immutable
data class FormatBadgeColor(
    val container: Color,
    val content: Color
)

@Immutable
data class FormatBadgePalette(
    val epub: FormatBadgeColor,
    val pdf: FormatBadgeColor,
    val txt: FormatBadgeColor,
    val fb2: FormatBadgeColor,
    val docx: FormatBadgeColor,
    val cbz: FormatBadgeColor,
    val comingSoon: FormatBadgeColor,
    val unknown: FormatBadgeColor
) {
    fun colorsFor(format: BookFormat): FormatBadgeColor = when (format) {
        BookFormat.EPUB -> epub
        BookFormat.PDF -> pdf
        BookFormat.TXT -> txt
        BookFormat.FB2 -> fb2
        BookFormat.DOCX -> docx
        BookFormat.CBZ -> cbz
        BookFormat.UNKNOWN -> unknown
        else -> comingSoon
    }
}

private val LightFormatBadgePalette = FormatBadgePalette(
    epub = FormatBadgeColor(container = Color(0xFFD0EDE7), content = Color(0xFF004D40)),
    pdf = FormatBadgeColor(container = Color(0xFFFADBD8), content = Color(0xFF8E241C)),
    txt = FormatBadgeColor(container = Color(0xFFDCE8F5), content = Color(0xFF1A4B7C)),
    fb2 = FormatBadgeColor(container = Color(0xFFFCE8C8), content = Color(0xFF7A4B00)),
    docx = FormatBadgeColor(container = Color(0xFFDDE3FA), content = Color(0xFF283593)),
    cbz = FormatBadgeColor(container = Color(0xFFF2DCF5), content = Color(0xFF6A1B7A)),
    comingSoon = FormatBadgeColor(container = Color(0xFFEAE3D5), content = Color(0xFF5D5346)),
    unknown = FormatBadgeColor(container = Color(0xFFE4E4E0), content = Color(0xFF4A4E4C))
)

private val DarkFormatBadgePalette = FormatBadgePalette(
    epub = FormatBadgeColor(container = Color(0xFF144B44), content = Color(0xFFA7F3E6)),
    pdf = FormatBadgeColor(container = Color(0xFF5A201D), content = Color(0xFFFFC8C2)),
    txt = FormatBadgeColor(container = Color(0xFF1B3A5C), content = Color(0xFFBBD9FA)),
    fb2 = FormatBadgeColor(container = Color(0xFF54390C), content = Color(0xFFFFDDA0)),
    docx = FormatBadgeColor(container = Color(0xFF232C66), content = Color(0xFFC8D2FF)),
    cbz = FormatBadgeColor(container = Color(0xFF4B1E57), content = Color(0xFFF3C6FA)),
    comingSoon = FormatBadgeColor(container = Color(0xFF332F28), content = Color(0xFFD7CCC0)),
    unknown = FormatBadgeColor(container = Color(0xFF2C3332), content = Color(0xFFC5CECC))
)

@Immutable
data class AppThemeTokens(
    val isDark: Boolean,
    val topBarContainer: Color,
    val onTopBarContainer: Color,
    /** Secondary text on [topBarContainer]; precomposited so it can be contrast-tested directly. */
    val onTopBarContainerMuted: Color,
    /** Accent for active states and progress drawn on [topBarContainer] (>= 3:1 non-text contrast). */
    val topBarAccent: Color,
    val background: Color,
    val onBackground: Color,
    val surface: Color,
    val onSurface: Color,
    val surfaceVariant: Color,
    val onSurfaceVariant: Color,
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val secondaryAccent: Color,
    val outline: Color,
    val drawerContainer: Color,
    val drawerSelectedContainer: Color,
    val drawerSelectedContent: Color,
    val formatBadgePalette: FormatBadgePalette,
    val readerColorModes: Map<ReaderColorMode, ReaderColorTokens> = DefaultReaderColorModes
)

@Immutable
data class ReaderColorTokens(
    val background: Color,
    val text: Color,
    val mutedText: Color,
    val accent: Color,
    val selection: Color
)

fun ReaderColorMode.toTokens(): ReaderColorTokens = when (this) {
    ReaderColorMode.DAY -> ReaderColorTokens(
        background = Color(0xFFFFFFFF),
        text = Color(0xFF1A1A1A),
        mutedText = Color(0xFF5D6360),
        accent = Color(0xFF00695C),
        selection = Color(0x4000695C)
    )
    ReaderColorMode.NIGHT -> ReaderColorTokens(
        background = Color(0xFF121212),
        text = Color(0xFFCFCFCF),
        mutedText = Color(0xFF93928E),
        accent = Color(0xFF64B5F6),
        selection = Color(0x4064B5F6)
    )
    ReaderColorMode.SEPIA -> ReaderColorTokens(
        background = Color(0xFFF4ECD8),
        text = Color(0xFF5B4636),
        mutedText = Color(0xFF75604F),
        accent = Color(0xFF8C531E),
        selection = Color(0x408C531E)
    )
    ReaderColorMode.TWILIGHT -> ReaderColorTokens(
        background = Color(0xFF2B2A33),
        text = Color(0xFFB8B2A7),
        mutedText = Color(0xFF9A948C),
        accent = Color(0xFF9FA8DA),
        selection = Color(0x409FA8DA)
    )
    ReaderColorMode.CONSOLE -> ReaderColorTokens(
        background = Color(0xFF000000),
        text = Color(0xFF33FF66),
        mutedText = Color(0xFF24B347),
        accent = Color(0xFF66FF99),
        selection = Color(0x4033FF66)
    )
}

val DefaultReaderColorModes: Map<ReaderColorMode, ReaderColorTokens> =
    ReaderColorMode.entries.associateWith { it.toTokens() }

val ClassicTealWarmPaperTokens = AppThemeTokens(
    isDark = false,
    topBarContainer = Color(0xFF00695C),
    onTopBarContainer = Color(0xFFFFFFFF),
    onTopBarContainerMuted = Color(0xFFD9E9E7),
    topBarAccent = Color(0xFFFFD180),
    background = Color(0xFFFAF8F3),
    onBackground = Color(0xFF1C2220),
    surface = Color(0xFFF3EFE6),
    onSurface = Color(0xFF1C2220),
    surfaceVariant = Color(0xFFE7E0D2),
    onSurfaceVariant = Color(0xFF4B5653),
    primary = Color(0xFF00695C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC4EAE2),
    onPrimaryContainer = Color(0xFF002923),
    secondaryAccent = Color(0xFF905500),
    outline = Color(0xFFC8C0B0),
    drawerContainer = Color(0xFFFAF8F3),
    drawerSelectedContainer = Color(0xFFD6EEE8),
    drawerSelectedContent = Color(0xFF004D40),
    formatBadgePalette = LightFormatBadgePalette
)

val SlateDarkTokens = AppThemeTokens(
    isDark = true,
    topBarContainer = Color(0xFF18232C),
    onTopBarContainer = Color(0xFFECF0F5),
    onTopBarContainerMuted = Color(0xFFCCD1D7),
    topBarAccent = Color(0xFFE0B25A),
    background = Color(0xFF10171E),
    onBackground = Color(0xFFE5ECF2),
    surface = Color(0xFF18222B),
    onSurface = Color(0xFFE5ECF2),
    surfaceVariant = Color(0xFF22303C),
    onSurfaceVariant = Color(0xFFA7B5C4),
    primary = Color(0xFF4DB6AC),
    onPrimary = Color(0xFF002B26),
    primaryContainer = Color(0xFF134843),
    onPrimaryContainer = Color(0xFFA9ECE4),
    secondaryAccent = Color(0xFFE0B25A),
    outline = Color(0xFF344454),
    drawerContainer = Color(0xFF141D25),
    drawerSelectedContainer = Color(0xFF1D3A3A),
    drawerSelectedContent = Color(0xFF80CBC4),
    formatBadgePalette = DarkFormatBadgePalette
)

val LocalAppThemeTokens = staticCompositionLocalOf { ClassicTealWarmPaperTokens }

private fun ColorScheme.toAppThemeTokens(isDark: Boolean): AppThemeTokens = AppThemeTokens(
    isDark = isDark,
    topBarContainer = primary,
    onTopBarContainer = onPrimary,
    onTopBarContainerMuted = onPrimary.copy(alpha = 0.85f).compositeOver(primary),
    topBarAccent = onPrimary,
    background = background,
    onBackground = onBackground,
    surface = surface,
    onSurface = onSurface,
    surfaceVariant = surfaceVariant,
    onSurfaceVariant = onSurfaceVariant,
    primary = primary,
    onPrimary = onPrimary,
    primaryContainer = primaryContainer,
    onPrimaryContainer = onPrimaryContainer,
    secondaryAccent = tertiary,
    outline = outline,
    drawerContainer = surface,
    drawerSelectedContainer = secondaryContainer,
    drawerSelectedContent = onSecondaryContainer,
    formatBadgePalette = if (isDark) DarkFormatBadgePalette else LightFormatBadgePalette
)

private fun AppThemeTokens.toMaterialColorScheme(): ColorScheme = if (isDark) {
    darkColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondaryAccent,
        background = background,
        onBackground = onBackground,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = onSurfaceVariant,
        outline = outline
    )
} else {
    lightColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondaryAccent,
        background = background,
        onBackground = onBackground,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = onSurfaceVariant,
        outline = outline
    )
}

@Composable
fun BookEraTheme(
    preset: ShellThemePreset = ShellThemePreset.CLASSIC_TEAL_WARM_PAPER,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val context = LocalContext.current

    val (tokens, colorScheme) = when (preset) {
        ShellThemePreset.CLASSIC_TEAL_WARM_PAPER ->
            ClassicTealWarmPaperTokens to ClassicTealWarmPaperTokens.toMaterialColorScheme()
        ShellThemePreset.SLATE_DARK ->
            SlateDarkTokens to SlateDarkTokens.toMaterialColorScheme()
        ShellThemePreset.SYSTEM_DYNAMIC -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val dynamicScheme = if (systemDark) {
                    dynamicDarkColorScheme(context)
                } else {
                    dynamicLightColorScheme(context)
                }
                dynamicScheme.toAppThemeTokens(isDark = systemDark) to dynamicScheme
            } else {
                val fallback = if (systemDark) SlateDarkTokens else ClassicTealWarmPaperTokens
                fallback to fallback.toMaterialColorScheme()
            }
        }
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = tokens.topBarContainer.luminance() > 0.5f
            insetsController.isAppearanceLightNavigationBars = !tokens.isDark
        }
    }

    CompositionLocalProvider(LocalAppThemeTokens provides tokens) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = BookEraTypography,
            content = content
        )
    }
}
