package com.downbound.mobile

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import java.io.File
import java.nio.ByteBuffer

/** Remux complete local H.264/AAC tracks without transcoding, retaining a shared time origin. */
internal object GoNativeMux {
    private const val MAX_SAMPLE=16*1024*1024
    fun merge(video:File,audio:File,output:File,quality:Int,durationMs:Long,stopped:()->Boolean):File {
        if(Build.VERSION.SDK_INT<28) throw IllegalStateException("Native separate tracks require Android 9 or newer.")
        check(video.isFile && audio.isFile && video!=audio && !output.exists()){"Invalid mux input."}
        check(video.length()<=output.parentFile!!.usableSpace-audio.length()){"Not enough free storage."}
        val v=MediaExtractor()
        var a:MediaExtractor?=null
        var writer:MediaMuxer?=null
        var done=false
        try {
            val sound=MediaExtractor().also{a=it}
            v.setDataSource(video.absolutePath)
            sound.setDataSource(audio.absolutePath)
            fun select(ex:MediaExtractor,mime:String):MediaFormat {
                check(ex.trackCount==1){"Unexpected media track count."}
                val f=ex.getTrackFormat(0)
                check(f.getString(MediaFormat.KEY_MIME)==mime){"Unexpected media type."}
                val duration=if(f.containsKey(MediaFormat.KEY_DURATION))f.getLong(MediaFormat.KEY_DURATION)/1000 else 0L
                check(duration>0 && GoMediaIntegrity.durationMatches(durationMs,duration)){"Downloaded duration differs from source"}
                ex.selectTrack(0)
                check(ex.sampleTrackIndex==0){"Empty media track."}
                return f
            }
            val vf=select(v,"video/avc")
            val af=select(sound,"audio/mp4a-latm")
            check(vf.getInteger(MediaFormat.KEY_HEIGHT)==quality){"Downloaded resolution differs from selection"}
            check(GoMediaIntegrity.audioTimelineMatches(vf.getLong(MediaFormat.KEY_DURATION)/1000,
                af.getLong(MediaFormat.KEY_DURATION)/1000)){"Downloaded audio duration differs from source"}
            val origin=minOf(0L,v.sampleTime,sound.sampleTime)
            val mux=MediaMuxer(output.absolutePath,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also{writer=it}
            val vi=mux.addTrack(vf)
            val ai=mux.addTrack(af)
            mux.start()
            var buffer=ByteBuffer.allocateDirect(256*1024)
            val info=MediaCodec.BufferInfo()
            var vc=0L
            var ac=0L
            while(v.sampleTrackIndex>=0 || sound.sampleTrackIndex>=0){
                if(stopped() || Thread.currentThread().isInterrupted)throw InterruptedException("Mux cancelled.")
                val isVideo=sound.sampleTrackIndex<0 || v.sampleTrackIndex>=0 && v.sampleTime<=sound.sampleTime
                val ex=if(isVideo)v else sound
                val size=ex.sampleSize
                check(size in 1L..MAX_SAMPLE.toLong()){"Invalid or oversized media sample."}
                if(ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED!=0)throw AVSourceUnavailable()
                check(ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME==0){"Incomplete media sample."}
                if(size>buffer.capacity())buffer=ByteBuffer.allocateDirect(size.toInt())
                buffer.clear()
                val read=ex.readSampleData(buffer,0)
                check(read==size.toInt()){"Incomplete media sample."}
                val pts=ex.sampleTime-origin
                check(pts>=0){"Invalid media timestamp."}
                val flags=if(ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC!=0)MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                info.set(0,read,pts,flags)
                mux.writeSampleData(if(isVideo)vi else ai,buffer,info)
                if(isVideo)vc++ else ac++
                ex.advance()
            }
            check(vc>0 && ac>0 && !stopped()){"Empty or cancelled mux."}
            mux.stop()
            mux.release()
            writer=null
            GoMediaIntegrity.verify(output,false,quality,durationMs,true)
            done=true
            return output
        } finally {
            runCatching{writer?.release()}.onFailure{android.util.Log.w("AVTransfer","Mux cleanup failed")}
            a?.release()
            v.release()
            if(!done && output.exists() && !output.delete())android.util.Log.w("AVTransfer","Incomplete mux cleanup failed")
        }
    }
}
