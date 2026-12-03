package com.downbound.mobile

import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import kotlin.math.abs

/** Fast container/stream checks before exposing a finished download. */
internal object GoMediaIntegrity {
    fun durationMatches(expected:Long,actual:Long):Boolean =
        expected<=0 || actual>0 && abs(actual-expected)<=maxOf(3500L,minOf(5000L,expected/100))
    fun audioTimelineMatches(videoMs:Long,audioMs:Long):Boolean =
        videoMs<=0 || audioMs>0 && abs(videoMs-audioMs)<=maxOf(750L,minOf(3500L,videoMs/10))
    fun verify(file:File,audioOnly:Boolean,quality:Int,expectedMs:Long,requireAudio:Boolean) {
        require(file.isFile && file.length()>0){"Empty media file"}
        val ex=MediaExtractor()
        try {
            ex.setDataSource(file.absolutePath)
            val formats=(0 until ex.trackCount).map{ex.getTrackFormat(it)}
            val audio=formats.filter{it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true}
            val video=formats.filter{it.getString(MediaFormat.KEY_MIME)?.startsWith("video/")==true}
            check(if(audioOnly) audio.isNotEmpty() && video.isEmpty() else video.isNotEmpty()){"Missing or unexpected media track"}
            if(!audioOnly && requireAudio)check(audio.isNotEmpty()){"Missing audio track"}
            if(!audioOnly && quality>0) check(video.any{it.containsKey(MediaFormat.KEY_HEIGHT) && it.getInteger(MediaFormat.KEY_HEIGHT)==quality}){"Downloaded resolution differs from selection"}
            val duration=(if(audioOnly)audio else video).maxOfOrNull{if(it.containsKey(MediaFormat.KEY_DURATION))it.getLong(MediaFormat.KEY_DURATION)/1000 else 0L}?:0L
            check(durationMatches(expectedMs,duration)){"Downloaded duration differs from source"}
            if(!audioOnly && requireAudio) {
                val audioDuration=audio.maxOfOrNull{if(it.containsKey(MediaFormat.KEY_DURATION))it.getLong(MediaFormat.KEY_DURATION)/1000 else 0L}?:0L
                check(audioTimelineMatches(duration.takeIf{it>0}?:expectedMs,audioDuration)){"Downloaded audio duration differs from source"}
            }
            android.util.Log.i("AVEngine","Media validation tracks="+formats.size+" video="+video.size+" audio="+audio.size+" expected_ms="+expectedMs+" actual_ms="+duration)
            // A fresh extractor for each track avoids stale sample cursors after seek/unselect.
            for(i in 0 until ex.trackCount) {
                val mime=ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                if(mime.startsWith("audio/") || mime.startsWith("video/")) {
                    val reader=MediaExtractor()
                    try {
                        reader.setDataSource(file.absolutePath)
                        reader.selectTrack(i)
                        // AAC priming and MP4 edit lists may yield negative presentation timestamps.
                        // The selected track and positive sample payload establish readability, not PTS.
                        val track=reader.sampleTrackIndex
                        val pts=reader.sampleTime
                        val size=if(android.os.Build.VERSION.SDK_INT>=28) reader.sampleSize else -1L
                        android.util.Log.i("AVEngine","Sample check track="+i+" selected="+track+" pts_us="+pts+" bytes="+size)
                        check(track==i){"Media track has no readable samples: "+mime}
                        if(android.os.Build.VERSION.SDK_INT>=28) {
                            check(size>0){"Media track has no readable samples: "+mime}
                            if(size<=16L*1024*1024) {
                                val sample=java.nio.ByteBuffer.allocateDirect(size.toInt())
                                check(reader.readSampleData(sample,0)>0){"Media track has no readable samples: "+mime}
                            }
                        } else {
                            val format=reader.getTrackFormat(i)
                            val capacity=if(format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceIn(65536,16*1024*1024) else 16*1024*1024
                            val sample=java.nio.ByteBuffer.allocateDirect(capacity)
                            check(reader.readSampleData(sample,0)>0){"Media track has no readable samples: "+mime}
                        }
                    } finally { reader.release() }
                }
            }
        } finally {ex.release()}
    }
}
