package com.downbound.mobile
import org.junit.Assert.*
import org.junit.Test
class GoTransferControlTest {
    @Test fun onlyCurrentActiveWorkCanWrite() {
        assertTrue(GoTransferControl.owns("a","a",1))
        assertTrue(GoTransferControl.owns("a","a",2))
        assertFalse(GoTransferControl.owns("b","a",2))
        for(s in listOf(4,8,16))assertFalse(GoTransferControl.owns("a","a",s))
    }
    @Test fun onlyPausedCanResume() {
        assertTrue(GoTransferControl.canResume(4))
        for(s in listOf(1,2,8,16))assertFalse(GoTransferControl.canResume(s))
        assertTrue(GoTransferControl.canPause(1))
        assertTrue(GoTransferControl.canPause(2))
        assertFalse(GoTransferControl.canPause(4))
    }
    @Test fun retryIsBoundedAndOnlyTransient() {
        assertTrue(GoTransferControl.retry(java.net.SocketTimeoutException(),0))
        assertTrue(GoTransferControl.retry(java.net.ConnectException(),1))
        assertTrue(GoTransferControl.retry(java.io.EOFException(),0))
        assertFalse(GoTransferControl.retry(java.io.EOFException(),2))
        assertFalse(GoTransferControl.retry(java.net.SocketTimeoutException(),2))
        assertTrue(GoTransferControl.retry(AVPublicHttpException(503),0))
        for(s in listOf(401,403,404,410,429,451))assertFalse(GoTransferControl.retry(AVPublicHttpException(s),0))
        assertFalse(GoTransferControl.retry(java.io.IOException("No space left"),0))
        assertFalse(GoTransferControl.retry(java.util.concurrent.CancellationException(),0))
        assertFalse(GoTransferControl.retry(AVUnsafeUrl(),0))
    }
}
