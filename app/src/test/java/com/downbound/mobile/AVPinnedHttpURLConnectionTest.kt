package com.downbound.mobile

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.URL

class AVPinnedHttpURLConnectionTest {
    @Test fun preservesHeadersAndDoesNotFollowRedirects() {
        var calls = 0
        val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .addInterceptor { chain ->
                calls++
                val r = chain.request()
                assertEquals("bytes=0-31", r.header("Range"))
                Response.Builder().request(r).protocol(Protocol.HTTP_1_1)
                    .code(302).message("Found").header("Location", "https://example.org/media")
                    .body("".toResponseBody()).build()
            }.build()
        val c = AVPinnedHttpURLConnection(URL("https://example.org/start"), client)
        c.setRequestProperty("Range", "bytes=0-31")
        try {
            assertEquals(302, c.responseCode)
            assertEquals("https://example.org/media", c.getHeaderField("Location"))
            assertEquals(1, calls)
        } finally { c.disconnect() }
    }

    @Test fun closedConnectionCannotStartAnotherRequest() {
        val client = OkHttpClient.Builder().addInterceptor {
            fail("A closed connection must not execute a request")
            throw IOException("Unexpected request")
        }.build()
        val c = AVPinnedHttpURLConnection(URL("https://example.org/media"), client)
        c.disconnect()
        try {
            c.responseCode
            fail("Expected a closed connection to fail")
        } catch (_: IOException) {}
    }
}