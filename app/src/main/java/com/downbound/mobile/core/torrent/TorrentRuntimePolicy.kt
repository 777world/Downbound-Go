package com.downbound.mobile.core.torrent

/** Pure policy: resource constraints override performance, with delayed recovery. */
internal object TorrentRuntimePolicy {
    const val MAX_START_RETRIES = 3
    private const val MIB = 1024 * 1024
    data class Budget(val peers: Int, val diskBytes: Int)
    fun budget(active: Int, lowRam: Boolean, lowMemory: Boolean, thermal: Boolean,
               available: Long, threshold: Long): Budget {
        val nearLimit = threshold > 0 && available >= 0 &&
            (available <= threshold || available / 2 <= threshold)
        return when {
            lowMemory || thermal || nearLimit -> Budget(48, 8 * MIB)
            lowRam -> Budget(64, 12 * MIB)
            active > 1 -> Budget(100, 16 * MIB)
            else -> Budget(160, 16 * MIB)
        }
    }
    fun retryStartup(previousFailures: Int, recoverable: Boolean): Boolean =
        recoverable && previousFailures in 0 until MAX_START_RETRIES

    /** Limit increases require three healthy observations; reductions are immediate. */
    class BudgetController(initial: Budget) {
        private var current = initial
        private var healthy = 0
        fun update(target: Budget): Budget {
            if (target.peers < current.peers || target.diskBytes < current.diskBytes) {
                current = target
                healthy = 0
            } else if (target != current) {
                healthy++
                if (healthy >= 3) {
                    current = target
                    healthy = 0
                }
            } else healthy = 0
            return current
        }
    }
}
