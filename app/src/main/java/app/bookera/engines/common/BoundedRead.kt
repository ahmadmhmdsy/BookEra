package app.bookera.engines.common

import java.io.InputStream

/**
 * Hard limits applied while reading book archives so a compressed bomb cannot
 * expand into an unbounded allocation.
 */
object BoundedRead {
    /** Largest single archive entry (XHTML, image, XML, ComicInfo) we will load. */
    const val MAX_ENTRY_BYTES: Long = 64L * 1024L * 1024L

    /** Largest cumulative payload we will load while opening or reading one book. */
    const val MAX_BOOK_BYTES: Long = 512L * 1024L * 1024L
}

/**
 * Tracks how many bytes one book open has read. Engines create a fresh budget
 * per open and pass it to every entry read, so many individually acceptable
 * entries cannot add up past [BoundedRead.MAX_BOOK_BYTES].
 *
 * Reads that name an `entryKey` count that entry once, however often it is read.
 * Use it only where the caller does not keep every copy it reads (pages and
 * chapters that are evicted); otherwise repeated reads must keep counting.
 */
class BookReadBudget(
    val maxBytes: Long = BoundedRead.MAX_BOOK_BYTES
) {
    init {
        require(maxBytes >= 0L) { "maxBytes must be non-negative" }
    }

    private var usedBytes: Long = 0L
    private val countedByEntry = HashMap<String, Long>()

    @Synchronized
    fun remainingBytes(entryKey: String? = null): Long =
        (maxBytes - usedBytes + alreadyCounted(entryKey)).coerceAtLeast(0L)

    @Synchronized
    fun consume(bytes: Int, entryKey: String? = null) {
        val counted = alreadyCounted(entryKey)
        if (bytes <= counted) return
        val next = usedBytes + bytes.toLong() - counted
        if (next > maxBytes) {
            throw BookTooLargeException("Book content exceeds the ${maxBytes}-byte read limit")
        }
        usedBytes = next
        if (entryKey != null) countedByEntry[entryKey] = bytes.toLong()
    }

    private fun alreadyCounted(entryKey: String?): Long =
        entryKey?.let { countedByEntry[it] } ?: 0L
}

/**
 * Reads this stream up to [maxBytes]. Throws [BookTooLargeException] as soon as
 * the stream yields a byte past the limit, without reading the rest of the
 * stream or allocating a buffer larger than the cap (plus the copy that becomes
 * the returned array). Reads at most maxBytes + 1 bytes from the stream.
 */
fun InputStream.readBounded(maxBytes: Long): ByteArray {
    require(maxBytes >= 0L) { "maxBytes must be non-negative" }
    val cap = minOf(maxBytes, Int.MAX_VALUE.toLong())
    val buffer = ByteArray(minOf(8192L, maxOf(cap, 1L)).toInt())
    val chunks = ArrayList<ByteArray>()
    var total = 0L

    while (true) {
        val remaining = cap - total
        // Read one byte beyond the cap (or one byte into the buffer when full)
        // so an exact-size entry still succeeds on EOF and an oversized one
        // throws immediately.
        val toRead = minOf(buffer.size.toLong(), remaining + 1L).toInt()
        val read = read(buffer, 0, toRead)
        if (read < 0) break
        if (read == 0) continue
        if (total + read > cap) {
            throw BookTooLargeException("Entry exceeds the ${maxBytes}-byte read limit")
        }
        chunks.add(if (read == buffer.size) buffer.copyOf() else buffer.copyOf(read))
        total += read
    }

    if (chunks.isEmpty()) return ByteArray(0)
    if (chunks.size == 1) return chunks[0]
    val result = ByteArray(total.toInt())
    var offset = 0
    for (chunk in chunks) {
        chunk.copyInto(result, offset)
        offset += chunk.size
    }
    return result
}

/**
 * Reads one book archive entry under both the per-entry limit and an optional
 * per-open cumulative [budget]. Throws [BookTooLargeException] before retaining
 * more than the remaining budget. With an [entryKey] the entry counts only once.
 */
fun InputStream.readBoundedEntry(
    budget: BookReadBudget? = null,
    maxBytes: Long = BoundedRead.MAX_ENTRY_BYTES,
    entryKey: String? = null
): ByteArray {
    val allowed = if (budget == null) maxBytes else minOf(maxBytes, budget.remainingBytes(entryKey))
    val bytes = readBounded(allowed)
    budget?.consume(bytes.size, entryKey)
    return bytes
}
