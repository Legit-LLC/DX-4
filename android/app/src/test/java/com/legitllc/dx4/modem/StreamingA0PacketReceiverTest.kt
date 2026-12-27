package com.legitllc.dx4.modem

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingA0PacketReceiverTest {
    @Test
    fun findsPacketAcrossArbitraryAudioChunkBoundaries() {
        val payload = "chunked streaming A0 receive".toByteArray()
        val burst = A0BurstCodec.encodeSelfDescribing(payload).pcm16
        val capture = ShortArray(13 + burst.size + 65 + 4_800).also { burst.copyInto(it, 13) }
        val receiver = StreamingA0PacketReceiver()
        var decoded: ByteArray? = null
        var offset = 0
        val sizes = intArrayOf(1, 37, 960, 513, 2048, 127, 80, 1500)
        var part = 0
        while (offset < capture.size && decoded == null) {
            val end = (offset + sizes[part % sizes.size]).coerceAtMost(capture.size)
            decoded = receiver.feed(capture.copyOfRange(offset, end))
            offset = end
            part++
        }
        assertArrayEquals(payload, decoded)
        assertEquals(0, receiver.bufferedSamples)
    }

    @Test
    fun keepsOnlyBoundedRecentAudioWhenNoPacketIsPresent() {
        val receiver = StreamingA0PacketReceiver(maximumWindowSamples = 48_100)
        repeat(100) { receiver.feed(ShortArray(960)) }
        assertTrue(receiver.bufferedSamples <= 48_100)
    }

    @Test
    fun silenceDoesNotProduceFalsePayload() {
        val receiver = StreamingA0PacketReceiver()
        repeat(12) { assertNull(receiver.feed(ShortArray(960))) }
    }
}
