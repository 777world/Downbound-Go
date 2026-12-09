package com.downbound.mobile

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.util.UUID

/** Uses only a folder selected through the real Android picker on the QA emulator. */
internal object TorrentFolderQa {
    fun verify(c:Context) {
        val tree=GoTorrentPreferences.downloadTree(c)
        check(tree.isNotBlank()){"Select a disposable QA folder in torrent settings first."}
        val parent=GoFolderDestination.root(c,Uri.parse(tree))
        val id=-(UUID.randomUUID().mostSignificantBits and Long.MAX_VALUE).coerceAtLeast(1)
        val title="Downbound-QA-"+UUID.randomUUID()
        val rootName=GoTorrentFolderExport.component(title,80)+"-"+java.lang.Long.toUnsignedString(id,16)
        val source=File(c.cacheDir,title+".bin").apply{writeBytes(ByteArray(8192){(it%239).toByte()})}
        val empty=File(c.cacheDir,title+".empty").apply{writeBytes(byteArrayOf())}
        val resolver=c.contentResolver
        fun export()=GoTorrentFolderExport(c,tree,id,title)
        fun root():Uri? {
            val children=DocumentsContract.buildChildDocumentsUriUsingTree(parent,DocumentsContract.getDocumentId(parent))
            return resolver.query(children,arrayOf(Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME),null,null,null)?.use{
                while(it.moveToNext())if(it.getString(1)==rootName)
                    return@use DocumentsContract.buildDocumentUriUsingTree(parent,it.getString(0))
                null
            }
        }
        check(root()==null)
        try {
            val uri=export().publish(0,"nested/fixture.bin",source){false}
            check(resolver.openInputStream(uri)!!.use{it.readBytes()}.contentEquals(source.readBytes()))
            check(export().publish(0,"nested/fixture.bin",source){false}==uri){"Recovery duplicated an export"}
            val emptyUri=export().publish(1,"nested/empty.bin",empty){false}
            check(resolver.openInputStream(emptyUri)!!.use{it.read()}==-1)
            val changed=ByteArray(source.length().toInt()){42}
            resolver.openOutputStream(uri,"w")!!.use{it.write(changed)}
            check(runCatching{export().publish(0,"nested/fixture.bin",source){false}}.isFailure)
            check(resolver.openInputStream(uri)!!.use{it.readBytes()}.contentEquals(changed)){"Existing file overwritten"}
            var calls=0
            check(runCatching{export().publish(2,"nested/cancel.bin",source){++calls>=6}}.isFailure)
            val resumed=export().publish(2,"nested/cancel.bin",source){false}
            check(resolver.openInputStream(resumed)!!.use{it.readBytes()}.contentEquals(source.readBytes()))
        }finally{
            source.delete();empty.delete()
            root()?.let{check(DocumentsContract.deleteDocument(resolver,it)){"QA fixture cleanup failed"}}
        }
    }
}
