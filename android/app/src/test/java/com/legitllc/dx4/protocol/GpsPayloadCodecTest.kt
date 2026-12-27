package com.legitllc.dx4.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class GpsPayloadCodecTest {
    @Test
    fun roundTripsPositiveAndNegativeCoordinates() {
        val fix = GpsFixPayload(
            latitudeE7 = 61_218_000,
            longitudeE7 = -149_900_000,
            accuracyCentimeters = 325,
            timestampEpochMs = 1_798_000_000_123L
        )
        val decoded = GpsPayloadCodec.decode(GpsPayloadCodec.encode(fix))
        assertEquals(fix, decoded)
        assertEquals(6.1, decoded.accuracyMeters!!, 1e-9)
    }

    @Test
    fun supportsUnknownAccuracy() {
        val fix = GpsFixPayload(0, 0, GpsFixPayload.UNKNOWN_ACCURACY, 0)
        assertNull(GpsPayloadCodec.decode(GpsPayloadCodec.encode(fix)).accuracyMeters)
    }

    @Test
    fun rejectsInvalidLengthVersionAndCoordinates() {
        assertThrows(IllegalArgumentException::class.java) {
            GpsPayloadCodec.decode(byteArrayOf(1, 2, 3))
        }
        val wrongVersion = GpsPayloadCodec.encode(GpsFixPayload(0, 0, 0, 0))
        wrongVersion[0] = 2
        assertThrows(IllegalArgumentException::class.java) {
            GpsPayloadCodec.decode(wrongVersion)
        }
        assertThrows(IllegalArgumentException::class.java) {
            GpsFixPayload(900_000_001, 0, 0, 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            GpsFixPayload(0, -1_800_000_001, 0, 0)
        }
    }
}
