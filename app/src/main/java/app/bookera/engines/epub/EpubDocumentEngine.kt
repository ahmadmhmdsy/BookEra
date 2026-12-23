package app.bookera.engines.epub

import android.content.Context
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.BookMetadata
import app.bookera.core.contracts.BookSource
import app.bookera.core.contracts.DocumentEngine
import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.Locator
import app.bookera.core.contracts.OpenedDocument
import app.bookera.core.contracts.TocEntry
import app.bookera.domain.reader.ReaderTextUtils
import app.bookera.domain.reader.ReflowableBookProvider
import app.bookera.domain.reader.SearchOptionsAware
import app.bookera.domain.reader.TextSearchOptions
import app.bookera.engines.common.BookCorruptedException
import app.bookera.engines.common.BookFileUnavailableException
import app.bookera.engines.common.BookReadBudget
import app.bookera.engines.common.BookSourceOpener
import app.bookera.engines.common.BookTooLargeException
import app.bookera.engines.common.EngineCloseScope
import app.bookera.engines.common.NaturalOrderComparator
import app.bookera.engines.common.OpenArchive
import app.bookera.engines.common.WeightedLruCache
import app.bookera.engines.common.ZipSourceHelper
import app.bookera.engines.common.openOnIo
import app.bookera.engines.model.BookBlock
import app.bookera.engines.model.BookDocument
import app.bookera.engines.model.BookUnit
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.URLDecoder
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

