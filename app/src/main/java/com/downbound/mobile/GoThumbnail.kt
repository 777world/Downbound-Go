package com.downbound.mobile

/** Use only thumbnails returned by the selected extractor for the selected media. */
internal object GoThumbnail {
    fun forSelection(result:AVAnalysis,selected:Set<Int>):List<AVMedia> {
        return selected.sorted().mapNotNull { i ->
            val media=result.items.getOrNull(i) ?: return@mapNotNull null
            val thumb=media.thumbnail?.takeIf { media.kind=="Video" && AVEngine.valid(it) }
                ?:return@mapNotNull null
            AVMedia(media.title.take(130)+" - Thumbnail",thumb,"Thumbnail",false,thumb,
                sessionId=media.sessionId,referrer=media.referrer)
        }.distinctBy{it.url}
    }
}
