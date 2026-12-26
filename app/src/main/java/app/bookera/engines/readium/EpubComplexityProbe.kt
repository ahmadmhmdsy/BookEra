package app.bookera.engines.readium

import android.content.Context
import android.net.Uri
import app.bookera.core.contracts.BookSource
import app.bookera.domain.reader.EpubProbeOutcome
import app.bookera.engines.common.BookReadBudget
import app.bookera.engines.common.BookTooLargeException
import app.bookera.engines.common.OpenArchive
import app.bookera.engines.common.ZipSourceHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads an EPUB's package document and content and decides whether BookEra's own reader can show
 * it, or whether it needs Readium.
 *
 * The probe is deliberately conservative: anything the own parser ignores (tables, SVG, MathML,
 * scripts, media, fixed layout, flex/grid/positioned CSS) sends the book to Readium. It reads a
 * bounded amount of the archive and never fetches remote resources.
 */
internal class EpubComplexityProbe(private val context: Context) {

    suspend fun probe(source: BookSource): EpubProbeOutcome = withContext(Dispatchers.IO) {
        try {
            probeBlocking(source)
        } catch (err: BookTooLargeException) {
            EpubProbeOutcome.Failed(err.message)
        } catch (err: kotlinx.coroutines.CancellationException) {
            throw err
        } catch (err: Throwable) {
            EpubProbeOutcome.Failed(err.message ?: err.javaClass.simpleName)
        }
    }

    private fun probeBlocking(source: BookSource): EpubProbeOutcome {
        val archive = OpenArchive.open(context, source)
            ?: return EpubProbeOutcome.Failed("not a readable zip archive")
        archive.use { opened ->
            val archiveSource = opened.source
            val entryNames = ZipSourceHelper.listEntryNames(context, archiveSource)
            if (entryNames.isEmpty()) return EpubProbeOutcome.Failed("archive has no entries")
            val entriesByNormalized = entryNames.associateBy { ZipSourceHelper.normalizeZipPath(it) }
            val budget = BookReadBudget(maxBytes = MAX_PROBE_BYTES)

            val opfEntry = findPackageDocument(archiveSource, entriesByNormalized, budget)
                ?: return EpubProbeOutcome.Failed("no package document")
            val opfPath = ZipSourceHelper.normalizeZipPath(opfEntry)
            val opfText = readText(archiveSource, opfEntry, budget)
                ?: return EpubProbeOutcome.Failed("package document could not be read")
            val opfDir = opfPath.substringBeforeLast('/', missingDelimiterValue = "")

            val fixedLayout = FIXED_LAYOUT_PATTERNS.any { it.containsMatchIn(opfText) } ||
                SPINE_ITEM_PRE_PAGINATED.containsMatchIn(opfText)
            if (fixedLayout) return EpubProbeOutcome.Complex("fixed-layout")

            val items = parseManifestItems(opfText, opfDir)
            for (item in items) {
                item.propertyReason()?.let { return EpubProbeOutcome.Complex(it) }
                item.mediaTypeReason()?.let { return EpubProbeOutcome.Complex(it) }
            }

            // Scan the content files (and CSS) the manifest points at. If the manifest could not be
            // parsed, fall back to the archive's HTML and CSS entries.
            val candidates = if (items.isNotEmpty()) {
                items.filter { it.isContentCandidate() }
            } else {
                entryNames
                    .filter { name ->
                        val lower = name.lowercase()
                        lower.endsWith(".xhtml") || lower.endsWith(".html") || lower.endsWith(".htm") ||
                            lower.endsWith(".css")
                    }
                    .map { name -> ManifestItem(href = name, mediaType = null, properties = "", zipPath = name) }
            }

            var scanned = 0
            for (item in candidates) {
                if (scanned >= MAX_CONTENT_FILES) break
                val zipEntry = resolveEntry(entriesByNormalized, item.zipPath) ?: continue
                val text = readText(archiveSource, zipEntry, budget) ?: continue
                scanned++
                contentReason(text)?.let { return EpubProbeOutcome.Complex(it) }
            }
            return EpubProbeOutcome.Simple
        }
    }

