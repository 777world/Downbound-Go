package com.downbound.mobile

import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import androidx.work.*
import com.frostwire.jlibtorrent.*
import com.frostwire.jlibtorrent.swig.error_code
import com.frostwire.jlibtorrent.swig.settings_pack
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.net.URL
import java.util.UUID
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

internal object TorrentInput {
    private val magnet = Regex("""magnet:\?[^\s<>"\u200B]+""",RegexOption.IGNORE_CASE)
    private val v1=Regex("urn:btih:([0-9a-f]{40}|[a-z2-7]{32})",RegexOption.IGNORE_CASE)
    private val v2=Regex("urn:btmh:1220[0-9a-f]{64}",RegexOption.IGNORE_CASE)
    fun isMagnet(raw:String):Boolean {
        if(raw.length !in 12..8192 || !raw.startsWith("magnet:?",true) || raw.any(Char::isWhitespace)) return false
        return runCatching {
            raw.substringAfter('?').split('&').any { pair ->
                pair.substringBefore('=').equals("xt",true) &&
                    java.net.URLDecoder.decode(pair.substringAfter('=',""),"UTF-8").let { v1.matches(it)||v2.matches(it) }
            }
        }.getOrDefault(false)
    }
    fun queryValues(raw:String,key:String):List<String> = runCatching {
        raw.substringAfter('?').split('&').mapNotNull { pair ->
            if(pair.substringBefore('=').equals(key,true))
                java.net.URLDecoder.decode(pair.substringAfter('=',""),"UTF-8") else null
        }.distinct().take(8)
    }.getOrDefault(emptyList())
    // BEP 9 explicit peer hints: only numeric addresses and non-privileged ports.
    // No DNS resolution of untrusted hostnames, HTTP requests, or security overrides.
    fun peerHints(raw:String):List<kotlin.Pair<String,Int>> = queryValues(raw,"x.pe").mapNotNull { value ->
        runCatching {
            val host=if(value.startsWith("["))value.substringAfter('[').substringBefore(']') else value.substringBeforeLast(':')
            val port=value.substringAfterLast(':').toInt()
            require(port in 1024..65535)
            require(host.matches(Regex("[0-9.]+")) || host.contains(':') && host.matches(Regex("[0-9a-fA-F:]+")))
            if(!host.contains(':'))require(host.split('.').size==4 && host.split('.').all{it.toIntOrNull() in 0..255})
            val address=InetAddress.getByName(host)
            require(!address.isAnyLocalAddress && !address.isLoopbackAddress && !address.isMulticastAddress && !address.isLinkLocalAddress)
            address.hostAddress!! to port
        }.getOrNull()
    }.distinct().take(8)
    fun findMagnet(text:String):String?=magnet.findAll(text.take(32768)).map { it.value.trimEnd('.',',',')',']','}') }.firstOrNull(::isMagnet)
    fun isLink(raw:String):Boolean=isMagnet(raw.trim()) || runCatching {
        val u=URI(raw.trim())
        u.scheme.equals("https",true) && u.userInfo==null && !u.host.isNullOrBlank() &&
            u.path.orEmpty().endsWith(".torrent",true)
    }.getOrDefault(false)
    fun safeRelative(path:String):Boolean = path.length in 1..1024 && !path.startsWith('/') && !path.contains('\\') &&
        path.split('/').all { it.isNotBlank() && it!="." && it!=".." && !it.any { c -> c.code<32 || c==':' || c.code==127 } }
}

internal data class TorrentFileItem(val index:Int,val path:String,val size:Long)
internal data class TorrentPreview(val data:ByteArray,val name:String,val hash:String,val files:List<TorrentFileItem>,val privateTorrent:Boolean,val trackerCount:Int)
internal data class TorrentOptions(val priorities:Map<Int,Int>,val sequential:Boolean,val firstLast:Boolean,val seedMinutes:Int,val downKib:Int,val upKib:Int,val unmetered:Boolean,val utp:Boolean,val adaptiveUpload:Boolean=false)

