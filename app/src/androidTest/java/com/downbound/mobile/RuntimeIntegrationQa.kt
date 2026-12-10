package com.downbound.mobile

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Disposable emulator only. Exercises the runtime actually installed in the APK. */
internal object RuntimeIntegrationQa {
    fun run(testContext: Context, target: Context): String {
        AVEngine.initialize(target)
        val reported = YoutubeDL.execute(YoutubeDLRequest(emptyList<String>()).addOption("--version"), "qa-runtime-version").out.trim()
        check(reported == AVYtdlpUpdates.BUNDLED) { "Extractor version mismatch" }
        val nativeDir = File(target.applicationInfo.nativeLibraryDir)
        val root = File(target.noBackupFilesDir, "youtubedl-android")
        val prefix = File(root, "packages/python/usr")
        val extractor = File(root, "yt-dlp/yt-dlp")
        val staging = File(target.cacheDir, "qa-runtime-" + UUID.randomUUID())
        check(staging.mkdir())
        try {
            fun runNative(name: String, vararg args: String): String {
                val log = File(staging, "native.log")
                val process = ProcessBuilder(listOf(File(nativeDir, name).absolutePath) + args)
                    .redirectErrorStream(true).redirectOutput(log).directory(staging)
                    .apply {
                        environment()["LD_LIBRARY_PATH"] = File(prefix, "lib").absolutePath + ":" + nativeDir.absolutePath
                        environment()["PYTHONHOME"] = prefix.absolutePath
                        environment()["HOME"] = staging.absolutePath
                        environment()["TMPDIR"] = staging.absolutePath
                        environment()["SSL_CERT_FILE"] = File(prefix, "etc/tls/cert.pem").absolutePath
                        environment()["OPENSSL_MODULES"] = File(prefix, "lib/ossl-modules").absolutePath
                    }.start()
                try {
                    check(process.waitFor(45, TimeUnit.SECONDS)) { "Runtime smoke test timed out: " + name }
                    val result = log.readText().takeLast(8192)
                    check(process.exitValue() == 0) { name + ": " + result.takeLast(2000) }
                    return result
                } finally { if (process.isAlive) process.destroyForcibly() }
            }
            val py = runNative("libpython.so", "-c",
                "import sys,ssl,sqlite3,ctypes; assert sys.version_info[:3] == (3,14,10); print('CPYTHON_OK',ssl.OPENSSL_VERSION,sqlite3.sqlite_version)")
            check(py.contains("CPYTHON_OK"))
            check(runNative("libqjs.so", "-e", "console.log(6*7)").trim() == "42")
            val pp = runNative("libpython.so", "-c",
                "import sys;sys.path.insert(0,sys.argv[1]);from yt_dlp import YoutubeDL;from yt_dlp.postprocessor.ffmpeg import FFmpegPostProcessor;p=FFmpegPostProcessor(YoutubeDL({'ffmpeg_location':sys.argv[2],'quiet':True}));assert p.available and p.probe_available;print('YTDLP_FFMPEG_OK')",
                extractor.absolutePath, File(nativeDir, "libffmpeg.so").absolutePath)
            check(pp.contains("YTDLP_FFMPEG_OK"))
            return "Python=PASS QuickJS=PASS yt-dlp=PASS FFmpeg_discovery=PASS " + SourceFFmpegQa.run(testContext, target)
        } finally { check(staging.deleteRecursively()) }
    }
}