    private fun findPackageDocument(
        source: BookSource,
        entriesByNormalized: Map<String, String>,
        budget: BookReadBudget
    ): String? {
        val containerEntry = resolveEntry(entriesByNormalized, "META-INF/container.xml")
        if (containerEntry != null) {
            val container = readText(source, containerEntry, budget)
            if (container != null) {
                val match = ROOTFILE_REGEX.find(container)
                val fullPath = match?.groupValues?.getOrNull(1)
                if (!fullPath.isNullOrBlank()) {
                    resolveEntry(entriesByNormalized, fullPath)?.let { return it }
                }
            }
        }
        // Fallback: the shallowest OPF entry.
        return entriesByNormalized.values
            .filter { it.lowercase().endsWith(".opf") }
            .minByOrNull { it.count { ch -> ch == '/' } }
    }

    private fun resolveEntry(entriesByNormalized: Map<String, String>, requested: String): String? {
        val normalized = ZipSourceHelper.normalizeZipPath(requested.substringBefore('#').substringBefore('?'))
        entriesByNormalized[normalized]?.let { return it }
        val decoded = runCatching { Uri.decode(normalized) }.getOrDefault(normalized)
        entriesByNormalized[decoded]?.let { return it }
        val lower = decoded.lowercase()
        return entriesByNormalized.entries.firstOrNull { it.key.lowercase() == lower }?.value
    }

    private fun readText(source: BookSource, entryName: String, budget: BookReadBudget): String? {
        val bytes = ZipSourceHelper.readEntryBytes(
            context = context,
            source = source,
            entryName = entryName,
            readBudget = budget,
            countOnceFor = "epub-probe"
        ) ?: return null
        if (bytes.size > MAX_ENTRY_BYTES) return null
        return bytes.toString(Charsets.UTF_8)
    }

    private fun parseManifestItems(opfText: String, opfDir: String): List<ManifestItem> {
        val manifestBlock = MANIFEST_BLOCK_REGEX.find(opfText)?.groupValues?.getOrNull(1)
            ?: opfText
        return ITEM_TAG_REGEX.findAll(manifestBlock).mapNotNull { match ->
            val attrs = parseAttributes(match.value)
            val href = attrs["href"]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (href.startsWith("http://", ignoreCase = true) || href.startsWith("https://", ignoreCase = true)) {
                return@mapNotNull null
            }
            val decodedHref = runCatching { Uri.decode(href.substringBefore('#').substringBefore('?')) }
                .getOrDefault(href)
            val path = ZipSourceHelper.normalizeZipPath(
                if (opfDir.isEmpty()) decodedHref else "$opfDir/$decodedHref"
            )
            ManifestItem(
                href = href,
                mediaType = attrs["media-type"],
                properties = attrs["properties"].orEmpty(),
                zipPath = path
            )
        }.toList()
    }

    private fun parseAttributes(tag: String): Map<String, String> {
        val result = HashMap<String, String>()
        for (match in ATTRIBUTE_REGEX.findAll(tag)) {
            val name = match.groupValues[1].lowercase()
            val value = match.groupValues[2].ifEmpty { match.groupValues[3] }
            result[name] = value
        }
        return result
    }

    private fun contentReason(text: String): String? {
        HTML_TAG_PATTERNS.forEach { (reason, regex) ->
            if (regex.containsMatchIn(text)) return reason
        }
        CSS_PATTERNS.forEach { (reason, regex) ->
            if (regex.containsMatchIn(text)) return reason
        }
        return null
    }

    private data class ManifestItem(
        val href: String,
        val mediaType: String?,
        val properties: String,
        val zipPath: String
    ) {
        fun propertyReason(): String? {
            val props = properties.lowercase()
            return when {
                "layout-pre-paginated" in props -> "fixed-layout"
                "mathml" in props -> "mathml"
                "svg" in props -> "svg"
                "scripted" in props -> "script"
                else -> null
            }
        }

        fun mediaTypeReason(): String? {
            val type = mediaType?.lowercase() ?: return null
            return when {
                type == "image/svg+xml" -> "svg"
                type == "application/mathml+xml" -> "mathml"
                type == "application/javascript" || type == "text/javascript" -> "script"
                type.startsWith("audio/") || type.startsWith("video/") -> "media"
                type == "application/x-shockwave-flash" -> "interactive"
                else -> null
            }
        }

        fun isContentCandidate(): Boolean {
            val type = mediaType?.lowercase()
            if (type == "application/xhtml+xml" || type == "text/html" || type == "text/css") return true
            val lower = zipPath.lowercase()
            return lower.endsWith(".xhtml") || lower.endsWith(".html") || lower.endsWith(".htm") ||
                lower.endsWith(".css")
        }
    }

