package app.bookera.engines.common

/**
 * Keeps the most recently used values within [maxEntries] and [maxWeight].
 * The newest value always stays, even when it is heavier than [maxWeight] on its own:
 * it is the one being read, and dropping it would only force another parse.
 */
internal class WeightedLruCache<K : Any, V : Any>(
    private val maxEntries: Int,
    private val maxWeight: Long,
    private val weightOf: (V) -> Long
) {
    private class Weighted<V>(val value: V, val weight: Long)

    private val entries = LinkedHashMap<K, Weighted<V>>(16, 0.75f, true)
    private var totalWeight = 0L

    init {
        require(maxEntries >= 1) { "maxEntries must be at least 1" }
        require(maxWeight >= 0L) { "maxWeight must be non-negative" }
    }

    val size: Int
        @Synchronized get() = entries.size

    /** Does not count as a use of the value. */
    @Synchronized
    operator fun contains(key: K): Boolean = entries.containsKey(key)

    @Synchronized
    operator fun get(key: K): V? = entries[key]?.value

    @Synchronized
    operator fun set(key: K, value: V) {
        val added = Weighted(value, weightOf(value))
        entries.put(key, added)?.let { totalWeight -= it.weight }
        totalWeight += added.weight
        val oldestFirst = entries.entries.iterator()
        while (entries.size > 1 && (entries.size > maxEntries || totalWeight > maxWeight)) {
            totalWeight -= oldestFirst.next().value.weight
            oldestFirst.remove()
        }
    }

    @Synchronized
    fun clear() {
        entries.clear()
        totalWeight = 0L
    }
}
