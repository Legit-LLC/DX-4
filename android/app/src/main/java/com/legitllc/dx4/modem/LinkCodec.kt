package com.legitllc.dx4.modem

/** Parameters for the experimental DX4 link-layer protection chain. */
data class LinkConfig(val interleaverRows: Int = 8) {
    init {
        require(interleaverRows >= 2 && interleaverRows % 2 == 0) {
            "interleaverRows must be an even integer >= 2"
        }
    }
}

data class EncodedLinkFrame(
    val symbols: IntArray,
    val inputLengthBytes: Int,
    val codedBitCount: Int
)

/**
 * Kotlin counterpart of dx4/coding.py.
 *
 * Processing: append CRC-16/CCITT-FALSE, MSB-first bytes, terminated K=3
 * rate-1/2 convolutional code (generators 111 and 101), rectangular block
 * interleaver, and two-bit to four-state mapping. Research parameters only.
 */
object LinkCodec {
    fun crc16CcittFalse(data: ByteArray): Int {
        var crc = 0xFFFF
        for (value in data) {
            crc = crc xor ((value.toInt() and 0xFF) shl 8)
            repeat(8) {
                crc = if ((crc and 0x8000) != 0) {
                    (crc shl 1) xor 0x1021
                } else crc shl 1
                crc = crc and 0xFFFF
            }
        }
        return crc
    }

    fun codedSymbolCount(inputLengthBytes: Int, config: LinkConfig = LinkConfig()): Int {
        require(inputLengthBytes >= 0) { "inputLengthBytes must be nonnegative" }
        val informationBits = 8 * (inputLengthBytes + 2)
        val codedBits = 2 * (informationBits + 2)
        val paddedBits = config.interleaverRows *
            ((codedBits + config.interleaverRows - 1) / config.interleaverRows)
        return paddedBits / 2
    }

    fun encode(data: ByteArray, config: LinkConfig = LinkConfig()): EncodedLinkFrame {
        val crc = crc16CcittFalse(data)
        val protected = ByteArray(data.size + 2)
        data.copyInto(protected)
        protected[data.size] = (crc ushr 8).toByte()
        protected[data.size + 1] = crc.toByte()

        val information = bytesToBits(protected)
        val coded = convolutionalEncode(information)
        val shuffled = interleave(coded, config.interleaverRows)
        return EncodedLinkFrame(
            bitsToSymbols(shuffled),
            data.size,
            coded.size
        )
    }

    fun decode(
        symbols: IntArray,
        inputLengthBytes: Int,
        config: LinkConfig = LinkConfig()
    ): ByteArray {
        require(inputLengthBytes >= 0) { "inputLengthBytes must be nonnegative" }
        val expectedCoded = 2 * (8 * (inputLengthBytes + 2) + 2)
        val paddedBits = config.interleaverRows *
            ((expectedCoded + config.interleaverRows - 1) / config.interleaverRows)
        require(symbols.size * 2 == paddedBits) {
            "symbol count does not match declared length and interleaver dimensions"
        }
        val shuffled = symbolsToBits(symbols)
        val coded = deinterleave(shuffled, config.interleaverRows, expectedCoded)
        val information = convolutionalDecodeHard(coded)
        val protected = bitsToBytes(information)
        require(protected.size == inputLengthBytes + 2) { "decoded frame length mismatch" }
        val body = protected.copyOfRange(0, inputLengthBytes)
        val received = ((protected[inputLengthBytes].toInt() and 0xFF) shl 8) or
            (protected[inputLengthBytes + 1].toInt() and 0xFF)
        require(crc16CcittFalse(body) == received) { "link CRC mismatch" }
        return body
    }

    private fun bytesToBits(data: ByteArray): IntArray {
        val bits = IntArray(data.size * 8)
        var index = 0
        for (value in data) {
            val byte = value.toInt() and 0xFF
            for (shift in 7 downTo 0) bits[index++] = (byte ushr shift) and 1
        }
        return bits
    }

    private fun bitsToBytes(bits: IntArray): ByteArray {
        require(bits.size % 8 == 0) { "bit count must be a multiple of eight" }
        val bytes = ByteArray(bits.size / 8)
        for (i in bytes.indices) {
            var value = 0
            for (j in 0 until 8) {
                val bit = bits[i * 8 + j]
                require(bit == 0 || bit == 1) { "bits must be binary" }
                value = (value shl 1) or bit
            }
            bytes[i] = value.toByte()
        }
        return bytes
    }

