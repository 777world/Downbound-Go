package com.downbound.mobile

import java.net.URI
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** Explicit image discovery on one public HTML page. No crawling or page script execution. */
internal object AVPageImages {
    const val LIMIT=200
    private val extensions=setOf("jpg","jpeg","png","webp","gif","avif","heif","heic","bmp")
    fun resolve(base:String,raw:String):String? = runCatching {
        val value=raw.trim()
        if(value.isBlank() || value.length>8192)return null
        val u=URI(base).resolve(value)
        if(!AVEngine.valid(u.toString()))return null
        // Fragments are not part of the HTTP resource; preserve signed query bytes verbatim.
        u.toString().substringBefore('#')
    }.getOrNull()
    private fun fromSet(base:String,raw:String):List<String> {
        if(raw.length>65536 || raw.trimStart().startsWith("data:",true))return emptyList()
        // Commas inside URL tokens are retained; delimiters are trailing commas or descriptors.
        val tokens=Regex("""([^\s]+)(?:\s+([0-9]+(?:\.[0-9]+)?[wx]))?""").findAll(raw)
        return tokens.mapNotNull { m ->
            val value=m.groupValues[1].trimEnd(',')
            val descriptor=m.groupValues[2]
            val score=descriptor.dropLast(1).toDoubleOrNull()?:1.0
            resolve(base,value)?.let{Triple(it,score,descriptor.endsWith("w"))}
        }.take(64).sortedWith(compareByDescending<Triple<String,Double,Boolean>>{it.third}.thenByDescending{it.second}).map{it.first}.toList()
    }
    private fun variants(base:String,el:Element):List<String> {
        val out=mutableListOf<String>()
        for(key in listOf("data-srcset","data-lazy-srcset","srcset"))out+=fromSet(base,el.attr(key))
        for(key in listOf("data-original","data-src","data-lazy-src","data-url","src")) {
            resolve(base,el.attr(key))?.let{out.add(it)}
        }
        return out.distinct()
    }
    fun parse(doc:Document,source:String):AVAnalysis? {
        val title=doc.title().take(150).ifBlank{"Page images"}
        val items=linkedMapOf<String,AVMedia>()
        var truncated=false
        val base=doc.baseUri().takeIf{AVEngine.valid(it)}?:source
        fun add(raw:String,label:String) {
            val url=resolve(base,raw)?:return
            if(URI(url).path.orEmpty().substringAfterLast('.').lowercase() in setOf("svg","svgz","ico","tif","tiff"))return
            if(url in items)return
            if(items.size>=LIMIT){truncated=true;return}
            val path=URI(url).path.orEmpty()
            val name=label.trim().take(100).ifBlank{path.substringAfterLast('/').take(100).ifBlank{"Image "+(items.size+1)}}
            items[url]=AVMedia(name,url,"Image",false,format="page-image",referrer=source)
        }
        for(img in doc.select("img")) {
            if(items.size>=LIMIT){truncated=true;break}
            if(img.attr("width").toIntOrNull()==1 && img.attr("height").toIntOrNull()==1)continue
            val direct=variants(base,img)
            val picture=img.parent()?.takeIf{it.tagName()=="picture"}
            val pictureChoices=picture?.select("source")?.flatMap{variants(base,it)}.orEmpty()
            // Prefer explicit responsive sources to a plain fallback placeholder.
            val choices=if(img.hasAttr("srcset") || img.hasAttr("data-srcset") || img.hasAttr("data-src") || img.hasAttr("data-original"))direct+pictureChoices else pictureChoices+direct
            choices.firstOrNull()?.let{add(it,img.attr("alt"))}
        }
        for(el in doc.select("meta[property=og:image],meta[property=og:image:secure_url],meta[name=twitter:image],video[poster]")) {
            add(if(el.tagName()=="video")el.attr("poster") else el.attr("content"),"")
        }
        for(script in doc.select("script[type=application/ld+json]").take(20)) {
            if(script.data().length>256000)continue
            val json=runCatching{org.json.JSONObject(script.data())}.getOrNull()?:continue
            val obj=json.optJSONObject("mainEntity")?:json
            if(obj.optString("@type")=="ImageObject" && obj.optBoolean("isAccessibleForFree",true)) {
                val page=obj.optString("url")
                if(page.isBlank() || resolve(base,page)==source.substringBefore('#'))
                    add(obj.optString("contentUrl"),obj.optString("caption"))
            }
        }
        // Explicit links to image files (e.g. galleries linking the original asset).
        for(el in doc.select("a[href]")) {
            val url=resolve(base,el.attr("href"))?:continue
            if(URI(url).path.orEmpty().substringAfterLast('.').lowercase() in extensions)add(url,el.attr("title"))
            if(items.size>=LIMIT){truncated=true;break}
        }
        if(items.isEmpty())return null
        return AVAnalysis(title,items.values.toList(),if(truncated)"Image discovery limit reached. Only the first 200 unique images are listed." else "",emptyList(),source,"AV Engine")
    }
    fun inspect(source:String):AVAnalysis {
        val session=AVPublicSession.create()
        val (url,doc)=session.page(source,System.nanoTime())
        if(AVPublicAccess.facebookAliasLogin(doc,url))throw AVSourceUnavailable()
        return parse(doc,url)?.copy(source=source)?:error("No public page images were found.")
    }
}

