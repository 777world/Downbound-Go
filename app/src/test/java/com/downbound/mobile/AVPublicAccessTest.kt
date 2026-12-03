package com.downbound.mobile
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
class AVPublicAccessTest {
    @Test fun recognizesRealLoginRoutes() {
        assertTrue(AVPublicAccess.isLoginDestination("https://www.instagram.com/accounts/login/?next=%2Fp%2Fabc"))
        assertTrue(AVPublicAccess.isLoginDestination("https://m.facebook.com/login/"))
        assertFalse(AVPublicAccess.isLoginDestination("https://www.instagram.com/p/login/"))
        assertFalse(AVPublicAccess.isLoginDestination("https://facebook.com.evil.example/login/"))
    }
    @Test fun resolvesExplicitCanonicalAlias() {
        val alias="https://www.facebook.com/share/r/abc/"
        val target="https://www.facebook.com/reel/123/"
        val doc=Jsoup.parse("""<link rel="canonical" href="$target">""",alias)
        assertEquals(target,AVPublicAccess.canonicalFacebookAlias(doc,alias))
        assertNull(AVPublicAccess.canonicalFacebookAlias(doc,"https://www.facebook.com/reel/999/"))
    }
    @Test fun rejectsConflictingAliasIdentity() {
        val alias="https://www.facebook.com/share/r/abc/"
        val doc=Jsoup.parse("""<link rel="canonical" href="https://www.facebook.com/reel/123/"><meta property="og:url" content="https://www.facebook.com/reel/999/">""",alias)
        assertNull(AVPublicAccess.canonicalFacebookAlias(doc,alias))
    }
    @Test fun detectsActualLoginFormButNotLoginWord() {
        val alias="https://www.facebook.com/share/r/abc/"
        assertTrue(AVPublicAccess.facebookAliasLogin(Jsoup.parse("""<form id="login_form"><input type="password"></form>""",alias),alias))
        assertFalse(AVPublicAccess.facebookAliasLogin(Jsoup.parse("<p>login</p>",alias),alias))
    }
}