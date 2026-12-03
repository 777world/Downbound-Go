package com.downbound.mobile

import org.junit.Assert.*
import org.junit.Test

class GoQueueStateTest {
    @Test fun countsOnlyPendingRunningAndPaused() {
        assertTrue(GoQueueState.inQueue(1))
        assertTrue(GoQueueState.inQueue(2))
        assertTrue(GoQueueState.inQueue(4))
        assertFalse(GoQueueState.inQueue(8))
        assertFalse(GoQueueState.inQueue(16))
        assertFalse(GoQueueState.inQueue(0))
    }
    @Test fun pausedAndFailedDoNotTriggerActivePolling() {
        assertTrue(GoQueueState.isWorking(1))
        assertTrue(GoQueueState.isWorking(2))
        for(status in listOf(0,4,8,16))assertFalse(GoQueueState.isWorking(status))
    }
}
