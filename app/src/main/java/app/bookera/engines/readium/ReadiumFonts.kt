package app.bookera.engines.readium

import android.content.Context
import androidx.annotation.FontRes
import app.bookera.R
import app.bookera.core.contracts.BookFormat
import app.bookera.domain.model.AppSettings
import app.bookera.domain.model.ImportedFont
import app.bookera.domain.model.ReaderFont
import java.io.File
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.data.CompositeContainer
import org.readium.r2.shared.util.data.Container
import org.readium.r2.shared.util.data.ReadError
import org.readium.r2.shared.util.mediatype.MediaType
import org.readium.r2.shared.util.resource.InMemoryResource
import org.readium.r2.shared.util.resource.Resource
import org.readium.r2.shared.util.resource.SingleResourceContainer

/** One font file that can be used by Readium's @font-face declarations. */
internal data class ReadiumFontEntry(
    /** CSS font-family name used in EpubPreferences and @font-face. */
    val family: String,
    /** Path relative to the publication package, used for the manifest link and container. */
    val relativePath: String,
    /** Absolute URL the navigator sees under https://readium_package/. */
    val url: String,
    val mediaType: MediaType,
    val readBytes: () -> ByteArray?
)

/**
 * Bundled and imported fonts for Readium. Readium's navigator only serves resources that exist in
 * the publication manifest and container, so every font gets a manifest link and a synthetic
 * entry in a custom container. The bytes are read lazily when the WebView asks for them.
 */
internal object ReadiumFonts {
    private const val FONT_FAMILIES_DIR = "bookera-fonts"
    private const val PACKAGE_HOST = "https://readium_package/"

    @OptIn(ExperimentalReadiumApi::class)
    fun familyName(font: ReaderFont): String = "BookEra ${font.storageKey}"

    fun customFamilyName(id: String): String = "BookEra Custom $id"

    val arabicFallbackFamily: String
        @OptIn(ExperimentalReadiumApi::class)
        get() = familyName(ReaderFont.NOTO_NASKH_ARABIC)

    /** The family the reader should use for the current settings. */
    @OptIn(ExperimentalReadiumApi::class)
    fun selectedFamily(settings: AppSettings): String {
        val customId = settings.activeCustomFontId
        if (customId != null && settings.importedFonts.any { it.id == customId }) {
            return customFamilyName(customId)
        }
        return familyName(settings.readerFont)
    }

    fun entries(context: Context, importedFonts: List<ImportedFont>): List<ReadiumFontEntry> {
        val bundled = ReaderFont.entries.map { font -> bundledEntry(context, font) }
        val custom = importedFonts.map { font -> importedEntry(font) }
        return bundled + custom
    }

    private fun bundledEntry(context: Context, font: ReaderFont): ReadiumFontEntry {
        val resource = bundledResource(font)
        val relativePath = "$FONT_FAMILIES_DIR/${resource.fileName}"
        return ReadiumFontEntry(
            family = familyName(font),
            relativePath = relativePath,
            url = PACKAGE_HOST + relativePath,
            mediaType = resource.mediaType,
            readBytes = {
                runCatching { context.resources.openRawResource(resource.resId).use { it.readBytes() } }.getOrNull()
            }
        )
    }

    private fun importedEntry(font: ImportedFont): ReadiumFontEntry {
        val extension = font.fileName.substringAfterLast('.', "").lowercase()
        val safeExtension = extension.takeIf { it in setOf("ttf", "otf", "woff", "woff2") } ?: "ttf"
        val fileName = "${font.id}.$safeExtension"
        val relativePath = "$FONT_FAMILIES_DIR/$fileName"
        return ReadiumFontEntry(
            family = customFamilyName(font.id),
            relativePath = relativePath,
            url = PACKAGE_HOST + relativePath,
            mediaType = when (safeExtension) {
                "otf" -> MediaType.OTF
                "woff" -> MediaType.WOFF
                "woff2" -> MediaType.WOFF2
                else -> MediaType.TTF
            },
            readBytes = {
                runCatching {
                    val file = File(font.filePath)
                    if (file.isFile && file.canRead()) file.readBytes() else null
                }.getOrNull()
            }
        )
    }

    private data class BundledFontResource(
        val resId: Int,
        val fileName: String,
        val mediaType: MediaType
    )

    @OptIn(ExperimentalReadiumApi::class)
    private fun bundledResource(font: ReaderFont): BundledFontResource = when (font) {
        ReaderFont.LITERATA -> BundledFontResource(R.font.literata, "literata.ttf", MediaType.TTF)
        ReaderFont.SOURCE_SERIF_4 -> BundledFontResource(R.font.source_serif_4, "source_serif_4.ttf", MediaType.TTF)
        ReaderFont.PLUS_JAKARTA_SANS -> BundledFontResource(R.font.plus_jakarta_sans, "plus_jakarta_sans.ttf", MediaType.TTF)
        ReaderFont.JETBRAINS_MONO -> BundledFontResource(R.font.jetbrains_mono, "jetbrains_mono.ttf", MediaType.TTF)
        // Upstream OpenDyslexic is distributed as OTF; Readium needs the matching media type.
        ReaderFont.OPEN_DYSLEXIC -> BundledFontResource(R.font.opendyslexic, "opendyslexic.otf", MediaType.OTF)
        ReaderFont.NOTO_NASKH_ARABIC -> BundledFontResource(R.font.noto_naskh_arabic, "noto_naskh_arabic.ttf", MediaType.TTF)
        ReaderFont.IBM_PLEX_SANS_ARABIC -> BundledFontResource(R.font.ibm_plex_sans_arabic, "ibm_plex_sans_arabic.ttf", MediaType.TTF)
    }

    fun manifestLinks(entries: List<ReadiumFontEntry>): List<Link> =
        entries.map { entry ->
            Link(
                href = requireNotNull(Url(entry.relativePath)) { "Invalid font path: ${entry.relativePath}" },
                mediaType = entry.mediaType,
                rels = setOf("font")
            )
        }

    fun container(entries: List<ReadiumFontEntry>): Container<Resource> {
        val containers = entries.map { entry ->
            val resource = InMemoryResource(
                sourceUrl = null,
                properties = Resource.Properties(),
                bytes = {
                    val bytes = entry.readBytes()
                    if (bytes == null || bytes.isEmpty()) {
                        Try.failure(ReadError.Decoding("Font file unavailable: ${entry.relativePath}"))
                    } else {
                        Try.success(bytes)
                    }
                }
            )
            SingleResourceContainer(
                entryUrl = requireNotNull(Url(entry.relativePath)) { "Invalid font path: ${entry.relativePath}" },
                resource = resource
            )
        }
        return CompositeContainer(*containers.toTypedArray())
    }

    /**
     * Declares every font as its own family. Latin families fall back to Noto Naskh Arabic for
     * Arabic glyphs; Arabic fonts stay first when selected.
     */
    @OptIn(ExperimentalReadiumApi::class)
    fun declare(
        configuration: EpubNavigatorFragment.Configuration,
        entries: List<ReadiumFontEntry>
    ) {
        val arabicFallback = arabicFallbackFamily
        for (entry in entries) {
            val alternates = if (entry.family != arabicFallback) {
                listOf(FontFamily(arabicFallback))
            } else {
                emptyList()
            }
            configuration.addFontFamilyDeclaration(
                fontFamily = FontFamily(entry.family),
                alternates = alternates
            ) {
                addFontFace {
                    addSource(requireNotNull(Url(entry.url)) { "Invalid font URL: ${entry.url}" })
                }
            }
        }
    }
}
