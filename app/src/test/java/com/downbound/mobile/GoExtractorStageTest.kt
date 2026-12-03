package com.downbound.mobile

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class GoExtractorStageTest {
    @Test fun attemptsAreIsolatedAndCannotReusePriorOutputs() {
        val root=kotlin.io.path.createTempDirectory("go-extractor").toFile()
        try {
            val native=File(root,"native-attempt").apply{mkdir()}
            File(native,".native.part").writeBytes(byteArrayOf(1))
            val old=GoExtractorStage.start(root)
            File(old.cached,"old.mp4").writeBytes(byteArrayOf(1))
            File(old.fresh,"old.mp4").writeBytes(byteArrayOf(1))
            val next=GoExtractorStage.start(root)
            assertNotEquals(old.fresh,next.fresh)
            assertTrue(GoExtractorStage.completedFiles(next.fresh,false,false).isEmpty())
            assertTrue(File(native,".native.part").exists())
            File(next.cached,"cached.mp4").writeBytes(byteArrayOf(2))
            assertTrue(GoExtractorStage.completedFiles(next.fresh,false,false).isEmpty())
        } finally {root.deleteRecursively()}
    }
    @Test fun rejectsFragmentsAndIncorrectOutputTypes() {
        val root=kotlin.io.path.createTempDirectory("go-output").toFile()
        try {
            listOf("clip.mp4","clip.mp4.part","clip.mp4.part-Frag1","audio.m4a","track.vtt","clip.ytdl","other.json",".hidden.mp4").forEach {
                File(root,it).writeBytes(byteArrayOf(1))
            }
            File(root,"empty.webm").createNewFile()
            assertEquals(listOf("clip.mp4"),GoExtractorStage.completedFiles(root,false,false).map{it.name})
            assertEquals(listOf("audio.m4a"),GoExtractorStage.completedFiles(root,false,true).map{it.name})
            assertEquals(listOf("track.vtt"),GoExtractorStage.completedFiles(root,true,false).map{it.name})
        } finally {root.deleteRecursively()}
    }
}
