package com.downbound.mobile.core.media

import java.util.concurrent.Semaphore
import java.util.concurrent.locks.ReentrantLock

/** Bounded, interruptible admission. Identical keys serialize; independent keys may proceed. */
internal class ExtractionGate(stripes:Int=32, maxParallel:Int=2) {
    init {
        require(stripes in 1..128)
        require(maxParallel in 1..4)
    }
    private val locks=Array(stripes){ReentrantLock(true)}
    private val permits=Semaphore(maxParallel,true)

    fun <T> keyed(key:String,block:()->T):T {
        val lock=locks[(key.hashCode() and Int.MAX_VALUE)%locks.size]
        lock.lockInterruptibly()
        try { return block() }
        finally { lock.unlock() }
    }

    fun <T> admitted(block:()->T):T {
        permits.acquire()
        try { return block() }
        finally { permits.release() }
    }
}
