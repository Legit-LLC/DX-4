package com.legitllc.dx4.modem

import kotlin.math.atan2

/** Frequency estimates and the input sample index ending each phase interval. */
data class FrequencyChunk(
    val frequencyHz: DoubleArray,
    val sampleIndices: LongArray
)

/**
 * Stateful FIR-Hilbert quadrature discriminator for real audio samples.
 *
 * Filter history and the previous analytic sample persist across feed calls.
 * The first [halfLength] input samples are filter warm-up. Frequency output
 * is indexed against the original input stream and is invariant to chunk
 * boundaries, subject to floating-point arithmetic.
 *
 * This primitive does not perform packet acquisition, timing recovery, or
 * decoding. It is a DSP building block for the Android receiver pipeline.
 */
class StreamingFrequencyDiscriminator(
    private val sampleRate: Double = 48_000.0,
    private val halfLength: Int = 64,
    private val minimumEnvelope: Double = 1e-8
) {
    private val taps: DoubleArray
    private lateinit var history: DoubleArray
    private var inputCount = 0L
    private var previousAnalytic: ComplexSample? = null
    private var finished = false

    init {
        require(sampleRate.isFinite() && sampleRate > 0.0) {
            "sampleRate must be finite and positive"
        }
        require(halfLength >= 4) { "halfLength must be at least 4" }
        require(minimumEnvelope.isFinite() && minimumEnvelope > 0.0) {
            "minimumEnvelope must be finite and positive"
        }
        taps = makeHilbertTaps(halfLength)
        history = DoubleArray(2 * halfLength)
    }

    val inputSamples: Long get() = inputCount
    val warmupRemaining: Int get() = (halfLength - inputCount).coerceAtLeast(0L).toInt()
    val isFinished: Boolean get() = finished

    /** Consume a finite chunk of normalized or unnormalized real audio. */
    fun feed(samples: DoubleArray): FrequencyChunk {
        check(!finished) { "discriminator is already finished" }
        require(samples.all { it.isFinite() }) { "audio chunk must contain only finite samples" }
        if (samples.isEmpty()) return FrequencyChunk(doubleArrayOf(), longArrayOf())

        val priorCount = inputCount
        val combined = DoubleArray(history.size + samples.size)
        history.copyInto(combined)
        samples.copyInto(combined, destinationOffset = history.size)

        val quadrature = DoubleArray(samples.size)
        val inPhase = DoubleArray(samples.size)
        for (i in samples.indices) {
            var q = 0.0
            for (tapIndex in taps.indices) {
                q += taps[tapIndex] * combined[i + taps.lastIndex - tapIndex]
            }
            quadrature[i] = q
            inPhase[i] = combined[history.size + i - halfLength]
        }

        val firstValid = (halfLength.toLong() - priorCount).coerceAtLeast(0L).toInt()
        val validCount = samples.size - firstValid
        val firstIndex = priorCount + firstValid - halfLength
        if (validCount <= 0) {
            updateHistory(combined)
            inputCount += samples.size
            return FrequencyChunk(doubleArrayOf(), longArrayOf())
        }

        val analytic = Array(validCount) { index ->
            val i = firstValid + index
            ComplexSample(inPhase[i], quadrature[i])
        }
        val pairCount = if (previousAnalytic == null) validCount - 1 else validCount
        val frequencies = DoubleArray(pairCount)
        val indices = LongArray(pairCount)
        for (i in 0 until pairCount) {
            val currentIndex = if (previousAnalytic == null) i + 1 else i
            val current = analytic[currentIndex]
            val previous = if (i == 0) previousAnalytic ?: analytic[0]
                else analytic[currentIndex - 1]
            val real = current.real * previous.real + current.imaginary * previous.imaginary
            val imaginary = current.imaginary * previous.real - current.real * previous.imaginary
            val magnitudeSquared = real * real + imaginary * imaginary
            frequencies[i] = if (magnitudeSquared >= minimumEnvelope * minimumEnvelope) {
                atan2(imaginary, real) * sampleRate / (2.0 * Math.PI)
            } else {
                0.0
            }
            indices[i] = firstIndex + currentIndex
        }
        previousAnalytic = analytic.last()
        updateHistory(combined)
        inputCount += samples.size
        return FrequencyChunk(frequencies, indices)
    }

    /** Close the stream. No synthetic filter-tail samples are emitted. */
    fun finish() {
        check(!finished) { "discriminator is already finished" }
        finished = true
    }

    private fun updateHistory(combined: DoubleArray) {
        val count = history.size
        combined.copyInto(history, destinationOffset = 0,
            startIndex = combined.size - count, endIndex = combined.size)
    }

    private data class ComplexSample(val real: Double, val imaginary: Double)

    private companion object {
        fun makeHilbertTaps(halfLength: Int): DoubleArray {
            val length = 2 * halfLength + 1
            return DoubleArray(length) { index ->
                val offset = index - halfLength
                val ideal = if (offset != 0 && kotlin.math.abs(offset) % 2 == 1) {
                    2.0 / (Math.PI * offset)
                } else {
                    0.0
                }
                val window = 0.42 - 0.5 * kotlin.math.cos(
                    2.0 * Math.PI * index / (length - 1)
                ) + 0.08 * kotlin.math.cos(
                    4.0 * Math.PI * index / (length - 1)
                )
                ideal * window
            }
        }
    }
}
