package com.downbound.mobile

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.io.IOException

/** SAF grants are explicitly selected by the user. Never substitute a different folder. */
internal class GoFolderFailure(cause:Throwable?=null):IOException("Selected download folder is unavailable.",cause)
internal object GoFolderDestination {
    private const val modes=Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    internal fun root(c:Context,tree:Uri):Uri {
        if(tree.scheme!="content" || !DocumentsContract.isTreeUri(tree))throw GoFolderFailure()
        if(c.contentResolver.persistedUriPermissions.none{it.uri==tree && it.isReadPermission && it.isWritePermission})throw GoFolderFailure()
        val doc=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree))
        val valid=c.contentResolver.query(doc,arrayOf(Document.COLUMN_MIME_TYPE,Document.COLUMN_FLAGS),null,null,null)?.use{
            it.moveToFirst() && it.getString(0)==Document.MIME_TYPE_DIR && it.getInt(1) and Document.FLAG_DIR_SUPPORTS_CREATE!=0
        }==true
        if(!valid)throw GoFolderFailure()
        return doc
    }
    fun select(c:Context,tree:Uri):String {
        val resolver=c.contentResolver
        val already=resolver.persistedUriPermissions.any{it.uri==tree && it.isReadPermission && it.isWritePermission}
        try {
            resolver.takePersistableUriPermission(tree,modes)
            val document=root(c,tree)
            return displayName(c,document).ifBlank{"Selected folder"}
        } catch(e:Exception) {
            if(!already)runCatching{resolver.releasePersistableUriPermission(tree,modes)}
            throw GoFolderFailure(e)
        }
    }
    fun checkAccess(c:Context,raw:String) {
        if(raw.isBlank())return
        try {root(c,Uri.parse(raw))}catch(e:Exception){throw GoFolderFailure(e)}
    }
    fun displayName(c:Context,uri:Uri):String =
        c.contentResolver.query(uri,arrayOf(Document.COLUMN_DISPLAY_NAME),null,null,null)?.use{
            if(it.moveToFirst())it.getString(0).orEmpty().take(180) else ""
        }.orEmpty()
    fun discard(c:Context,uri:Uri):Boolean {
        val resolver=c.contentResolver
        if(runCatching{DocumentsContract.deleteDocument(resolver,uri)}.getOrDefault(false))return true
        // A provider may already have removed the allocation. Do not clear an inaccessible entry.
        return runCatching{resolver.query(uri,arrayOf(Document.COLUMN_DOCUMENT_ID),null,null,null)?.use{!it.moveToFirst()}==true}.getOrDefault(false)
    }
    fun cleanup(c:Context,store:AVStore,id:Long):Boolean {
        val value=store.pendingSaf(id)?:return true
        val uri=Uri.parse(value)
        if(uri.scheme!="content" || !DocumentsContract.isDocumentUri(c,uri))return false
        return runCatching{discard(c,uri) && store.clearSaf(id,value)}.getOrDefault(false)
    }
    fun publish(c:Context,tree:String,source:File,name:String,mime:String,onAllocated:(Uri)->Unit,cancelled:()->Boolean):Uri {
        val resolver=c.contentResolver
        var created:Uri?=null
        try {
            val parent=root(c,Uri.parse(tree))
            check(!cancelled()){"Transfer interrupted"}
            // createDocument creates a new file; the provider may disambiguate its display name.
            val target=DocumentsContract.createDocument(resolver,parent,mime,name)?:throw GoFolderFailure()
            created=target
            check(target.authority==parent.authority && DocumentsContract.isTreeUri(target) &&
                DocumentsContract.getTreeDocumentId(target)==DocumentsContract.getTreeDocumentId(parent)){"Invalid destination"}
            onAllocated(target)
            val copied=resolver.openOutputStream(target,"w")?.use{out->
                source.inputStream().use{input->
                    val buffer=ByteArray(256*1024)
                    var total=0L
                    while(true){
                        check(!cancelled()){"Transfer interrupted"}
                        val n=input.read(buffer);if(n<0)break
                        out.write(buffer,0,n);total+=n
                    }
                    out.flush();total
                }
            }?:throw GoFolderFailure()
            check(copied==source.length() && copied>0){"Incomplete file publication"}
            val reported=resolver.query(target,arrayOf(Document.COLUMN_SIZE),null,null,null)?.use{
                if(it.moveToFirst() && !it.isNull(0))it.getLong(0) else -1L
            }?:-1L
            check(reported<0 || reported==copied){"Published file size mismatch"}
            check(!cancelled()){"Transfer interrupted"}
            return target
        } catch(e:Exception) {
            created?.let{runCatching{discard(c,it)}}
            if(cancelled())throw java.util.concurrent.CancellationException("Transfer cancelled")
            throw GoFolderFailure(e)
        }
    }
}
