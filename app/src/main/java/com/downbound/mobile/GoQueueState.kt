package com.downbound.mobile

import android.app.DownloadManager

/** Failed records remain visible in history/queue but are not active or resumable jobs. */
internal object GoQueueState {
    fun isWorking(status:Int)=status==DownloadManager.STATUS_PENDING || status==DownloadManager.STATUS_RUNNING
    fun inQueue(status:Int)=isWorking(status) || status==DownloadManager.STATUS_PAUSED
}
