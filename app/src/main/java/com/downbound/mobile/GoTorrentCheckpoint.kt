package com.downbound.mobile

import android.util.AtomicFile
import com.frostwire.jlibtorrent.*
import com.frostwire.jlibtorrent.alerts.*
import com.frostwire.jlibtorrent.swig.error_code
import com.frostwire.jlibtorrent.swig.libtorrent
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Native resume data is private, atomic and tied to the exact metadata hash. */
internal class GoTorrentCheckpoint(root:File,private val session:SessionManager):AutoCloseable {
    private val file=AtomicFile(File(root,"resume.dat"))
    private val gate=Any()
    private var pending:CountDownLatch?=null
    private val listener=object:AlertListener {
        override fun types()=intArrayOf(AlertType.SAVE_RESUME_DATA.swig(),AlertType.SAVE_RESUME_DATA_FAILED.swig())
        override fun alert(alert:Alert<*>) {
            synchronized(gate) {
                try {
                    if(alert is SaveResumeDataAlert) {
                        val bytes=AddTorrentParams.writeResumeData(alert.params()).bencode()
                        if(bytes.size in 1..16*1024*1024) {
                            val out=file.startWrite()
                            try {out.write(bytes);file.finishWrite(out)}
                            catch(e:Exception){file.failWrite(out);throw e}
                            android.util.Log.i("GoTorrent","Resume checkpoint saved")
                        }
                    }
                } catch(e:Exception){android.util.Log.w("GoTorrent","Checkpoint unavailable")}
                finally {pending?.countDown();pending=null}
            }
        }
    }
    init {session.addListener(listener)}
    fun save(handle:TorrentHandle,wait:Boolean=false) {
        val latch=synchronized(gate) {
            pending?:CountDownLatch(1).also {
                pending=it
                try {handle.saveResumeData(TorrentHandle.FLUSH_DISK_CACHE)}
                catch(e:Exception){pending=null;it.countDown()}
            }
        }
        if(wait)latch.await(6,TimeUnit.SECONDS)
    }
    override fun close(){session.removeListener(listener)}
    companion object {
        fun restore(root:File,ti:TorrentInfo):AddTorrentParams?=runCatching {
            val file=AtomicFile(File(root,"resume.dat"))
            if(!file.baseFile.isFile || file.baseFile.length() !in 1..16L*1024*1024)return@runCatching null
            val ec=error_code()
            val vec=Vectors.bytes2byte_vector(file.readFully())
            val p=try {AddTorrentParams(libtorrent.read_resume_data_ex(vec,ec))}finally{vec.delete()}
            if(ec.value()!=0)return@runCatching null
            val expected=InfoHash(ti.infoHashType());val received=p.getInfoHashes()
            if(expected.hasV1()!=received.hasV1() || expected.hasV2()!=received.hasV2())return@runCatching null
            if(expected.hasV1() && expected.getV1()!=received.getV1())return@runCatching null
            if(expected.hasV2() && expected.getV2()!=received.getV2())return@runCatching null
            p
        }.getOrNull()
    }
}
