package com.downbound.mobile

import android.content.Context
import java.io.File

/** A job owns one durable staging directory; WorkManager generations only own the active writer. */
internal object GoStageFiles {
    fun root(context: Context, jobId: Long) =
        File(context.noBackupFilesDir, "av-stage/$jobId")

    private val jobLocks=Array(64){Any()}
    fun <T> withJobLock(jobId:Long, block:()->T):T =
        synchronized(jobLocks[Math.floorMod(jobId.hashCode(),jobLocks.size)]) { block() }

    // Only a contiguous, validator-bound native partial represents confirmed resumable bytes.
    // Parallel ranges preallocate their entire target; yt-dlp partials have different semantics.
    private fun checkpoint(stage:File) =
        GoHttpResume.peek(stage,null) ?: GoHttpResume.peek(File(stage,"native-attempt"),null)
    fun partialBytes(stage: File): Long = checkpoint(stage)?.first?.length() ?: 0L
    fun expectedTotal(stage: File): Long = checkpoint(stage)?.second?.total ?: -1L
}
