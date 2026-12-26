package com.legitllc.dx4.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PacketCodecTest {
    @Test
    fun encodesAndDecodesPacket() {
        val original = Dx4Packet(
            type = 1,
            source = 0x1234,
            destination = 0xABCD,
            sequence = 65535,
            payload = "DX-4 test".toByteArray()
        )
        val decoded = PacketCodec.decode(PacketCodec.encode(original))
        assertEquals(original, decoded)
        assertArrayEquals(original.payload, decoded.payload)
    }

    @Test
    fun crcMatchesCcittFalseCheckVector() {
        assertEquals(0x29B1, PacketCodec.crc16CcittFalse("123456789".toByteArray()))
    }

    @Test
    fun rejectsCorruptedPayload() {
        val frame = PacketCodec.encode(
            Dx4Packet(type = 2, source = 1, destination = 2, sequence = 3, payload = byteArrayOf(1, 2, 3))
        )
        frame[frame.lastIndex - 2] = (frame[frame.lastIndex - 2].toInt() xor 0x01).toByte()
        assertThrows(IllegalArgumentException::class.java) { PacketCodec.decode(frame) }
    }

    @Test
    fun rejectsWrongSync() {
        val frame = PacketCodec.encode(
            Dx4Packet(type = 0, source = 0, destination = 0, sequence = 0, payload = byteArrayOf())
        )
        frame[0] = 0
        assertThrows(IllegalArgumentException::class.java) { PacketCodec.decode(frame) }
    }
}
