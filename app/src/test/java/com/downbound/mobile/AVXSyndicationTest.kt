package com.downbound.mobile
import org.junit.Assert.*
import org.junit.Test
class AVXSyndicationTest {
    @Test fun matchesPublicWidgetParameter() {
        assertEquals("3toz99oivuy",AVXSyndication.token("1577855540407197696"))
        assertEquals("2o11z9ngbv",AVXSyndication.token("1100414780655906816"))
        assertEquals("1m1bmpg2m2t",AVXSyndication.token("665052190608723968"))
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsNonNumericInput() {
        AVXSyndication.url("123&other=1")
    }
}