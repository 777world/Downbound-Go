package com.downbound.mobile

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.CancellationException

/** Stable, job-scoped SAF paths. Existing visible documents are never modified or deleted. */
internal class GoTorrentFolderExport(private val c:Context,tree:String,id:Long,title:String) {
    private val resolver=c.contentResolver
    private val parent=GoFolderDestination.root(c,Uri.parse(tree))
    private val rootName=component(title,80)+"-"+java.lang.Long.toUnsignedString(id,16)
    private var folder:Uri?=null
    private data class Child(val uri:Uri,val mime:String)
    private fun checked(cancelled:()->Boolean) {
        if(cancelled() || Thread.currentThread().isInterrupted)throw CancellationException("Transfer cancelled")
    }
    private fun child(parent:Uri,name:String):Child? {
        val children=DocumentsContract.buildChildDocumentsUriUsingTree(parent,DocumentsContract.getDocumentId(parent))
        val cursor=resolver.query(children,arrayOf(Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,Document.COLUMN_MIME_TYPE),null,null,null)?:throw GoFolderFailure()
        return cursor.use{
            var found:Child?=null
            while(it.moveToNext())if(it.getString(1)==name) {
                check(found==null){"Ambiguous torrent destination name."}
                found=Child(DocumentsContract.buildDocumentUriUsingTree(parent,it.getString(0)),it.getString(2))
            }
            found
        }
    }
    private fun allocate(parent:Uri,name:String,mime:String):Uri {
        val uri=DocumentsContract.createDocument(resolver,parent,mime,name)?:throw GoFolderFailure()
        check(uri.authority==parent.authority && DocumentsContract.isTreeUri(uri) &&
            DocumentsContract.getTreeDocumentId(uri)==DocumentsContract.getTreeDocumentId(parent)){"Invalid torrent destination."}
        check(GoFolderDestination.displayName(c,uri)==name){"Destination renamed the export; check the selected folder."}
        return uri
    }
    private fun directory(parent:Uri,name:String):Uri {
        val existing=child(parent,name)
        if(existing!=null) {
            check(existing.mime==Document.MIME_TYPE_DIR){"Torrent destination conflicts with an existing file."}
            return existing.uri
        }
        return allocate(parent,name,Document.MIME_TYPE_DIR)
    }
    fun publish(index:Int,path:String,source:File,cancelled:()->Boolean):Uri {
        checked(cancelled)
        val top=folder?:directory(parent,rootName).also{folder=it}
        var targetParent=top
        require(TorrentInput.safeRelative(path)){"Invalid torrent export path."}
        val components=path.split('/').dropLast(1)
        for(part in components){checked(cancelled);targetParent=directory(targetParent,component(part,80))}
        val name=fileName(index,source.name)
        val existing=child(targetParent,name)
        if(existing!=null) {
            check(existing.mime!=Document.MIME_TYPE_DIR && matches(existing.uri,source,cancelled)){
                "Existing torrent export is incomplete or changed. Move or remove that file, then resume."
            }
            return existing.uri
        }
        checked(cancelled)
        val partName=name+".downbound-part"
        val part=child(targetParent,partName)
        val target=if(part!=null) {
            check(part.mime!=Document.MIME_TYPE_DIR && matches(part.uri,source,cancelled)){
                "Interrupted export found. Move or remove the .downbound-part file, then resume."
            }
            part.uri
        } else {
            val created=allocate(targetParent,partName,"application/octet-stream")
            var verified=false
            try {
                val flags=resolver.query(created,arrayOf(Document.COLUMN_FLAGS),null,null,null)?.use{
                    if(it.moveToFirst())it.getInt(0) else 0
                }?:0
                check(flags and Document.FLAG_SUPPORTS_RENAME!=0){"Selected folder does not support safe file publication."}
                val written=resolver.openOutputStream(created,"w")?.use{out->
                    source.inputStream().use{input->
                        var count=0L;val buffer=ByteArray(256*1024)
                        while(true){
                            checked(cancelled)
                            val n=input.read(buffer);if(n<0)break
                            out.write(buffer,0,n);count+=n
                        }
                        out.flush();count
                    }
                }?:throw GoFolderFailure()
                check(written==source.length() && matches(created,source,cancelled)){"Torrent export verification failed. Verified pieces retained."}
                verified=true
                created
            } catch(e:Exception) {
                // Only remove a partial file allocated by this invocation, never a pre-existing document.
                if(!verified)runCatching{
                    if(child(targetParent,partName)?.uri==created)GoFolderDestination.discard(c,created)
                }
                throw e
            }
        }
        checked(cancelled)
        // Another app may have created the final file during copying. Do not replace it.
        check(child(targetParent,name)==null){"Torrent export name is already in use."}
        val published=DocumentsContract.renameDocument(resolver,target,name)?:throw GoFolderFailure()
        check(published.authority==parent.authority && DocumentsContract.isTreeUri(published) &&
            DocumentsContract.getTreeDocumentId(published)==DocumentsContract.getTreeDocumentId(parent) &&
            GoFolderDestination.displayName(c,published)==name){"Destination renamed the export unexpectedly."}
        check(matches(published,source,cancelled)){"Torrent export verification failed. Verified pieces retained."}
        checked(cancelled)
        return published
    }
    private fun matches(uri:Uri,source:File,cancelled:()->Boolean):Boolean {
        val expected=source.inputStream().use{digest(it,source.length(),cancelled)}?:return false
        val stream=resolver.openInputStream(uri)?:throw GoFolderFailure()
        val actual=stream.use{digest(it,source.length(),cancelled)}?:return false
        return MessageDigest.isEqual(expected,actual)
    }
    private fun digest(input:InputStream,length:Long,cancelled:()->Boolean):ByteArray? {
        val digest=MessageDigest.getInstance("SHA-256")
        val buffer=ByteArray(256*1024);var count=0L
        while(true){
            checked(cancelled)
            val n=input.read(buffer);if(n<0)break
            count+=n;if(count>length)return null
            digest.update(buffer,0,n)
        }
        return if(count==length)digest.digest() else null
    }
    companion object {
        internal fun component(name:String,max:Int):String =
            name.replace(Regex("[\\\\/:*?\\\"<>|\\p{Cntrl}]"),"_").take(max).trim('.',' ').ifBlank{"Torrent"}
        internal fun fileName(index:Int,name:String):String {
            require(index>=0)
            val cleaned=GoTorrentPolicy.safeExportName(component(name,110),name)
            return "$index-$cleaned"
        }
    }
}
