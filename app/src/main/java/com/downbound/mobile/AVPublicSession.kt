package com.downbound.mobile

import java.net.CookieManager
import java.net.CookiePolicy
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.UUID
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/** Per-resolution public browsing session. Never imports account credentials or shares cookies across sessions. */
internal class AVPublicSession {
    private val jar=CookieManager(null,CookiePolicy.ACCEPT_ORIGINAL_SERVER)
    val id=UUID.randomUUID().toString()
    companion object {
        const val USER_AGENT="Downbound/0.7"
        private val sessions=object:LinkedHashMap<String,AVPublicSession>(32,0.75f,true) {
            override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,AVPublicSession>?)=size>32
        }
        @Synchronized fun create()=AVPublicSession().also { sessions[it.id]=it }
        @Synchronized fun find(id:String)=sessions[id]
    }
    @Synchronized fun prepare(c:HttpURLConnection,referer:String?=null) {
        c.setRequestProperty("User-Agent",USER_AGENT)
        c.setRequestProperty("Accept-Encoding","identity")
        jar.get(c.url.toURI(),emptyMap()).forEach { (name,values) ->
            if(name.equals("Cookie",true) && values.isNotEmpty()) c.setRequestProperty(name,values.joinToString("; "))
        }
        if(!referer.isNullOrBlank() && AVEngine.valid(referer)) {
            val u=URI(referer)
            c.setRequestProperty("Referer",URI(u.scheme,null,u.host,u.port,u.path,null,null).toString())
        }
    }
    @Synchronized fun receive(c:HttpURLConnection) {
        jar.put(c.url.toURI(),c.headerFields.filterKeys { it!=null })
    }
    fun page(input:String,started:Long,referer:String?=null):Pair<String,Document> {
        var url=input
        repeat(5) {
            if(Thread.currentThread().isInterrupted)throw InterruptedException("Public page cancelled")
            AVNetworkPolicy.requirePublic(url)
            if(AVPublicAccess.isLoginDestination(url)) throw AVSourceUnavailable()
            val remaining=(6500-((System.nanoTime()-started)/1000000)).toInt()
            if(remaining<=0)throw java.net.SocketTimeoutException("Public page request timed out.")
            val c=URL(url).openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects=false;c.connectTimeout=remaining;c.readTimeout=remaining
                prepare(c,referer)
                c.setRequestProperty("Accept-Encoding","gzip")
                if(classifyLink(url)?.provider=="Facebook") c.setRequestProperty("Accept","text/html,application/xhtml+xml")
                val code=c.responseCode
                receive(c)
                if(code in 300..399) {
                    url=URL(URL(url),c.getHeaderField("Location")?:error("Invalid redirect")).toString()
                } else {
                    if(code!=200) throw AVPublicHttpException(code)
                    val max=6*1024*1024
                    val response=c.inputStream
                    val stream=if(c.contentEncoding.equals("gzip",true)) java.util.zip.GZIPInputStream(response) else response
                    val bytes=stream.use { input ->
                        val out=java.io.ByteArrayOutputStream()
                        val buf=ByteArray(32768)
                        while(true) {
                            if(Thread.currentThread().isInterrupted)throw InterruptedException("Public page cancelled")
                            if((System.nanoTime()-started)/1000000>=6500)throw java.net.SocketTimeoutException("Public page request timed out.")
                            val n=input.read(buf);if(n<0)break
                            check(out.size()+n<=max){"Page too large"}
                            out.write(buf,0,n)
                        }
                        out.toByteArray()
                    }
                    val body=bytes.toString(Charsets.UTF_8)
                    val doc=if(c.contentType?.contains("application/json",true)==true) {
                        val parsed=Jsoup.parse("",url)
                        parsed.appendElement("script").attr("type","application/json").appendChild(org.jsoup.nodes.DataNode(body))
                        parsed
                    } else Jsoup.parse(body,url)
                    return url to doc
                }
            } finally { c.disconnect() }
        }
        error("Too many redirects.")
    }
}

internal class AVPublicHttpException(val status: Int): IllegalStateException("Public page HTTP "+status)
