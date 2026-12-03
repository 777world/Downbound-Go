package com.downbound.mobile
import org.junit.Assert.*
import org.junit.Test
class AVNativeRoutesTest {
    @Test fun defaultOrderIsStable() {
        assertEquals(listOf("syndication","embed"),AVNativeRoutes.rank(listOf("syndication","embed"),emptyMap()))
    }
    @Test fun learnsFromFastSuccessAndFailure() {
        var a=AVNativeRoutes.Observation()
        var b=AVNativeRoutes.Observation()
        repeat(5) { a=AVNativeRoutes.update(a,false,100); b=AVNativeRoutes.update(b,true,250) }
        assertEquals(listOf("b","a"),AVNativeRoutes.rank(listOf("a","b"),mapOf("a" to a,"b" to b)))
    }
}