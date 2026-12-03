package com.downbound.mobile

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class GoHttpResumeTest {
    private val tag = GoResumeValidator("ETag", "\"abc\"")
    private fun mode(status:Int=206, range:String?="bytes 5-9/10", etag:String?=tag.value,
                     encoding:String?=null, length:Long=5, offset:Long=5) =
        GoHttpResume.responseMode(offset,10,tag,status,range,etag,null,encoding,length)

    @Test fun strongValidatorsOnly() {
        assertEquals(tag,GoHttpResume.validator(tag.value,null))
        assertNull(GoHttpResume.validator("W/\"abc\"",null))
        assertNull(GoHttpResume.validator(null,"Wed, 21 Oct 2015 07:28:00 GMT"))
        assertNull(GoHttpResume.validator("\"a b\"",null))
    }
    @Test fun exactSuffixOnly() {
        assertEquals(GoHttpResponseMode.APPEND,mode())
        assertEquals(GoHttpResponseMode.FULL,mode(status=200))
        assertEquals(GoHttpResponseMode.RESTART,mode(status=416))
        assertEquals(GoHttpResponseMode.RESTART,mode(range="bytes 4-9/10"))
        assertEquals(GoHttpResponseMode.RESTART,mode(range="bytes 5-8/10"))
        assertEquals(GoHttpResponseMode.RESTART,mode(range="bytes 5-9/11"))
        assertEquals(GoHttpResponseMode.RESTART,mode(etag="\"new\""))
        assertEquals(GoHttpResponseMode.RESTART,mode(encoding="gzip"))
        assertEquals(GoHttpResponseMode.RESTART,mode(length=6))
        assertEquals(GoHttpResponseMode.RESTART,mode(offset=0))
        assertNull(GoHttpResume.parseContentRange("bytes 5-9/9999999999999999999999"))
    }
    @Test fun resourceIdentityAndMime() {
        val url="https://example.com/a?key=one"
        val s=GoHttpResumeState(tag,10,"image/png","image.png",GoHttpResume.resourceKey(url))
        assertTrue(GoHttpResume.matchesResource(s,url))
        assertFalse(GoHttpResume.matchesResource(s,"https://example.com/b?key=one"))
        assertFalse(GoHttpResume.matchesResource(s,"https://example.com/a?key=two"))
        assertTrue(GoHttpResume.matchesMime("image/*","image/png"))
        assertFalse(GoHttpResume.matchesMime("image/*","text/html"))
        val stage=kotlin.io.path.createTempDirectory("go-resume").toFile()
        try {
            File(stage,GoHttpResume.PART_NAME).writeBytes(ByteArray(5))
            GoHttpResume.write(stage,s)
            assertEquals(s,GoHttpResume.read(stage,"image/*")?.second)
            assertFalse(File(stage,GoHttpResume.META_NAME).readText().contains(url))
            assertNull(GoHttpResume.read(stage,"video/mp4"))
        } finally { stage.deleteRecursively() }
    }
    @Test fun progressExcludesUnverifiedAndPreallocatedFiles() {
        val stage=kotlin.io.path.createTempDirectory("go-stage").toFile()
        try {
            java.io.RandomAccessFile(File(stage,"av-range-test.part"),"rw").use { it.setLength(1024*1024) }
            File(stage,"extractor.part").writeBytes(ByteArray(100))
            assertEquals(0L,GoStageFiles.partialBytes(stage))
            val native=File(stage,"native-attempt").apply { mkdirs() }
            File(native,GoHttpResume.PART_NAME).writeBytes(ByteArray(5))
            val state=GoHttpResumeState(tag,10,"video/mp4","clip.mp4",GoHttpResume.resourceKey("https://example.com/a"))
            GoHttpResume.write(native,state)
            assertEquals(5L,GoStageFiles.partialBytes(stage))
            assertEquals(10L,GoStageFiles.expectedTotal(stage))
        } finally { stage.deleteRecursively() }
    }
    @Test fun rejectsUnsafeNames() {
        val stage=kotlin.io.path.createTempDirectory("go-resume").toFile()
        try {
            for(name in listOf(".","..",".native.part","../escape","a/b")) {
                val s=GoHttpResumeState(tag,10,"video/mp4",name,GoHttpResume.resourceKey("https://example.com/a"))
                assertTrue(runCatching { GoHttpResume.write(stage,s) }.isFailure)
            }
        } finally { stage.deleteRecursively() }
    }
}
