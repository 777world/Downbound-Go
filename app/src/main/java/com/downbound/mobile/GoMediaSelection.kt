package com.downbound.mobile

/** One source of truth for picker selection, footer count and actual queued jobs. */
internal object GoMediaSelection {
    fun jobs(result:AVAnalysis,selected:Set<Int>,thumbnailMode:String,audioOnly:Boolean,
             quality:Int,format:GoMediaFormat?,subtitles:Set<GoSubtitle>):List<AVMedia> {
        val chosen=selected.sorted().mapNotNull{result.items.getOrNull(it)}
        val thumbs=GoThumbnail.forSelection(result,selected)
        if(thumbnailMode=="thumb" && thumbs.isNotEmpty())return thumbs
        val media=chosen.map{
            if(it.kind!="Video")it else {
                val exact=format?.takeIf{f->!audioOnly && it.extractor && it.format.isNullOrBlank() && result.formats.any{v->v.key==f.key}}
                it.copy(audioOnly=audioOnly,quality=if(audioOnly)0 else if(!it.extractor)it.quality else exact?.height?:quality,
                    format=exact?.key?:it.format,resolvedUrl=if(exact!=null)null else it.resolvedUrl)
            }
        }
        val subs=chosen.singleOrNull{it.kind=="Video"}?.let{video->
            subtitles.filter{it in result.subtitles}.map{sub->
                AVMedia(video.title.take(120)+" - "+sub.name,video.url,"Subtitle",true,format=GoOutputOptions.subtitleFormat(sub))
            }
        }.orEmpty()
        return (media+(if(thumbnailMode=="both")thumbs else emptyList())).distinctBy{it.url to it.format}+subs
    }
    fun preferredHeight(saved:Int,available:List<Int>):Int=if(saved in available)saved else 0
}
