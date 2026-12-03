package com.downbound.mobile

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import java.io.IOException

/** Reconcile only a precisely journaled row owned by this application; never scan or delete user files. */
internal object GoMediaExportJournal {
    data class Published(val uri:Uri,val name:String,val mime:String,val bytes:Long)
    private data class Row(val owned:Boolean,val pending:Boolean,val bytes:Long,val name:String,val mime:String)
    @RequiresApi(29)
    private fun row(c:Context,uri:Uri):Row? {
        val columns=arrayOf(MediaStore.MediaColumns.OWNER_PACKAGE_NAME,MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.IS_PENDING,MediaStore.MediaColumns.SIZE,MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE)
        val cursor=(if(Build.VERSION.SDK_INT>=30) {
            val args=android.os.Bundle().apply{putInt(MediaStore.QUERY_ARG_MATCH_PENDING,MediaStore.MATCH_INCLUDE)}
            c.contentResolver.query(uri,columns,args,null)
        } else {
            @Suppress("DEPRECATION")
            c.contentResolver.query(MediaStore.setIncludePending(uri),columns,null,null,null)
        }) ?:throw IOException("Could not inspect recorded download destination.")
        return cursor.use {
            if(!it.moveToFirst())null else Row(
                it.getString(0)==c.packageName && it.getString(1)==GoDownloadDestination.relativePath(),
                it.getInt(2)!=0,it.getLong(3),it.getString(4).orEmpty(),it.getString(5).orEmpty())
        }
    }
    @RequiresApi(29)
    private fun reconcile(c:Context,store:AVStore,id:Long,abandoned:Boolean,cancelled:()->Boolean={false}):Published? {
        val raw=store.pendingMedia(id)?:return null
        val entry=GoExportRecord.decode(raw)
        val uri=Uri.parse(entry.uri)
        val item=row(c,uri)
        val action=GoExportPolicy.decide(item?.owned==true,item!=null,item?.pending==true,item?.bytes?:-1L,
            entry.bytes,item?.mime.equals(entry.mime,true),abandoned)
        when(action) {
            GoExportAction.CLEAR_MISSING,GoExportAction.PRESERVE_PUBLISHED -> check(store.clearMedia(id,raw)){"Could not reconcile download destination."}
            GoExportAction.DELETE_PENDING -> {
                check(c.contentResolver.delete(uri,null,null)>0 || row(c,uri)==null){"Could not remove incomplete download destination."}
                check(store.clearMedia(id,raw)){"Could not reconcile download destination."}
            }
            GoExportAction.RECOVER_PUBLISHED -> {
                val existing=requireNotNull(item)
                check(existing.name.isNotBlank() && entry.sha256!=null){"Could not verify download destination."}
                val digest=java.security.MessageDigest.getInstance("SHA-256")
                var count=0L
                val input=c.contentResolver.openInputStream(uri)?:throw IOException("Could not read recorded download destination.")
                input.use {
                    val buffer=ByteArray(256*1024)
                    while(true){
                        if(cancelled())throw java.util.concurrent.CancellationException("Transfer cancelled")
                        val n=it.read(buffer)
                        if(n<0)break
                        count+=n
                        check(count<=entry.bytes){"Recorded download size changed."}
                        digest.update(buffer,0,n)
                    }
                }
                val actual=digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
                check(count==entry.bytes && actual==entry.sha256){"Recorded download integrity check failed."}
                return Published(uri,existing.name,existing.mime,existing.bytes)
            }
            GoExportAction.BLOCK -> throw IOException("Could not verify recorded download destination.")
        }
        return null
    }
    fun recover(c:Context,store:AVStore,id:Long,cancelled:()->Boolean={false}):Published? =
        if(Build.VERSION.SDK_INT>=29)reconcile(c,store,id,false,cancelled) else null
    fun cleanupAbandoned(c:Context,store:AVStore,id:Long):Boolean {
        if(Build.VERSION.SDK_INT<29)return true
        val job=store.read(id)
        if(job!=null && job.optInt("status")!=android.app.DownloadManager.STATUS_FAILED)return false
        return runCatching{reconcile(c,store,id,true);true}.getOrDefault(false)
    }
    fun displayName(c:Context,uri:Uri):String = runCatching{
        c.contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use{
            if(it.moveToFirst())it.getString(0).orEmpty() else ""
        }.orEmpty()
    }.getOrDefault("")
}
