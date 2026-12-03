package com.downbound.mobile

import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.CancellationException

/** Complete, immutable segment checkpoints. A prior segment is usable only after a strong
 * conditional response from the same effective resource and verification of the local digest. */
internal object GoHlsCheckpoint {
    data class Record(val resourceKey:String,val etag:String,val bytes:Long,val sha256:String)
    private fun key(value:String)=value.matches(Regex("[0-9a-f]{64}"))
    fun valid(r:Record)=key(r.resourceKey) && key(r.sha256) &&
        GoHttpResume.validator(r.etag,null)!=null && r.bytes in 188L..32L*1024*1024 && r.bytes%188L==0L
    fun canRevalidate(r:Record,url:String)=valid(r) && r.resourceKey==GoHttpResume.resourceKey(url)
    fun unchanged(r:Record,url:String,status:Int,etag:String?)=
        status==304 && canRevalidate(r,url) && GoHttpResume.validator(etag,null)?.value==r.etag
    fun read(dir:File,index:Int):Record?=runCatching{
        val f=File(dir,"segment-$index.json")
        require(f.isFile && f.length() in 1L..2048L)
        val j=JSONObject(f.readText(Charsets.UTF_8))
        val r=Record(j.getString("resource"),j.getString("etag"),j.getLong("bytes"),j.getString("sha256"))
        require(valid(r) && data(dir,index).isFile && data(dir,index).length()==r.bytes)
        r
    }.getOrNull()
    data class Saved(val directory:File,val record:Record)
    /** Each segment independently selects its newest complete checkpoint, not merely the newest run. */
    fun collect(stage:File,current:File,fingerprint:String,count:Int):Map<Int,Saved> {
        require(key(fingerprint) && count in 1..1000)
        val older=stage.listFiles()?.filter{it!=current && it.isDirectory && it.name.startsWith("hls-")}
            .orEmpty().sortedWith(compareByDescending<File>{it.lastModified()}.thenByDescending{it.name})
        val selected=mutableMapOf<Int,Saved>()
        for(dir in older){
            val marker=File(dir,"manifest.key")
            if(marker.isFile && marker.length()==64L && runCatching{marker.readText()==fingerprint}.getOrDefault(false)){
                for(i in 0 until count)if(i !in selected)read(dir,i)?.let{selected[i]=Saved(dir,it)}
            }
        }
        // Keep only the selected sealed pair per index. Unsealed data and redundant copies are disposable.
        val keep=selected.entries.groupBy({it.value.directory},{it.key})
        for(dir in older){
            val indices=keep[dir]
            if(indices==null)dir.deleteRecursively()
            else {
                val names=indices.flatMap{listOf("segment-$it.part","segment-$it.json")}.toSet()
                dir.listFiles()?.filter{it.name!="manifest.key" && it.name !in names}?.forEach{it.deleteRecursively()}
            }
        }
        return selected
    }
    fun discard(saved:Saved,index:Int){
        // Remove the seal first: a process stop between deletes cannot expose an incomplete pair.
        File(saved.directory,"segment-$index.json").delete()
        data(saved.directory,index).delete()
    }
    fun data(dir:File,index:Int)=File(dir,"segment-$index.part")
    fun write(dir:File,index:Int,r:Record){
        require(valid(r) && data(dir,index).length()==r.bytes)
        val target=File(dir,"segment-$index.json")
        val tmp=File(dir,"segment-$index.json.tmp")
        try {
            FileOutputStream(tmp).use{
                it.write(JSONObject().put("resource",r.resourceKey).put("etag",r.etag).put("bytes",r.bytes)
                    .put("sha256",r.sha256).toString().toByteArray(Charsets.UTF_8))
                it.fd.sync()
            }
            check(!target.exists() && tmp.renameTo(target)){"Could not seal HLS checkpoint."}
        } finally {tmp.delete()}
    }
    fun hex(bytes:ByteArray)=bytes.joinToString(""){"%02x".format(it.toInt() and 255)}
    fun copyVerified(from:File,to:File,r:Record,stopped:()->Boolean):Boolean {
        if(!valid(r) || from.length()!=r.bytes)return false
        val digest=MessageDigest.getInstance("SHA-256")
        var total=0L
        var verified=false
        try {
            from.inputStream().buffered().use{input->
                FileOutputStream(to).use{out->
                    val buffer=ByteArray(64*1024)
                    while(true){
                        if(stopped() || Thread.currentThread().isInterrupted)throw CancellationException("Transfer cancelled")
                        val n=input.read(buffer);if(n<0)break
                        total+=n
                        if(total>r.bytes)return false
                        digest.update(buffer,0,n);out.write(buffer,0,n)
                    }
                    if(total!=r.bytes || hex(digest.digest())!=r.sha256)return false
                    out.fd.sync()
                }
            }
            verified=true
            return true
        }catch(e:java.io.IOException){return false}
        finally{if(!verified)to.delete()}
    }
}
