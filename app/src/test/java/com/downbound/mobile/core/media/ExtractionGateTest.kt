package com.downbound.mobile.core.media

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class ExtractionGateTest {
    @Test fun sameKeySerializesAndReleasesAfterFailure() {
        val gate=ExtractionGate()
        val pool=Executors.newFixedThreadPool(2)
        val entered=CountDownLatch(1)
        val release=CountDownLatch(1)
        val second=CountDownLatch(1)
        try {
            val a=pool.submit {
                gate.keyed("same") {
                    entered.countDown()
                    check(release.await(3,TimeUnit.SECONDS))
                    error("fixture failure")
                }
            }
            assertTrue(entered.await(2,TimeUnit.SECONDS))
            val b=pool.submit { gate.keyed("same") { second.countDown() } }
            assertFalse(second.await(100,TimeUnit.MILLISECONDS))
            release.countDown()
            try { a.get(3,TimeUnit.SECONDS);fail("Expected exception") }
            catch(e:java.util.concurrent.ExecutionException){assertTrue(e.cause is IllegalStateException)}
            b.get(3,TimeUnit.SECONDS)
            assertEquals(0L,second.count)
        } finally { release.countDown();pool.shutdownNow() }
    }

    @Test fun admissionBoundsConcurrency() {
        val gate=ExtractionGate(maxParallel=2)
        val pool=Executors.newFixedThreadPool(3)
        val entered=CountDownLatch(2)
        val release=CountDownLatch(1)
        val running=AtomicInteger()
        val peak=AtomicInteger()
        try {
            val tasks=(1..3).map {
                pool.submit {
                    gate.admitted {
                        val count=running.incrementAndGet()
                        peak.updateAndGet{old->maxOf(old,count)}
                        entered.countDown()
                        try { check(release.await(3,TimeUnit.SECONDS)) }
                        finally {running.decrementAndGet()}
                    }
                }
            }
            assertTrue(entered.await(2,TimeUnit.SECONDS))
            assertEquals(2,peak.get())
            release.countDown()
            tasks.forEach{it.get(3,TimeUnit.SECONDS)}
            assertEquals(2,peak.get())
        } finally {release.countDown();pool.shutdownNow()}
    }
}
