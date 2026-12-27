package com.legitllc.dx4.modem

import kotlin.math.abs
import kotlin.math.roundToInt

data class A0DecodedBurst(
    val payload: ByteArray,
    val startSample: Int,
    val frequencyOffsetHz: Double,
    val preambleMseHz2: Double
)

/**
 * Buffered packet decoder over captured PCM16 audio and indexed discriminator output.
 *
 * It uses the same indexed streaming discriminator as the live capture path,
 * searches a small integer-sample onset neighborhood, estimates carrier
 * offset from the known preamble, then decodes the protected length header
 * and payload. The input must include at least halfLength+1 samples of
 * post-burst audio so the causal Hilbert pair can flush its fixed look-ahead.
 *
 * Fractional timing recovery, sample-clock tracking, and continuous
 * multi-burst framing are not implemented here.
 */
object A0BurstDecoder {
    private const val HILBERT_HALF_LENGTH = 64
    private const val MAXIMUM_START_SEARCH_SAMPLES = 4
    private const val HEADER_BYTES = 2

    fun decode(pcm16: ShortArray): A0DecodedBurst {
        require(pcm16.isNotEmpty()) { "audio capture is empty" }
        val samples = DoubleArray(pcm16.size) { pcm16[it] / 32768.0 }
        val discriminator = StreamingFrequencyDiscriminator(
            sampleRate = A0BurstCodec.SAMPLE_RATE_HZ.toDouble(),
            halfLength = HILBERT_HALF_LENGTH
        )
        val chunk = discriminator.feed(samples)
        discriminator.finish()
        require(chunk.sampleIndices.isNotEmpty()) { "not enough samples for discriminator warm-up" }

        val frequencies = DoubleArray(samples.size)
        val available = BooleanArray(samples.size)
        for (i in chunk.frequencyHz.indices) {
            val index = chunk.sampleIndices[i].toInt()
            if (index in frequencies.indices) {
                frequencies[index] = chunk.frequencyHz[i]
                available[index] = true
            }
        }
        return decodeWithFrequencySeries(samples, frequencies, available)
    }

    internal fun decodePrecomputed(
        pcm16: ShortArray,
        frequencies: DoubleArray,
        available: BooleanArray
    ): A0DecodedBurst {
        require(pcm16.isNotEmpty()) { "audio capture is empty" }
        require(frequencies.size == pcm16.size && available.size == pcm16.size) {
            "precomputed discriminator arrays must match the PCM window length"
        }
        val samples = DoubleArray(pcm16.size) { pcm16[it] / 32768.0 }
        return decodeWithFrequencySeries(samples, frequencies, available)
    }

