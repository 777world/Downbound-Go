package com.downbound.mobile

import android.app.Instrumentation
import android.app.Activity
import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import com.yausername.ffmpeg.FFmpeg
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Explicit QA APK only; never included in the shipping APK. Run only on a disposable emulator. */
class ExportQaInstrumentation:Instrumentation() {
    private var phase=""
    override fun onCreate(arguments:Bundle?) {
        super.onCreate(arguments)
        phase=arguments?.getString("phase").orEmpty()
        start()
    }
    override fun onStart() {
        val result=Bundle()
        try {
            check(android.os.Build.VERSION.SDK_INT>=29)
            val c=targetContext
            // Only this isolated synthetic-media test is approved for physical-device QA.
            // All existing export and torrent phases retain their emulator-only guard.
            if(phase=="native-mux") {
                val summary=NativeMuxQa.run(context,c)
                result.putString("stream","\nNATIVE_MUX_QA_PASS "+summary+"\n")
                finish(Activity.RESULT_OK,result)
                return
            }
            check(android.os.Build.FINGERPRINT.contains("generic",true) ||
                android.os.Build.PRODUCT.contains("sdk",true)){"QA requires Android emulator"}
            val manifest=File(c.noBackupFilesDir,"qa-export-journal-state.json")
            when(phase) {
                "prepare"->prepare(c,manifest)
                "verify"->verify(c,manifest)
                "torrent-prepare"->TorrentExportQa.prepare(c)
                "torrent-verify"->TorrentExportQa.verify(c)
                "torrent-lifecycle"->TorrentLifecycleQa.verify(c)
                "torrent-folder"->TorrentFolderQa.verify(c)
                "ffmpeg-native"->ffmpegNative(c)
                else->error("Specify prepare, verify, or ffmpeg-native")
            }
            result.putString("stream","\nEXPORT_QA_"+phase.uppercase()+"_PASS\n")
            finish(Activity.RESULT_OK,result)
        } catch(t:Throwable) {
            result.putString("stream","\nEXPORT_QA_"+phase.uppercase()+"_FAIL "+t.javaClass.simpleName+": "+t.message+"\n")
            finish(Activity.RESULT_CANCELED,result)
        }
    }
    private fun prepare(c:Context,manifest:File) {
        check(!manifest.exists()){"Previous QA fixture exists; do not overwrite it"}
        val store=AVStore(c)
        val ids=(1..3).map { -(UUID.randomUUID().mostSignificantBits and Long.MAX_VALUE).coerceAtLeast(1L) }
        val tag=UUID.randomUUID().toString()
        val work=UUID.randomUUID().toString()
        val data=ByteArray(8192){(it%239).toByte()}
        val source=File(c.cacheDir,"qa-export-"+tag+".bin").apply{writeBytes(data)}
        val mime="application/octet-stream"
        val state=JSONObject().put("tag",tag).put("work",work)
        fun job(id:Long){
            check(store.read(id)==null)
            store.put(id,JSONObject().put("status",DownloadManager.STATUS_RUNNING).put("work",work).put("title","QA export "+tag))
        }
        fun publish(id:Long,suffix:String):Uri {
            job(id)
            return GoDownloadDestination.publish(c,source,"qa-export-"+tag+"-"+suffix+".bin",mime,legacyId="qa",
                onAllocated={check(store.recordMedia(id,work,GoExportRecord(it.toString(),data.size.toLong(),mime)))},
                onPrepared={uri,sha->check(store.recordMedia(id,work,GoExportRecord(uri.toString(),data.size.toLong(),mime,sha)))})
        }
        val complete=publish(ids[0],"published")
        job(ids[1])
        val pending=c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME,"qa-export-"+tag+"-pending.bin")
            put(MediaStore.MediaColumns.RELATIVE_PATH,GoDownloadDestination.relativePath())
            put(MediaStore.MediaColumns.MIME_TYPE,mime)
            put(MediaStore.MediaColumns.IS_PENDING,1)
        })?:error("Could not allocate pending fixture")
        check(store.recordMedia(ids[1],work,GoExportRecord(pending.toString(),data.size.toLong(),mime)))
        c.contentResolver.openOutputStream(pending)!!.use{it.write(data,0,17)}
        val tampered=publish(ids[2],"tampered")
        c.contentResolver.openOutputStream(tampered,"w")!!.use{it.write(ByteArray(data.size){42})}
        state.put("publishedId",ids[0]).put("publishedUri",complete.toString())
            .put("pendingId",ids[1]).put("pendingUri",pending.toString())
            .put("tamperedId",ids[2]).put("tamperedUri",tampered.toString())
        java.io.FileOutputStream(manifest).use{it.write(state.toString().toByteArray());it.fd.sync()}
        source.delete()
    }
    private fun verify(c:Context,manifest:File) {
        val state=JSONObject(manifest.readText())
        val store=AVStore(c)
        val completed=state.getLong("publishedId")
        val pending=state.getLong("pendingId")
        val tampered=state.getLong("tamperedId")
        val work=state.getString("work")
        val completeUri=Uri.parse(state.getString("publishedUri"))
        val pendingUri=Uri.parse(state.getString("pendingUri"))
        val tamperedUri=Uri.parse(state.getString("tamperedUri"))
        // Check every fixture belongs to this test before touching it.
        for(id in listOf(completed,pending,tampered)) {
            check(store.read(id)?.optString("work")==work)
        }
        val recovered=GoMediaExportJournal.recover(c,store,completed)
        check(recovered?.uri==completeUri && recovered.bytes==8192L){"Published recovery failed"}
        check(store.mutateActive(completed,work){it.put("status",DownloadManager.STATUS_SUCCESSFUL).put("uri",completeUri.toString())})
        check(store.pendingMedia(completed)==null){"Completed journal not cleared"}
        check(GoMediaExportJournal.recover(c,store,pending)==null && store.pendingMedia(pending)==null){"Pending recovery failed"}
        check(runCatching{c.contentResolver.openInputStream(pendingUri)?.use{it.read()}}.getOrNull()==null){"Pending fixture still exists"}
        check(runCatching{GoMediaExportJournal.recover(c,store,tampered)}.isFailure){"Same-size tampering accepted"}
        store.delete(tampered)
        check(GoMediaExportJournal.cleanupAbandoned(c,store,tampered)){"Abandoned cleanup failed"}
        check(c.contentResolver.openInputStream(tamperedUri)?.use{it.read()}==42){"Published fixture not preserved"}
        // Delete only the two published files created by prepare, never other rows.
        c.contentResolver.delete(completeUri,null,null)
        c.contentResolver.delete(tamperedUri,null,null)
        store.delete(completed);store.delete(pending)
        check(manifest.delete())
    }

    /** Loads the exact FFmpeg payload and exercises native plugin discovery/linking. */
    private fun ffmpegNative(c: Context) {
        val app = c.applicationContext
        FFmpeg.init(app)
        val nativeDir = File(app.applicationInfo.nativeLibraryDir)
        val ffmpeg = File(nativeDir, "libffmpeg.so")
        val cxx = File(nativeDir, "libc++_shared.so")
        val ffmpegLibDir = File(app.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/lib")
        check(ffmpeg.isFile) { "FFmpeg launcher is missing." }
        check(cxx.isFile) { "libc++_shared.so is missing from the app native library directory." }
        check(File(ffmpegLibDir, "librubberband.so").isFile) { "FFmpeg rubberband plugin was not extracted." }
        check(File(ffmpegLibDir, "libwebp.so").isFile) { "Patched WebP plugin was not extracted." }

        val process = ProcessBuilder(ffmpeg.absolutePath, "-filters")
            .redirectErrorStream(true)
            .apply {
                environment()["LD_LIBRARY_PATH"] =
                    ffmpegLibDir.absolutePath + ":" + nativeDir.absolutePath
            }
            .start()
        val output = StringBuilder()
        val reader = Thread {
            process.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    if (output.length < 2_000_000) output.append(line).append('\n')
                }
            }
        }
        reader.start()
        if (!process.waitFor(20, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            reader.join(1_000)
            error("FFmpeg native smoke test timed out.")
        }
        reader.join(5_000)
        val text = output.toString()
        check(process.exitValue() == 0) {
            "FFmpeg native loader failed (exit ${process.exitValue()}): " + text.takeLast(4_000)
        }
        check(text.contains("rubberband", ignoreCase = true)) {
            "FFmpeg did not expose the rubberband filter. Output: " + text.takeLast(4_000)
        }
    }
}
