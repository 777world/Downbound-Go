package com.downbound.mobile.core.media

/** Pure, bounded online route selection; observations never authorize a source. */
internal object RouteDecision {
    const val REPROBE_MS: Long = 15L * 60 * 1000
    const val HISTORY_MS: Long = 24L * 60 * 60 * 1000
    private const val MIN_SAMPLES: Int = 2
    private const val MAX_SAMPLES: Int = 100000
    private const val MARGIN: Float = 0.08f

    data class Observation(val count: Int = 0, val score: Float = 0.5f, val at: Long = 0L)

    private fun fresh(observation: Observation, now: Long): Boolean =
        observation.count >= MIN_SAMPLES &&
            observation.score.isFinite() && observation.score in 0f..1f &&
            observation.at > 0L && observation.at <= now &&
            now - observation.at <= REPROBE_MS

    fun nativeFirst(native: Observation, extractor: Observation, now: Long): Boolean =
        !fresh(native, now) || !fresh(extractor, now) ||
            extractor.score < native.score + MARGIN

    fun update(prior: Observation, success: Boolean, elapsedMs: Long, now: Long): Observation {
        val valid = prior.count >= 0 && prior.score.isFinite() && prior.score in 0f..1f &&
            prior.at > 0L && prior.at <= now && now - prior.at <= HISTORY_MS
        val base = if (!valid) Observation() else if(now-prior.at>REPROBE_MS)
            prior.copy(count=prior.count.coerceIn(0,8),score=0.5f+(prior.score-0.5f)*0.75f)
        else prior
        val reward = if (success) 1f / (1f + elapsedMs.coerceAtLeast(0L) / 4000f) else 0f
        return Observation(base.count.coerceIn(0, MAX_SAMPLES - 1) + 1,
            base.score * 0.65f + reward * 0.35f, now)
    }
}
