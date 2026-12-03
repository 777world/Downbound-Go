package com.downbound.mobile

import org.jsoup.Jsoup
import org.junit.Test
import org.junit.Assert.*

class AVPageImagesTest {
    private val page="https://example.org/gallery/"
    @Test fun resolvesLazyResponsiveAndOriginalImages() {
        val d=Jsoup.parse("""<title>Gallery</title><img src="/placeholder.png" data-srcset="/small.jpg 320w, /large.jpg 1280w" alt="Landscape"><img src="/large.jpg"><img data-src="//cdn.example.org/photo.webp"><a href="/original.png"><img src="/thumb.png"></a>""",page)
        val r=AVPageImages.parse(d,page)!!
        assertEquals(listOf("https://example.org/large.jpg","https://cdn.example.org/photo.webp","https://example.org/thumb.png","https://example.org/original.png"),r.items.map{it.url})
        assertEquals("Landscape",r.items.first().title)
        assertTrue(r.items.all{it.kind=="Image" && it.format=="page-image" && it.sessionId==null})
    }
    @Test fun rejectsNonHttpsAndDeduplicatesFragments() {
        val d=Jsoup.parse("""<img src="data:image/png;base64,abc"><img src="http://example.org/a.jpg"><img src="/a.png#one"><img src="/a.png#two"><img src="https://u@example.org/a.jpg"><img src="/pixel.gif" width="1" height="1"><img src="/icon.svg">""",page)
        assertEquals(listOf("https://example.org/a.png"),AVPageImages.parse(d,page)!!.items.map{it.url})
    }
    @Test fun directProbeRespectsActualType() {
        assertNull(AVWebsite.mediaForType("https://example.org/file.mp4","https://example.org/file.mp4","text/html",null))
        assertEquals("webm",AVWebsite.mediaForType(page,page,"video/webm",null)!!.format)
        assertEquals("Image",AVWebsite.mediaForType(page,page,"image/png",null)!!.kind)
        assertEquals("File",AVWebsite.mediaForType(page,page,"application/pdf",null)!!.kind)
    }
    @Test fun usesPictureDensityAndExplicitImageObject() {
        val d=Jsoup.parse("""<picture><source srcset="/a.jpg 1x, /b.jpg 2x"><img src="/placeholder.png"></picture><script type="application/ld+json">{"@type":"ImageObject","contentUrl":"/hero.png"}</script>""",page)
        assertEquals(listOf("https://example.org/b.jpg","https://example.org/hero.png"),AVPageImages.parse(d,page)!!.items.map{it.url})
    }
    @Test fun boundIsExplicit() {
        val d=Jsoup.parse((0..250).joinToString(""){"<img src='/image-$it.png'>"},page)
        val r=AVPageImages.parse(d,page)!!
        assertEquals(200,r.items.size)
        assertTrue(r.description.contains("limit"))
    }
    @Test fun videoAndImageDiscoveryStayIndependent() {
        val d=Jsoup.parse("""<img src="/image.png"><video data-src="/movie.mp4"></video>""",page)
        assertEquals("Video",AVWebsite.parse(d,page)!!.items.single().kind)
        assertEquals("Image",AVPageImages.parse(d,page)!!.items.single().kind)
    }
    @Test fun readsExplicitVideoObjectNotEmbedUrl() {
        val d=Jsoup.parse("""<script type="application/ld+json">{"@type":"VideoObject","contentUrl":"https://example.org/movie.mp4","embedUrl":"https://example.org/embed"}</script>""",page)
        assertEquals("https://example.org/movie.mp4",AVWebsite.parse(d,page)!!.items.single().url)
        assertNull(AVWebsite.parse(Jsoup.parse("""<script type="application/ld+json">{"@type":"VideoObject","isAccessibleForFree":false,"contentUrl":"https://example.org/movie.mp4"}</script>""",page),page))
    }
}

