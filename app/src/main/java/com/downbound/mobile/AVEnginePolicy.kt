package com.downbound.mobile

/** Social media defaults to native-only. YouTube uses AUTO for yt-dlp extraction plus eligible native transfers. */
internal object AVEnginePolicy {
    val defaultMode=EngineMode.NATIVE
    private val nativeSocial = setOf("Facebook","Instagram","TikTok","X")
    fun isNativeSocial(provider:String?) = provider in nativeSocial
    fun effective(requested:EngineMode,provider:String?):EngineMode =
        if(provider=="YouTube" && requested==EngineMode.NATIVE) EngineMode.AUTO else requested
    fun alternate(requested:EngineMode,provider:String?,active:String,message:String):EngineMode? =
        if(provider=="YouTube") null else AVFailure.alternate(requested,active,message)
    fun mayFallback(error:Throwable):Boolean =
        AVFailure.httpStatus(error) !in setOf(401,403,404,410,429,451) && !AVFailure.explicitAccessRequired(error) &&
        generateSequence(error){it.cause?.takeIf{next->next!==it}}.take(8).none {
            it is AVSourceUnavailable || it is InterruptedException ||
                it is java.util.concurrent.CancellationException || it is com.yausername.youtubedl_android.YoutubeDL.CanceledException || it is AVUnsafeUrl ||
                (it is AVPublicHttpException && it.status in setOf(401,403,404,410,429,451))
        }
}