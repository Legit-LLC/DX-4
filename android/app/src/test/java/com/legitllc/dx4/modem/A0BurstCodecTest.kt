package com.legitllc.dx4.modem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class A0BurstCodecTest {
    @Test
    fun emptyPayloadProducesPreambleHeaderAndPayload() {
        val burst = A0BurstCodec.encodeSelfDescribing(byteArrayOf())
        assertEquals(64, burst.preambleSymbolCount)
        assertEquals(36, burst.headerSymbolCount)
        assertEquals(20, burst.payloadSymbolCount)
        assertEquals(120, burst.symbols.size)
        assertEquals(120 * 80, burst.pcm16.size)
        assertEquals(200.0, burst.durationMilliseconds, 1e-9)
    }

    @Test
    fun maximumSixtyByteLinkPayloadFillsExactlyOneSecond() {
        val burst = A0BurstCodec.encodeSelfDescribing(ByteArray(60) { it.toByte() })
        assertEquals(500, burst.payloadSymbolCount)
        assertEquals(600, burst.symbols.size)
        assertEquals(48_000, burst.pcm16.size)
        assertEquals(1_000.0, burst.durationMilliseconds, 1e-9)
    }

    @Test
    fun rejectsPayloadThatWouldExceedOneSecond() {
        assertThrows(IllegalArgumentException::class.java) {
            A0BurstCodec.encodeSelfDescribing(ByteArray(61))
        }
    }

    @Test
    fun waveformIsBoundedAndHasExactlyEightySamplesPerSymbol() {
        val samples = A0BurstCodec.modulatePcm16(intArrayOf(0, 1, 2, 3))
        assertEquals(4 * 80, samples.size)
        assertTrue(samples.all { it.toInt() in Short.MIN_VALUE..Short.MAX_VALUE })
        assertTrue(samples.any { it != 0.toShort() })
    }

    @Test
    fun preambleIsDeterministicAndFourState() {
        val first = A0BurstCodec.knownPreamble()
        val second = A0BurstCodec.knownPreamble()
        assertTrue(first.contentEquals(second))
        assertEquals(64, first.size)
        assertTrue(first.all { it in 0..3 })
    }
}
