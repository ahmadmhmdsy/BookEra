package app.bookera.domain.reader

import app.bookera.core.contracts.BookFormat

/** Which reader renders an EPUB. Kept per book so a book never switches readers by accident. */
enum class ReaderRoute(val storageKey: String) {
    BUILT_IN("built_in"),
    READIUM("readium");

    companion object {
        fun fromKey(key: String?): ReaderRoute? =
            entries.firstOrNull { it.storageKey == key }
    }
}

/** What the EPUB probe found. A failed probe never locks the route. */
sealed interface EpubProbeOutcome {
    data object Simple : EpubProbeOutcome
    data class Complex(val reason: String) : EpubProbeOutcome
    data class Failed(val message: String?) : EpubProbeOutcome
}

sealed interface ReaderRouteDecision {
    data class Use(
        val route: ReaderRoute,
        val persist: Boolean,
        val reason: String
    ) : ReaderRouteDecision

    /** The archive has to be probed before the route can be chosen. */
    data object ProbeNeeded : ReaderRouteDecision
}

/**
 * The rule that sends a book to Readium. It is pure so it can be tested on every sample and every
 * saved-state combination.
 *
 * Order matters:
 * 1. Only EPUB is routed; every other format stays with its own engine.
 * 2. A saved route always wins. It is the only way a book with saved positions or highlights can
 *    be on Readium, and it keeps them meaningful if the probe's answer changes later.
 * 3. Saved progress or annotations without a saved route lock the book to BookEra's own reader:
 *    own-reader locations do not carry over to Readium.
 * 4. Otherwise probe the archive. Simple books are locked to the own reader, complex books to
 *    Readium. A failed probe falls back without saving a choice so the next open retries.
 */
object ReaderRoutePolicy {
    fun decide(
        format: BookFormat,
        persisted: ReaderRoute?,
        hasSavedState: Boolean,
        probe: EpubProbeOutcome?
    ): ReaderRouteDecision {
        if (format != BookFormat.EPUB) {
            return ReaderRouteDecision.Use(ReaderRoute.BUILT_IN, persist = false, reason = "not-epub")
        }
        if (persisted != null) {
            return ReaderRouteDecision.Use(persisted, persist = false, reason = "saved-route")
        }
        if (hasSavedState) {
            return ReaderRouteDecision.Use(ReaderRoute.BUILT_IN, persist = true, reason = "saved-state")
        }
        return when (probe) {
            null -> ReaderRouteDecision.ProbeNeeded
            EpubProbeOutcome.Simple ->
                ReaderRouteDecision.Use(ReaderRoute.BUILT_IN, persist = true, reason = "probe-simple")
            is EpubProbeOutcome.Complex ->
                ReaderRouteDecision.Use(
                    ReaderRoute.READIUM,
                    persist = true,
                    reason = "probe-complex:${probe.reason}"
                )
            is EpubProbeOutcome.Failed ->
                ReaderRouteDecision.Use(ReaderRoute.BUILT_IN, persist = false, reason = "probe-failed")
        }
    }
}
