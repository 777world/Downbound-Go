package com.downbound.mobile

import android.app.DownloadManager
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Exercise real job-store and claim/release transitions without creating network work. */
internal object TorrentLifecycleQa {
    fun verify(c:Context) {
        val store=AVStore(c)
        val id=-(UUID.randomUUID().mostSignificantBits and Long.MAX_VALUE).coerceAtLeast(1)
        val work=UUID.randomUUID().toString()
        val next=UUID.randomUUID().toString()
        val uri="content://qa/verified"
        val files=JSONArray().put(JSONObject().put("uri",uri))
        val slots=TorrentSlots()
        fun claim(generation:String)=TorrentJobs.claim(c,id,generation){slots.tryAcquire(1,0)}
        fun finish(generation:String,terminal:JSONObject?) {
            TorrentJobs.finish(c,id,generation,terminal)
            slots.release()
        }
        check(store.read(id)==null)
        store.put(id,JSONObject().put("provider","Torrent").put("work",work)
            .put("status",DownloadManager.STATUS_RUNNING).put("bytes",4096))
        try {
            check(slots.tryAcquire(1,0)) // Another transfer owns the only slot.
            check(claim(next)==null)
            check(runCatching{claim(work)}.exceptionOrNull() is TorrentJobs.ClaimBusy)
            check(!TorrentWorker.active.contains(id))
            check(store.read(id)?.optInt("status")==DownloadManager.STATUS_RUNNING)
            slots.release()
            check(claim(work)!=null)
            check(runCatching{claim(work)}.exceptionOrNull() is TorrentJobs.ClaimBusy)
            check(claim(next)==null)
            val staleAction=TorrentPauseReceiver.intent(c,id,next)
            val currentAction=TorrentPauseReceiver.intent(c,id,work)
            try {
                check(staleAction!=currentAction)
                TorrentJobs.pause(c,id,next)
                check(!TorrentJobs.paused(c,id))
                currentAction.send()
                val deadline=android.os.SystemClock.elapsedRealtime()+5000
                while(!TorrentJobs.paused(c,id) && android.os.SystemClock.elapsedRealtime()<deadline)Thread.sleep(25)
                check(TorrentJobs.paused(c,id)){"Notification pause was not delivered"}
            } finally {
                staleAction.cancel()
                currentAction.cancel()
            }
            check(!TorrentJobs.completeExport(c,id,work,uri,"application/octet-stream",files))
            check(!store.read(id)!!.has("files"))
            check(store.read(id)?.optInt("status")==DownloadManager.STATUS_RUNNING)
            check(runCatching{claim(work)}.exceptionOrNull() is TorrentJobs.ClaimBusy)
            val paused=JSONObject(store.read(id)!!.toString()).put("status",DownloadManager.STATUS_PAUSED).put("bytes",8192)
            finish(work,paused)
            check(!TorrentWorker.active.contains(id))
            check(store.read(id)?.optInt("status")==DownloadManager.STATUS_PAUSED)
            check(store.read(id)?.optLong("bytes")==8192L)
            check(claim(work)==null)
            check(store.updateExisting(id,JSONObject(paused.toString()).put("work",next)
                .put("status",DownloadManager.STATUS_RUNNING)))
            // Model process loss after a pause was requested but before the owner finalized it.
            check(slots.tryAcquire(1,0))
            check(claim(work)==null)
            check(store.read(id)?.optInt("status")==DownloadManager.STATUS_RUNNING)
            check(claim(next)==null)
            check(store.read(id)?.optInt("status")==DownloadManager.STATUS_PAUSED)
            check(store.read(id)?.optLong("bytes")==8192L)
            slots.release()
            // Clear the pause flag via the normal discard path, which has no scheduled fixture work.
            TorrentJobs.discard(c,id)
            check(store.updateExisting(id,store.read(id)!!.put("status",DownloadManager.STATUS_RUNNING)))
            check(claim(work)==null)
            check(claim(next)!=null)
            val failed=JSONObject(store.read(id)!!.toString()).put("status",DownloadManager.STATUS_FAILED)
            finish(next,failed)
            check(store.read(id)?.optInt("status")==DownloadManager.STATUS_FAILED)
            check(!TorrentWorker.active.contains(id))

            check(store.updateExisting(id,failed.put("status",DownloadManager.STATUS_RUNNING)))
            check(claim(next)!=null)
            check(TorrentJobs.completeExport(c,id,next,uri,"application/octet-stream",files))
            TorrentJobs.pause(c,id)
            finish(next,null)
            val completed=store.read(id)!!
            check(completed.optInt("status")==DownloadManager.STATUS_SUCCESSFUL)
            check(completed.getJSONArray("files").getJSONObject(0).getString("uri")==uri)
            check(!TorrentJobs.paused(c,id))
        } finally {
            TorrentWorker.active.remove(id)
            store.delete(id)
            TorrentJobs.discard(c,id)
        }
    }
}
