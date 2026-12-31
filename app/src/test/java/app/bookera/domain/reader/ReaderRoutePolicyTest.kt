package app.bookera.domain.reader

import app.bookera.core.contracts.BookFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderRoutePolicyTest {

    @Test
    fun `non EPUB always uses built in without persisting`() {
        val decision = ReaderRoutePolicy.decide(
            format = BookFormat.PDF,
            persisted = ReaderRoute.READIUM,
            hasSavedState = true,
            probe = EpubProbeOutcome.Complex("fixed-layout")
        )
        assertEquals(ReaderRouteDecision.Use(ReaderRoute.BUILT_IN, persist = false, reason = "not-epub"), decision)
    }

    @Test
    fun `persisted route wins even when a probe would say otherwise`() {
        val readium = ReaderRoutePolicy.decide(
            format = BookFormat.EPUB,
            persisted = ReaderRoute.READIUM,
            hasSavedState = false,
            probe = EpubProbeOutcome.Simple
        )
        assertEquals(ReaderRouteDecision.Use(ReaderRoute.READIUM, persist = false, reason = "saved-route"), readium)

        val builtIn = ReaderRoutePolicy.decide(
            format = BookFormat.EPUB,
            persisted = ReaderRoute.BUILT_IN,
            hasSavedState = false,
            probe = EpubProbeOutcome.Complex("table")
        )
        assertEquals(ReaderRouteDecision.Use(ReaderRoute.BUILT_IN, persist = false, reason = "saved-route"), builtIn)
    }

    @Test
    fun `saved progress or annotations without a route lock the built in reader`() {
        val decision = ReaderRoutePolicy.decide(
            format = BookFormat.EPUB,
            persisted = null,
            hasSavedState = true,
            probe = null
        )
        assertEquals(ReaderRouteDecision.Use(ReaderRoute.BUILT_IN, persist = true, reason = "saved-state"), decision)
    }

    @Test
    fun `missing probe asks for one only when no route is known`() {
        assertEquals(
            ReaderRouteDecision.ProbeNeeded,
            ReaderRoutePolicy.decide(BookFormat.EPUB, null, hasSavedState = false, probe = null)
        )
    }

    @Test
    fun `simple probe uses built in and persists`() {
        val decision = ReaderRoutePolicy.decide(
            format = BookFormat.EPUB,
            persisted = null,
            hasSavedState = false,
            probe = EpubProbeOutcome.Simple
        )
        assertEquals(ReaderRouteDecision.Use(ReaderRoute.BUILT_IN, persist = true, reason = "probe-simple"), decision)
    }

    @Test
    fun `complex probe uses Readium and persists the reason`() {
        val decision = ReaderRoutePolicy.decide(
            format = BookFormat.EPUB,
            persisted = null,
            hasSavedState = false,
            probe = EpubProbeOutcome.Complex("table")
        )
        assertTrue(decision is ReaderRouteDecision.Use)
        decision as ReaderRouteDecision.Use
        assertEquals(ReaderRoute.READIUM, decision.route)
        assertTrue(decision.persist)
        assertTrue(decision.reason.contains("table"))
    }

    @Test
    fun `failed probe falls back to built in without locking the route`() {
        val decision = ReaderRoutePolicy.decide(
            format = BookFormat.EPUB,
            persisted = null,
            hasSavedState = false,
            probe = EpubProbeOutcome.Failed("zip unreadable")
        )
        assertEquals(ReaderRouteDecision.Use(ReaderRoute.BUILT_IN, persist = false, reason = "probe-failed"), decision)
    }

    @Test
    fun `route storage keys round trip and reject unknown keys`() {
        ReaderRoute.entries.forEach { route ->
            assertEquals(route, ReaderRoute.fromKey(route.storageKey))
        }
        assertEquals(null, ReaderRoute.fromKey("pdfium"))
        assertFalse(ReaderRoute.READIUM.storageKey == ReaderRoute.BUILT_IN.storageKey)
    }
}