    private fun decodeWithFrequencySeries(
        samples: DoubleArray,
        frequencies: DoubleArray,
        available: BooleanArray
    ): A0DecodedBurst {
        val peak = samples.maxOf { abs(it) }
        require(peak > 1e-6) { "input contains no detectable audio signal" }
        val preamble = A0BurstCodec.knownPreamble()
        val headerSymbolCount = LinkCodec.codedSymbolCount(HEADER_BYTES)
        val minimumSymbols = preamble.size + headerSymbolCount
        val sps = A0BurstCodec.SAMPLES_PER_SYMBOL
        val lastAvailableIndex = available.indexOfLast { it }
        val maxStart = lastAvailableIndex - minimumSymbols * sps
        require(lastAvailableIndex >= 0 && maxStart >= 0) {
            "audio window is too short to contain a complete preamble and length header"
        }

        // Search the buffered window instead of trusting the first amplitude
        // threshold crossing: speech, hum, or handling noise may precede a burst.
        // Prefix sums make symbol means inexpensive during the coarse scan.
        val expectedPreamble = frequencyTrajectory(preamble)
        val prefix = DoubleArray(frequencies.size + 1)
        val invalidPrefix = IntArray(available.size + 1)
        for (i in frequencies.indices) {
            prefix[i + 1] = prefix[i] + if (available[i]) frequencies[i] else 0.0
            invalidPrefix[i + 1] = invalidPrefix[i] + if (available[i]) 0 else 1
        }

        fun scoreAt(start: Int): Triple<Int, Double, Double>? {
            val observed = DoubleArray(preamble.size)
            for (symbol in preamble.indices) {
                val first = start + symbol * sps + 1
                val after = start + (symbol + 1) * sps + 1
                if (first < 0 || after > available.size ||
                    invalidPrefix[after] != invalidPrefix[first]) return null
                observed[symbol] = (prefix[after] - prefix[first]) / sps
            }
            val averageOffset = observed.indices.sumOf {
                observed[it] - expectedPreamble[it]
            } / observed.size
            val offset = (averageOffset.coerceIn(-80.0, 80.0) / 4.0)
                .roundToInt() * 4.0
            var error = 0.0
            for (i in observed.indices) {
                val delta = observed[i] - offset - expectedPreamble[i]
                error += delta * delta
            }
            return Triple(start, offset, error / observed.size)
        }

        var coarseBest: Triple<Int, Double, Double>? = null
        for (start in 0..maxStart step 8) {
            val candidate = scoreAt(start) ?: continue
            if (coarseBest == null || candidate.third < coarseBest.third) {
                coarseBest = candidate
            }
        }
        require(coarseBest != null) { "preamble acquisition failed" }

        var best = coarseBest
        for (start in maxOf(0, coarseBest.first - 7)..minOf(maxStart, coarseBest.first + 7)) {
            val candidate = scoreAt(start) ?: continue
            if (candidate.third < best.third) best = candidate
        }
        val bestStart = best.first
        val bestOffset = best.second
        val bestMse = best.third

        val headerObservations = symbolMeans(
            frequencies, available, bestStart + preamble.size * sps, headerSymbolCount
        ).map { it - bestOffset }.toDoubleArray()
        val preambleHistory = preamble.takeLast(A0BurstCodec.pulseMemory())
            .reversed().toIntArray()
        var headerSymbols = A0SequenceDetector.decode(headerObservations, preambleHistory)
        val lengthBytes = LinkCodec.decode(headerSymbols, HEADER_BYTES)
        var payloadLength = ((lengthBytes[0].toInt() and 0xFF) shl 8) or
            (lengthBytes[1].toInt() and 0xFF)
        var payloadSymbolCount = LinkCodec.codedSymbolCount(payloadLength)
        var totalSymbols = preamble.size + headerSymbolCount + payloadSymbolCount
        require(totalSymbols <= A0BurstCodec.SYMBOL_RATE_HZ) {
            "declared payload exceeds the one-second A0 burst limit"
        }

        // The preamble metric can prefer a start one sample late because the
        // FIR analytic-signal warm-up includes the burst onset. When the
        // capture ends exactly at the frame boundary plus filter look-ahead,
        // clamp back to the latest start that still contains every interval.
        var analysisStart = minOf(bestStart, lastAvailableIndex - totalSymbols * sps)
        require(analysisStart >= 0) {
            "audio window is incomplete; include post-burst audio for discriminator look-ahead"
        }

        if (analysisStart != bestStart) {
            val correctedHeaderObservations = symbolMeans(
                frequencies, available, analysisStart + preamble.size * sps, headerSymbolCount
            ).map { it - bestOffset }.toDoubleArray()
            headerSymbols = A0SequenceDetector.decode(correctedHeaderObservations, preambleHistory)
            val correctedLengthBytes = LinkCodec.decode(headerSymbols, HEADER_BYTES)
            payloadLength = ((correctedLengthBytes[0].toInt() and 0xFF) shl 8) or
                (correctedLengthBytes[1].toInt() and 0xFF)
            payloadSymbolCount = LinkCodec.codedSymbolCount(payloadLength)
            totalSymbols = preamble.size + headerSymbolCount + payloadSymbolCount
            require(totalSymbols <= A0BurstCodec.SYMBOL_RATE_HZ) {
                "declared payload exceeds the one-second A0 burst limit"
            }
            analysisStart = minOf(bestStart, lastAvailableIndex - totalSymbols * sps)
            require(analysisStart >= 0) {
                "audio window is incomplete; include post-burst audio for discriminator look-ahead"
            }
        }

        val lastRequiredIndex = analysisStart + totalSymbols * sps
        require(lastRequiredIndex < available.size && available[lastRequiredIndex]) {
            "audio window is incomplete; include post-burst audio for discriminator look-ahead"
        }

        val payloadStart = analysisStart + (preamble.size + headerSymbolCount) * sps
        val payloadObservations = symbolMeans(
            frequencies, available, payloadStart, payloadSymbolCount
        ).map { it - bestOffset }.toDoubleArray()
        val combinedKnown = preamble + headerSymbols
        val payloadHistory = combinedKnown.takeLast(A0BurstCodec.pulseMemory())
            .reversed().toIntArray()
        val payloadSymbols = A0SequenceDetector.decode(payloadObservations, payloadHistory)
        val payload = LinkCodec.decode(payloadSymbols, payloadLength)

        return A0DecodedBurst(payload, analysisStart, bestOffset, bestMse)
    }

