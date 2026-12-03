package com.downbound.mobile

import org.junit.Assert.*
import org.junit.Test
import java.net.ServerSocket
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.URL
import java.net.HttpURLConnection
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class AVSegmentsTest {
    @Test fun partitionsEveryByteExactlyOnce() {
        for(size in listOf(1L,5L,1025L,9_999_999L,4_294_967_297L)) {
            val p=AVSegments.plan(size,4)
            assertEquals(0L,p.first().first)
            assertEquals(size-1,p.last().last)
            p.zipWithNext().forEach { (a,b)->assertEquals(a.last+1,b.first) }
        }
    }
    @Test fun adaptsToFileSizeAndCeiling() {
        assertEquals(1,AVSegments.adaptiveCount(13_516_052,60))
        assertEquals(60,AVSegments.adaptiveCount(1024L*1024*1024,60))
        assertEquals(1,AVSegments.adaptiveCount(1024L*1024*1024,1))
    }
    @Test fun eligibilityRequiresStableIdentity() {
        assertTrue(AVSegments.eligible(20_000_000,"\"v1\"","bytes",null,4))
        assertFalse(AVSegments.eligible(20_000_000,"W/\"v1\"","bytes",null,4))
        assertFalse(AVSegments.eligible(20_000_000,"\"v1\"","none",null,4))
        assertFalse(AVSegments.eligible(20_000_000,"\"v1\"","bytes","gzip",4))
    }
    @Test fun parallelTransferProducesExactBytes() = withServer(false) { url,bytes,peak ->
        val file=File.createTempFile("av-segment",".bin")
        try {
            AVSegments.transfer(file,bytes.size.toLong(),"\"v1\"",4,
                { (URL(url).openConnection() as HttpURLConnection).apply {connectTimeout=3000;readTimeout=3000} },
                {false},{_,_->})
            assertArrayEquals(bytes,file.readBytes())
            assertTrue("Must overlap connections",peak.get()>=2)
            assertTrue("Must limit connections",peak.get()<=4)
        } finally {file.delete()}
    }
    @Test fun rejectsChangedVersion() = withServer(true) { url,bytes,_ ->
        val file=File.createTempFile("av-segment",".bin")
        try {
            var failed=false
            try {
                AVSegments.transfer(file,bytes.size.toLong(),"\"v1\"",4,
                    { (URL(url).openConnection() as HttpURLConnection).apply {connectTimeout=3000;readTimeout=3000} },
                    {false},{_,_->})
            } catch(e:Exception) {failed=true}
            assertTrue(failed)
        } finally {file.delete()}
    }
    @Test fun refusedSegmentIsTerminalAndDoesNotPromotePartialFile() {
        val target=File.createTempFile("av-denied",".bin")
        try {
            val original=byteArrayOf(1,2,3);target.writeBytes(original)
            val error=runCatching {
                AVSegments.transfer(target,1024L,"\"v1\"",2,
                    {object:HttpURLConnection(URL("http://example.org/file")){
                        override fun connect(){}
                        override fun disconnect(){}
                        override fun usingProxy()=false
                        override fun getResponseCode()=403
                    }},{false},{_,_->})
            }.exceptionOrNull()
            assertNotNull(error)
            assertFalse(AVEnginePolicy.mayFallback(error!!))
            assertArrayEquals(original,target.readBytes())
        } finally{target.delete()}
    }
    @Test fun cancelledBeforeTransferPreservesExistingFile() {
        val target=File.createTempFile("av-cancelled",".bin")
        try {
            target.writeText("original")
            val error=runCatching {
                AVSegments.transfer(target,1024L,"\"v1\"",2,
                    {error("Must not connect")},{true},{_,_->})
            }.exceptionOrNull()
            assertTrue(error is java.util.concurrent.CancellationException)
            assertEquals("original",target.readText())
        } finally{target.delete()}
    }
    private fun withServer(changed:Boolean,block:(String,ByteArray,AtomicInteger)->Unit) {
        val bytes=ByteArray(1024*1024+3){ (it*37%251).toByte() }
        val server=ServerSocket(0,16,java.net.InetAddress.getByName("127.0.0.1"))
        val pool=Executors.newFixedThreadPool(4)
        val active=AtomicInteger(); val peak=AtomicInteger()
        val acceptor=Thread {
            try {
                while(!server.isClosed) {
                    val sock=server.accept()
                    pool.submit {
                        sock.use { socket ->
                            val n=active.incrementAndGet();peak.updateAndGet{maxOf(it,n)}
                            try {
                                val reader=BufferedReader(InputStreamReader(socket.getInputStream()))
                                reader.readLine()
                                var range=""
                                while(true) {
                                    val line=reader.readLine() ?: break
                                    if(line.isEmpty()) break
                                    if(line.startsWith("Range:",true)) range=line.substringAfter(":").trim()
                                }
                                val pair=range.removePrefix("bytes=").split("-")
                                val start=pair[0].toInt();val end=pair[1].toInt()
                                Thread.sleep(80)
                                val header="HTTP/1.1 206 Partial Content\r\nContent-Range: bytes "+start+"-"+end+"/"+bytes.size+
                                    "\r\nETag: "+(if(changed) "\"v2\"" else "\"v1\"")+"\r\nContent-Length: "+(end-start+1)+"\r\nConnection: close\r\n\r\n"
                                val output=socket.getOutputStream()
                                output.write(header.toByteArray());output.write(bytes,start,end-start+1);output.flush()
                            } finally {active.decrementAndGet()}
                        }
                    }
                }
            } catch(e:java.net.SocketException) {}
        }
        acceptor.start()
        try {block("http://127.0.0.1:"+server.localPort+"/file",bytes,peak)}
        finally {server.close();acceptor.join(1000);pool.shutdownNow()}
    }
}
