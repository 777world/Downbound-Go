package com.downbound.mobile

import android.app.DownloadManager
import java.net.*

/** A worker may mutate only its own active generation. Paused jobs have no active writer. */
internal object GoTransferControl {
    fun active(status:Int)=status in setOf(DownloadManager.STATUS_PENDING,DownloadManager.STATUS_RUNNING)
    fun owns(current:String,expected:String,status:Int)=current==expected && active(status)
    fun canPause(status:Int)=active(status)
    fun canResume(status:Int)=status==DownloadManager.STATUS_PAUSED
    fun retry(error:Throwable,attempt:Int):Boolean {
        if(attempt>=2 || !AVEnginePolicy.mayFallback(error))return false
        val status=AVFailure.httpStatus(error)
        if(status!=null)return status in setOf(408,500,502,503,504)
        return generateSequence(error){it.cause?.takeIf{next->next!==it}}.take(8).any {
            it is SocketTimeoutException || it is ConnectException || it is UnknownHostException ||
                it is NoRouteToHostException || it is SocketException || it is java.io.EOFException
        }
    }
}
