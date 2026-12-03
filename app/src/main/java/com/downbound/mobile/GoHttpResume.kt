package com.downbound.mobile

import org.json.JSONObject
import java.io.File
import java.io.IOException

internal data class GoResumeValidator(val header: String, val value: String)
internal data class GoContentRange(val start: Long, val end: Long, val total: Long?)
internal data class GoHttpResumeState(
    val validator: GoResumeValidator,
    val total: Long,
    val mime: String,
    val fileName: String,
    val resourceKey: String
)

internal enum class GoHttpResponseMode { FULL, APPEND, RESTART }

/** Byte-range resume is allowed only when the saved entity validator and exact range agree. */
internal object GoHttpResume {
    const val PART_NAME = ".native.part"
    const val META_NAME = ".native.resume.json"

    fun validator(etag: String?, lastModified: String?): GoResumeValidator? {
        // Last-Modified alone is not proof of a strong validator (RFC 9110).
        val tag = etag?.trim()?.takeIf {
            it.length in 2..256 && it.first() == '"' && it.last() == '"' &&
                it.substring(1, it.length - 1).all { c ->
                    c.code == 0x21 || c.code in 0x23..0x7e || c.code in 0x80..0xff
                }
        }
        return tag?.let { GoResumeValidator("ETag", it) }
    }

    // Hash the exact effective URL instead of persisting signed query parameters.
    fun resourceKey(url: String): String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(url.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }

    private fun validKey(key: String) = key.length == 64 && key.all { it in '0'..'9' || it in 'a'..'f' }
    private fun validValidator(v: GoResumeValidator) = v.header == "ETag" && validator(v.value, null) == v
    fun matchesResource(state: GoHttpResumeState, url: String) = state.resourceKey == resourceKey(url)
    fun matchesMime(expected: String?, actual: String) = expected == null || expected == actual ||
        expected == "image/*" && actual in setOf("image/jpeg","image/png","image/webp","image/gif","image/avif","image/heif","image/heic","image/bmp")

    fun parseContentRange(value: String?): GoContentRange? {
        val match = value?.trim()?.let {
            Regex("""(?i)^bytes\s+(\d+)-(\d+)/(\d+|\*)$""").matchEntire(it)
        } ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val total = if (match.groupValues[3] == "*") null else match.groupValues[3].toLongOrNull() ?: return null
        if (start < 0 || end < start || total != null && (total <= end || total <= 0)) return null
        return GoContentRange(start, end, total)
    }

    fun responseMode(
        offset: Long,
        expectedTotal: Long,
        expectedValidator: GoResumeValidator?,
        status: Int,
        contentRange: String?,
        responseEtag: String?,
        responseLastModified: String?,
        contentEncoding: String?,
        contentLength: Long
    ): GoHttpResponseMode {
        val identity = contentEncoding.isNullOrBlank() || contentEncoding.equals("identity", true)
        if (!identity) return GoHttpResponseMode.RESTART
        if (status == 200) return GoHttpResponseMode.FULL
        if (offset <= 0 || expectedValidator == null || !validValidator(expectedValidator) || status != 206) return GoHttpResponseMode.RESTART
        val range = parseContentRange(contentRange) ?: return GoHttpResponseMode.RESTART
        val returned = when (expectedValidator.header) {
            "ETag" -> validator(responseEtag, null)
            "Last-Modified" -> validator(null, responseLastModified)
            else -> null
        } ?: return GoHttpResponseMode.RESTART
        if (range.start != offset || range.end < range.start || range.total == null ||
            range.total != expectedTotal || returned != expectedValidator || range.end != range.total - 1) {
            return GoHttpResponseMode.RESTART
        }
        if (contentLength >= 0 && contentLength != range.end - range.start + 1) {
            return GoHttpResponseMode.RESTART
        }
        return GoHttpResponseMode.APPEND
    }

    fun peek(stage: File, expectedMime: String?): Pair<File, GoHttpResumeState>? {
        val part = File(stage, PART_NAME)
        val meta = File(stage, META_NAME)
        val state = runCatching {
            require(meta.isFile && meta.length() in 1L..8192L)
            val obj = JSONObject(meta.readText(Charsets.UTF_8))
            val validator = GoResumeValidator(obj.getString("validatorHeader"), obj.getString("validator"))
            val total = obj.getLong("total")
            val mime = obj.getString("mime")
            val name = obj.getString("fileName")
            GoHttpResumeState(validator, total, mime, name, obj.getString("resourceKey"))
        }.getOrNull()
        val valid = state != null && part.isFile && part.length() in 1 until state.total &&
            state.total > 0 && validValidator(state.validator) && validKey(state.resourceKey) &&
            matchesMime(expectedMime, state.mime) && validFileName(state.fileName)
        return if(valid) part to requireNotNull(state) else null
    }

    fun read(stage: File, expectedMime: String?): Pair<File, GoHttpResumeState>? =
        peek(stage,expectedMime) ?: run { discard(stage); null }

    @Throws(IOException::class)
    fun write(stage: File, state: GoHttpResumeState) {
        require(state.total > 0 && validValidator(state.validator) && validKey(state.resourceKey) && validFileName(state.fileName))
        val target = File(stage, META_NAME)
        val temp = File(stage, "$META_NAME.tmp")
        try {
            java.io.FileOutputStream(temp).use { file ->
                val bytes = JSONObject()
                    .put("validatorHeader", state.validator.header)
                    .put("validator", state.validator.value)
                    .put("total", state.total)
                    .put("mime", state.mime)
                    .put("fileName", state.fileName)
                    .put("resourceKey", state.resourceKey)
                    .toString().toByteArray(Charsets.UTF_8)
                file.write(bytes)
                file.flush()
                file.fd.sync()
            }
            if (target.exists() && !target.delete()) throw IOException("Could not replace resume metadata")
            if (!temp.renameTo(target)) throw IOException("Could not save resume metadata")
        } finally {
            temp.delete()
        }
    }

    fun discard(stage: File) {
        File(stage, PART_NAME).delete()
        File(stage, META_NAME).delete()
        File(stage, "$META_NAME.tmp").delete()
    }

    fun partBytes(stage: File): Long = File(stage, PART_NAME).takeIf { it.isFile }?.length() ?: 0L

    private fun validFileName(value: String) =
        value.isNotBlank() && value.length <= 240 && !value.startsWith(".") && File(value).name == value &&
            value.none { it.isISOControl() || it == '/' || it == '\\' }

    private fun safeHeader(value: String) = value.none { it == '\r' || it == '\n' }
}
