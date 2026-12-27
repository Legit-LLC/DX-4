package com.legitllc.dx4.radio

/**
 * Pure timing gate for a future radio transport.
 *
 * Pass SystemClock.elapsedRealtime() values. Wall-clock time is unsuitable
 * because user/device clock changes must not bypass the transmission interval.
 * This class does not key PTT or stop audio; the transport must call
 * mustStop() continuously and physically stop output when it returns true.
 */
class TransmissionGate(
    val maximumBurstMs: Long = MAXIMUM_BURST_MS,
    val minimumStartIntervalMs: Long = MINIMUM_START_INTERVAL_MS,
    initialLastStartMs: Long? = null,
    private val onStart: ((Long) -> Unit)? = null
) {
    data class CompletedBurst(
        val durationMs: Long,
        val exceededMaximum: Boolean
    )

    private var lastStartMs: Long? = initialLastStartMs
    private var activeStartMs: Long? = null

    init {
        require(maximumBurstMs > 0) { "maximumBurstMs must be positive" }
        require(initialLastStartMs == null || initialLastStartMs >= 0) {
            "initialLastStartMs must be nonnegative"
        }
        require(minimumStartIntervalMs >= maximumBurstMs) {
            "minimumStartIntervalMs must be >= maximumBurstMs"
        }
    }

    @Synchronized
    fun tryBegin(nowElapsedMs: Long): Boolean {
        require(nowElapsedMs >= 0) { "elapsed time must be nonnegative" }
        if (activeStartMs != null) return false
        val previous = lastStartMs
        if (previous != null) {
            if (nowElapsedMs < previous) return false
            if (nowElapsedMs - previous < minimumStartIntervalMs) return false
        }
        // Persist before granting the start so a storage failure fails closed.
        onStart?.invoke(nowElapsedMs)
        activeStartMs = nowElapsedMs
        lastStartMs = nowElapsedMs
        return true
    }

    /** True once the active burst has reached its hard duration ceiling. */
    @Synchronized
    fun mustStop(nowElapsedMs: Long): Boolean {
        val start = activeStartMs ?: return false
        return nowElapsedMs < start || nowElapsedMs - start >= maximumBurstMs
    }

    @Synchronized
    fun finish(nowElapsedMs: Long): CompletedBurst {
        val start = activeStartMs ?: error("no transmission is active")
        require(nowElapsedMs >= start) { "elapsed time cannot move backwards" }
        val duration = nowElapsedMs - start
        activeStartMs = null
        return CompletedBurst(duration, duration > maximumBurstMs)
    }

    @Synchronized
    fun isActive(): Boolean = activeStartMs != null

    companion object {
        const val MAXIMUM_BURST_MS = 1_000L
        const val MINIMUM_START_INTERVAL_MS = 30_000L
    }
}
