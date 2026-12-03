package com.downbound.mobile

/** A journal may clean up only an app-owned row within the torrent export directory. */
internal object GoTorrentExportScope {
    fun ownsRow(packageName:String,owner:String?,relative:String?,base:String):Boolean =
        owner==packageName && relative!=null && relative.startsWith(base+"Torrents/") &&
            relative.endsWith("/") && relative.removePrefix(base+"Torrents/").split('/').dropLast(1)
                .let{it.isNotEmpty() && it.all{part->part.isNotBlank() && part!="." && part!=".."}}
}
