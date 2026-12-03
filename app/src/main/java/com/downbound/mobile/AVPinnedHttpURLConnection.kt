package com.downbound.mobile

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.ProtocolException
import java.net.URL
import java.util.concurrent.TimeUnit

/** HttpURLConnection-compatible streaming adapter backed by a DNS-pinned OkHttp client. */
internal class AVPinnedHttpURLConnection(
    url: URL,
    private val client: OkHttpClient
) : HttpURLConnection(url) {
    private val requestHeaders = linkedMapOf<String, MutableList<String>>()
    private var httpMethod = "GET"
    private var connectTimeoutMillis = 0
    private var readTimeoutMillis = 0
    @Volatile private var response: Response? = null
    @Volatile private var activeCall: okhttp3.Call? = null
    @Volatile private var closed = false

    @Synchronized
    @Throws(IOException::class)
    override fun connect() {
        if (closed) throw IOException("Connection closed.")
        if (response != null) return
        val request = Request.Builder().url(url.toString()).method(httpMethod, null)
        requestHeaders.forEach { (name, values) -> values.forEach { request.addHeader(name, it) } }

        val configured = client.newBuilder()
        if (connectTimeoutMillis > 0) configured.connectTimeout(connectTimeoutMillis.toLong(), TimeUnit.MILLISECONDS)
        if (readTimeoutMillis > 0) configured.readTimeout(readTimeoutMillis.toLong(), TimeUnit.MILLISECONDS)

        val call = configured.build().newCall(request.build())
        activeCall = call
        if (closed) {
            call.cancel()
            throw IOException("Connection closed.")
        }
        val received = call.execute()
        if (closed) {
            received.close()
            throw IOException("Connection closed.")
        }
        response = received
        connected = true
    }

    override fun disconnect() {
        closed = true
        activeCall?.cancel()
        synchronized(this) {
            response?.close()
            response = null
            activeCall = null
            connected = false
        }
    }

    override fun usingProxy(): Boolean = false

    private fun currentResponse(): Response {
        connect()
        return response ?: throw IOException("Connection closed.")
    }

    @Throws(IOException::class)
    override fun getResponseCode(): Int = currentResponse().code

    @Throws(IOException::class)
    override fun getResponseMessage(): String = currentResponse().message

    @Throws(IOException::class)
    override fun getInputStream(): InputStream {
        val current = currentResponse()
        if (current.code >= 400) throw IOException("HTTP " + current.code)
        return current.body?.byteStream() ?: ByteArrayInputStream(ByteArray(0))
    }

    override fun getErrorStream(): InputStream? {
        val current = currentResponse()
        return if (current.code >= 400) current.body?.byteStream() else null
    }

    override fun getHeaderField(name: String?): String? =
        if (name == null) null else currentResponse().header(name)

    override fun getHeaderFields(): Map<String, List<String>> = currentResponse().headers.toMultimap()

    override fun getHeaderFieldKey(n: Int): String? {
        if (n < 0) return null
        val headers = currentResponse().headers
        return if (n < headers.size) headers.name(n) else null
    }

    override fun getHeaderField(n: Int): String? {
        if (n < 0) return null
        val headers = currentResponse().headers
        return if (n < headers.size) headers.value(n) else null
    }

    override fun getContentType(): String? = getHeaderField("Content-Type")
    override fun getContentEncoding(): String? = getHeaderField("Content-Encoding")
    override fun getContentLengthLong(): Long = getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
    override fun getContentLength(): Int {
        val length = contentLengthLong
        return if (length in 0..Int.MAX_VALUE.toLong()) length.toInt() else -1
    }

    override fun setRequestProperty(key: String, value: String) {
        check(!connected) { "Already connected." }
        val old = requestHeaders.keys.firstOrNull { it.equals(key, true) }
        if (old != null) requestHeaders.remove(old)
        requestHeaders[key] = mutableListOf(value)
    }

    override fun addRequestProperty(key: String, value: String) {
        check(!connected) { "Already connected." }
        val actual = requestHeaders.keys.firstOrNull { it.equals(key, true) } ?: key
        requestHeaders.getOrPut(actual) { mutableListOf() }.add(value)
    }

    override fun getRequestProperty(key: String?): String? {
        if (key == null) return null
        return requestHeaders.entries.firstOrNull { it.key.equals(key, true) }?.value?.lastOrNull()
    }

    override fun getRequestProperties(): Map<String, List<String>> {
        check(!connected) { "Already connected." }
        return requestHeaders.mapValues { it.value.toList() }
    }

    override fun setRequestMethod(method: String) {
        check(!connected) { "Already connected." }
        if (method != "GET" && method != "HEAD") throw ProtocolException("Only GET and HEAD are supported.")
        this.httpMethod = method
    }

    override fun getRequestMethod(): String = httpMethod

    override fun setConnectTimeout(timeout: Int) {
        require(timeout >= 0) { "timeout cannot be negative" }
        connectTimeoutMillis = timeout
    }

    override fun getConnectTimeout(): Int = connectTimeoutMillis

    override fun setReadTimeout(timeout: Int) {
        require(timeout >= 0) { "timeout cannot be negative" }
        readTimeoutMillis = timeout
    }

    override fun getReadTimeout(): Int = readTimeoutMillis

    override fun setInstanceFollowRedirects(followRedirects: Boolean) {
        check(!connected) { "Already connected." }
        require(!followRedirects) { "Automatic redirects are disabled; validate each redirect target." }
    }

    override fun getInstanceFollowRedirects(): Boolean = false
    override fun setUseCaches(useCaches: Boolean) { super.setUseCaches(false) }
    override fun getUseCaches(): Boolean = false
}