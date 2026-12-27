package com.legitllc.dx4.modem

/**
 * End-to-end streaming PCM16 ingress through the DX4 audio DSP front end.
 *
 * PCM samples are normalized to [-1, 1], passed through the stateful
 * frequency discriminator, and integrated into fixed-clock symbol means.
 * Input chunk boundaries do not reset either DSP stage.
 *
 * This is the live audio-to-symbol front end only. It does not yet perform
 * burst acquisition, timing recovery, Viterbi decoding, or packet delivery.
 */
class StreamingAudioDspPipeline(
    sampleRate: Double = 48_000.0,
    halfLength: Int = 64,
    samplesPerSymbol: Int = 80
) {
    private val discriminator = StreamingFrequencyDiscriminator(
        sampleRate = sampleRate,
        halfLength = halfLength
    )
    private val integrator = StreamingSymbolIntegrator(samplesPerSymbol)
    private var finished = false
    private var totalPcmSamples = 0L
    private var totalSymbols = 0L

    val inputSamples: Long get() = totalPcmSamples
    val emittedSymbols: Long get() = totalSymbols
    val isFinished: Boolean get() = finished

    /** Consume signed 16-bit mono PCM and return newly completed symbol means. */
    fun feed(pcm: ShortArray): SymbolChunk {
        check(!finished) { "audio DSP pipeline is already finished" }
        if (pcm.isEmpty()) {
            return SymbolChunk(doubleArrayOf(), longArrayOf(), longArrayOf())
        }
        val normalized = DoubleArray(pcm.size) { pcm[it] / 32768.0 }
        val frequencies = discriminator.feed(normalized)
        val symbols = integrator.feed(frequencies)
        totalPcmSamples += pcm.size
        totalSymbols += symbols.frequencyHz.size
        return symbols
    }

    /** Close both DSP stages. No synthetic filter tail or partial symbol is emitted. */
    fun finish() {
        check(!finished) { "audio DSP pipeline is already finished" }
        discriminator.finish()
        integrator.finish()
        finished = true
    }
}