internal object GoTorrent {
    private const val MAX_METADATA=8*1024*1024
    private val metadataPermit=Semaphore(1,true)
    fun settings(utp:Boolean):SettingsPack=SettingsPack().connectionsLimit(160).activeDownloads(1).activeSeeds(1)
        .maxPeerlistSize(1500).maxQueuedDiskBytes(16*1024*1024).listenInterfaces("0.0.0.0:0,[::]:0")
        .apply {
            setMaxMetadataSize(MAX_METADATA)
            setEnableLsd(false)
            setEnableDht(true)
            setBoolean(settings_pack.bool_types.ssrf_mitigation.swigValue(),true)
            setBoolean(settings_pack.bool_types.no_connect_privileged_ports.swigValue(),true)
            setBoolean(settings_pack.bool_types.enable_upnp.swigValue(),false)
            setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(),false)
            setBoolean(settings_pack.bool_types.enable_outgoing_utp.swigValue(),utp)
            setBoolean(settings_pack.bool_types.enable_incoming_utp.swigValue(),utp)
        }
    fun supported()=Build.VERSION.SDK_INT>=26
    private fun bounded(input:InputStream):ByteArray=input.use {
        val out=java.io.ByteArrayOutputStream()
        val b=ByteArray(65536)
        while(true){ val n=it.read(b);if(n<0)break;require(out.size()+n<=MAX_METADATA){"Torrent metadata is too large."};out.write(b,0,n) }
        out.toByteArray()
    }
    private fun remote(raw:String):ByteArray {
        var u=URL(raw)
        repeat(5) {
            require(u.protocol=="https" && u.userInfo==null && u.port in listOf(-1,443)){"Only public HTTPS torrent links are supported."}
            require(InetAddress.getAllByName(u.host).all { !it.isAnyLocalAddress && !it.isLoopbackAddress && !it.isLinkLocalAddress && !it.isSiteLocalAddress && !it.isMulticastAddress && !(it.address.size==16 && (it.address[0].toInt() and 254)==252) }){"Local torrent URLs are not supported."}
            val c=u.openConnection() as HttpURLConnection
            c.connectTimeout=10000;c.readTimeout=10000;c.instanceFollowRedirects=false
            try{
                if(c.responseCode in 300..399){u=URL(u,c.getHeaderField("Location")?:error("Missing redirect"));return@repeat}
                require(c.responseCode==200){"Torrent server HTTP "+c.responseCode}
                return bounded(c.inputStream)
            }finally{c.disconnect()}
        }
        error("Too many redirects")
    }
    private fun matchesMagnet(input:String,data:ByteArray):Boolean = runCatching {
        val requested=AddTorrentParams.parseMagnetUri(input).getInfoHashes()
        val received=InfoHash(TorrentInfo(data).infoHashType())
        (requested.hasV1() || requested.hasV2()) &&
            (!requested.hasV1() || received.hasV1() && requested.getV1()==received.getV1()) &&
            (!requested.hasV2() || received.hasV2() && requested.getV2()==received.getV2())
    }.getOrDefault(false)
    fun inspect(context:Context,input:String):TorrentPreview {
        check(supported()){"Torrent support requires Android 8 or newer."}
        val data=when {
            TorrentInput.isMagnet(input) -> {
                // BEP 9 exact-source hints can avoid a slow metadata swarm lookup.
                // Only accept the explicit public HTTPS source when the full info hash matches.
                TorrentInput.queryValues(input,"xs").firstOrNull { TorrentInput.isLink(it) && !TorrentInput.isMagnet(it) }?.let { url ->
                    val candidate=runCatching { remote(url) }.getOrNull()
                    if(candidate!=null && matchesMagnet(input,candidate))return parse(candidate)
                }
                // Reuse only previously validated public metadata, matched against the full magnet hash.
                val cached=AVStore(context).list().asSequence()
                    .filter{(_,j)->j.optString("provider")=="Torrent"}
                    .mapNotNull{(id,_)->File(TorrentJobs.root(context,id),"metadata.torrent").takeIf{it.isFile && it.length() in 1..MAX_METADATA.toLong()}}
                    .mapNotNull{f->runCatching{f.readBytes()}.getOrNull()}
                    .firstOrNull{matchesMagnet(input,it)}
                if(cached!=null)return parse(cached)
                check(metadataPermit.tryAcquire()){"Another torrent is resolving metadata."}
                val dir=File(context.cacheDir,"torrent-metadata-"+UUID.randomUUID())
                var metadataSession:SessionManager?=null
                try {
                    check(dir.mkdirs()) {"Could not create torrent metadata directory."}
                    val session=SessionManager()
                    metadataSession=session
                    val network=GoTorrentDiscovery.network(context)
                    // Metadata may be private; do not load public cache until its privacy flag is known.
                    session.start(SessionParams(settings(true)))
                    val params=AddTorrentParams.parseMagnetUri(input)
                    params.savePath(dir.absolutePath)
                    params.flags(params.flags().and_(TorrentFlags.AUTO_MANAGED.inv()).and_(TorrentFlags.PAUSED.inv()).and_(TorrentFlags.STOP_WHEN_READY.inv()).or_(TorrentFlags.UPLOAD_MODE))
                    val ec=error_code()
                    val handle=TorrentHandle(session.swig().add_torrent(params.swig(),ec))
                    check(ec.value()==0 && handle.isValid){"Could not start magnet discovery."}
                    val hints=(params.peers()+TorrentInput.peerHints(input).map{(host,port)->TcpEndpoint(host,port)}).distinct().take(16)
                    android.util.Log.i("GoTorrent","Magnet discovery started; explicit peers="+hints.size)
                    handle.resume()
                    hints.take(16).forEach{peer->runCatching{handle.swig().connect_peer(peer.swig())}}
                    val deadline=android.os.SystemClock.elapsedRealtime()+90000
                    var announced=false
                    var result:ByteArray?=null
                    while(android.os.SystemClock.elapsedRealtime()<deadline) {
                        if(Thread.currentThread().isInterrupted)throw InterruptedException()
                        val status=handle.status()
                        if(status.hasMetadata()) {
                            val candidate=runCatching{handle.torrentFileWithHashes().bencode()}.getOrNull()
                            if(candidate!=null && matchesMagnet(input,candidate)){result=candidate;break}
                        }
                        if(!announced && android.os.SystemClock.elapsedRealtime()>deadline-75000) {
                            announced=true
                            runCatching{handle.forceDHTAnnounce();handle.forceReannounce()}
                            hints.take(16).forEach{peer->runCatching{handle.swig().connect_peer(peer.swig())}}
                        }
                        Thread.sleep(300)
                    }
                    val resolved=result?:error("Torrent metadata was not available. Check peers and retry.")
                    if(!parse(resolved).privateTorrent)
                        GoTorrentDiscovery.remember(session,network,GoTorrentDiscovery.network(context),true)
                    resolved
                }finally{
                    try {metadataSession?.stop()}
                    finally {try {dir.deleteRecursively()} finally {metadataPermit.release()}}
                }
            }
            input.startsWith("content://") -> bounded(context.contentResolver.openInputStream(Uri.parse(input))?:error("Cannot open torrent file."))
            TorrentInput.isLink(input) -> remote(input)
            else -> error("Invalid torrent link.")
        }
        return parse(data)
    }
    fun parse(data:ByteArray):TorrentPreview {
        require(data.size in 1..MAX_METADATA){"Invalid torrent metadata."}
        val ti=TorrentInfo(data);require(ti.isValid && ti.numFiles() in 1..2000){"Invalid or oversized torrent file list."}
        val fs=ti.files()
        val files=(0 until ti.numFiles()).filterNot { fs.padFileAt(it) }.map { i ->
            val path=fs.filePath(i)
            require(TorrentInput.safeRelative(path) && !fs.fileAbsolutePath(i) && !fs.fileFlags(i).and_(FileStorage.FLAG_SYMLINK).nonZero()){"Unsafe torrent file path."}
            TorrentFileItem(i,path,fs.fileSize(i).also{require(it>=0)})
        }
        require(files.isNotEmpty() && files.map{it.path}.distinct().size==files.size){"Invalid torrent files."}
        val hashes=InfoHash(ti.infoHashType())
        val hash=if(hashes.hasV2()) "v2:"+hashes.getV2().toHex() else "v1:"+hashes.getV1().toHex()
        return TorrentPreview(data,ti.name().take(180),hash,files,ti.isPrivate,ti.trackers().size)
    }
}

