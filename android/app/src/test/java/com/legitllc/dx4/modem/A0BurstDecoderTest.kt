package com.legitllc.dx4.modem

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class A0BurstDecoderTest {
    private fun decodeWithDiagnostic(capture: ShortArray): A0DecodedBurst = try {
        A0BurstDecoder.decode(capture)
    } catch (failure: Exception) {
        System.err.println("A0_DECODER_FAILURE: ${failure::class.java.simpleName}: ${failure.message}")
        throw failure
    }

    private fun captureWithLeadingAndTrailingSilence(
        burst: ShortArray,
        leading: Int = 11,
        trailing: Int = 65
    ): ShortArray = ShortArray(leading + burst.size + trailing).also {
        burst.copyInto(it, leading)
    }

    @Test
    fun decodesSelfDescribingBurstAfterLeadingSilence() {
        val payload = "DX-4 live receive path".toByteArray()
        val encoded = A0BurstCodec.encodeSelfDescribing(payload)
        val capture = captureWithLeadingAndTrailingSilence(encoded.pcm16)
        val decoded = decodeWithDiagnostic(capture)
        assertArrayEquals(payload, decoded.payload)
        assertTrue(kotlin.math.abs(decoded.startSample - 11) <= 1)
        assertEquals(0.0, decoded.frequencyOffsetHz, 4.0)
    }

    @Test
    fun decodesMaximumOneSecondPayload() {
        val payload = ByteArray(60) { (it * 19).toByte() }
        val encoded = A0BurstCodec.encodeSelfDescribing(payload)
        val capture = captureWithLeadingAndTrailingSilence(encoded.pcm16, leading = 0)
        val decoded = A0BurstDecoder.decode(capture)
        assertArrayEquals(payload, decoded.payload)
        assertEquals(0, decoded.startSample)
    }

    @Test
    fun rejectsCaptureWithoutDiscriminatorPostroll() {
        val burst = A0BurstCodec.encodeSelfDescribing("short".toByteArray())
        val capture = burst.pcm16.copyOf()
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            A0BurstDecoder.decode(capture)
        }
    }
}