    private fun convolutionalEncode(bits: IntArray): IntArray {
        val output = IntArray((bits.size + 2) * 2)
        var state = 0
        var out = 0
        for (bitIndex in 0 until bits.size + 2) {
            val bit = if (bitIndex < bits.size) bits[bitIndex] else 0
            require(bit == 0 || bit == 1) { "bits must be binary" }
            val register = ((state shl 1) or bit) and 0b111
            output[out++] = ((register ushr 2) xor (register ushr 1) xor register) and 1
            output[out++] = ((register ushr 2) xor register) and 1
            state = register and 0b11
        }
        return output
    }

    private fun convolutionalDecodeHard(coded: IntArray): IntArray {
        require(coded.size % 2 == 0) { "rate-1/2 coded bit count must be even" }
        require(coded.all { it == 0 || it == 1 }) { "coded bits must be binary" }
        val steps = coded.size / 2
        val infinity = Int.MAX_VALUE / 4
        var metrics = IntArray(4) { if (it == 0) 0 else infinity }
        val previousStates = Array(steps) { IntArray(4) { -1 } }
        val previousBits = Array(steps) { IntArray(4) { -1 } }

        for (step in 0 until steps) {
            val nextMetrics = IntArray(4) { infinity }
            val first = coded[2 * step]
            val second = coded[2 * step + 1]
            for (state in 0..3) {
                if (metrics[state] >= infinity) continue
                for (bit in 0..1) {
                    val register = ((state shl 1) or bit) and 0b111
                    val nextState = register and 0b11
                    val expectedFirst = ((register ushr 2) xor
                        (register ushr 1) xor register) and 1
                    val expectedSecond = ((register ushr 2) xor register) and 1
                    val distance = (if (first != expectedFirst) 1 else 0) +
                        (if (second != expectedSecond) 1 else 0)
                    val candidate = metrics[state] + distance
                    if (candidate < nextMetrics[nextState]) {
                        nextMetrics[nextState] = candidate
                        previousStates[step][nextState] = state
                        previousBits[step][nextState] = bit
                    }
                }
            }
            metrics = nextMetrics
        }

        require(metrics[0] < infinity) { "no terminated trellis path" }
        val decoded = IntArray(steps)
        var state = 0
        for (step in steps - 1 downTo 0) {
            val previousState = previousStates[step][state]
            val bit = previousBits[step][state]
            require(previousState >= 0 && bit >= 0) { "no terminated trellis path" }
            decoded[step] = bit
            state = previousState
        }
        require(decoded.size >= 2 && decoded.takeLast(2).all { it == 0 }) {
            "decoded trellis did not terminate with zero tail"
        }
        return decoded.copyOf(decoded.size - 2)
    }

    private fun interleave(bits: IntArray, rows: Int): IntArray {
        if (bits.isEmpty()) return IntArray(0)
        val columns = (bits.size + rows - 1) / rows
        val padded = IntArray(rows * columns)
        bits.copyInto(padded)
        val output = IntArray(padded.size)
        var index = 0
        for (column in 0 until columns) {
            for (row in 0 until rows) output[index++] = padded[row * columns + column]
        }
        return output
    }

    private fun deinterleave(bits: IntArray, rows: Int, originalLength: Int): IntArray {
        if (originalLength == 0) {
            require(bits.isEmpty()) { "unexpected interleaver data" }
            return IntArray(0)
        }
        val columns = (originalLength + rows - 1) / rows
        require(bits.size == rows * columns) { "interleaved length mismatch" }
        val matrix = IntArray(bits.size)
        var index = 0
        for (column in 0 until columns) {
            for (row in 0 until rows) matrix[row * columns + column] = bits[index++]
        }
        return matrix.copyOf(originalLength)
    }

    private fun bitsToSymbols(bits: IntArray): IntArray {
        require(bits.size % 2 == 0) { "four-state mapping requires an even bit count" }
        return IntArray(bits.size / 2) { i ->
            (bits[2 * i] shl 1) or bits[2 * i + 1]
        }
    }

    private fun symbolsToBits(symbols: IntArray): IntArray {
        val bits = IntArray(symbols.size * 2)
        for (i in symbols.indices) {
            val symbol = symbols[i]
            require(symbol in 0..3) { "four-state symbol must be in 0..3" }
            bits[2 * i] = symbol ushr 1
            bits[2 * i + 1] = symbol and 1
        }
        return bits
    }
}
