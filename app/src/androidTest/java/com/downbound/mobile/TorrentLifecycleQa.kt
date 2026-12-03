package com.downbound.mobile

import android.app.DownloadManager
import android.content.Context
import org.json.JSONObject
import java.util.UUID

/** Exercise real job-store and claim/release transitions without creating network work. */
internal object TorrentLifecycleQa {
    fun verify(c:Context) {
        val store=AVStore(c)
        val id=-(UUID.randomUUID().mostSignificantBits and Long.MAX_VALUE).coerceAtLeast(1)
        val work=UUID.randomUUID().toString()
        val next=UUID.randomUUID().toString()
        check(store.read(id)==null)
        store.put(id,JSONObject().put("provider","Torrent").put("work",work)
            .put("status",DownloadManager.STATUS_RUNNING).put("bytes",4096))
        try {
            check(TorrentJobs.claim(c,id,work)!=null)
            check(runCatching{TorrentJobs.claim(c,id,work)}.exceptionOrNull() is TorrentJobs.ClaimBusy)
            check(TorrentJobs.claim(c,id,next)==null)
            TorrentJobs.pause(c,id)
            check(store.read(id)?.optInt("status")==DownloadManager.STATUS_RUNNING)
            check(runCatching{TorrentJobs.claim(c,id,work)}.exceptionOrNull() is TorrentJobs.ClaimBusy)
            val paused=JSONObject(store.read(id)!!.toString()).put("status",DownloadManager.STATUS_PAUSED).put("bytes",8192)
            TorrentJobs.finish(c,id,work,paused)
            check(!TorrentWorker.active.contains(id))
            check(store.read(id)?.optInt("status")==DownloadManager.STATUS_PAUSED)
            check(store.read(id)?.optLong("bytes")==8192L)
            check(TorrentJobs.claim(c,id,work)==null)
            check(store.updateExisting(id,JSONObject(paused.toString()).put("work",next)
                .put("status",DownloadManager.STATUS_RUNNING)))
            // Clear the pause flag via the normal discard path, which has no scheduled fixture work.
            TorrentJobs.discard(c,id)
            check(TorrentJobs.claim(c,id,work)==null)
            check(TorrentJobs.claim(c,id,next)!=null)
            val failed=JSONObject(store.read(id)!!.toString()).put("status",DownloadManager.STATUS_FAILED)
            TorrentJobs.finish(c,id,next,failed)
            check(store.read(id)?.optInt("status")==DownloadManager.STATUS_FAILED)
            check(!TorrentWorker.active.contains(id))
        } finally {
            TorrentWorker.active.remove(id)
            store.delete(id)
            TorrentJobs.discard(c,id)
        }
    }
}
