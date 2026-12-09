package com.downbound.mobile

import com.downbound.mobile.core.media.NativeRouteDecision
import org.junit.Assert.*
import org.junit.Test

class AVNativeRoutesTest {
    private val now=100000000L
    @Test fun defaultOrderIsStable() {
        assertEquals(listOf("syndication","embed"),NativeRouteDecision.rank(listOf("syndication","embed"),emptyMap(),now))
    }
    @Test fun learnsFromFastSuccessAndFailure() {
        var a=NativeRouteDecision.Observation()
        var b=NativeRouteDecision.Observation()
        repeat(5) {
            a=NativeRouteDecision.update(a,false,100,now)
            b=NativeRouteDecision.update(b,true,250,now)
        }
        assertEquals(listOf("b","a"),NativeRouteDecision.rank(listOf("a","b"),mapOf("a" to a,"b" to b),now))
    }
    @Test fun slowSuccessfulRouteIsPreferredToUnknown() {
        var a=NativeRouteDecision.Observation()
        repeat(5){a=NativeRouteDecision.update(a,true,6000,now)}
        assertEquals(listOf("known","unknown"),NativeRouteDecision.rank(listOf("unknown","known"),mapOf("known" to a),now))
    }
    @Test fun staleAndInvalidEvidenceIsBounded() {
        val known=NativeRouteDecision.Observation(100000,0.9f,now)
        assertEquals(100000,NativeRouteDecision.update(known,true,0,now).count)
        assertEquals(1,NativeRouteDecision.update(known.copy(score=Float.NaN),true,0,now).count)
        assertEquals(1,NativeRouteDecision.update(known,true,0,now+NativeRouteDecision.HISTORY_MS+1).count)
        assertEquals(listOf("a","b"),NativeRouteDecision.rank(listOf("a","b"),mapOf("b" to known.copy(at=now+1)),now))
    }
}
