package app.bookera.engines.comic

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.BookMetadata
import app.bookera.core.contracts.BookSource
import app.bookera.core.contracts.DocumentEngine
import app.bookera.core.contracts.LayoutKind
import app.bookera.core.contracts.Locator
import app.bookera.core.contracts.OpenedDocument
import app.bookera.core.contracts.TocEntry
import app.bookera.data.scan.BookFormatDetector
import app.bookera.domain.reader.PagedPageRenderer
import app.bookera.domain.reader.PagedReadingDirectionHint
import app.bookera.domain.reader.ReaderTextUtils
import app.bookera.engines.common.BookCorruptedException
import app.bookera.engines.common.EngineCloseScope
import app.bookera.engines.common.OpenArchive
import app.bookera.engines.common.BookFileUnavailableException
import app.bookera.engines.common.BookOpenException
import app.bookera.engines.common.BookReadBudget
import app.bookera.engines.common.BookSourceOpener
import app.bookera.engines.common.NaturalOrderComparator
import app.bookera.engines.common.ZipSourceHelper
import app.bookera.engines.common.openOnIo
import app.bookera.engines.common.readBoundedEntry
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

class CbzDocumentEngine(
    private val appContext: Context,
    private val readBudgetFactory: () -> BookReadBudget = { BookReadBudget() }
) : DocumentEngine {

    companion object {
        const val MAX_DECODED_PAGES = 3

        internal fun computeSampleSize(
            rawWidth: Int,
            rawHeight: Int,
            reqWidth: Int,
            reqHeight: Int
        ): Int {
            if (rawWidth <= 0 || rawHeight <= 0) return 1
            val safeReqW = reqWidth.coerceAtLeast(64)
            val safeReqH = reqHeight.coerceAtLeast(64)
            var sampleSize = 1
            while ((rawWidth / (sampleSize * 2)) >= safeReqW &&
                (rawHeight / (sampleSize * 2)) >= safeReqH
            ) {
                sampleSize *= 2
            }
            while ((rawWidth / sampleSize) > safeReqW * 2 ||
                (rawHeight / sampleSize) > safeReqH * 2
            ) {
                sampleSize *= 2
            }
            return sampleSize
        }
    }

    override val formats: Set<BookFormat> = setOf(BookFormat.CBZ)

    override suspend fun readMetadata(source: BookSource): BookMetadata = withContext(Dispatchers.IO) {
        val readBudget = readBudgetFactory()
        val allEntries = ZipSourceHelper.listEntryNames(appContext, source)
        val comicInfoEntry = allEntries.firstOrNull {
            ZipSourceHelper.normalizeZipPath(it).equals("ComicInfo.xml", ignoreCase = true)
        }
        val comicInfo = comicInfoEntry?.let { entryName ->
            ZipSourceHelper.readEntryBytes(
                appContext,
                source,
                entryName,
                ignoreCaseFallback = false,
                readBudget = readBudget
            )?.let(::parseComicInfo)
        }

        val title = comicInfo?.title?.takeIf { it.isNotBlank() }
            ?: BookFormatDetector.titleFromDisplayName(source.displayName)
        val firstImageEntry = allEntries
            .filter { BookSourceOpener.isImageEntryName(it) }
            .minWithOrNull(NaturalOrderComparator)

        val coverBytes = firstImageEntry?.let { entryName ->
            ZipSourceHelper.readEntryBytes(
                appContext,
                source,
                entryName,
                ignoreCaseFallback = false,
                readBudget = readBudget
            )
        }

        BookMetadata(
            title = title,
            author = comicInfo?.author,
            series = comicInfo?.series,
            seriesIndex = comicInfo?.seriesIndex,
            language = comicInfo?.language,
            coverBytes = coverBytes
        )
    }

    override suspend fun open(source: BookSource): OpenedDocument = openOnIo {
        if (!BookSourceOpener.isSourceAccessible(appContext, source)) {
            throw BookFileUnavailableException("CBZ source unavailable: ${source.displayName}")
        }
        val readBudget = readBudgetFactory()
        val localFile = BookSourceOpener.resolveLocalFile(source)?.takeIf { it.isFile }
        val openZip = localFile?.let { file ->
            runCatching { ZipFile(file) }.getOrElse { err ->
                throw BookCorruptedException("Corrupted CBZ archive: ${source.displayName}", err)
            }
        }

        // Null for a local file, which openZip reads.
        val archive = if (openZip == null) {
            OpenArchive.open(appContext, source) { ensureActive() }
                ?: throw BookCorruptedException("Corrupted CBZ archive: ${source.displayName}")
        } else {
            null
        }

        try {
            val allEntries = if (openZip != null) {
                val names = mutableListOf<String>()
                val entries = openZip.entries()
                while (entries.hasMoreElements()) {
                    val e = entries.nextElement()
                    if (!e.isDirectory) {
                        names.add(e.name)
                    }
                }
                names
            } else {
                ZipSourceHelper.listEntryNames(appContext, archive?.source ?: source)
            }

            val sortedEntries = allEntries
                .filter { BookSourceOpener.isImageEntryName(it) }
                .sortedWith(NaturalOrderComparator)

            if (sortedEntries.isEmpty()) {
                throw BookCorruptedException("No image pages found in CBZ archive: ${source.displayName}")
            }

            val comicInfoEntry = allEntries.firstOrNull {
                ZipSourceHelper.normalizeZipPath(it).equals("ComicInfo.xml", ignoreCase = true)
            }
            val comicInfo = comicInfoEntry?.let { entryName ->
                val bytes = if (openZip != null) {
                    openZip.getEntry(entryName)?.let { ze ->
                        openZip.getInputStream(ze).use { it.readBoundedEntry(readBudget) }
                    }
                } else {
                    ZipSourceHelper.readEntryBytes(
                        appContext,
                        archive?.source ?: source,
                        entryName,
                        ignoreCaseFallback = false,
                        readBudget = readBudget
                    )
                }
                bytes?.let(::parseComicInfo)
            }

            CbzOpenedDocument(
                appContext = appContext,
                originalSource = source,
                zipFile = openZip,
                archive = archive,
                pageEntries = sortedEntries,
                preferRtlPageOrder = comicInfo?.isRtlManga == true,
                readBudget = readBudget
            )
        } catch (t: BookOpenException) {
            runCatching { openZip?.close() }
            archive?.close()
            throw t
        } catch (t: Throwable) {
            runCatching { openZip?.close() }
            archive?.close()
            throw BookCorruptedException("Unable to open CBZ archive ${source.displayName}: ${t.message}", t)
        }
    }

    private data class ComicInfoMeta(
        val title: String? = null,
        val author: String? = null,
        val series: String? = null,
        val seriesIndex: Float? = null,
        val language: String? = null,
        val isRtlManga: Boolean = false
    )

    private fun parseComicInfo(bytes: ByteArray): ComicInfoMeta? = runCatching {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newPullParser().apply {
            setInput(ByteArrayInputStream(bytes), null)
        }
        var title: String? = null
        var author: String? = null
        var series: String? = null
        var seriesIndex: Float? = null
        var language: String? = null
        var isRtlManga = false

        var currentTag: String? = null
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> currentTag = parser.name?.lowercase(Locale.ROOT)
                XmlPullParser.TEXT -> {
                    val value = parser.text?.trim()?.takeIf { it.isNotEmpty() }
                    if (value != null) {
                        when (currentTag) {
                            "title" -> if (title == null) title = value
                            "writer" -> if (author == null) author = value
                            "series" -> if (series == null) series = value
                            "number" -> if (seriesIndex == null) seriesIndex = value.toFloatOrNull()
                            "languageiso" -> if (language == null) language = value
                            "manga" -> {
                                val normalized = value.lowercase(Locale.ROOT)
                                isRtlManga = normalized == "yesandrighttoleft" || normalized == "yes"
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> currentTag = null
            }
            event = parser.next()
        }
        ComicInfoMeta(
            title = title,
            author = author,
            series = series,
            seriesIndex = seriesIndex,
            language = language,
            isRtlManga = isRtlManga
        )
    }.getOrNull()

    internal class CbzOpenedDocument(
        private val appContext: Context,
        private val originalSource: BookSource,
        private val zipFile: ZipFile?,
        private val archive: OpenArchive?,
        private val pageEntries: List<String>,
        override val preferRtlPageOrder: Boolean = false,
        private val readBudget: BookReadBudget = BookReadBudget()
    ) : OpenedDocument, PagedPageRenderer, PagedReadingDirectionHint {

        private val source: BookSource get() = archive?.source ?: originalSource

        private data class CachedPageBitmap(
            val reqWidth: Int,
            val reqHeight: Int,
            val bitmap: Bitmap
        )

        private val zipMutex = Mutex()
        private val cacheLock = Any()
        private val closed = AtomicBoolean(false)
        private val aspectRatios = ConcurrentHashMap<Int, Float>()
        private val decodedPageCache = object : LinkedHashMap<Int, CachedPageBitmap>(4, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, CachedPageBitmap>?): Boolean {
                return size > MAX_DECODED_PAGES
            }
        }

        override val layoutKind: LayoutKind = LayoutKind.PAGED
        override val units: Int = pageEntries.size
        override val toc: List<TocEntry> = pageEntries.mapIndexed { index, entryName ->
            val prog = if (units > 1) index.toDouble() / (units - 1).toDouble() else 0.0
            TocEntry(
                title = entryName.substringAfterLast('/'),
                locator = Locator(
                    fileHash = source.fileHash,
                    href = entryName,
                    page = index,
                    totalProgression = prog
                ),
                level = 0
            )
        }

        fun decodedPageCacheCount(): Int = synchronized(cacheLock) { decodedPageCache.size }

        override suspend fun unitText(index: Int): String {
            val entry = pageEntries.getOrNull(index) ?: return ""
            return "${entry.substringAfterLast('/')} (${index + 1}/$units)"
        }

        override suspend fun renderPage(index: Int, maxWidthPx: Int): Bitmap? =
            renderPage(index, maxWidthPx, (maxWidthPx * 1.8f).roundToInt())

        override suspend fun renderPage(index: Int, maxWidthPx: Int, maxHeightPx: Int): Bitmap? =
            withContext(Dispatchers.IO) {
                if (closed.get() || index !in 0 until units) return@withContext null
                val reqWidth = maxWidthPx.coerceIn(64, 2160)
                val reqHeight = maxHeightPx.coerceIn(64, 3200)

                if (!BookSourceOpener.isSourceAccessible(appContext, source)) {
                    throw BookFileUnavailableException("CBZ file disappeared while open: ${source.displayName}")
                }

                synchronized(cacheLock) {
                    val cached = decodedPageCache[index]
                    if (cached != null &&
                        !cached.bitmap.isRecycled &&
                        cached.reqWidth >= reqWidth &&
                        cached.reqHeight >= reqHeight
                    ) {
                        return@withContext cached.bitmap
                    }
                }

                val entryName = pageEntries.getOrNull(index) ?: return@withContext null
                val bitmap = decodeEntryBitmap(
                    entryName = entryName,
                    pageIndex = index,
                    reqWidth = reqWidth,
                    reqHeight = reqHeight
                ) ?: run {
                    if (!BookSourceOpener.isSourceAccessible(appContext, source)) {
                        throw BookFileUnavailableException("CBZ file disappeared while open: ${source.displayName}")
                    }
                    return@withContext null
                }

                synchronized(cacheLock) {
                    decodedPageCache[index] = CachedPageBitmap(
                        reqWidth = reqWidth,
                        reqHeight = reqHeight,
                        bitmap = bitmap
                    )
                }
                bitmap
            }

        override suspend fun renderThumbnail(index: Int, maxWidthPx: Int, maxHeightPx: Int): Bitmap? =
            withContext(Dispatchers.IO) {
                if (closed.get() || index !in 0 until units) return@withContext null
                val entryName = pageEntries.getOrNull(index) ?: return@withContext null
                decodeEntryBitmap(
                    entryName = entryName,
                    pageIndex = index,
                    reqWidth = maxWidthPx.coerceIn(48, 240),
                    reqHeight = maxHeightPx.coerceIn(48, 360)
                )
            }

        override suspend fun pageAspectRatio(index: Int): Float? =
            withContext(Dispatchers.IO) {
                if (closed.get() || index !in 0 until units) return@withContext null
                aspectRatios[index]?.let { return@withContext it }
                val entryName = pageEntries.getOrNull(index) ?: return@withContext null
                val bounds = readImageBounds(entryName) ?: return@withContext null
                val ratio = bounds.first.toFloat() / bounds.second.coerceAtLeast(1).toFloat()
                aspectRatios[index] = ratio
                ratio
            }

        private suspend fun readImageBounds(entryName: String): Pair<Int, Int>? {
            val zf = zipFile
            if (zf != null) {
                return zipMutex.withLock {
                    if (closed.get()) return@withLock null
                    val entry = zf.getEntry(entryName) ?: return@withLock null
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    runCatching {
                        zf.getInputStream(entry).use { stream ->
                            BitmapFactory.decodeStream(stream, null, opts)
                        }
                    }
                    if (opts.outWidth > 0 && opts.outHeight > 0) {
                        opts.outWidth to opts.outHeight
                    } else {
                        null
                    }
                }
            }

            val bytes = ZipSourceHelper.readEntryBytes(
                context = appContext,
                source = source,
                entryName = entryName,
                ignoreCaseFallback = false,
                readBudget = readBudget,
                countOnceFor = "page"
            ) ?: return null
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            return if (opts.outWidth > 0 && opts.outHeight > 0) {
                opts.outWidth to opts.outHeight
            } else {
                null
            }
        }

        private suspend fun decodeEntryBitmap(
            entryName: String,
            pageIndex: Int,
            reqWidth: Int,
            reqHeight: Int
        ): Bitmap? {
            val zf = zipFile
            if (zf != null) {
                return zipMutex.withLock {
                    if (closed.get()) return@withLock null
                    val entry = zf.getEntry(entryName) ?: return@withLock null
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    runCatching {
                        zf.getInputStream(entry).use { stream ->
                            BitmapFactory.decodeStream(stream, null, bounds)
                        }
                    }
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withLock null
                    aspectRatios[pageIndex] =
                        bounds.outWidth.toFloat() / bounds.outHeight.coerceAtLeast(1).toFloat()

                    val sampleSize = computeSampleSize(
                        rawWidth = bounds.outWidth,
                        rawHeight = bounds.outHeight,
                        reqWidth = reqWidth,
                        reqHeight = reqHeight
                    )
                    val decodeOpts = BitmapFactory.Options().apply {
                        inSampleSize = sampleSize
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    runCatching {
                        zf.getInputStream(entry).use { stream ->
                            BitmapFactory.decodeStream(stream, null, decodeOpts)
                        }
                    }.getOrNull()
                }
            }

            val bytes = ZipSourceHelper.readEntryBytes(
                context = appContext,
                source = source,
                entryName = entryName,
                ignoreCaseFallback = false,
                readBudget = readBudget,
                countOnceFor = "page"
            ) ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            aspectRatios[pageIndex] =
                bounds.outWidth.toFloat() / bounds.outHeight.coerceAtLeast(1).toFloat()

            val sampleSize = computeSampleSize(
                rawWidth = bounds.outWidth,
                rawHeight = bounds.outHeight,
                reqWidth = reqWidth,
                reqHeight = reqHeight
            )
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
        }

        override suspend fun search(query: String): List<Locator> = emptyList()

        override fun resolve(locator: Locator): Locator =
            ReaderTextUtils.resolveLocator(
                locator = locator,
                unitsCount = units,
                layoutKind = layoutKind,
                hrefToIndex = { href -> pageEntries.indexOf(href).takeIf { it >= 0 } },
                unitTextProvider = { "" }
            )

        override fun close() {
            if (closed.compareAndSet(false, true)) {
                synchronized(cacheLock) {
                    decodedPageCache.clear()
                }
                aspectRatios.clear()
                EngineCloseScope.launch {
                    zipMutex.withLock {
                        runCatching { zipFile?.close() }
                        archive?.close()
                    }
                }
            }
        }
    }
}
