package com.downbound.mobile
import org.junit.Assert.*
import org.junit.Test
class GoRateLimitTest {
    @Test fun presetsAndTimeouts(){
        assertEquals(262144L,GoRateLimit.bytesPerSecond(256))
        assertEquals(0L,GoRateLimit.bytesPerSecond(-1))
        assertEquals(248L,GoRateLimit.batchSeconds(256,32L*1024*1024))
        assertEquals(120L,GoRateLimit.batchSeconds(0,32L*1024*1024))
        assertEquals("1 MiB/s",GoRateLimit.label(1024))
    }
    @Test fun paceUsesMonotonicTimeAndDoesNotAccumulateIdleCredit(){
        var clock=0L
        val p=GoRatePacer(256,{false},{clock},{clock+=it*1_000_000})
        p.consume(131072)
        assertEquals(500_000_000L,clock)
        clock+=10_000_000_000L
        p.consume(131072)
        assertEquals(11_000_000_000L,clock)
    }
    @Test fun cancellationInterruptsWait(){
        var clock=0L
        val p=GoRatePacer(256,{clock>=100_000_000L},{clock},{clock+=it*1_000_000})
        try{p.consume(131072);fail("Expected cancellation")}catch(e:java.util.concurrent.CancellationException){}
        assertEquals(100_000_000L,clock)
    }
    @Test fun unlimitedDoesNotSleep(){
        GoRatePacer(0,{false},{0L},{fail("Unexpected throttle")}).consume(131072)
    }
}
