package com.downbound.mobile

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class GoHlsCheckpointTest {
    private val url="https://example.org/video/1.ts?token=test"
    private val payload=ByteArray(376){(it%251).toByte()}
    private val record=GoHlsCheckpoint.Record(GoHttpResume.resourceKey(url),"\"v1\"",payload.size.toLong(),
        GoHlsCheckpoint.hex(MessageDigest.getInstance("SHA-256").digest(payload)))
    @Test fun requiresExactStrongValidatorAndResource(){
        assertTrue(GoHlsCheckpoint.unchanged(record,url,304,"\"v1\""))
        assertFalse(GoHlsCheckpoint.unchanged(record,url,200,"\"v1\""))
        assertFalse(GoHlsCheckpoint.unchanged(record,url,304,"W/\"v1\""))
        assertFalse(GoHlsCheckpoint.unchanged(record,url,304,null))
        assertFalse(GoHlsCheckpoint.unchanged(record,url+"x",304,"\"v1\""))
        assertFalse(GoHlsCheckpoint.valid(record.copy(bytes=377)))
    }
    @Test fun repeatedInterruptionsRetainUnionAndPruneOnlyRedundantCopies(){
        val stage=kotlin.io.path.createTempDirectory("go-hls-multi").toFile()
        try {
            val fingerprint="a".repeat(64)
            fun dir(name:String,indices:List<Int>,key:String=fingerprint)=File(stage,"hls-$name").apply{
                mkdir();File(this,"manifest.key").writeText(key)
                for(i in indices){GoHlsCheckpoint.data(this,i).writeBytes(payload);GoHlsCheckpoint.write(this,i,record)}
            }
            val first=dir("old",listOf(0,1,2))
            val second=dir("new",listOf(0,3))
            first.setLastModified(1000);second.setLastModified(2000)
            val wrong=dir("wrong",listOf(4),"b".repeat(64))
            val partial=GoHlsCheckpoint.data(second,4);partial.writeBytes(payload.copyOf(188))
            val current=dir("current",emptyList())
            val saved=GoHlsCheckpoint.collect(stage,current,fingerprint,5)
            assertEquals(setOf(0,1,2,3),saved.keys)
            assertEquals(second,saved[0]?.directory)
            assertEquals(first,saved[2]?.directory)
            assertFalse(GoHlsCheckpoint.data(first,0).exists())
            assertFalse(partial.exists());assertFalse(wrong.exists())
            // Interrupt another attempt before it reaches the tail of the original checkpoint.
            GoHlsCheckpoint.data(current,0).writeBytes(payload)
            GoHlsCheckpoint.write(current,0,record)
            GoHlsCheckpoint.discard(saved.getValue(0),0)
            current.setLastModified(3000)
            val next=dir("next",emptyList())
            val again=GoHlsCheckpoint.collect(stage,next,fingerprint,5)
            assertEquals(setOf(0,1,2,3),again.keys)
            assertEquals(current,again[0]?.directory)
            assertEquals(first,again[2]?.directory)
        }finally{stage.deleteRecursively()}
    }
    @Test fun checkpointRequiresCompleteLocalContent(){
        val root=kotlin.io.path.createTempDirectory("go-hls").toFile()
        try{
            val source=GoHlsCheckpoint.data(root,0);source.writeBytes(payload)
            GoHlsCheckpoint.write(root,0,record)
            assertEquals(record,GoHlsCheckpoint.read(root,0))
            val copy=File(root,"copy")
            assertTrue(GoHlsCheckpoint.copyVerified(source,copy,record){false})
            assertArrayEquals(payload,copy.readBytes())
            source.writeBytes(ByteArray(payload.size))
            assertFalse(GoHlsCheckpoint.copyVerified(source,copy,record){false})
            assertFalse(copy.exists())
            source.writeBytes(payload.copyOf(188))
            assertNull(GoHlsCheckpoint.read(root,0))
        }finally{root.deleteRecursively()}
    }
}
