package com.downbound.mobile

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class AVFacebookGroupProviderTest {
    private val source="https://www.facebook.com/groups/123/permalink/456/"
    private fun story(post:String="456",group:String="123",video:String="789",extra:String=""):String =
        """{"__typename":"Story","post_id":"$post","permalink_url":"https://www.facebook.com/groups/$group/posts/$post/","seo_title":"Example group video","attachments":[{"styles":{"attachment":{"media":{"__typename":"Video","id":"$video","videoId":"$video","playable_duration_in_ms":23714,"videoDeliveryLegacyFields":{"id":"$video","browser_native_sd_url":"https://s.fbcdn.net/$video.mp4"}$extra}}}}]}"""
    private fun page(vararg nodes:String)=Jsoup.parse("<script type=\"application/json\">["+nodes.joinToString(",")+"]</script>")
    @Test fun followsExplicitAttachmentRatherThanPostId() {
        val result=AVFacebookGroupProvider.parse(page(story(post="999",video="111"),story(),story()),source)!!
        assertEquals(source,result.source)
        assertEquals("https://s.fbcdn.net/789.mp4",result.items.single().url)
        assertEquals(23714L,result.items.single().durationMs)
        assertEquals("Example group video",result.title)
    }
    @Test fun rejectsWrongGroupAndAmbiguousAttachments() {
        assertNull(AVFacebookGroupProvider.parse(page(story(group="999")),source))
        assertNull(AVFacebookGroupProvider.parse(page(story(),story(video="999")),source))
    }
    @Test(expected=AVSourceUnavailable::class) fun restrictionWinsOverPlayableDuplicate() {
        AVFacebookGroupProvider.parse(page(story(),story(extra=",\"is_private\":true")),source)
    }
}