    private fun symbolMeans(
        frequencies: DoubleArray,
        available: BooleanArray,
        startSample: Int,
        symbolCount: Int
    ): DoubleArray {
        val means = DoubleArray(symbolCount)
        val sps = A0BurstCodec.SAMPLES_PER_SYMBOL
        for (symbol in 0 until symbolCount) {
            val first = startSample + symbol * sps + 1
            val last = startSample + (symbol + 1) * sps
            var sum = 0.0
            for (index in first..last) {
                require(index in frequencies.indices && available[index]) {
                    "audio window does not contain all discriminator observations"
                }
                sum += frequencies[index]
            }
            means[symbol] = sum / sps
        }
        return means
    }

    private fun frequencyTrajectory(symbols: IntArray): DoubleArray {
        val levels = doubleArrayOf(1_120.0, 1_640.0, 2_120.0, 2_680.0)
        val taps = doubleArrayOf(1.0 / 9.0, 2.0 / 9.0, 3.0 / 9.0, 2.0 / 9.0, 1.0 / 9.0)
        return DoubleArray(symbols.size) { index ->
            var value = 0.0
            for (tap in taps.indices) {
                value += taps[tap] * levels[symbols[(index - tap).coerceAtLeast(0)]]
            }
            value
        }
    }
}

private object A0SequenceDetector {
    private const val MEMORY = 4
    private const val STATE_COUNT = 256
    private const val STATE_MASK = 255
    private val levels = doubleArrayOf(1_120.0, 1_640.0, 2_120.0, 2_680.0)
    private val taps = doubleArrayOf(1.0 / 9.0, 2.0 / 9.0, 3.0 / 9.0, 2.0 / 9.0, 1.0 / 9.0)

    fun decode(observations: DoubleArray, initialHistoryNewestFirst: IntArray): IntArray {
        require(initialHistoryNewestFirst.size == MEMORY) { "four prior symbols are required" }
        require(initialHistoryNewestFirst.all { it in 0..3 }) { "history symbols must be in 0..3" }
        require(observations.all { it.isFinite() }) { "observations must be finite" }
        if (observations.isEmpty()) return IntArray(0)

        var initialState = 0
        for (i in 0 until MEMORY) initialState = initialState or (initialHistoryNewestFirst[i] shl (2 * i))
        val infinity = Double.POSITIVE_INFINITY
        var metrics = DoubleArray(STATE_COUNT) { infinity }
        metrics[initialState] = 0.0
        val previousStates = Array(observations.size) { IntArray(STATE_COUNT) { -1 } }
        val previousSymbols = Array(observations.size) { IntArray(STATE_COUNT) { -1 } }

        for (step in observations.indices) {
            val nextMetrics = DoubleArray(STATE_COUNT) { infinity }
            for (state in 0 until STATE_COUNT) {
                val priorMetric = metrics[state]
                if (!priorMetric.isFinite()) continue
                for (symbol in 0..3) {
                    var predicted = taps[0] * levels[symbol]
                    for (memoryIndex in 0 until MEMORY) {
                        val historySymbol = (state ushr (2 * memoryIndex)) and 0b11
                        predicted += taps[memoryIndex + 1] * levels[historySymbol]
                    }
                    val delta = observations[step] - predicted
                    val metric = priorMetric + delta * delta
                    val nextState = ((state shl 2) or symbol) and STATE_MASK
                    if (metric < nextMetrics[nextState]) {
                        nextMetrics[nextState] = metric
                        previousStates[step][nextState] = state
                        previousSymbols[step][nextState] = symbol
                    }
                }
            }
            metrics = nextMetrics
        }

        var state = metrics.indices.minByOrNull { metrics[it] }
            ?: throw IllegalArgumentException("sequence detector found no path")
        require(metrics[state].isFinite()) { "sequence detector found no path" }
        val decoded = IntArray(observations.size)
        for (step in observations.indices.reversed()) {
            val symbol = previousSymbols[step][state]
            val previous = previousStates[step][state]
            require(symbol in 0..3 && previous >= 0) { "sequence detector traceback failed" }
            decoded[step] = symbol
            state = previous
        }
        return decoded
    }
}