internal object TorrentJobs {
    private val gate=Any()
    private fun controls(c:Context)=c.getSharedPreferences("torrent_controls",0)
    fun root(c:Context,id:Long)=File(c.filesDir,"torrent-stage/$id")
    private fun request(id:Long,unmetered:Boolean)=OneTimeWorkRequestBuilder<TorrentWorker>()
        .setInputData(workDataOf("id" to id))
        .setConstraints(Constraints.Builder().setRequiredNetworkType(if(unmetered)NetworkType.UNMETERED else NetworkType.CONNECTED).build())
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,1,TimeUnit.MINUTES)
        .addTag("torrent").build()
    fun enqueue(c:Context,preview:TorrentPreview,input:String,options:TorrentOptions):Long=synchronized(gate) {
        val store=AVStore(c)
        val wanted=preview.files.filter { (options.priorities[it.index]?:0)>0 }
        require(wanted.isNotEmpty())
        val total=wanted.fold(0L){sum,file->Math.addExact(sum,file.size)}
        require(total>0 && total <= File(c.filesDir.path).usableSpace/2){"Not enough free storage for download and export."}
        val duplicate=store.list().firstOrNull { (_,j)->j.optString("torrentHash")==preview.hash && j.optInt("status")!=DownloadManager.STATUS_SUCCESSFUL }
        require(duplicate==null){"This torrent is already in the queue. Resume or remove it first."}
        val id=-(UUID.randomUUID().mostSignificantBits and Long.MAX_VALUE).coerceAtLeast(1)
        val dir=root(c,id);check(dir.mkdirs())
        File(dir,"metadata.torrent").writeBytes(preview.data)
        val work=request(id,options.unmetered)
        val priorities=JSONObject();options.priorities.forEach { (i,v)->priorities.put(i.toString(),v) }
        val job=JSONObject().put("title",preview.name).put("mediaTitle",preview.name).put("provider","Torrent").put("engine","libtorrent")
            .put("torrentHash",preview.hash).put("url",if(TorrentInput.isMagnet(input)) input else "").put("source","").put("created",System.currentTimeMillis())
            .put("status",DownloadManager.STATUS_PENDING).put("bytes",0L).put("total",total).put("work",work.id.toString())
            .put("detail",if(options.unmetered)"Waiting for unmetered network or transfer slot" else "Waiting for network or transfer slot")
            .put("priorities",priorities).put("sequential",options.sequential).put("firstLast",options.firstLast).put("seedMinutes",options.seedMinutes)
            .put("downKib",options.downKib).put("upKib",options.upKib).put("unmetered",options.unmetered).put("utp",options.utp)
            .put("adaptiveUpload",options.adaptiveUpload)
        try { store.put(id,job);WorkManager.getInstance(c).enqueueUniqueWork("torrent-$id",ExistingWorkPolicy.KEEP,work).result.get() }
        catch(e:Exception){store.delete(id);dir.deleteRecursively();throw e}
        id
    }
    fun pause(c:Context,id:Long)=synchronized(gate) {
        val store=AVStore(c)
        val job=store.read(id)?:return@synchronized
        if(job.optString("provider")!="Torrent" || job.optInt("status")==DownloadManager.STATUS_SUCCESSFUL)return@synchronized
        controls(c).edit().putBoolean("$id",true).commit()
        if(!TorrentWorker.active.contains(id)) {
            job.put("status",DownloadManager.STATUS_PAUSED).put("detail","Paused; verified files retained")
            store.updateExisting(id,job)
            WorkManager.getInstance(c).cancelUniqueWork("torrent-$id").result.get()
        }
    }
    class ClaimBusy:Exception("Previous torrent worker is still closing.")
    fun claim(c:Context,id:Long,workId:String):JSONObject?=synchronized(gate) {
        val job=AVStore(c).read(id)?:return@synchronized null
        if(job.optString("work")!=workId || !GoTransferControl.active(job.optInt("status")))return@synchronized null
        if(TorrentWorker.active.contains(id))throw ClaimBusy()
        if(paused(c,id)){
            job.put("status",DownloadManager.STATUS_PAUSED).put("detail","Paused; verified files retained")
            AVStore(c).updateExisting(id,job)
            return@synchronized null
        }
        if(!TorrentWorker.active.add(id))throw ClaimBusy()
        job
    }
    // Publish a resumable terminal state only after the old native worker has closed.
    // The same gate prevents a new claim racing with release.
    fun finish(c:Context,id:Long,workId:String,terminal:JSONObject?)=synchronized(gate) {
        TorrentWorker.active.remove(id)
        val store=AVStore(c)
        val current=store.read(id)?:return@synchronized
        if(!GoTransferControl.owns(current.optString("work"),workId,current.optInt("status")))return@synchronized
        val final=if(paused(c,id)) (terminal?:current).put("status",DownloadManager.STATUS_PAUSED)
            .put("detail","Paused; verified files retained") else terminal
        if(final!=null)check(store.mutateActive(id,workId){final}){"Could not finalize torrent state."}
    }
    fun pauseAll(c:Context) {
        AVStore(c).list().filter{(_,j)->j.optString("provider")=="Torrent" && j.optInt("status") in listOf(DownloadManager.STATUS_PENDING,DownloadManager.STATUS_RUNNING)}.forEach{(id,_)->pause(c,id)}
    }
    fun resumeAll(c:Context) {
        AVStore(c).list().filter{(_,j)->j.optString("provider")=="Torrent" && j.optInt("status") in listOf(DownloadManager.STATUS_PAUSED,DownloadManager.STATUS_FAILED)}.forEach{(id,_)->resume(c,id)}
    }
    fun paused(c:Context,id:Long)=controls(c).getBoolean("$id",false)
    fun resume(c:Context,id:Long)=synchronized(gate) {
        val store=AVStore(c);val j=store.read(id)?:return@synchronized
        if(j.optString("provider")!="Torrent" || j.optInt("status") !in listOf(DownloadManager.STATUS_PAUSED,DownloadManager.STATUS_FAILED))return@synchronized
        check(!TorrentWorker.active.contains(id)){"Torrent is still stopping; try again."}
        val previous=JSONObject(j.toString())
        controls(c).edit().remove("$id").commit()
        val work=request(id,j.optBoolean("unmetered"))
        j.put("nativeStartFailures",0).put("status",DownloadManager.STATUS_PENDING).put("work",work.id.toString()).put("detail",
            if(j.optBoolean("unmetered"))"Waiting for unmetered network or transfer slot" else "Waiting for network or transfer slot")
        if(store.updateExisting(id,j))try {
            WorkManager.getInstance(c).enqueueUniqueWork("torrent-$id",ExistingWorkPolicy.REPLACE,work).result.get()
        }catch(e:Exception){
            controls(c).edit().putBoolean("$id",true).commit()
            store.updateExisting(id,previous)
            throw e
        }
    }
    fun changeFiles(c:Context,id:Long,priorities:Map<Int,Int>)=synchronized(gate) {
        val store=AVStore(c);val j=store.read(id)?:error("Torrent removed.")
        check(!TorrentWorker.active.contains(id)){"Torrent is still stopping; try again."}
        check(j.optString("provider")=="Torrent" && j.optInt("status") in listOf(DownloadManager.STATUS_PAUSED,DownloadManager.STATUS_FAILED)){"Pause torrent first."}
        val preview=GoTorrent.parse(File(root(c,id),"metadata.torrent").readBytes())
        val selected=preview.files.filter{(priorities[it.index]?:0)>0}
        require(selected.isNotEmpty())
        val total=selected.fold(0L){sum,f->Math.addExact(sum,f.size)}
        require(total>0)
        val old=j.optLong("total")
        require(total<=old || total-old<=root(c,id).usableSpace/2){"Not enough free storage."}
        val values=JSONObject();preview.files.forEach{values.put(it.index.toString(),(priorities[it.index]?:0).coerceIn(0,3))}
        j.put("priorities",values).put("total",total).put("bytes",0).put("detail","File selection updated; resume to verify pieces.")
        check(store.updateExisting(id,j))
        android.util.AtomicFile(File(root(c,id),"resume.dat")).delete()
    }
    fun recheck(c:Context,id:Long)=synchronized(gate) {
        val j=AVStore(c).read(id)?:return@synchronized
        if(j.optString("provider")!="Torrent" || j.optInt("status") !in listOf(DownloadManager.STATUS_PAUSED,DownloadManager.STATUS_FAILED))return@synchronized
        check(!TorrentWorker.active.contains(id)){"Torrent is still stopping; try again."}
        android.util.AtomicFile(File(root(c,id),"resume.dat")).delete()
        resume(c,id)
    }
    fun discard(c:Context,id:Long) {
        controls(c).edit().remove("$id").apply()
        WorkManager.getInstance(c).cancelUniqueWork("torrent-$id")
        // A running worker owns its directory and removes it after closing native handles.
        if(!TorrentWorker.active.contains(id))root(c,id).deleteRecursively()
    }
}