    private companion object {
        const val MAX_PROBE_BYTES = 8L * 1024L * 1024L
        const val MAX_ENTRY_BYTES = 4 * 1024 * 1024
        const val MAX_CONTENT_FILES = 128

        val ROOTFILE_REGEX = Regex(
            """<rootfile\b[^>]*full-path\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        val ITEM_TAG_REGEX = Regex("""<item\b[^>]*>""", RegexOption.IGNORE_CASE)
        val ATTRIBUTE_REGEX = Regex(
            """([A-Za-z_:][\w:.-]*)\s*=\s*(?:"([^"]*)"|'([^']*)')"""
        )
        val MANIFEST_BLOCK_REGEX = Regex(
            """<manifest\b[^>]*>(.*?)</manifest>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        val SPINE_ITEM_PRE_PAGINATED = Regex(
            """rendition:layout-pre-paginated""",
            RegexOption.IGNORE_CASE
        )
        val FIXED_LAYOUT_PATTERNS = listOf(
            Regex(
                """<meta\b[^>]*property\s*=\s*["']rendition:layout["'][^>]*>\s*pre-paginated\s*<""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            ),
            Regex(
                """<meta\b[^>]*name\s*=\s*["']rendition:layout["'][^>]*content\s*=\s*["']pre-paginated["']""",
                RegexOption.IGNORE_CASE
            ),
            Regex(
                """<meta\b[^>]*content\s*=\s*["']pre-paginated["'][^>]*name\s*=\s*["']rendition:layout["']""",
                RegexOption.IGNORE_CASE
            )
        )

        val HTML_TAG_PATTERNS: List<Pair<String, Regex>> = listOf(
            "table" to Regex("""<\s*table\b""", RegexOption.IGNORE_CASE),
            "svg" to Regex("""<\s*svg\b""", RegexOption.IGNORE_CASE),
            "mathml" to Regex("""<\s*(?:m:)?math\b""", RegexOption.IGNORE_CASE),
            "script" to Regex("""<\s*script\b""", RegexOption.IGNORE_CASE),
            "iframe" to Regex("""<\s*iframe\b""", RegexOption.IGNORE_CASE),
            "embed" to Regex("""<\s*(?:object|embed)\b""", RegexOption.IGNORE_CASE),
            "canvas" to Regex("""<\s*canvas\b""", RegexOption.IGNORE_CASE),
            "interactive" to Regex("""<\s*(?:form|epub:switch|epub:trigger|switch)\b""", RegexOption.IGNORE_CASE),
            "media" to Regex("""<\s*(?:audio|video)\b""", RegexOption.IGNORE_CASE)
        )

        val CSS_PATTERNS: List<Pair<String, Regex>> = listOf(
            "css:flex-grid" to Regex(
                """display\s*:\s*(?:inline-)?(?:flex|grid)\b""",
                RegexOption.IGNORE_CASE
            ),
            "css:position" to Regex(
                """position\s*:\s*(?:absolute|fixed|sticky)\b""",
                RegexOption.IGNORE_CASE
            ),
            "css:float" to Regex(
                """float\s*:\s*(?:left|right|inline-start|inline-end)\b""",
                RegexOption.IGNORE_CASE
            ),
            "css:columns" to Regex(
                """(?:column-count|columns|column-width)\s*:""",
                RegexOption.IGNORE_CASE
            ),
            "css:writing-mode" to Regex(
                """writing-mode\s*:""",
                RegexOption.IGNORE_CASE
            ),
            "css:transform" to Regex(
                """(?:transform|grid-template|flex-direction|flex-wrap|justify-content|align-items|@keyframes|animation\s*:|perspective\s*:)""",
                RegexOption.IGNORE_CASE
            )
        )
    }
}
