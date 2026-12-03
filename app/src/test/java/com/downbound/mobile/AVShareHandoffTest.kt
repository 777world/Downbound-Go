package com.downbound.mobile
import org.junit.Assert.*
import org.junit.Test
class AVShareHandoffTest {
    private val alias="https://www.instagram.com/share/reel/Token_123/"
    private val reel="https://www.instagram.com/reel/AbC/"
    private fun native(source:String,canonical:String)=AVAnalysis("Example",emptyList(),"",emptyList(),source,"AV Engine",canonicalSource=canonical)
    @Test fun preservesVerifiedAliasDestination() {
        assertEquals(reel,AVShareHandoff.extractorInput(alias,native(alias,reel)))
    }
    @Test fun rejectsUnrelatedPostAndProvider() {
        assertEquals(reel,AVShareHandoff.extractorInput(reel,native(reel,"https://www.instagram.com/reel/Other/")))
        assertEquals(alias,AVShareHandoff.extractorInput(alias,native(alias,"https://www.facebook.com/reel/123/")))
    }
    @Test fun neverReusesAnotherShareResult() {
        assertEquals(alias,AVShareHandoff.extractorInput(alias,native("https://www.instagram.com/share/reel/Different/",reel)))
        assertEquals(alias,AVShareHandoff.extractorInput(alias,null))
    }
    @Test fun preservesFacebookPublicPermalink() {
        val a="https://www.facebook.com/share/r/AbC/"
        val c="https://www.facebook.com/reel/123456789/"
        assertEquals(c,AVShareHandoff.extractorInput(a,native(a,c)))
    }
}
