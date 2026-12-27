package com.legitllc.dx4.modem

/**
 * Rolling-window adapter that turns continuous microphone chunks into
 * complete self-describing A0 payloads.
 *
 * The offline decoder is retried at a bounded interval while a 1.2-second
 * window is retained. The window is long enough for the maximum one-second
 * burst, its leading context, and the discriminator's 65-sample post-roll.
 */
class StreamingA0PacketReceiver(
    private val maximumWindowSamples: Int = 57_600,
    private val retryIntervalSamples: Int = 4_800
) {
    private var window = ShortArray(0)
    private var samplesSinceAttempt = 0

    init {
        require(maximumWindowSamples >= A0BurstCodec.SAMPLE_RATE_HZ + 65) {
            "maximumWindowSamples must hold a one-second burst and discriminator post-roll"
        }
        require(retryIntervalSamples > 0) { "retryIntervalSamples must be positive" }
    }

    val bufferedSamples: Int get() = window.size

    /** Return a decoded application-byte payload when a complete burst is found. */
    fun feed(pcm16: ShortArray): ByteArray? {
        if (pcm16.isEmpty()) return null
        val combined = ShortArray(window.size + pcm16.size)
        window.copyInto(combined)
        pcm16.copyInto(combined, window.size)
        window = if (combined.size > maximumWindowSamples) {
            combined.copyOfRange(combined.size - maximumWindowSamples, combined.size)
        } else combined
        samplesSinceAttempt += pcm16.size

        val minimumForHeader = (A0BurstCodec.PREAMBLE_SYMBOLS +
            LinkCodec.codedSymbolCount(2)) * A0BurstCodec.SAMPLES_PER_SYMBOL +
            65 + 4
        if (window.size < minimumForHeader || samplesSinceAttempt < retryIntervalSamples) {
            return null
        }
        samplesSinceAttempt = 0
        val decoded = try {
            A0BurstDecoder.decode(window)
        } catch (_: IllegalArgumentException) {
            return null
        }
        window = ShortArray(0)
        return decoded.payload
    }

    fun reset() {
        window = ShortArray(0)
        samplesSinceAttempt = 0
    }
}
