package app.bookera.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.bookera.domain.model.ImportedFont
import app.bookera.domain.model.ReaderFont
import app.bookera.R
import java.io.File

val NotoNaskhArabicFontFamily = FontFamily(
    Font(R.font.noto_naskh_arabic, FontWeight.Normal)
)

val IbmPlexSansArabicFontFamily = FontFamily(
    Font(R.font.ibm_plex_sans_arabic, FontWeight.Normal)
)

val LiterataFontFamily = FontFamily(
    Font(R.font.literata, FontWeight.Normal),
    Font(R.font.noto_naskh_arabic, FontWeight.Normal)
)

val SourceSerif4FontFamily = FontFamily(
    Font(R.font.source_serif_4, FontWeight.Normal),
    Font(R.font.noto_naskh_arabic, FontWeight.Normal)
)

val PlusJakartaSansFontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.ibm_plex_sans_arabic, FontWeight.Normal)
)

val JetBrainsMonoFontFamily = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.ibm_plex_sans_arabic, FontWeight.Normal)
)

val OpenDyslexicFontFamily = FontFamily(
    Font(R.font.opendyslexic, FontWeight.Normal),
    Font(R.font.noto_naskh_arabic, FontWeight.Normal)
)

fun ReaderFont.toFontFamily(): FontFamily = when (this) {
    ReaderFont.LITERATA -> LiterataFontFamily
    ReaderFont.SOURCE_SERIF_4 -> SourceSerif4FontFamily
    ReaderFont.PLUS_JAKARTA_SANS -> PlusJakartaSansFontFamily
    ReaderFont.JETBRAINS_MONO -> JetBrainsMonoFontFamily
    ReaderFont.OPEN_DYSLEXIC -> OpenDyslexicFontFamily
    ReaderFont.NOTO_NASKH_ARABIC -> NotoNaskhArabicFontFamily
    ReaderFont.IBM_PLEX_SANS_ARABIC -> IbmPlexSansArabicFontFamily
}

fun ImportedFont.toFontFamily(): FontFamily {
    val file = File(filePath)
    if (!file.exists()) return FontFamily.Default
    val nativeTypeface = runCatching { android.graphics.Typeface.createFromFile(file) }.getOrNull()
        ?: return FontFamily.Default
    return FontFamily(androidx.compose.ui.text.font.Typeface(nativeTypeface))
}

val BookEraTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = LiterataFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        lineHeight = 38.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = LiterataFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 32.sp
    ),
    titleLarge = TextStyle(
        fontFamily = LiterataFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 20.sp,
        lineHeight = 28.sp
    ),
    titleMedium = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp
    ),
    labelLarge = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
)
