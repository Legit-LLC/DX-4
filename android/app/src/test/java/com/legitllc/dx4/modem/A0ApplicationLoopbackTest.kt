package com.legitllc.dx4.modem

import com.legitllc.dx4.protocol.Dx4Packet
import com.legitllc.dx4.protocol.GpsFixPayload
import com.legitllc.dx4.protocol.GpsPayloadCodec
import com.legitllc.dx4.protocol.PacketCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class A0ApplicationLoopbackTest {
    private fun capture(burst: ShortArray, leading: Int = 7): ShortArray =
        ShortArray(leading + burst.size + 65).also { burst.copyInto(it, leading) }

    private fun assertPacketEquals(expected: Dx4Packet, actual: Dx4Packet) {
        assertEquals(expected.type, actual.type)
        assertEquals(expected.source, actual.source)
        assertEquals(expected.destination, actual.destination)
        assertEquals(expected.sequence, actual.sequence)
        assertEquals(expected.version, actual.version)
        assertArrayEquals(expected.payload, actual.payload)
    }

    @Test
    fun maximumTextPacketPassesApplicationLinkAndA0Layers() {
        val text = ByteArray(46) { ('A'.code + (it % 26)).toByte() }
        val original = Dx4Packet(
            type = PacketCodec.TYPE_TEXT,
            source = 1234,
            destination = 4321,
            sequence = 65530,
            payload = text
        )
        val applicationBytes = PacketCodec.encode(original)
        assertEquals(60, applicationBytes.size)
        val burst = A0BurstCodec.encodeSelfDescribing(applicationBytes)
        assertEquals(600, burst.symbols.size)
        assertEquals(48_000, burst.pcm16.size)

        val recoveredBytes = A0BurstDecoder.decode(capture(burst.pcm16, leading = 0)).payload
        val recovered = PacketCodec.decode(recoveredBytes)
        assertPacketEquals(original, recovered)
        assertTrue(burst.durationMilliseconds <= 1_000.0)
    }

    @Test
    fun gpsPacketPassesApplicationLinkAndA0Layers() {
        val gps = GpsFixPayload(
            latitudeE7 = 612_180_000,
            longitudeE7 = -1_499_000_000,
            accuracyCentimeters = 250,
            timestampEpochMs = 1_798_000_000_123L
        )
        val original = Dx4Packet(
            type = PacketCodec.TYPE_GPS,
            source = 7,
            destination = 99,
            sequence = 42,
            payload = GpsPayloadCodec.encode(gps)
        )
        val burst = A0BurstCodec.encodeSelfDescribing(PacketCodec.encode(original))
        val recovered = PacketCodec.decode(
            A0BurstDecoder.decode(capture(burst.pcm16)).payload
        )
        assertPacketEquals(original, recovered)
        assertEquals(gps, GpsPayloadCodec.decode(recovered.payload))
    }
}
