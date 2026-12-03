package com.downbound.mobile

import java.io.File
import java.util.UUID

/** One extractor invocation owns its private outputs. Never resume an unpinned format across invocations. */
internal object GoExtractorStage {
    data class Attempt(val cached:File,val fresh:File)
    fun start(jobRoot:File):Attempt {
        val base=File(jobRoot,"extractor-attempts")
        check(base.mkdirs() || base.isDirectory){"Could not prepare extractor staging."}
        // Called under the job writer lock. Old subprocesses cannot share paths with this invocation.
        base.listFiles()?.filter{it.name.startsWith("run-")}?.forEach{it.deleteRecursively()}
        val run=File(base,"run-"+UUID.randomUUID())
        check(run.mkdir()){"Could not create isolated extractor attempt."}
        val cached=File(run,"cached")
        val fresh=File(run,"fresh")
        check(cached.mkdir() && fresh.mkdir()){"Could not create extractor output directories."}
        return Attempt(cached,fresh)
    }
    private val videoExtensions=setOf("mp4","webm","mkv","mov","flv","3gp","ts","m4v","avi","ogv","mpeg","mpg","f4v")
    fun completedFiles(target:File,subtitle:Boolean,audioOnly:Boolean):List<File> {
        val extensions=when { subtitle->setOf("vtt"); audioOnly->setOf("m4a"); else->videoExtensions }
        return target.listFiles()?.filter{it.isFile && it.length()>0 && !it.name.startsWith(".") &&
            it.extension.lowercase(java.util.Locale.ROOT) in extensions} ?: emptyList()
    }
}
