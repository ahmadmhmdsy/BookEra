package app.bookera.engines.common

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BoundedReadTest {

    private class CountingInputStream(delegate: InputStream) : FilterInputStream(delegate) {
        var bytesRead: Long = 0L
            private set

        override fun read(): Int {
            val value = super.read()
            if (value >= 0) bytesRead++
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = super.read(b, off, len)
            if (count > 0) bytesRead += count
            return count
        }
    }

    @Test
    fun `readBounded stops at cap plus one on a long zero stream`() {
        val cap = 64 * 1024
        val source = CountingInputStream(ByteArrayInputStream(ByteArray(200_000)))
        assertThrows(BookTooLargeException::class.java) {
            source.readBounded(cap.toLong())
        }
        assertEquals(cap + 1L, source.bytesRead)
    }

    @Test
    fun `readBounded accepts exact cap and smaller entries`() {
        val exact = ByteArray(10_000) { (it % 251).toByte() }
        assertArrayEquals(exact, ByteArrayInputStream(exact).readBounded(10_000L))
        assertArrayEquals(exact, ByteArrayInputStream(exact).readBounded(1_000_000L))
        assertArrayEquals(ByteArray(0), ByteArrayInputStream(ByteArray(0)).readBounded(0L))
    }

    @Test
    fun `readBounded rejects one byte over the cap`() {
        val bytes = ByteArray(11) { it.toByte() }
        assertThrows(BookTooLargeException::class.java) {
            ByteArrayInputStream(bytes).readBounded(10L)
        }
    }

    @Test
    fun `readBounded rejects content when cap is zero`() {
        assertThrows(BookTooLargeException::class.java) {
            ByteArrayInputStream(byteArrayOf(1)).readBounded(0L)
        }
    }

    @Test
    fun `compressed zeros in a zip entry stop at the cap`() {
        val zipBytes = ByteArrayOutputStream().use { out ->
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry("zeros.bin"))
                val chunk = ByteArray(64 * 1024)
                repeat(128) { zip.write(chunk) } // 8 MB of zeros compresses to a tiny entry
                zip.closeEntry()
            }
            out.toByteArray()
        }
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zip ->
            assertNotNull(zip.nextEntry)
            assertThrows(BookTooLargeException::class.java) {
                zip.readBounded(64L * 1024L)
            }
        }
    }

    @Test
    fun `book budget rejects cumulative reads past its cap`() {
        val budget = BookReadBudget(maxBytes = 100L)
        val first = ByteArrayInputStream(ByteArray(60) { 1 }).readBoundedEntry(budget)
        assertEquals(60, first.size)
        assertEquals(40L, budget.remainingBytes())

        assertThrows(BookTooLargeException::class.java) {
            ByteArrayInputStream(ByteArray(41) { 2 }).readBoundedEntry(budget)
        }
        assertEquals(40L, budget.remainingBytes())

        val last = ByteArrayInputStream(ByteArray(40) { 3 }).readBoundedEntry(budget)
        assertEquals(40, last.size)
        assertTrue(budget.remainingBytes() == 0L)
    }
}
