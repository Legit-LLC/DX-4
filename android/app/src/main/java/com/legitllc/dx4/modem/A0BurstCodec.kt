package com.legitllc.dx4.modem

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

/** A complete self-describing DX4-A0 audio burst, ready for PCM playback. */
data class A0PcmBurst(
    val pcm16: ShortArray,
    val symbols: IntArray,
    val preambleSymbolCount: Int,
    val headerSymbolCount: Int,
    val payloadSymbolCount: Int,
    val inputLengthBytes: Int
) {
    val durationMilliseconds: Double
        get() = pcm16.size * 1000.0 / A0BurstCodec.SAMPLE_RATE_HZ
}

/**
 * Kotlin reference for the DX4-A0 waveform and self-describing burst format.
 *
 * This generates the audio waveform only. It does not open AudioTrack, key
 * PTT, or transmit RF. The fixed 1-second ceiling is enforced here.
 */
object A0BurstCodec {
    const val SAMPLE_RATE_HZ = 48_000
    const val SYMBOL_RATE_HZ = 600
    const val SAMPLES_PER_SYMBOL = SAMPLE_RATE_HZ / SYMBOL_RATE_HZ
    const val MAXIMUM_BURST_MILLISECONDS = 1_000
    const val PREAMBLE_SYMBOLS = 64
    const val CENTER_FREQUENCY_HZ = 1_900.0
    const val AMPLITUDE = 0.8

    private val offsetsHz = doubleArrayOf(-780.0, -260.0, 220.0, 780.0)
    private val pulseTaps = doubleArrayOf(1.0, 2.0, 3.0, 2.0, 1.0)
    private val normalizedTaps = pulseTaps.map { it / pulseTaps.sum() }.toDoubleArray()

    fun pulseMemory(): Int = normalizedTaps.size - 1

    fun knownPreamble(length: Int = PREAMBLE_SYMBOLS): IntArray {
        require(length >= 8) { "preamble must contain at least eight symbols" }
        var state = 0b101101
        return IntArray(length) {
            val symbol = state and 0b11
            val feedback = ((state ushr 5) xor (state ushr 4)) and 1
            state = ((state shl 1) and 0b111111) or feedback
            symbol
        }
    }

    /** Encode a protected two-byte length header and an independently coded payload. */
    fun encodeSelfDescribing(data: ByteArray): A0PcmBurst {
        require(data.size <= 0xFFFF) { "payload length exceeds two-byte burst header" }
        val preamble = knownPreamble()
        val lengthBytes = byteArrayOf((data.size ushr 8).toByte(), data.size.toByte())
        val header = LinkCodec.encode(lengthBytes).symbols
        val payload = LinkCodec.encode(data).symbols
        val symbols = IntArray(preamble.size + header.size + payload.size)
        preamble.copyInto(symbols, 0)
        header.copyInto(symbols, preamble.size)
        payload.copyInto(symbols, preamble.size + header.size)

        val maximumSymbols = SYMBOL_RATE_HZ * MAXIMUM_BURST_MILLISECONDS / 1_000
        require(symbols.size <= maximumSymbols) {
            "encoded burst requires ${symbols.size} symbols; limit is $maximumSymbols"
        }
        return A0PcmBurst(
            pcm16 = modulatePcm16(symbols),
            symbols = symbols,
            preambleSymbolCount = preamble.size,
            headerSymbolCount = header.size,
            payloadSymbolCount = payload.size,
            inputLengthBytes = data.size
        )
    }

    /** Generate exactly samplesPerSymbol samples per symbol, with continuous phase. */
    fun modulatePcm16(symbols: IntArray): ShortArray {
        require(symbols.all { it in 0..3 }) { "symbol indices must be in 0..3" }
        if (symbols.isEmpty()) return ShortArray(0)
        val levels = DoubleArray(symbols.size) { CENTER_FREQUENCY_HZ + offsetsHz[symbols[it]] }
        val shaped = DoubleArray(symbols.size)
        for (i in symbols.indices) {
            var value = 0.0
            for (tap in normalizedTaps.indices) {
                val sourceIndex = (i - tap).coerceAtLeast(0)
                value += normalizedTaps[tap] * levels[sourceIndex]
            }
            shaped[i] = value
        }

        val output = ShortArray(symbols.size * SAMPLES_PER_SYMBOL)
        var phase = 0.0
        var sample = 0
        for (symbol in shaped) {
            val increment = 2.0 * PI * symbol / SAMPLE_RATE_HZ
            repeat(SAMPLES_PER_SYMBOL) {
                val scaled = AMPLITUDE * cos(phase) * Short.MAX_VALUE
                output[sample++] = scaled.roundToInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                phase += increment
            }
        }
        return output
    }
}
