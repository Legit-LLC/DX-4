package com.legitllc.dx4.modem

/** Completed fixed-clock symbol means and their stream positions. */
data class SymbolChunk(
    val frequencyHz: DoubleArray,
    val symbolIndices: LongArray,
    val endSampleIndices: LongArray
)

/**
 * Integrates indexed frequency observations into complete fixed-length symbols.
 *
 * The standard discriminator stream labels phase-interval endings 1, 2, ...;
 * therefore indices 1..S form symbol 0, S+1..2S form symbol 1, etc. Partial
 * symbols persist across feed calls. This is nominal fixed-clock integration,
 * not burst acquisition or symbol timing recovery.
 */
class StreamingSymbolIntegrator(val samplesPerSymbol: Int = 80) {
    private var expectedSampleIndex = 1L
    private var sumHz = 0.0
    private var sampleCount = 0
    private var nextSymbolIndex = 0L
    private var finished = false

    init {
        require(samplesPerSymbol > 0) { "samplesPerSymbol must be positive" }
    }

    val partialSampleCount: Int get() = sampleCount
    val nextSampleIndex: Long get() = expectedSampleIndex
    val isFinished: Boolean get() = finished

    /** Consume one frequency chunk and emit only complete symbol averages. */
    fun feed(chunk: FrequencyChunk): SymbolChunk {
        check(!finished) { "symbol integrator is already finished" }
        val frequencies = chunk.frequencyHz
        val indices = chunk.sampleIndices
        require(frequencies.size == indices.size) {
            "frequency observations and indices must have equal lengths"
        }
        require(frequencies.all { it.isFinite() }) {
            "frequency observations must be finite"
        }
        if (indices.isEmpty()) return SymbolChunk(doubleArrayOf(), longArrayOf(), longArrayOf())
        require(indices.first() == expectedSampleIndex) {
            "non-contiguous sample index: expected $expectedSampleIndex, got ${indices.first()}"
        }
        for (i in 1 until indices.size) {
            require(indices[i] == indices[i - 1] + 1L) {
                "sample indices must be contiguous and strictly increasing"
            }
        }

        val means = ArrayList<Double>()
        val symbolNumbers = ArrayList<Long>()
        val endIndices = ArrayList<Long>()
        for (i in frequencies.indices) {
            sumHz += frequencies[i]
            sampleCount += 1
            expectedSampleIndex += 1L
            if (sampleCount == samplesPerSymbol) {
                means += sumHz / samplesPerSymbol
                symbolNumbers += nextSymbolIndex
                endIndices += indices[i]
                nextSymbolIndex += 1L
                sumHz = 0.0
                sampleCount = 0
            }
        }
        return SymbolChunk(means.toDoubleArray(), symbolNumbers.toLongArray(), endIndices.toLongArray())
    }

    /** Close the stream; any incomplete final symbol is not emitted. */
    fun finish() {
        check(!finished) { "symbol integrator is already finished" }
        finished = true
    }
}
