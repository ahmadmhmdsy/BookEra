package app.bookera.engines.readium

import android.content.Context
import android.net.Uri
import app.bookera.domain.model.ImportedFont
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Layout
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.search.StringSearchService
import org.readium.r2.shared.publication.services.search.searchServiceFactory
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.asset.Asset
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.data.CompositeContainer
import org.readium.r2.shared.util.data.Container
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.resource.Resource
import org.readium.r2.shared.util.toAbsoluteUrl
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser

/** An open Readium publication plus the fonts that were declared for it. */
internal class ReadiumBook(
    val generation: Int,
    val publication: Publication,
    val fonts: List<ReadiumFontEntry>,
    val importedFontSignature: List<String>,
    val isFixedLayout: Boolean,
    val title: String,
    val author: String?,
    val languageTag: String?,
    val fileHash: String
) {
    fun close() {
        runCatching { publication.close() }
    }
}

/**
 * Opens an EPUB with Readium. Runs on IO; the caller owns closing the returned book.
 */
@OptIn(ExperimentalReadiumApi::class)
internal class ReadiumPublicationLoader(private val context: Context) {

    suspend fun open(
        uri: String,
        fileHash: String,
        fallbackTitle: String,
        fallbackAuthor: String?,
        importedFonts: List<ImportedFont>,
        generation: Int
    ): Result<ReadiumBook> = withContext(Dispatchers.IO) {
        try {
            val fonts = ReadiumFonts.entries(context, importedFonts)
            val fontLinks = ReadiumFonts.manifestLinks(fonts)
            val fontContainer: Container<Resource> = ReadiumFonts.container(fonts)
            val httpClient = DefaultHttpClient()
            val assetRetriever = AssetRetriever(
                contentResolver = context.contentResolver,
                httpClient = httpClient
            )
            val parser = DefaultPublicationParser(
                context = context,
                httpClient = httpClient,
                assetRetriever = assetRetriever,
                pdfFactory = null
            )
            // Readium 3.4.0's PublicationOpener ignores the constructor-level
            // `onCreatePublication` (the field is never read), so pass it to `open()` where it is
            // actually applied. Without this the custom search algorithm and embedded fonts are
            // silently replaced by Readium defaults.
            val opener = PublicationOpener(publicationParser = parser)

            val asset = retrieveAsset(assetRetriever, uri).getOrElse { err ->
                return@withContext Result.failure(
                    IllegalStateException("Could not read EPUB: ${err.message}", err)
                )
            }
            val publication = when (
                val result = opener.open(
                    asset = asset,
                    allowUserInteraction = false,
                    onCreatePublication = {
                        manifest = manifest.copy(resources = manifest.resources + fontLinks)
                        container = CompositeContainer(container, fontContainer)
                        servicesBuilder.searchServiceFactory =
                            StringSearchService.createDefaultFactory(
                                searchAlgorithm = BookEraSearchAlgorithm()
                            )
                    }
                )
            ) {
                is Try.Success -> result.value
                is Try.Failure -> {
                    runCatching { asset.close() }
                    return@withContext Result.failure(
                        IllegalStateException("Could not open EPUB: ${result.value.message}")
                    )
                }
            }

            val language = publication.metadata.languages.firstOrNull()
                ?: publication.metadata.language?.code
            val title = publication.metadata.title?.takeIf { it.isNotBlank() } ?: fallbackTitle
            val author = publication.metadata.authors.firstOrNull()?.name?.takeIf { it.isNotBlank() }
                ?: fallbackAuthor
            Result.success(
                ReadiumBook(
                    generation = generation,
                    publication = publication,
                    fonts = fonts,
                    importedFontSignature = importedFonts.map { "${it.id}:${it.filePath}" },
                    isFixedLayout = publication.metadata.layout == Layout.FIXED,
                    title = title,
                    author = author,
                    languageTag = language,
                    fileHash = fileHash
                )
            )
        } catch (err: kotlinx.coroutines.CancellationException) {
            throw err
        } catch (err: Throwable) {
            Result.failure(err)
        }
    }

    private suspend fun retrieveAsset(assetRetriever: AssetRetriever, uri: String): Result<Asset> {
        if (uri.startsWith("/")) {
            val fileResult = assetRetriever.retrieve(File(uri))
            return when (fileResult) {
                is Try.Success -> Result.success(fileResult.value)
                is Try.Failure -> Result.failure(
                    IllegalStateException("Could not read EPUB file: ${fileResult.value.message}")
                )
            }
        }
        val url = runCatching { Uri.parse(uri).toAbsoluteUrl() }.getOrNull()
            ?: return Result.failure(IllegalStateException("Unsupported book URI"))
        val urlResult = assetRetriever.retrieve(url)
        return when (urlResult) {
            is Try.Success -> Result.success(urlResult.value)
            is Try.Failure -> Result.failure(
                IllegalStateException("Could not read EPUB: ${urlResult.value.message}")
            )
        }
    }
}