class TorrentWorker(context:Context,params:WorkerParameters):Worker(context,params) {
    private val c=applicationContext
    private val idKey=inputData.getLong("id",0)
    private val store=AVStore(c)
    companion object {
        internal val active=java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
        private val permits=Semaphore(2,true)
    }
    private fun foreground(title:String,bytes:Long,total:Long,detail:String):ForegroundInfo {
        val nm=c.getSystemService(NotificationManager::class.java)
        if(Build.VERSION.SDK_INT>=26)nm.createNotificationChannel(NotificationChannel("torrent_transfer","Torrent downloads",NotificationManager.IMPORTANCE_LOW))
        val progress=GoTorrentStats.percent(bytes,total)
        val line=if(total>0) "$progress · $detail" else detail
        val n=NotificationCompat.Builder(c,"torrent_transfer").setSmallIcon(R.drawable.ic_av_notification).setContentTitle(title.take(100))
            .setContentText(line).setSubText("Torrent · $progress").setOnlyAlertOnce(true).setOngoing(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS).setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setStyle(NotificationCompat.BigTextStyle().bigText(line+if(total>0) "\n"+android.text.format.Formatter.formatFileSize(c,bytes)+" / "+android.text.format.Formatter.formatFileSize(c,total) else ""))
            .setProgress(1000,(if(total>0)bytes*1000.0/total else 0.0).toInt().coerceIn(0,1000),total<=0)
            .setContentIntent(PendingIntent.getActivity(c,0,Intent(c,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .build()
        val nid=(idKey.hashCode() and Int.MAX_VALUE).coerceAtLeast(1)
        return if(Build.VERSION.SDK_INT>=29)ForegroundInfo(nid,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(nid,n)
    }
    private fun networkReady(unmetered:Boolean):Boolean {
        val manager=c.getSystemService(android.net.ConnectivityManager::class.java)
        val network=manager.activeNetwork?:return false
        val caps=manager.getNetworkCapabilities(network)?:return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            (!unmetered || caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
    }
    private fun backgroundStartDenied(e:Throwable):Boolean =
        generateSequence(e){it.cause?.takeIf{next->next!==it}}.take(8).any{
            it.javaClass.simpleName=="ForegroundServiceStartNotAllowedException" || it.message.orEmpty().contains("mAllowStartForeground false")
        }
    override fun doWork():Result {
        if(!permits.tryAcquire())return Result.retry()
        val job=try {TorrentJobs.claim(c,idKey,id.toString())}
        catch(e:TorrentJobs.ClaimBusy){permits.release();return Result.retry()}
        catch(e:Exception){permits.release();return Result.failure()}
        if(job==null){permits.release();return Result.success()}
        val root=TorrentJobs.root(c,idKey)
        var session:SessionManager?=null
        var checkpoint:GoTorrentCheckpoint?=null
        var performance:GoTorrentPerformance?=null
        var currentHandle:TorrentHandle?=null
        val exported=mutableListOf<Uri>()
        var terminal:JSONObject?=null
        var sessionNetwork:Long?=null
        var publicSession=false
        var startupPhase="foreground"
        var nativeStartup=false
        fun resourceBudget():com.downbound.mobile.core.torrent.TorrentRuntimePolicy.Budget {
            val am=c.getSystemService(android.app.ActivityManager::class.java)
            val mem=android.app.ActivityManager.MemoryInfo().also{am.getMemoryInfo(it)}
            val thermal=Build.VERSION.SDK_INT>=29 &&
                c.getSystemService(android.os.PowerManager::class.java).currentThermalStatus>=android.os.PowerManager.THERMAL_STATUS_SEVERE
            return com.downbound.mobile.core.torrent.TorrentRuntimePolicy.budget(active.size,am.isLowRamDevice,
                mem.lowMemory,thermal,mem.availMem,mem.threshold)
        }
        fun state(status:Int,detail:String,bytes:Long=job.optLong("bytes"),total:Long=job.optLong("total"),stats:GoTorrentStats?=null) {
            job.put("status",status).put("detail",detail).put("bytes",bytes).put("total",total)
            if(stats==null)job.remove("torrentStats") else job.put("torrentStats",stats.encode())
            if(status==DownloadManager.STATUS_PAUSED || status==DownloadManager.STATUS_FAILED)
                terminal=JSONObject(job.toString())
            else check(store.mutateActive(idKey,id.toString()){job}){"Torrent removed or superseded."}
        }
        return try {
            check(GoTorrent.supported())
            val total=job.optLong("total")
            val title=job.optString("title")
            val initial=foreground(title,job.optLong("bytes"),total,"Checking torrent")
            setForegroundAsync(initial).get()
            val unmetered=job.optBoolean("unmetered")
            val waitingLabel=if(unmetered)"Waiting for unmetered network" else "Waiting for network"
            if(!networkReady(unmetered)) {
                check(!isStopped && store.read(idKey)!=null){"Torrent stopped."}
                if(TorrentJobs.paused(c,idKey)){
                    state(DownloadManager.STATUS_PAUSED,"Paused; verified files retained")
                    return Result.success()
                }
                state(DownloadManager.STATUS_PENDING,waitingLabel)
                return Result.retry()
            }
            startupPhase="metadata"
            val data=File(root,"metadata.torrent").readBytes()
            val preview=GoTorrent.parse(data)
            require(preview.hash==job.optString("torrentHash"))
            val ti=TorrentInfo(data)
            val priorities=job.getJSONObject("priorities")
            val selected=preview.files.filter { priorities.optInt(it.index.toString())>0 }
            require(selected.isNotEmpty())
            val stage=File(root,"pieces");stage.mkdirs()
            val original=if(TorrentInput.isMagnet(job.optString("url"))) AddTorrentParams.parseMagnetUri(job.optString("url")) else AddTorrentParams()
            publicSession=!preview.privateTorrent
            val hints=if(publicSession)(original.peers()+TorrentInput.peerHints(job.optString("url")).map{(host,port)->TcpEndpoint(host,port)}).distinct().take(16) else emptyList()
            var resources=resourceBudget()
            val resourceController=com.downbound.mobile.core.torrent.TorrentRuntimePolicy.BudgetController(resources)
            var budget=resources.peers
            val manualUp=job.optInt("upKib",256).coerceIn(0,102400)
            val autoUpload=job.optBoolean("adaptiveUpload",false) && manualUp==256
            val adaptive=com.downbound.mobile.core.torrent.AdaptiveTorrentPolicy()
            var currentUpload=manualUp
            fun startNative():TorrentHandle {
                nativeStartup=true
                startupPhase="native-session"
                val manager=SessionManager()
                session=manager
                val settings=GoTorrent.settings(job.optBoolean("utp",true))
                    .downloadRateLimit(job.optInt("downKib").coerceIn(0,102400)*1024)
                    .uploadRateLimit(currentUpload*1024)
                resources=resourceController.update(resourceBudget())
                budget=resources.peers
                settings.connectionsLimit(budget).maxQueuedDiskBytes(resources.diskBytes)
                settings.setEnableDht(publicSession)
                // Announce one tracker per tier only on bounded, verified public torrents.
                val trackerCount=(ti.trackers().size+original.trackers().size)
                val parallelTiers=GoTorrentPolicy.parallelTrackerTiers(publicSession,trackerCount)
                settings.setBoolean(settings_pack.bool_types.announce_to_all_tiers.swigValue(),parallelTiers)
                val preferPartials=GoTorrentPolicy.preferPartialPieces(publicSession,job.optBoolean("sequential"),ti.pieceLength())
                settings.setBoolean(settings_pack.bool_types.prioritize_partial_pieces.swigValue(),preferPartials)
                android.util.Log.i("GoTorrent","Piece policy prefer_partials="+preferPartials+" piece_bytes="+ti.pieceLength())
                android.util.Log.i("GoTorrent","Discovery policy parallel_tiers="+parallelTiers+" tracker_count="+trackerCount+" peer_budget="+budget)
                sessionNetwork=GoTorrentDiscovery.network(c)
                manager.start(GoTorrentDiscovery.params(settings,sessionNetwork,publicSession))
                startupPhase="native-listener"
                performance=GoTorrentPerformance(manager)
                startupPhase="checkpoint-restore"
                val restored=GoTorrentCheckpoint.restore(root,ti)
                val params=restored?:if(TorrentInput.isMagnet(job.optString("url"))) AddTorrentParams.parseMagnetUri(job.optString("url")) else AddTorrentParams()
                if(restored!=null)android.util.Log.i("GoTorrent","Resume checkpoint loaded")
                params.torrentInfo(ti)
                params.maxConnections(budget)
                if(original.trackers().isNotEmpty()) {
                    params.trackers(original.trackers());params.trackerTiers(original.trackerTiers())
                }
                if(hints.isNotEmpty())params.peers((params.peers()+hints).distinct().take(200))
                if(preview.privateTorrent)params.flags(params.flags().or_(TorrentFlags.DISABLE_DHT).or_(TorrentFlags.DISABLE_PEX).or_(TorrentFlags.DISABLE_LSD))
                params.savePath(stage.absolutePath)
                params.filePriorities(Array(ti.numFiles()){i->when(priorities.optInt(i.toString())){1->Priority.NORMAL;2->Priority.SIX;3->Priority.SEVEN;else->Priority.IGNORE}})
                var flags=params.flags().and_(TorrentFlags.AUTO_MANAGED.inv()).and_(TorrentFlags.SEED_MODE.inv()).and_(TorrentFlags.UPLOAD_MODE.inv()).and_(TorrentFlags.STOP_WHEN_READY.inv()).or_(TorrentFlags.PAUSED)
                flags=flags.and_(TorrentFlags.SEQUENTIAL_DOWNLOAD.inv())
                if(job.optBoolean("sequential"))flags=flags.or_(TorrentFlags.SEQUENTIAL_DOWNLOAD)
                params.flags(flags)
                startupPhase="native-add"
                val ec=error_code()
                val h=TorrentHandle(manager.swig().add_torrent(params.swig(),ec))
                check(ec.value()==0 && h.isValid){"Could not start torrent: "+ec.message()}
                currentHandle=h
                startupPhase="native-resume"
                checkpoint=GoTorrentCheckpoint(root,manager)
                h.resume()
                hints.forEach{peer->runCatching{h.swig().connect_peer(peer.swig())}}
                if(job.optBoolean("firstLast"))selected.filter{it.size>0}.forEach{
                    val offset=ti.files().fileOffset(it.index)
                    h.piecePriority((offset/ti.pieceLength()).toInt(),Priority.SEVEN)
                    h.piecePriority(((offset+it.size-1)/ti.pieceLength()).toInt(),Priority.SEVEN)
                }
                nativeStartup=false
                startupPhase="transfer"
                job.put("nativeStartFailures",0)
                return h
            }
            fun closeNative():Long {
                var retained=job.optLong("bytes").coerceIn(0,total)
                currentHandle?.let{h->
                    h.pause();h.flushCache()
                    checkpoint?.save(h,wait=true)
                    retained=h.status().totalWantedDone().coerceIn(0,total)
                }
                checkpoint?.close();checkpoint=null
                performance?.close();performance=null
                GoTorrentDiscovery.remember(session,sessionNetwork,GoTorrentDiscovery.network(c),publicSession)
                session?.stop();session=null;currentHandle=null
                return retained
            }
            var handle=startNative()
            var lastProgress=System.nanoTime()
            var lastBytes=-1L
            var lastNotify=0L
            var lastCheckpoint=android.os.SystemClock.elapsedRealtime()
            var lastAnnounce=lastCheckpoint
            var lastRecovery=lastCheckpoint
            var recoveryAttempts=0
            var announceAttempts=0
            var lastBudgetCheck=lastCheckpoint
            val etaEstimator=GoTorrentEta()
            state(DownloadManager.STATUS_RUNNING,"Connecting to peers")
            while(true) {
                check(!isStopped && store.read(idKey)!=null){"Torrent stopped."}
                if(TorrentJobs.paused(c,idKey)){
                    val pausedBytes=closeNative()
                    state(DownloadManager.STATUS_PAUSED,"Paused; verified files retained",pausedBytes,total)
                    return Result.success()
                }
                val currentNetwork=GoTorrentDiscovery.network(c)
                if(!networkReady(unmetered) || (sessionNetwork!=null && currentNetwork!=sessionNetwork)) {
                    val retained=closeNative()
                    state(DownloadManager.STATUS_PENDING,if(currentNetwork!=null && networkReady(unmetered))"Network changed; resuming verified pieces" else waitingLabel,retained,total)
                    android.util.Log.i("GoTorrent","Network unavailable; checkpoint retained, slot released")
                    return Result.retry()
                }
                val s=handle.status()
                check(!s.errorCode().isError){"Torrent engine: "+s.errorCode().message()}
                val bytes=s.totalWantedDone().coerceIn(0,total)
                if(bytes>lastBytes){lastBytes=bytes;lastProgress=System.nanoTime();recoveryAttempts=0}
                val rate=s.downloadPayloadRate().coerceAtLeast(0)
                val now=android.os.SystemClock.elapsedRealtime()
                val eta=etaEstimator.update(rate.toLong(),now,total,bytes)
                val overhead=performance?.sample(handle,now,bytes,rate,job.optBoolean("utp",true))
                if(overhead!=null){
                    val cm=c.getSystemService(android.net.ConnectivityManager::class.java)
                    val next=if(autoUpload)adaptive.uploadLimit(now,true,!cm.isActiveNetworkMetered,budget<160,overhead,rate) else manualUp
                    if(next!=currentUpload){
                        session?.applySettings(SettingsPack().uploadRateLimit(next*1024));currentUpload=next
                        android.util.Log.i("GoTorrent","Adaptive upload cap KiB/s="+next)
                    }
                    if(adaptive.discoveryDue(now,publicSession,s.state().toString().contains("CHECK",true),s.isFinished,
                        rate,s.numPeers())){
                        handle.forceReannounce();handle.forceDHTAnnounce()
                        android.util.Log.i("GoTorrent","Bounded slow-swarm discovery refresh")
                    }
                }
                val phase=when {
                    s.isFinished && bytes>=total -> "Finishing download"
                    s.state().toString().contains("CHECK",true)->"Checking pieces"
                    rate>0->"Downloading"
                    s.numPeers()==0->"Finding peers"
                    else->"Waiting for pieces"
                }
                val stats=GoTorrentStats(phase,rate.toLong(),s.uploadPayloadRate().coerceAtLeast(0).toLong(),
                    s.numPeers().coerceAtLeast(0),s.numSeeds().coerceAtLeast(0),s.listPeers().coerceAtLeast(0),
                    s.listSeeds().coerceAtLeast(0),s.connectCandidates().coerceAtLeast(0),s.numComplete().takeIf{it>=0},
                    s.numIncomplete().takeIf{it>=0},eta,
                    if(publicSession)session?.dhtNodes()?.coerceAtLeast(0L) else null,s.hasIncoming())
                val detail=phase+" | Down "+rate/1024+" KiB/s | Up "+stats.upBps/1024+" KiB/s | "+stats.peers+" peers | "+stats.seeds+" seeds"+(eta?.let{" | ETA "+GoTorrentPolicy.etaLabel(it)}?:"")
                if(now-lastBudgetCheck>=30000){
                    val next=resourceController.update(resourceBudget())
                    if(next!=resources){
                        session?.applySettings(SettingsPack().connectionsLimit(next.peers).maxQueuedDiskBytes(next.diskBytes))
                        handle.swig().set_max_connections(next.peers)
                        resources=next;budget=next.peers
                        android.util.Log.i("GoTorrent","Resource budget peers="+budget+" disk_bytes="+next.diskBytes)
                    }
                    lastBudgetCheck=now
                }
                val stalledMillis=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-lastProgress)
                if(!(s.isFinished && bytes==total) && (stalledMillis>=TimeUnit.MINUTES.toMillis(120) || (stalledMillis>=TimeUnit.MINUTES.toMillis(30) && rate<=0))){
                    val retained=closeNative()
                    state(DownloadManager.STATUS_PENDING,"Waiting for available peers; automatic retry",retained,total)
                    return Result.retry()
                }
                if(GoTorrentPolicy.shouldReconnect(stalledMillis,now-lastRecovery,recoveryAttempts,rate,
                    s.state().toString().contains("CHECK",true),s.isFinished || bytes>=total)) {
                    val retained=closeNative()
                    state(DownloadManager.STATUS_RUNNING,"Reconnecting to peers; verified pieces retained",retained,total)
                    recoveryAttempts=(recoveryAttempts+1).coerceAtMost(2)
                    android.util.Log.i("GoTorrent","Stale transfer; rebuilding native session")
                    handle=startNative()
                    lastRecovery=android.os.SystemClock.elapsedRealtime()
                    lastAnnounce=lastRecovery
                    lastCheckpoint=lastRecovery
                    etaEstimator.reset()
                    continue
                }
                if(now-lastCheckpoint>=15000 && handle.needSaveResumeData()) {
                    checkpoint?.save(handle);lastCheckpoint=now
                }
                if(s.numPeers()>0)announceAttempts=0
                if(s.numPeers()==0 && now-lastAnnounce>=GoTorrentPolicy.discoveryRetryMillis(announceAttempts)) {
                    // The default libtorrent flags respect tracker minimum announce intervals.
                    handle.forceReannounce()
                    if(publicSession)handle.forceDHTAnnounce()
                    hints.forEach{peer->runCatching{handle.swig().connect_peer(peer.swig())}}
                    lastAnnounce=now
                    announceAttempts=(announceAttempts+1).coerceAtMost(3)
                }
                if(now-lastNotify>=1500){
                    // Accurate counters include partial blocks. Keep them separate from completed-piece state.
                    val received=if(!s.isFinished)GoTorrentPolicy.receivedProgress(bytes,
                        handle.status(TorrentHandle.QUERY_ACCURATE_DOWNLOAD_COUNTERS).totalWantedDone(),total) else bytes
                    state(DownloadManager.STATUS_RUNNING,detail,bytes,total,stats.copy(receivedBytes=received))
                    val info=foreground(title,received,total,detail);c.getSystemService(NotificationManager::class.java).notify(info.notificationId,info.notification)
                    lastNotify=now
                }
                if(s.isFinished && bytes==total)break
                Thread.sleep(500)
            }
            val seedMinutes=job.optInt("seedMinutes").coerceIn(0,60)
            if(seedMinutes>0) {
                val end=android.os.SystemClock.elapsedRealtime()+seedMinutes*60000L
                while(!isStopped && !TorrentJobs.paused(c,idKey) && store.read(idKey)!=null && android.os.SystemClock.elapsedRealtime()<end) {
                    if(!networkReady(unmetered)){handle.pause();break}
                    val s=handle.status()
                    val stats=GoTorrentStats("Seeding",0,s.uploadPayloadRate().coerceAtLeast(0).toLong(),s.numPeers().coerceAtLeast(0),s.numSeeds().coerceAtLeast(0),
                        s.listPeers().coerceAtLeast(0),s.listSeeds().coerceAtLeast(0),s.connectCandidates().coerceAtLeast(0),s.numComplete().takeIf{it>=0},s.numIncomplete().takeIf{it>=0},null)
                    val seedDetail="Seeding | "+GoTorrentStats.rate(stats.upBps)
                    state(DownloadManager.STATUS_RUNNING,seedDetail,total,total,stats)
                    val info=foreground(title,total,total,seedDetail);c.getSystemService(NotificationManager::class.java).notify(info.notificationId,info.notification)
                    Thread.sleep(2000)
                }
            }
            closeNative()
            check(!isStopped && store.read(idKey)!=null)
            if(TorrentJobs.paused(c,idKey)) {
                state(DownloadManager.STATUS_PAUSED,"Paused; verified files retained",total,total)
                return Result.success()
            }
            state(DownloadManager.STATUS_RUNNING,"Saving verified files",total,total)
            val published=JSONArray()
            val journal=GoTorrentExportJournal(c,root)
            selected.forEach { file ->
                check(!isStopped && store.read(idKey)!=null && !TorrentJobs.paused(c,idKey)){"Transfer interrupted"}
                val source=File(stage,file.path).canonicalFile
                check(source.path.startsWith(stage.canonicalPath+File.separator) && source.isFile && source.length()==file.size){"Verified file is missing."}
                val uri=journal.reuse(file.index,source){isStopped || TorrentJobs.paused(c,idKey) || store.read(idKey)==null}?:publish(source,file.path,preview.name,{u->journal.record(file.index,u)},{isStopped || TorrentJobs.paused(c,idKey) || store.read(idKey)==null})
                exported.add(uri)
                published.put(JSONObject().put("name",file.path).put("uri",uri.toString()).put("size",file.size))
            }
            check(!isStopped && store.read(idKey)!=null && !TorrentJobs.paused(c,idKey)){"Transfer interrupted"}
            job.put("uri",exported.first().toString()).put("mime",mime(selected.first().path)).put("files",published)
            state(DownloadManager.STATUS_SUCCESSFUL,"",total,total)
            runCatching{GoCompletionNotice.post(c,idKey,job,title,total,mime(selected.first().path))}
            root.deleteRecursively()
            Result.success()
        } catch(e:LinkageError) {
            android.util.Log.e("GoTorrent","Worker linkage failure phase="+startupPhase+" type="+e.javaClass.simpleName)
            if(store.read(idKey)!=null)runCatching{state(DownloadManager.STATUS_FAILED,"Torrent engine unavailable on this device.")}
            Result.failure()
        } catch(e:Exception) {
            android.util.Log.w("GoTorrent","Worker failure phase="+startupPhase+" type="+e.javaClass.simpleName)
            if(backgroundStartDenied(e)){
                if(store.read(idKey)!=null)runCatching{state(DownloadManager.STATUS_PAUSED,"Android restricted background restart. Open Downbound and resume.")}
                Result.success()
            } else if(store.read(idKey)!=null && TorrentJobs.paused(c,idKey)) {
                runCatching{state(DownloadManager.STATUS_PAUSED,"Paused; verified files retained")}
                Result.success()
            } else if(isStopped || e is InterruptedException) {
                if(store.read(idKey)!=null)runCatching{state(DownloadManager.STATUS_PENDING,"Interrupted; waiting to resume")}
                Result.retry()
            } else if(nativeStartup && store.read(idKey)!=null &&
                com.downbound.mobile.core.torrent.TorrentRuntimePolicy.retryStartup(job.optInt("nativeStartFailures",0),
                    e !is IllegalArgumentException && e !is SecurityException && e !is java.io.IOException)) {
                job.put("nativeStartFailures",job.optInt("nativeStartFailures",0)+1)
                state(DownloadManager.STATUS_PENDING,"Native startup interrupted; automatic retry")
                Result.retry()
            } else {
                if(store.read(idKey)!=null)runCatching{state(DownloadManager.STATUS_FAILED,(e.message?:"Torrent failed").replace(Regex("(?:https?://|magnet:)\\S+"),"[link]").take(200))}
                Result.failure()
            }
        } finally {
            runCatching{currentHandle?.let{h->h.pause();checkpoint?.save(h,wait=true)}}
            runCatching{checkpoint?.close()}
            runCatching{performance?.close()}.onFailure{android.util.Log.w("GoTorrentPerf","Listener cleanup failed: "+it.javaClass.simpleName)}
            runCatching{GoTorrentDiscovery.remember(session,sessionNetwork,GoTorrentDiscovery.network(c),publicSession)}
            runCatching{session?.stop()}
            // Visible exports remain user-owned; a journal prevents duplicates on retry.
            if(store.read(idKey)==null)root.deleteRecursively()
            try { TorrentJobs.finish(c,idKey,id.toString(),terminal) }
            finally { permits.release() }
        }
    }
    private fun mime(name:String)=android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.',"").lowercase())?:"application/octet-stream"
    private fun clean(name:String)=name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"),"_").take(120).trim('.',' ').ifBlank{"Torrent"}
    private fun publish(source:File,path:String,title:String,onAllocated:(Uri)->Unit,cancelled:()->Boolean):Uri {
        val sub=path.removePrefix("$title/").substringBeforeLast('/',"").split('/').filter{it.isNotBlank()}.joinToString("/"){clean(it)}
        val folder="Torrents/"+clean(title)+if(sub.isNotBlank()) "/$sub" else ""
        return GoDownloadDestination.publish(c,source,GoTorrentPolicy.safeExportName(clean(source.name),source.name),mime(source.name),folder,"torrent-$idKey",allowEmpty=true,onAllocated=onAllocated,cancelled=cancelled)
    }
}
