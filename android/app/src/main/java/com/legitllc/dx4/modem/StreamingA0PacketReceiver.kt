package com.legitllc.dx4.modem

/**
 * Rolling-window adapter that turns continuous microphone chunks into
 * complete self-describing A0 payloads.
 *
 * The frequency discriminator runs incrementally across capture chunks.
 * Only preamble acquisition, sequence detection, and packet decoding are
 * retried over the bounded 1.2-second window; the Hilbert FIR is not
 * recalculated from the start of the window on every retry.
 */
class StreamingA0PacketReceiver(
    private val maximumWindowSamples: Int = 57_600,
    private val retryIntervalSamples: Int = 4_800
) {
    private var discriminator = newDiscriminator()
    private var windowStartSample = 0L
    private var window = ShortArray(0)
    private var frequencyWindow = DoubleArray(0)
    private var availableWindow = BooleanArray(0)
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

        val baseStart = windowStartSample
        val combinedLength = window.size + pcm16.size
        val combinedPcm = ShortArray(combinedLength)
        val combinedFrequencies = DoubleArray(combinedLength)
        val combinedAvailable = BooleanArray(combinedLength)
        window.copyInto(combinedPcm)
        pcm16.copyInto(combinedPcm, window.size)
        frequencyWindow.copyInto(combinedFrequencies)
        availableWindow.copyInto(combinedAvailable)

        val normalized = DoubleArray(pcm16.size) { pcm16[it] / 32768.0 }
        val frequencyChunk = discriminator.feed(normalized)
        for (i in frequencyChunk.frequencyHz.indices) {
            val localIndex = frequencyChunk.sampleIndices[i] - baseStart
            if (localIndex >= 0L && localIndex < combinedLength.toLong()) {
                val index = localIndex.toInt()
                combinedFrequencies[index] = frequencyChunk.frequencyHz[i]
                combinedAvailable[index] = true
            }
        }

        val drop = (combinedLength - maximumWindowSamples).coerceAtLeast(0)
        window = combinedPcm.copyOfRange(drop, combinedLength)
        frequencyWindow = combinedFrequencies.copyOfRange(drop, combinedLength)
        availableWindow = combinedAvailable.copyOfRange(drop, combinedLength)
        windowStartSample = baseStart + drop
        samplesSinceAttempt += pcm16.size

        val minimumForHeader = (A0BurstCodec.PREAMBLE_SYMBOLS +
            LinkCodec.codedSymbolCount(2)) * A0BurstCodec.SAMPLES_PER_SYMBOL +
            65 + 4
        if (window.size < minimumForHeader || samplesSinceAttempt < retryIntervalSamples) {
            return null
        }
        samplesSinceAttempt = 0
        val decoded = try {
            A0BurstDecoder.decodePrecomputed(window, frequencyWindow, availableWindow)
        } catch (_: IllegalArgumentException) {
            return null
        }
        reset()
        return decoded.payload
    }

    fun reset() {
        discriminator = newDiscriminator()
        windowStartSample = 0L
        window = ShortArray(0)
        frequencyWindow = DoubleArray(0)
        availableWindow = BooleanArray(0)
        samplesSinceAttempt = 0
    }

    private fun newDiscriminator() = StreamingFrequencyDiscriminator(
        sampleRate = A0BurstCodec.SAMPLE_RATE_HZ.toDouble(),
        halfLength = 64
    )
}
