package com.downbound.mobile

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException

internal object GoDownloadDestination {
    const val FOLDER = "Downbound Go"
    private val allocationLock=Any()
    internal fun numberedName(name:String,index:Int):String {
        if(index==0)return name
        val dot=name.lastIndexOf('.')
        return if(dot>0) name.substring(0,dot)+" ("+index+")"+name.substring(dot) else name+" ("+index+")"
    }
    @androidx.annotation.RequiresApi(29)
    private fun allocate(context:Context,relative:String,name:String,mime:String):Uri=synchronized(allocationLock) {
        val resolver=context.contentResolver
        val collection=MediaStore.Downloads.EXTERNAL_CONTENT_URI
        var index=0
        var candidate=name
        while(resolver.query(collection,arrayOf(MediaStore.MediaColumns._ID),
                MediaStore.MediaColumns.RELATIVE_PATH+"=? AND "+MediaStore.MediaColumns.DISPLAY_NAME+"=?",
                arrayOf(relative,candidate),null)?.use{it.moveToFirst()}==true) {
            check(++index<10000){"Too many duplicate file names"}
            candidate=numberedName(name,index)
        }
        val values=ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME,candidate)
            put(MediaStore.MediaColumns.MIME_TYPE,mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH,relative)
            put(MediaStore.MediaColumns.IS_PENDING,1)
        }
        resolver.insert(collection,values)?:throw IOException("Cannot create destination")
    }
    fun relativePath(subfolder:String=""):String {
        require(subfolder.isEmpty() || TorrentInput.safeRelative(subfolder))
        return Environment.DIRECTORY_DOWNLOADS+"/"+FOLDER+if(subfolder.isEmpty()) "/" else "/"+subfolder+"/"
    }
    fun publish(context:Context,source:File,name:String,mime:String,subfolder:String="",legacyId:String,allowEmpty:Boolean=false,onAllocated:(Uri)->Unit={},onPrepared:((Uri,String)->Unit)?=null,cancelled:()->Boolean={false}):Uri {
        require(name.isNotBlank() && name!="." && name!=".." && !name.contains('/') && !name.contains('\\'))
        val relative=relativePath(subfolder)
        if(Build.VERSION.SDK_INT>=29) {
            val resolver=context.contentResolver
            val uri=allocate(context,relative,name,mime)
            try {
                onAllocated(uri)
                val digest=if(onPrepared!=null)java.security.MessageDigest.getInstance("SHA-256") else null
                val copied=resolver.openOutputStream(uri)?.use { out->source.inputStream().use { input->
                    val stream=if(digest!=null)java.security.DigestInputStream(input,digest) else input
                    copyChecked(stream,out,cancelled)
                } }
                    ?:throw IOException("Cannot write destination")
                check(copied==source.length() && (allowEmpty || copied>0)){"Incomplete file publication"}
                val written=resolver.openFileDescriptor(uri,"r")?.use{it.statSize} ?: -1L
                check(written<0 || written==copied){"Published file size mismatch"}
                check(!cancelled()){"Transfer interrupted"}
                if(digest!=null)onPrepared?.invoke(uri,digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)})
                check(!cancelled()){"Transfer interrupted"}
                check(resolver.update(uri,ContentValues().apply{put(MediaStore.MediaColumns.IS_PENDING,0)},null,null)>0){"Cannot publish destination"}
                return uri
            } catch(e:Exception) {
                runCatching{resolver.delete(uri,null,null)}
                throw e
            }
        }
        // On legacy Android, never overwrite another file. If permission is absent,
        // preserve the existing private export behavior instead of losing the download.
        val permitted=androidx.core.content.ContextCompat.checkSelfPermission(context,android.Manifest.permission.WRITE_EXTERNAL_STORAGE)==android.content.pm.PackageManager.PERMISSION_GRANTED
        val root=if(permitted) File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),FOLDER)
            else File(context.filesDir,"exports/"+legacyId)
        val dir=if(subfolder.isEmpty())root else File(root,subfolder)
        check(dir.isDirectory || dir.mkdirs()){"Cannot create download folder"}
        check(dir.canonicalPath==root.canonicalPath || dir.canonicalPath.startsWith(root.canonicalPath+File.separator)){"Invalid destination"}
        val extension=name.substringAfterLast('.',"")
        val stem=if(extension.isEmpty())name else name.substringBeforeLast('.')
        var target=File(dir,name)
        var index=1
        while(!target.createNewFile()) {
            target=File(dir,stem+" ("+index++ +")"+if(extension.isEmpty())"" else "."+extension)
            check(index<10000){"Too many duplicate file names"}
        }
        try {
            val copied=source.inputStream().use { input->target.outputStream().use { copyChecked(input,it,cancelled) } }
            check(copied==source.length() && (allowEmpty || copied>0) && target.length()==copied){"Incomplete file publication"}
            val uri=FileProvider.getUriForFile(context,"com.downbound.mobile.files",target)
            check(!cancelled()){"Transfer interrupted"}
            onAllocated(uri)
            if(permitted)android.media.MediaScannerConnection.scanFile(context,arrayOf(target.absolutePath),arrayOf(mime),null)
            return uri
        } catch(e:Exception) {target.delete();throw e}
    }
    private fun copyChecked(input:java.io.InputStream,out:java.io.OutputStream,cancelled:()->Boolean):Long {
        val buffer=ByteArray(256*1024)
        var total=0L
        while(true) {
            check(!cancelled()){"Transfer interrupted"}
            val n=input.read(buffer)
            if(n<0)break
            out.write(buffer,0,n);total+=n
        }
        out.flush()
        return total
    }
}
