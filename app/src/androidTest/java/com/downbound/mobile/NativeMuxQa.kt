package com.downbound.mobile

import android.content.Context
import java.io.File
import java.util.UUID

/** Isolated synthetic-media test. Does not access download jobs, accounts, or shared files. */
internal object NativeMuxQa {
    fun run(testContext:Context,target:Context):String {
        val dir=File(target.cacheDir,"native-mux-qa-"+UUID.randomUUID())
        check(dir.mkdir()){"Could not create isolated QA staging."}
        try {
            val video=File(dir,"video.mp4")
            val audio=File(dir,"audio.m4a")
            for((name,file) in listOf("video.mp4" to video,"audio.m4a" to audio)) {
                testContext.assets.open("native-mux-qa/"+name).use{input->file.outputStream().use{input.copyTo(it)}}
            }
            val output=File(dir,"merged.mp4")
            val started=System.nanoTime()
            GoNativeMux.merge(video,audio,output,64,2000L){false}
            val elapsed=(System.nanoTime()-started)/1000000
            val bytes=output.length()
            val cancelled=File(dir,"cancelled.mp4")
            try {
                GoNativeMux.merge(video,audio,cancelled,64,2000L){true}
                error("Cancellation ignored.")
            } catch(e:InterruptedException) {
                check(!cancelled.exists()){"Cancelled output retained."}
            }
            val wrong=File(dir,"wrong.mp4")
            var rejected=false
            try { GoNativeMux.merge(video,audio,wrong,128,2000L){false} }
            catch(e:IllegalStateException){rejected=true}
            check(rejected && !wrong.exists()){"Wrong resolution accepted."}
            val hd=File(dir,"video-720.mp4")
            val longAudio=File(dir,"audio-12s.m4a")
            for((name,file) in listOf("video-720.mp4" to hd,"audio-12s.m4a" to longAudio)) {
                testContext.assets.open("native-mux-qa/"+name).use{input->file.outputStream().use{input.copyTo(it)}}
            }
            val hdOut=File(dir,"merged-720.mp4")
            val hdStart=System.nanoTime()
            GoNativeMux.merge(hd,longAudio,hdOut,720,12000L){false}
            val hdMs=(System.nanoTime()-hdStart)/1000000
            return "bytes="+bytes+" mux_ms="+elapsed+" cancellation=PASS wrong_resolution=PASS hd720_12s_bytes="+hdOut.length()+" hd_mux_ms="+hdMs
        } finally {
            check(dir.deleteRecursively()){"Could not clean isolated QA staging."}
        }
    }
}
