package com.downbound.mobile

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.io.File
import java.util.UUID
import org.json.JSONObject

/** Deterministic torrent-export fixtures in the dedicated instrumentation APK only. */
internal object TorrentExportQa {
    private fun root(c:Context)=File(c.noBackupFilesDir,"qa-torrent-journal")
    fun prepare(c:Context) {
        val dir=root(c)
        check(!dir.exists() && dir.mkdir()){"Previous torrent fixture exists"}
        val tag=UUID.randomUUID().toString()
        val folder="Torrents/qa-"+tag
        val source=File(dir,"source.bin").apply{writeBytes(ByteArray(8192){(it%251).toByte()})}
        val journal=GoTorrentExportJournal(c,dir)
        val state=JSONObject()
        fun publish(index:Int,suffix:String):Uri =
            GoDownloadDestination.publish(c,source,"qa-"+tag+"-"+suffix+".bin","application/octet-stream",folder,"qa",
                onAllocated={journal.record(index,it)})
        fun pending(index:Int,subfolder:String):Uri {
            val uri=c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME,"qa-"+tag+"-"+index+".bin")
                put(MediaStore.MediaColumns.RELATIVE_PATH,GoDownloadDestination.relativePath(subfolder))
                put(MediaStore.MediaColumns.MIME_TYPE,"application/octet-stream")
                put(MediaStore.MediaColumns.IS_PENDING,1)
            })?:error("Could not allocate fixture")
            journal.record(index,uri)
            c.contentResolver.openOutputStream(uri)!!.use{it.write(byteArrayOf(1,2,3))}
            return uri
        }
        state.put("published",publish(0,"published").toString())
        state.put("pending",pending(1,folder).toString())
        val modified=publish(2,"modified")
        c.contentResolver.openOutputStream(modified,"w")!!.use{it.write(ByteArray(8192){42})}
        state.put("modified",modified.toString())
        state.put("outside",pending(3,"").toString())
        File(dir,"fixtures.json").writeText(state.toString())
    }
    fun verify(c:Context) {
        val dir=root(c)
        val source=File(dir,"source.bin")
        val state=JSONObject(File(dir,"fixtures.json").readText())
        val published=Uri.parse(state.getString("published"))
        val pending=Uri.parse(state.getString("pending"))
        val modified=Uri.parse(state.getString("modified"))
        val outside=Uri.parse(state.getString("outside"))
        val journal=GoTorrentExportJournal(c,dir)
        check(journal.reuse(0,source)==published){"Published torrent not reused"}
        check(journal.reuse(1,source)==null){"Incomplete torrent reused"}
        check(runCatching{c.contentResolver.openInputStream(pending)?.use{it.read()}}.getOrNull()==null){"Incomplete row not removed"}
        check(journal.reuse(2,source)==null){"Modified torrent reused"}
        check(c.contentResolver.openInputStream(modified)?.use{it.read()}==42){"Modified published file deleted"}
        check(journal.reuse(3,source)==null){"Outside-scope row reused"}
        check(c.contentResolver.openInputStream(outside)?.use{it.read()}==1){"Outside-scope pending row deleted"}
        check(runCatching{journal.reuse(0,source){true}}.exceptionOrNull() is java.util.concurrent.CancellationException)
        val corrupt=File(dir,"corrupt").apply{mkdir()}
        File(corrupt,"exports.json").writeText("invalid JSON")
        check(runCatching{GoTorrentExportJournal(c,corrupt)}.isFailure){"Corrupt journal ignored"}
        for(uri in listOf(published,modified,outside))check(c.contentResolver.delete(uri,null,null)>0){"Fixture cleanup failed"}
        check(dir.deleteRecursively())
    }
}
