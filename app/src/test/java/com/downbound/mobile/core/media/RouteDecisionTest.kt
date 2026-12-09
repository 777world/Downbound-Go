package com.downbound.mobile.core.media

import org.junit.Assert.*
import org.junit.Test

class RouteDecisionTest {
    private val now: Long = 100000000L

    @Test fun coldStartAndStaleEvidencePreferNative() {
        val good = RouteDecision.Observation(5, 0.9f, now)
        assertTrue(RouteDecision.nativeFirst(RouteDecision.Observation(), good, now))
        assertTrue(RouteDecision.nativeFirst(good.copy(at = now - RouteDecision.REPROBE_MS - 1), good, now))
        assertTrue(RouteDecision.nativeFirst(good.copy(score = Float.NaN), good, now))
        assertTrue(RouteDecision.nativeFirst(good.copy(at = now + 1), good, now))
        assertTrue(RouteDecision.nativeFirst(good, good.copy(count = 1), now))
    }

    @Test fun repeatedFailuresFavorMeasuredAlternative() {
        var native = RouteDecision.Observation()
        var extractor = RouteDecision.Observation()
        repeat(4) {
            native = RouteDecision.update(native, false, 6500L, now)
            extractor = RouteDecision.update(extractor, true, 500L, now)
        }
        assertFalse(RouteDecision.nativeFirst(native, extractor, now))
        assertTrue(RouteDecision.nativeFirst(extractor, native, now))
        assertTrue(RouteDecision.nativeFirst(native, extractor, now + RouteDecision.REPROBE_MS + 1))
    }

    @Test fun periodicProbeRetainsUsefulHistoryWithoutTrustingStaleScores() {
        val old=RouteDecision.Observation(8,0.08f,now-RouteDecision.REPROBE_MS-1)
        val good=RouteDecision.Observation(8,0.8f,now)
        assertTrue(RouteDecision.nativeFirst(old,good,now))
        val failedProbe=RouteDecision.update(old,false,6000,now)
        assertEquals(9,failedProbe.count)
        assertFalse(RouteDecision.nativeFirst(failedProbe,good,now))
        assertEquals(1,RouteDecision.update(old.copy(at=now-RouteDecision.HISTORY_MS-1),false,0,now).count)
    }

    @Test fun smallDifferencesDoNotCauseRouteFlapping() {
        val native = RouteDecision.Observation(4, 0.60f, now)
        val extractor = RouteDecision.Observation(4, 0.64f, now)
        assertTrue(RouteDecision.nativeFirst(native, extractor, now))
    }

    @Test fun corruptOrOldObservationResetsAndCountsAreBounded() {
        val invalid = RouteDecision.Observation(Int.MAX_VALUE, Float.NaN, now)
        assertEquals(1, RouteDecision.update(invalid, false, 0, now).count)
        val valid = RouteDecision.Observation(Int.MAX_VALUE, 0.5f, now)
        assertEquals(100000, RouteDecision.update(valid, true, 0, now).count)
        val stale = valid.copy(at = now - RouteDecision.HISTORY_MS - 1)
        assertEquals(1, RouteDecision.update(stale, true, 0, now).count)
    }
}
