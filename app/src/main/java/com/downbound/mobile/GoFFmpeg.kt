package com.downbound.mobile

import android.content.Context
import java.io.File

/** Self-contained source-built executables; no extracted FFmpeg shared-library archive. */
internal object GoFFmpeg {
    fun requireReady(context: Context) {
        val bin = File(context.applicationInfo.nativeLibraryDir)
        for (name in listOf("libffmpeg.so", "libffprobe.so")) {
            val file = File(bin, name)
            check(file.isFile && file.canExecute()) { "Media processing runtime is unavailable." }
        }
    }
}
