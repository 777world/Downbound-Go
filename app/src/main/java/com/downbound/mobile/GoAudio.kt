package com.downbound.mobile

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

internal object GoAudio {
    fun extract(input:File,stopped:()->Boolean):File {
        val output=File(input.parentFile,input.nameWithoutExtension+"-audio.m4a")
        val extractor=MediaExtractor()
        var muxer:MediaMuxer?=null
        var done=false
        try {
            extractor.setDataSource(input.absolutePath)
            val track=(0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)=="audio/mp4a-latm"
            } ?: error("No supported AAC audio track found.")
            val format=extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            val writer=MediaMuxer(output.absolutePath,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer=writer
            val outTrack=writer.addTrack(format)
            writer.start()
            val buffer=ByteBuffer.allocateDirect(2*1024*1024)
            val info=MediaCodec.BufferInfo()
            var start=-1L
            var samples=0
            while(!stopped()){
                buffer.clear()
                val size=extractor.readSampleData(buffer,0)
                if(size<0)break
                val timestamp=extractor.sampleTime
                if(start<0)start=timestamp
                check(extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED==0){"Protected media is unsupported."}
                info.set(0,size,(timestamp-start).coerceAtLeast(0),if(extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC!=0)MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                writer.writeSampleData(outTrack,buffer,info)
                samples++;extractor.advance()
            }
            check(!stopped() && samples>0){"Audio extraction cancelled or empty."}
            writer.stop();done=true
            return output
        } finally {
            runCatching{muxer?.release()};extractor.release()
            if(!done)output.delete()
        }
    }
}