class EpubDocumentEngine(
    private val appContext: Context,
    private val readBudgetFactory: () -> BookReadBudget = { BookReadBudget() }
) : DocumentEngine {

    override val formats: Set<BookFormat> = setOf(BookFormat.EPUB)

    override suspend fun readMetadata(source: BookSource): BookMetadata = withContext(Dispatchers.IO) {
        val readBudget = readBudgetFactory()
        val opfPath = resolveOpfPath(source, readBudget)
            ?: return@withContext emptyMetadata()

        val opfBytes = ZipSourceHelper.readEntryBytes(
            appContext,
            source,
            opfPath,
            readBudget = readBudget
        ) ?: return@withContext emptyMetadata()

        val parsed = parseOpf(opfBytes)
        val opfDir = opfPath.substringBeforeLast('/', "")
        val coverBytes = parsed.coverHref?.let { rawHref ->
            val resolvedCoverPath = resolveRelativeHref(opfDir, rawHref)
            ZipSourceHelper.readEntryBytes(
                appContext,
                source,
                resolvedCoverPath,
                readBudget = readBudget
            )
        }

        BookMetadata(
            title = parsed.title,
            author = parsed.author,
            series = parsed.series,
            seriesIndex = parsed.seriesIndex,
            language = parsed.language,
            coverBytes = coverBytes
        )
    }

    override suspend fun open(source: BookSource): OpenedDocument = openOnIo {
        if (!BookSourceOpener.isSourceAccessible(appContext, source)) {
            throw BookFileUnavailableException("EPUB source unavailable: ${source.displayName}")
        }
        val archive = OpenArchive.open(appContext, source) { ensureActive() }
            ?: throw BookCorruptedException("EPUB archive is corrupted or unreadable: ${source.displayName}")
        try {
            openArchive(archive)
        } catch (err: Throwable) {
            archive.close()
            throw err
        }
    }

    private fun openArchive(archive: OpenArchive): OpenedDocument {
        val source = archive.source
        val readBudget = readBudgetFactory()
        val opfPath = resolveOpfPath(source, readBudget)
            ?: throw BookCorruptedException("Missing OPF package in EPUB: ${source.displayName}")
        val opfBytes = ZipSourceHelper.readEntryBytes(
            appContext,
            source,
            opfPath,
            readBudget = readBudget
        ) ?: throw BookCorruptedException("Cannot read OPF package in EPUB: $opfPath")

        val opfDir = opfPath.substringBeforeLast('/', "")
        val parsed = parseOpf(opfBytes)

        val spineEntries = parsed.spineIdRefs.mapNotNull { idRef ->
            parsed.manifestById[idRef]?.href?.let { resolveRelativeHref(opfDir, it) }
        }.ifEmpty {
            ZipSourceHelper.listEntryNames(appContext, source)
                .filter { name ->
                    val lower = name.lowercase(Locale.ROOT)
                    (lower.endsWith(".xhtml") || lower.endsWith(".html")) &&
                        !lower.endsWith("nav.xhtml")
                }
                .sortedWith(NaturalOrderComparator)
                .map { ZipSourceHelper.normalizeZipPath(it) }
        }

        if (spineEntries.isEmpty()) {
            throw BookCorruptedException("EPUB contains no readable chapters: ${source.displayName}")
        }

        val tocEntries = buildTocEntries(
            source = source,
            fileHash = source.fileHash,
            opfDir = opfDir,
            parsed = parsed,
            spineEntries = spineEntries,
            readBudget = readBudget
        )

        return EpubOpenedDocument(
            appContext = appContext,
            archive = archive,
            title = parsed.title,
            language = parsed.language,
            spineEntries = spineEntries,
            toc = tocEntries,
            readBudget = readBudget
        ).apply {
            preloadMetadataDocument()
        }
    }

    private fun buildTocEntries(
        source: BookSource,
        fileHash: String,
        opfDir: String,
        parsed: ParsedOpf,
        spineEntries: List<String>,
        readBudget: BookReadBudget
    ): List<TocEntry> {
        val navItems = parsed.navHref?.let { rawNav ->
            val navPath = resolveRelativeHref(opfDir, rawNav)
            val navDir = navPath.substringBeforeLast('/', "")
            ZipSourceHelper.readEntryBytes(
                appContext,
                source,
                navPath,
                readBudget = readBudget
            )?.let { bytes ->
                parseNavXhtml(bytes, navDir)
            }
        }.orEmpty()

        val ncxItems = if (navItems.isEmpty()) {
            parsed.ncxHref?.let { rawNcx ->
                val ncxPath = resolveRelativeHref(opfDir, rawNcx)
                val ncxDir = ncxPath.substringBeforeLast('/', "")
                ZipSourceHelper.readEntryBytes(
                    appContext,
                    source,
                    ncxPath,
                    readBudget = readBudget
                )?.let { bytes ->
                    parseNcx(bytes, ncxDir)
                }
            }.orEmpty()
        } else {
            emptyList()
        }

        val rawToc = navItems.ifEmpty { ncxItems }
        if (rawToc.isNotEmpty()) {
            return rawToc.map { item ->
                val idx = spineEntries.indexOf(item.resolvedHref).coerceAtLeast(0)
                val prog = if (spineEntries.size > 1) {
                    idx.toDouble() / (spineEntries.size - 1).toDouble()
                } else {
                    0.0
                }
                TocEntry(
                    title = item.title,
                    locator = Locator(
                        fileHash = fileHash,
                        href = item.resolvedHref,
                        charOffset = 0,
                        progression = 0.0,
                        totalProgression = prog
                    ),
                    level = item.level
                )
            }
        }

        return spineEntries.mapIndexed { idx, href ->
            val prog = if (spineEntries.size > 1) {
                idx.toDouble() / (spineEntries.size - 1).toDouble()
            } else {
                0.0
            }
            TocEntry(
                title = href.substringAfterLast('/').substringBeforeLast('.'),
                locator = Locator(
                    fileHash = fileHash,
                    href = href,
                    charOffset = 0,
                    progression = 0.0,
                    totalProgression = prog
                ),
                level = 0
            )
        }
    }

    private data class RawTocItem(
        val title: String,
        val resolvedHref: String,
        val level: Int
    )

    private fun parseNavXhtml(bytes: ByteArray, navDir: String): List<RawTocItem> = runCatching {
        val parser = newPullParser(bytes)
        val items = mutableListOf<RawTocItem>()
        var inTocNav = false
        var listDepth = 0
        var capturingHref: String? = null
        val labelBuilder = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name.localXmlName()) {
                        "nav" -> {
                            val epubType = findAttributeIgnoreCase(parser, "type")
                                ?: findAttributeIgnoreCase(parser, "epub:type")
                            val id = findAttributeIgnoreCase(parser, "id")
                            if (epubType.equals("toc", ignoreCase = true) ||
                                id.equals("toc", ignoreCase = true)
                            ) {
                                inTocNav = true
                            }
                        }
                        "ol", "ul" -> if (inTocNav) listDepth++
                        "a" -> if (inTocNav) {
                            val href = findAttributeIgnoreCase(parser, "href")?.trim()
                            if (!href.isNullOrBlank()) {
                                capturingHref = resolveRelativeHref(navDir, href)
                                labelBuilder.clear()
                            }
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    if (capturingHref != null) {
                        labelBuilder.append(parser.text)
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name.localXmlName()) {
                        "a" -> {
                            val href = capturingHref
                            if (href != null) {
                                val title = labelBuilder.toString().replace(Regex("\\s+"), " ").trim()
                                if (title.isNotEmpty()) {
                                    items.add(RawTocItem(title, href, (listDepth - 1).coerceAtLeast(0)))
                                }
                                capturingHref = null
                            }
                        }
                        "ol", "ul" -> if (inTocNav && listDepth > 0) listDepth--
                        "nav" -> if (inTocNav) break
                    }
                }
            }
            event = parser.next()
        }
        items
    }.getOrDefault(emptyList())

    private fun parseNcx(bytes: ByteArray, ncxDir: String): List<RawTocItem> = runCatching {
        val parser = newPullParser(bytes)
        val items = mutableListOf<RawTocItem>()
        var navDepth = 0
        var inNavLabel = false
        var pendingLabel: String? = null

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name.localXmlName()) {
                        "navpoint" -> {
                            navDepth++
                            pendingLabel = null
                        }
                        "navlabel" -> inNavLabel = true
                        "text" -> if (inNavLabel) {
                            pendingLabel = readElementTextSafe(parser)?.trim()
                        }
                        "content" -> if (navDepth > 0) {
                            val src = findAttributeIgnoreCase(parser, "src")?.trim()
                            val label = pendingLabel
                            if (!src.isNullOrBlank() && !label.isNullOrBlank()) {
                                items.add(
                                    RawTocItem(
                                        title = label,
                                        resolvedHref = resolveRelativeHref(ncxDir, src),
                                        level = (navDepth - 1).coerceAtLeast(0)
                                    )
                                )
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name.localXmlName()) {
                        "navlabel" -> inNavLabel = false
                        "navpoint" -> if (navDepth > 0) navDepth--
                    }
                }
            }
            event = parser.next()
        }
        items
    }.getOrDefault(emptyList())

    private fun resolveOpfPath(
        source: BookSource,
        readBudget: BookReadBudget? = null
    ): String? {
        val containerBytes = ZipSourceHelper.readEntryBytes(
            appContext,
            source,
            "META-INF/container.xml",
            readBudget = readBudget
        )
        if (containerBytes != null) {
            val fromContainer = parseContainerXml(containerBytes)
            if (!fromContainer.isNullOrBlank()) {
                return ZipSourceHelper.normalizeZipPath(fromContainer)
            }
        }
        return ZipSourceHelper.listEntryNames(appContext, source)
            .firstOrNull { it.lowercase(Locale.ROOT).endsWith(".opf") }
            ?.let { ZipSourceHelper.normalizeZipPath(it) }
    }

    private fun parseContainerXml(bytes: ByteArray): String? = runCatching {
        val parser = newPullParser(bytes)
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name.localXmlName() == "rootfile") {
                val fullPath = parser.getAttributeValue(null, "full-path")
                    ?: findAttributeIgnoreCase(parser, "full-path")
                if (!fullPath.isNullOrBlank()) {
                    return@runCatching fullPath.trim()
                }
            }
            event = parser.next()
        }
        null
    }.getOrNull()

    private data class CollectionMeta(
        val id: String?,
        val name: String,
        var collectionType: String? = null,
        var groupPosition: Float? = null
    )

    private data class ManifestItem(
        val id: String,
        val href: String,
        val mediaType: String?
    )

    private data class ParsedOpf(
        val title: String?,
        val author: String?,
        val series: String?,
        val seriesIndex: Float?,
        val language: String?,
        val coverHref: String?,
        val navHref: String? = null,
        val ncxHref: String? = null,
        val manifestById: Map<String, ManifestItem> = emptyMap(),
        val spineIdRefs: List<String> = emptyList()
    )

    private fun parseOpf(bytes: ByteArray): ParsedOpf = runCatching {
        val parser = newPullParser(bytes)
        var inMetadata = false
        var inManifest = false
        var inSpine = false

        var title: String? = null
        val creators = LinkedHashSet<String>()
        var language: String? = null

        var calibreSeries: String? = null
        var calibreSeriesIndex: Float? = null
        var metaCoverId: String? = null

        val collections = mutableListOf<CollectionMeta>()
        val collectionTypesByRefId = HashMap<String, String>()
        val groupPositionsByRefId = HashMap<String, Float>()

        var coverPropHref: String? = null
        var metaCoverHref: String? = null
        var fallbackCoverHref: String? = null
        var navHref: String? = null
        var ncxHref: String? = null
        var spineTocId: String? = null
        val manifestById = LinkedHashMap<String, ManifestItem>()
        val spineIdRefs = mutableListOf<String>()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.localXmlName()
                    when (tag) {
                        "metadata" -> inMetadata = true
                        "manifest" -> inManifest = true
                        "spine" -> {
                            inSpine = true
                            spineTocId = findAttributeIgnoreCase(parser, "toc")?.trim()
                        }
                        "title" -> if (inMetadata && title == null) {
                            title = readElementTextSafe(parser)?.trim()?.ifBlank { null }
                        }
                        "creator" -> if (inMetadata) {
                            val creator = readElementTextSafe(parser)?.trim()
                            if (!creator.isNullOrBlank()) {
                                creators.add(creator)
                            }
                        }
                        "language" -> if (inMetadata && language == null) {
                            language = readElementTextSafe(parser)?.trim()?.ifBlank { null }
                        }
                        "meta" -> if (inMetadata) {
                            val attrName = findAttributeIgnoreCase(parser, "name")?.trim()
                            val attrContent = findAttributeIgnoreCase(parser, "content")?.trim()
                            val attrProperty = findAttributeIgnoreCase(parser, "property")?.trim()
                            val attrId = findAttributeIgnoreCase(parser, "id")?.trim()?.ifBlank { null }
                            val attrRefines = findAttributeIgnoreCase(parser, "refines")
                                ?.trim()
                                ?.removePrefix("#")
                                ?.ifBlank { null }
                            val textValue = readElementTextSafe(parser)?.trim()?.ifBlank { null }

                            when {
                                attrName.equals("calibre:series", ignoreCase = true) -> {
                                    calibreSeries = attrContent?.ifBlank { null } ?: textValue
                                }
                                attrName.equals("calibre:series_index", ignoreCase = true) -> {
                                    calibreSeriesIndex = (attrContent ?: textValue)?.parseSeriesIndex()
                                }
                                attrName.equals("cover", ignoreCase = true) -> {
                                    metaCoverId = attrContent?.ifBlank { null } ?: textValue
                                }
                                attrProperty.equals("calibre:series", ignoreCase = true) -> {
                                    if (calibreSeries == null) calibreSeries = textValue
                                }
                                attrProperty.equals("calibre:series_index", ignoreCase = true) -> {
                                    if (calibreSeriesIndex == null) {
                                        calibreSeriesIndex = textValue?.parseSeriesIndex()
                                    }
                                }
                                attrProperty.equals("belongs-to-collection", ignoreCase = true) -> {
                                    if (!textValue.isNullOrBlank()) {
                                        collections.add(CollectionMeta(id = attrId, name = textValue))
                                    }
                                }
                                attrProperty.equals("collection-type", ignoreCase = true) &&
                                    attrRefines != null && textValue != null -> {
                                    collectionTypesByRefId[attrRefines] = textValue.lowercase(Locale.ROOT)
                                }
                                attrProperty.equals("group-position", ignoreCase = true) &&
                                    attrRefines != null && textValue != null -> {
                                    textValue.parseSeriesIndex()?.let { pos ->
                                        groupPositionsByRefId[attrRefines] = pos
                                    }
                                }
                            }
                        }
                        "item" -> if (inManifest) {
                            val id = findAttributeIgnoreCase(parser, "id")?.trim()
                            val href = findAttributeIgnoreCase(parser, "href")?.trim()
                            val mediaType = findAttributeIgnoreCase(parser, "media-type")?.trim()
                            val properties = findAttributeIgnoreCase(parser, "properties")?.trim()

                            if (!id.isNullOrBlank() && !href.isNullOrBlank()) {
                                manifestById[id] = ManifestItem(id = id, href = href, mediaType = mediaType)
                            }
                            if (!href.isNullOrBlank()) {
                                val propTokens = properties?.split(Regex("\\s+"))?.toSet().orEmpty()
                                if ("nav" in propTokens && navHref == null) {
                                    navHref = href
                                }
                                if (mediaType.equals("application/x-dtbncx+xml", ignoreCase = true) &&
                                    ncxHref == null
                                ) {
                                    ncxHref = href
                                }
                                if ("cover-image" in propTokens && coverPropHref == null) {
                                    coverPropHref = href
                                }
                                if (metaCoverId != null && id == metaCoverId && metaCoverHref == null) {
                                    metaCoverHref = href
                                }
                                val isImage = mediaType?.startsWith("image/", ignoreCase = true) == true
                                if (isImage && fallbackCoverHref == null) {
                                    val stem = href.substringAfterLast('/').substringBeforeLast('.')
                                    if (id.equals("cover", ignoreCase = true) ||
                                        id.equals("cover-image", ignoreCase = true) ||
                                        stem.equals("cover", ignoreCase = true)
                                    ) {
                                        fallbackCoverHref = href
                                    }
                                }
                            }
                        }
                        "itemref" -> if (inSpine) {
                            val idref = findAttributeIgnoreCase(parser, "idref")?.trim()
                            if (!idref.isNullOrBlank()) {
                                spineIdRefs.add(idref)
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name.localXmlName()) {
                        "metadata" -> inMetadata = false
                        "manifest" -> inManifest = false
                        "spine" -> inSpine = false
                    }
                }
            }
            event = parser.next()
        }

        if (metaCoverHref == null && metaCoverId != null) {
            metaCoverHref = manifestById[metaCoverId]?.href
        }
        if (ncxHref == null && spineTocId != null) {
            ncxHref = manifestById[spineTocId]?.href
        }

        for (col in collections) {
            val id = col.id ?: continue
            col.collectionType = collectionTypesByRefId[id]
            col.groupPosition = groupPositionsByRefId[id]
        }

        val epub3Series = collections.firstOrNull { it.collectionType == "series" }
            ?: collections.firstOrNull()

        val resolvedSeries = calibreSeries ?: epub3Series?.name
        val resolvedSeriesIndex = if (calibreSeries != null) {
            calibreSeriesIndex ?: epub3Series?.groupPosition
        } else {
            epub3Series?.groupPosition
        }

        ParsedOpf(
            title = title,
            author = creators.takeIf { it.isNotEmpty() }?.joinToString(", "),
            series = resolvedSeries,
            seriesIndex = resolvedSeriesIndex,
            language = language,
            coverHref = coverPropHref ?: metaCoverHref ?: fallbackCoverHref,
            navHref = navHref,
            ncxHref = ncxHref,
            manifestById = manifestById,
            spineIdRefs = spineIdRefs
        )
    }.getOrElse {
        ParsedOpf(null, null, null, null, null, null)
    }

    private fun resolveRelativeHref(baseDir: String, rawHref: String): String {
        val withoutFragment = rawHref.substringBefore('#').trim()
        val decoded = if ('%' in withoutFragment) {
            runCatching { URLDecoder.decode(withoutFragment, "UTF-8") }.getOrDefault(withoutFragment)
        } else {
            withoutFragment
        }
        val combined = if (baseDir.isBlank()) decoded else "$baseDir/$decoded"
        return ZipSourceHelper.normalizeZipPath(combined)
    }

    private fun newPullParser(bytes: ByteArray): XmlPullParser {
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = true
        }
        return factory.newPullParser().apply {
            setInput(ByteArrayInputStream(bytes), null)
        }
    }

    private fun readElementTextSafe(parser: XmlPullParser): String? {
        return runCatching { parser.nextText() }.getOrNull()
    }

    private fun findAttributeIgnoreCase(parser: XmlPullParser, name: String): String? {
        for (i in 0 until parser.attributeCount) {
            val attrName = parser.getAttributeName(i)
            if (attrName.equals(name, ignoreCase = true)) {
                return parser.getAttributeValue(i)
            }
        }
        return null
    }

    private fun String.localXmlName(): String = substringAfter(':').lowercase(Locale.ROOT)

    private fun String.parseSeriesIndex(): Float? =
        trim().replace(',', '.').toFloatOrNull()

    private fun emptyMetadata(): BookMetadata = BookMetadata(
        title = null,
        author = null,
        series = null,
        seriesIndex = null,
        language = null,
        coverBytes = null
    )

    private class EpubOpenedDocument(
        private val appContext: Context,
        private val archive: OpenArchive,
        private val title: String?,
        private val language: String?,
        private val spineEntries: List<String>,
        override val toc: List<TocEntry>,
        private val readBudget: BookReadBudget = BookReadBudget()
    ) : OpenedDocument, ReflowableBookProvider, SearchOptionsAware {

        private val source: BookSource get() = archive.source

        /** Chapters near the reading position; image bytes make them heavy. */
        private val cachedUnits = WeightedLruCache<Int, BookUnit>(
            maxEntries = MAX_CACHED_UNITS,
            maxWeight = MAX_CACHED_UNIT_BYTES,
            weightOf = { unit -> imageBytes(unit.blocks) }
        )

        /** Chapter texts for search and [resolve]; the limit is above the text of ordinary books. */
        private val cachedTexts = WeightedLruCache<Int, String>(
            maxEntries = Int.MAX_VALUE,
            maxWeight = MAX_CACHED_TEXT_CHARS,
            weightOf = { text -> text.length.toLong() }
        )

        override val layoutKind: LayoutKind = LayoutKind.REFLOWABLE
        override val units: Int = spineEntries.size
        override val unitHrefs: List<String> = spineEntries

        override val bookDocument: BookDocument
            get() = BookDocument(
                units = spineEntries.indices.map { idx ->
                    cachedUnits[idx] ?: parseUnitSync(idx)
                },
                title = title,
                language = language
            )

        fun preloadMetadataDocument() {
            // Chapters are parsed on demand; only the recent ones stay in memory.
        }

        override suspend fun unitDocument(index: Int): BookUnit {
            if (index !in 0 until units) {
                return BookUnit(id = "epub_empty_$index", href = "epub_empty_$index", title = null, blocks = emptyList())
            }
            cachedUnits[index]?.let { return it }
            return withContext(Dispatchers.IO) {
                cachedUnits[index] ?: parseUnitSync(index)
            }
        }

        override suspend fun unitText(index: Int): String {
            if (index !in 0 until units) return ""
            cachedTexts[index]?.let { return it }
            return withContext(Dispatchers.IO) {
                // The text does not depend on image bytes, so don't load them for it.
                val unit = cachedUnits[index] ?: parseUnit(index, loadImages = false)
                unit.toPlainText().also { cachedTexts[index] = it }
            }
        }

        override suspend fun search(query: String): List<Locator> = search(query, TextSearchOptions())

        override suspend fun search(query: String, options: TextSearchOptions): List<Locator> = withContext(Dispatchers.Default) {
            ReaderTextUtils.searchUnits(
                fileHash = source.fileHash,
                unitsCount = units,
                layoutKind = layoutKind,
                unitHref = { idx -> spineEntries.getOrNull(idx) },
                unitTextProvider = { idx -> unitText(idx) },
                query = query,
                options = options
            )
        }

        /** Keeps [locator] as it is when its chapter's text is not in memory: there is nothing to check it against. */
        override fun resolve(locator: Locator): Locator {
            var textMissing = false
            val resolved = ReaderTextUtils.resolveLocator(
                locator = locator,
                unitsCount = units,
                layoutKind = layoutKind,
                hrefToIndex = { href -> spineEntries.indexOf(href).takeIf { it >= 0 } },
                unitTextProvider = { idx -> cachedTexts[idx] ?: "".also { textMissing = true } }
            )
            return if (textMissing) locator else resolved
        }

        override fun close() {
            cachedUnits.clear()
            cachedTexts.clear()
            EngineCloseScope.launch { archive.close() }
        }

        private fun parseUnitSync(index: Int): BookUnit {
            val unit = parseUnit(index, loadImages = true)
            cachedUnits[index] = unit
            if (cachedTexts[index] == null) cachedTexts[index] = unit.toPlainText()
            return unit
        }

        private fun parseUnit(index: Int, loadImages: Boolean): BookUnit {
            val entryName = spineEntries[index]
            val bytes = ZipSourceHelper.readEntryBytes(
                appContext,
                source,
                entryName,
                readBudget = readBudget,
                // A spine can list one file many times; each listing is parsed, so each one counts.
                countOnceFor = "chapter $index"
            )
            if (bytes == null) {
                if (!BookSourceOpener.isSourceAccessible(appContext, source)) {
                    throw BookFileUnavailableException("EPUB file disappeared while open: ${source.displayName}")
                }
                if (!ZipSourceHelper.isValidZipArchive(appContext, source)) {
                    throw BookCorruptedException("EPUB archive became unreadable: ${source.displayName}")
                }
                return BookUnit(
                    id = entryName,
                    href = entryName,
                    title = tocTitleFor(entryName),
                    blocks = emptyList(),
                    language = language
                )
            }
            // An image used many times in a chapter is held once: the read budget counts it once.
            // Names that differ only in case can still give copies, so limit what a chapter holds too.
            val images = HashMap<String, ByteArray?>()
            val chapterBudget = BookReadBudget(readBudget.maxBytes)
            return try {
                EpubXhtmlParser.parseUnit(
                    bytes = bytes,
                    entryPath = entryName,
                    title = tocTitleFor(entryName),
                    defaultLanguage = language,
                    imageLoader = { resolvedZipPath ->
                        if (loadImages) {
                            images.getOrPut(resolvedZipPath) {
                                ZipSourceHelper.readEntryBytes(
                                    appContext,
                                    source,
                                    resolvedZipPath,
                                    readBudget = readBudget,
                                    countOnceFor = "image"
                                )?.also { chapterBudget.consume(it.size) }
                            }
                        } else {
                            null
                        }
                    }
                )
            } catch (err: BookTooLargeException) {
                throw err
            } catch (err: Throwable) {
                throw BookCorruptedException("Failed to parse EPUB chapter $entryName: ${err.message}", err)
            }
        }

        private fun imageBytes(blocks: List<BookBlock>): Long = blocks.sumOf { block ->
            when (block) {
                is BookBlock.Image -> block.bytes?.size?.toLong() ?: 0L
                is BookBlock.Footnote -> imageBytes(block.blocks)
                else -> 0L
            }
        }

        private fun tocTitleFor(entryName: String): String? =
            toc.firstOrNull { it.locator.href == entryName }?.title
    }

    private companion object {
        const val MAX_CACHED_UNITS = 4
        const val MAX_CACHED_UNIT_BYTES = 32L * 1024L * 1024L
        const val MAX_CACHED_TEXT_CHARS = 4L * 1024L * 1024L
    }
}
