package com.downbound.mobile

/** Stable user-facing errors; never display raw extractor output or signed media URLs. */
internal object AVFailure {
    private fun causeText(error:Throwable):String=generateSequence(error){it.cause?.takeIf{c->c!==it}}.take(5)
        .joinToString(" "){it.message.orEmpty()}.lowercase()
    /** Match explicit access requirements, not advice to check whether a link is public. */
    internal fun explicitAccessRequired(error:Throwable):Boolean {
        val msg=causeText(error).replace(Regex("""https?://[^\s<>"']+"""),"[url]")
        return listOf("account authentication is required","authentication required","authentication is required",
            "login required","log in is required","must log in","requires authentication","requires login",
            "only works when logged-in","sign in to confirm","private video").any{it in msg}
    }
    internal fun httpStatus(error:Throwable):Int? {
        val causes=generateSequence(error){it.cause?.takeIf{c->c!==it}}.take(8).toList()
        causes.filterIsInstance<AVPublicHttpException>().firstOrNull()?.let{return it.status}
        // URL query values, video IDs, and filenames are not HTTP statuses.
        val msg=causeText(error).replace(Regex("""https?://[^\s<>"']+"""),"[url]")
        return Regex("""\bhttp(?:\s+(?:error|status(?:\s+code)?))?\s*[:=]?\s+([1-5]\d{2})\b""").find(msg)?.groupValues?.get(1)?.toIntOrNull()
    }
    fun diagnostic(error:Throwable):String {
        val msg=causeText(error)
        httpStatus(error)?.let{return "http-"+it}
        return when {
            "cannot link executable" in msg || "couldn't map" in msg || "library" in msg && "not found" in msg -> "native-linker"
            "permission denied" in msg || "exec format error" in msg || "cannot run program" in msg -> "native-execution"
            "failed to initialize" in msg || "extractor runtime" in msg -> "runtime-init"
            "javascript runtime" in msg || "challenge solving failed" in msg || "challenge solver" in msg -> "youtube-js"
            explicitAccessRequired(error) || "sign in" in msg || "not a bot" in msg -> "access-required"
            generateSequence(error){it.cause?.takeIf{c->c!==it}}.take(8).any {
                it is java.net.SocketTimeoutException || it is java.net.UnknownHostException ||
                it is java.net.ConnectException || it is java.net.NoRouteToHostException || it is javax.net.ssl.SSLException
            } || "timed out" in msg || "timeout" in msg || "temporary failure in name resolution" in msg || "connection reset" in msg -> "network-transient"
            "requested format is not available" in msg -> "format-unavailable"
            "video unavailable" in msg || "video has been removed" in msg -> "video-unavailable"
            else -> error.javaClass.simpleName
        }
    }
    fun message(error:Throwable):String {
        val msg=causeText(error)
        val status=httpStatus(error)
        return when {
            error is AVMetadataLimit -> "The public metadata exceeds safe processing limits."
            error is GoFolderFailure -> "Selected download folder is unavailable. Choose it again in Settings."
            error is GoRuntimeFailure -> error.message.orEmpty()
            error is AVUnsafeUrl || "unsafe or non-public https" in msg -> "This is not a supported public HTTPS destination."
            "not enough free storage" in msg || "no space left" in msg -> "Not enough free storage on your device."
            diagnostic(error)=="native-linker" -> "The bundled native runtime could not load on this device."
            diagnostic(error)=="youtube-js" -> "YouTube JavaScript runtime or challenge processing failed."
            diagnostic(error)=="runtime-init" -> "The extractor runtime could not initialize."
            diagnostic(error)=="format-unavailable" -> "The requested media format is unavailable."
            diagnostic(error)=="video-unavailable" -> "This video is unavailable."
            error is LinkageError || "extractor integrity" in msg || "extractor installation" in msg || "cannot run program" in msg || "exec format error" in msg || "permission denied" in msg -> "The selected engine could not start on this device."
            "unsupported url" in msg -> "This link is not supported by the selected engine."
            error is AVSourceUnavailable || explicitAccessRequired(error) || "requires access" in msg || "sign in" in msg || "not a bot" in msg -> "This source requires access that Downbound does not have."
            error is java.net.ConnectException || error is java.net.UnknownHostException || error is java.net.NoRouteToHostException -> "Could not connect to the source server."
            status==null && (error is java.net.SocketTimeoutException || "timeout" in msg || "timed out" in msg) -> "The source did not respond in time."
            status==429 -> "The platform is limiting requests. Try later."
            status in setOf(404,410) -> "The source could not be found."
            status in setOf(401,451) -> "This source requires access that Downbound does not have."
            status in 500..599 -> "The source server returned an error."
            status==403 -> "The source refused the media request."
            "could not be accessed for direct transfer" in msg || "published media could not be validated" in msg -> "The published media did not pass validation."
            "unsupported hls" in msg || "separate hls audio" in msg || "only mpeg-ts" in msg || "nested hls master" in msg -> "This stream format is not supported by the native engine."
            "invalid hls" in msg || "incomplete hls" in msg || "incomplete mpeg-ts" in msg || "invalid mpeg-ts" in msg -> "The source returned incomplete or invalid media."
            "no public page images" in msg -> "No public page images were found."
            "image exceeds size limit" in msg -> "Image exceeds size limit."
            "no explicit" in msg || "no video found" in msg || "cannot parse data" in msg -> "The public page did not expose downloadable media."
            "requires yt-dlp" in msg -> "This platform requires yt-dlp."
            "session expired" in msg -> "Media session expired. Reopen the original link."
            "incomplete transfer" in msg || "empty file" in msg || "unexpected media type" in msg ||
                "missing or unexpected media track" in msg || "missing audio track" in msg || "media track has no readable samples" in msg ||
                "downloaded duration differs" in msg || "downloaded audio duration differs" in msg || "downloaded resolution differs" in msg -> "The source returned incomplete or invalid media."
            "publication" in msg || "destination" in msg || "published file size" in msg -> "The download could not be saved to your device."
            else -> "No downloadable media was found by this engine."
        }
    }
    fun alternate(mode:EngineMode,activeEngine:String,message:String):EngineMode? {
        if(message in setOf("This source requires access that Downbound does not have.","The platform is limiting requests. Try later.","The source could not be found.","The source refused the media request.","This is not a supported public HTTPS destination.")) return null
        if(message=="This platform requires yt-dlp.") return if(mode==EngineMode.YTDLP) null else EngineMode.YTDLP
        // Automatic has already tried both; don't present a retry of the same final engine.
        if(mode==EngineMode.AUTO) return null
        return if(activeEngine=="yt-dlp" || mode==EngineMode.YTDLP) EngineMode.NATIVE else EngineMode.YTDLP
    }
}
