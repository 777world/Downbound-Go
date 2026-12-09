package com.downbound.mobile

import android.content.Context
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Synthetic assets only, isolated from personal downloads and transfer state. */
internal object SourceFFmpegQa {
    fun run(testContext: Context, target: Context): String {
        GoFFmpeg.requireReady(target)
        val bin = File(target.applicationInfo.nativeLibraryDir)
        val dir = File(target.cacheDir, "ffmpeg-source-qa-" + UUID.randomUUID())
        check(dir.mkdir())
        try {
            fun run(name: String, vararg args: String): String {
                val log = File(dir, "process.log")
                val process = ProcessBuilder(listOf(File(bin, name).absolutePath) + args)
                    .directory(dir).redirectErrorStream(true).redirectOutput(log)
                    .apply { environment()["LD_LIBRARY_PATH"] = bin.absolutePath }
                    .start()
                try {
                    check(process.waitFor(30, TimeUnit.SECONDS)) { "Media test timed out" }
                    val output = log.readText().takeLast(8192)
                    check(process.exitValue() == 0) { "Media test failed: " + output.takeLast(1000) }
                    return output
                } finally { if (process.isAlive) process.destroyForcibly() }
            }
            fun expectedVersion(name: String): Boolean {
                val line = run("lib$name.so", "-version").lineSequence().firstOrNull().orEmpty()
                return line.startsWith("$name version 7.1.6 ") || line.startsWith("$name version bfc1195 ")
            }
            check(expectedVersion("ffmpeg"))
            check(expectedVersion("ffprobe"))
            for (name in listOf("video.mp4", "audio.m4a")) {
                testContext.assets.open("native-mux-qa/" + name).use { input ->
                    File(dir, name).outputStream().use { input.copyTo(it) }
                }
            }
            val start = System.nanoTime()
            run("libffmpeg.so", "-nostdin", "-v", "error", "-i", "video.mp4", "-i", "audio.m4a",
                "-map", "0:v:0", "-map", "1:a:0", "-c", "copy", "merged.mp4")
            val ms = (System.nanoTime() - start) / 1000000
            GoMediaIntegrity.verify(File(dir, "merged.mp4"), false, 64, 2000L, true)
            val probe = run("libffprobe.so", "-v", "error", "-show_entries", "stream=codec_name",
                "-of", "csv=p=0", "merged.mp4")
            check(probe.contains("h264") && probe.contains("aac"))
            run("libffmpeg.so", "-nostdin", "-v", "error", "-i", "merged.mp4", "-vn",
                "-c:a", "aac", "audio-only.m4a")
            check(File(dir, "audio-only.m4a").length() > 0)
            val audio = run("libffprobe.so", "-v", "error", "-show_entries", "stream=codec_name",
                "-of", "csv=p=0", "audio-only.m4a")
            check(audio.trim() == "aac")
            return "version=7.1.6 H264_AAC_merge=PASS AAC_extract=PASS mux_ms=$ms"
        } finally { check(dir.deleteRecursively()) }
    }
}
