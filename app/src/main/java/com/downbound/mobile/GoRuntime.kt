package com.downbound.mobile

import androidx.core.content.edit

import android.content.Context
import android.os.Build
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

internal class GoRuntimeFailure(message:String,cause:Throwable):IOException(message,cause)

/** Reports only local runtime stages and fixed diagnostic codes, never source URLs or cookies. */
internal object GoRuntime {
    private const val REVISION=3
    private fun prefs(c:Context)=c.getSharedPreferences("go_runtime_health",0)
    fun stage(c:Context,value:String) {
        prefs(c).edit { putString("stage",value).remove("failure") }
    }
    fun prepare(c:Context,python:File,bin:File):Boolean {
        check(bin.isDirectory){"Extractor runtime directory missing"}
        val archive=File(bin,"libpython.zip.so")
        check(archive.isFile && archive.length()>1000000){"Extractor runtime archive missing"}
        val required=listOf("usr/lib/libpython3.14.so","usr/lib/python3.14/os.py","usr/etc/tls/cert.pem")
        val prefs=prefs(c)
        val repair=!python.isDirectory || prefs.getInt("revision",0)!=REVISION || required.any{!File(python,it).isFile || File(python,it).length()<100}
        if(repair) {
            prefs.edit().remove("verified_stamp").commit()
            if(python.exists())check(python.deleteRecursively()){"Extractor runtime repair failed"}
        }
        if(prefs.getInt("revision",0)!=REVISION)prefs.edit().putInt("revision",REVISION).commit()
        return repair
    }
    private fun stamp(c:Context):String {
        val packageInfo=c.packageManager.getPackageInfo(c.packageName,0)
        val binary=File(c.noBackupFilesDir,"youtubedl-android/yt-dlp/yt-dlp")
        return listOf(REVISION,packageInfo.lastUpdateTime,Build.FINGERPRINT,c.applicationInfo.nativeLibraryDir,
            AVYtdlpUpdates.version(c),binary.length(),binary.lastModified()).joinToString("|")
    }
    fun verified(c:Context)=prefs(c).getString("verified_stamp",null)==stamp(c)
    fun markVerified(c:Context){prefs(c).edit().putString("verified_stamp",stamp(c)).commit()}
    fun probe(c:Context,python:File,bin:File) {
        val executable=File(bin,"libpython.so")
        if(!executable.canExecute()) throw IOException("Cannot run program: error=13, Permission denied")
        val output=java.io.ByteArrayOutputStream(8192)
        var process:Process?=null
        var reader:Thread?=null
        try {
            val pb=ProcessBuilder(executable.absolutePath,"-c","import ssl, sqlite3, ctypes; print('DOWNBOUND_RUNTIME_OK')")
                .redirectErrorStream(true)
            pb.environment().apply {
                put("LD_LIBRARY_PATH",File(python,"usr/lib").absolutePath+":"+bin.absolutePath)
                put("PYTHONHOME",File(python,"usr").absolutePath)
                put("SSL_CERT_FILE",File(python,"usr/etc/tls/cert.pem").absolutePath)
                put("OPENSSL_MODULES",File(python,"usr/lib/ossl-modules").absolutePath)
                put("TMPDIR",c.cacheDir.absolutePath)
            }
            val started=pb.start()
            process=started
            // Drain both streams on API 25 as well as newer Android, without unbounded buffering.
            reader=Thread {
                runCatching {
                    started.inputStream.use { input ->
                        val buffer=ByteArray(4096)
                        while(true) {
                            val n=input.read(buffer)
                            if(n<0)break
                            val keep=minOf(n,8192-output.size())
                            if(keep>0)output.write(buffer,0,keep)
                        }
                    }
                }
            }.apply { isDaemon=true; name="go-runtime-probe"; start() }
            val finished=if(Build.VERSION.SDK_INT>=26) process.waitFor(20,TimeUnit.SECONDS) else {
                val deadline=android.os.SystemClock.elapsedRealtime()+20000
                while(android.os.SystemClock.elapsedRealtime()<deadline) {
                    if(runCatching{process.exitValue()}.isSuccess)break
                    Thread.sleep(50)
                }
                runCatching{process.exitValue()}.isSuccess
            }
            check(finished){"Extractor runtime probe timeout"}
            reader.join(2000)
            check(!reader.isAlive){"Extractor runtime output timeout"}
            val detail=output.toString("UTF-8")
            check(process.exitValue()==0 && detail.contains("DOWNBOUND_RUNTIME_OK")){"Python runtime probe: "+detail.take(1000)}
        } finally {
            process?.destroy()
            runCatching { process?.inputStream?.close() }
            reader?.interrupt()
        }
    }
    fun failure(c:Context,e:Throwable):GoRuntimeFailure {
        val raw=generateSequence(e){it.cause?.takeIf{next->next!==it}}.take(6).joinToString(" "){it.message.orEmpty()}.lowercase()
        val code=when {
            "error=13" in raw || "permission denied" in raw -> "EXEC_DENIED"
            "error=2" in raw || "no such file" in raw -> "FILE_MISSING"
            "cannot link executable" in raw || "library" in raw && "not found" in raw -> "LINKER"
            "exec format" in raw -> "ABI"
            "no space" in raw -> "STORAGE"
            "timeout" in raw -> "TIMEOUT"
            "integrity" in raw || "version mismatch" in raw -> "VERSION"
            "modulenotfounderror" in raw || "importerror" in raw -> "PYTHON_IMPORT"
            e is LinkageError -> "JAVA_LINKAGE"
            else -> "INIT"
        }
        val p=prefs(c)
        val step=p.getString("stage","startup")
        p.edit { putString("failure",code).remove("verified_stamp") }
        android.util.Log.w("AVEngine","Runtime diagnostic stage="+step+" code="+code)
        return GoRuntimeFailure("yt-dlp runtime: "+step+" / "+code,e)
    }
    fun report(c:Context):String {
        val p=prefs(c)
        val dir=File(c.applicationInfo.nativeLibraryDir)
        val python=File(dir,"libpython.so")
        return "Android API "+Build.VERSION.SDK_INT+" | ABI "+Build.SUPPORTED_ABIS.joinToString(",")+
            "\nStage: "+p.getString("stage","Not tested")+
            "\nResult: "+(p.getString("failure",null)?:if(p.getString("stage","")=="ready")"OK" else "Pending")+
            "\nPython present: "+python.isFile+" | executable: "+python.canExecute()+
            "\nInternal install: "+(!c.applicationInfo.sourceDir.startsWith("/mnt/asec/"))+
            "\nyt-dlp: "+AVYtdlpUpdates.version(c)
    }
}
