package com.legitllc.dx4.modem

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkCodecTest {
    @Test
    fun crcMatchesCcittFalseCheckVector() {
        assertEquals(0x29B1, LinkCodec.crc16CcittFalse("123456789".toByteArray()))
    }

    @Test
    fun roundTripsEmptyShortAndMaximumA0Payload() {
        val samples = listOf(
            byteArrayOf(),
            "DX-4".toByteArray(),
            ByteArray(60) { (it * 37).toByte() }
        )
        for (payload in samples) {
            val encoded = LinkCodec.encode(payload)
            assertEquals(payload.size, encoded.inputLengthBytes)
            assertEquals(LinkCodec.codedSymbolCount(payload.size), encoded.symbols.size)
            assertArrayEquals(payload, LinkCodec.decode(encoded.symbols, payload.size))
        }
    }

    @Test
    fun symbolCountsMatchA0PacketBudgetArithmetic() {
        assertEquals(20, LinkCodec.codedSymbolCount(0))
        assertEquals(36, LinkCodec.codedSymbolCount(2))
        assertEquals(500, LinkCodec.codedSymbolCount(60))
        assertEquals(508, LinkCodec.codedSymbolCount(61))
    }

    @Test
    fun viterbiCorrectsOneInterleavedCodedBitError() {
        val payload = "single coded bit error".toByteArray()
        val encoded = LinkCodec.encode(payload)
        val damaged = encoded.symbols.copyOf()
        damaged[damaged.size / 2] = damaged[damaged.size / 2] xor 1
        assertArrayEquals(payload, LinkCodec.decode(damaged, payload.size))
    }

    @Test
    fun crcRejectsHeavilyDamagedFrame() {
        val payload = "CRC must reject this".toByteArray()
        val encoded = LinkCodec.encode(payload)
        val damaged = encoded.symbols.copyOf()
        for (i in damaged.indices) damaged[i] = damaged[i] xor 0b11
        assertThrows(IllegalArgumentException::class.java) {
            LinkCodec.decode(damaged, payload.size)
        }
    }

    @Test
    fun rejectsInvalidSymbolsLengthAndConfiguration() {
        assertThrows(IllegalArgumentException::class.java) {
            LinkCodec.decode(intArrayOf(4), 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            LinkCodec.decode(intArrayOf(0), 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            LinkConfig(interleaverRows = 3)
        }
        assertTrue(LinkCodec.codedSymbolCount(60) < 600)
    }
}
