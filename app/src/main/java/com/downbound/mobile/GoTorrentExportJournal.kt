package com.downbound.mobile

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** Private crash-recovery journal. Never delete visible user-owned exports. */
internal class GoTorrentExportJournal(private val c:Context,root:File) {
    private val file=AtomicFile(File(root,"exports.json"))
    // Missing journal is normal; a corrupt existing journal must not silently trigger duplicate exports.
    private val entries=try {
        file.openRead().use { input->
            val out=java.io.ByteArrayOutputStream()
            val buffer=ByteArray(8192)
            while(true){
                val n=input.read(buffer);if(n<0)break
                check(out.size()+n<=2*1024*1024){"Torrent export journal is too large."}
                out.write(buffer,0,n)
            }
            JSONObject(out.toString("UTF-8"))
        }
    } catch(e:java.io.FileNotFoundException) {
        if(file.baseFile.exists())throw e
        JSONObject()
    }
    fun record(index:Int,uri:Uri) {
        require(index>=0 && (GoExportRecord.isDownloadsUri(uri.toString()) ||
            uri.scheme=="content" && uri.authority=="com.downbound.mobile.files"))
        entries.put(index.toString(),uri.toString())
        val out=file.startWrite()
        try {out.write(entries.toString().toByteArray(Charsets.UTF_8));file.finishWrite(out)}
        catch(e:Exception){file.failWrite(out);throw e}
    }
    fun reuse(index:Int,source:File,cancelled:()->Boolean={false}):Uri? {
        val value=entries.optString(index.toString())
        if(value.isBlank())return null
        val uri=Uri.parse(value)
        if(uri.scheme!="content" || uri.authority !in setOf("media","com.downbound.mobile.files"))return null
        return try {
            if(cancelled())throw java.util.concurrent.CancellationException("Transfer cancelled")
            if(Build.VERSION.SDK_INT>=29 && uri.authority=="media") {
                if(!GoExportRecord.isDownloadsUri(value))return null
                val columns=arrayOf(MediaStore.MediaColumns.IS_PENDING,MediaStore.MediaColumns.OWNER_PACKAGE_NAME,MediaStore.MediaColumns.RELATIVE_PATH)
                val cursor=if(Build.VERSION.SDK_INT>=30) {
                    val args=android.os.Bundle().apply{putInt(MediaStore.QUERY_ARG_MATCH_PENDING,MediaStore.MATCH_INCLUDE)}
                    c.contentResolver.query(uri,columns,args,null)
                } else {
                    @Suppress("DEPRECATION")
                    c.contentResolver.query(MediaStore.setIncludePending(uri),columns,null,null,null)
                }
                val pending=cursor?.use{
                    if(!it.moveToFirst())return null
                    if(!GoTorrentExportScope.ownsRow(c.packageName,it.getString(1),it.getString(2),GoDownloadDestination.relativePath()))return null
                    it.getInt(0)
                } ?: throw java.io.IOException("Could not inspect recorded torrent destination.")
                if(pending==1){
                    check(c.contentResolver.delete(uri,null,null)>0){"Could not remove incomplete torrent export."}
                    return null
                }
                if(pending!=0)return null
            }
            val size=c.contentResolver.openFileDescriptor(uri,"r")?.use{it.statSize}?:-1L
            if(size>=0 && size!=source.length())return null
            val expected=source.inputStream().use{digest(it,source.length(),cancelled)}?:return null
            val actual=c.contentResolver.openInputStream(uri)?.use{digest(it,source.length(),cancelled)}?:return null
            if(expected.contentEquals(actual))uri else null
        } catch(e:java.util.concurrent.CancellationException){throw e}
        catch(e:InterruptedException){Thread.currentThread().interrupt();throw e}
        catch(e:java.io.FileNotFoundException){null}
    }
    private fun digest(input:InputStream,expected:Long,cancelled:()->Boolean):ByteArray? {
        val md=MessageDigest.getInstance("SHA-256");val buf=ByteArray(256*1024)
        var count=0L
        while(true){
            if(cancelled() || Thread.currentThread().isInterrupted)throw java.util.concurrent.CancellationException("Transfer cancelled")
            val n=input.read(buf);if(n<0)break
            count+=n;if(count>expected)return null
            md.update(buf,0,n)
        }
        return if(count==expected)md.digest() else null
    }
}
