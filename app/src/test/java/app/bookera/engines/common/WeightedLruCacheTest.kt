package app.bookera.engines.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WeightedLruCacheTest {

    @Test
    fun `drops the least recently used value when there are too many`() {
        val cache = cache(maxEntries = 2, maxWeight = 100)
        cache[1] = "a"
        cache[2] = "b"
        cache[1]
        cache[3] = "c"

        assertEquals("a", cache[1])
        assertNull(cache[2])
        assertEquals("c", cache[3])
    }

    @Test
    fun `drops old values until the weight fits`() {
        val cache = cache(maxEntries = 10, maxWeight = 10)
        cache[1] = "xxxx"
        cache[2] = "xxxx"
        cache[3] = "xxxxxxxx"

        assertNull(cache[1])
        assertNull(cache[2])
        assertEquals("xxxxxxxx", cache[3])
    }

    @Test
    fun `keeps the newest value even when it is too heavy`() {
        val cache = cache(maxEntries = 10, maxWeight = 3)
        cache[1] = "x"
        cache[2] = "xxxxxxxx"

        assertNull(cache[1])
        assertEquals("xxxxxxxx", cache[2])
    }

    @Test
    fun `replacing or clearing gives the weight back`() {
        val cache = cache(maxEntries = 10, maxWeight = 6)
        repeat(5) { cache[1] = "xxx" }
        cache[2] = "xxx"
        assertEquals("xxx", cache[1])

        cache.clear()
        assertNull(cache[1])
        cache[3] = "xxx"
        cache[4] = "xxx"
        assertEquals("xxx", cache[3])
    }

    private fun cache(maxEntries: Int, maxWeight: Long) =
        WeightedLruCache<Int, String>(maxEntries, maxWeight) { it.length.toLong() }
}
