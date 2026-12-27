package com.legitllc.dx4.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Version-1 compact GNSS fix: version, latitude/longitude in signed E7,
 * horizontal accuracy in centimetres (0xFFFF = unknown), and UTC epoch ms.
 */
data class GpsFixPayload(
    val latitudeE7: Int,
    val longitudeE7: Int,
    val accuracyCentimeters: Int,
    val timestampEpochMs: Long
) {
    init {
        require(latitudeE7 in -900_000_000..900_000_000) { "latitude is outside [-90, 90]" }
        require(longitudeE7 in -1_800_000_000..1_800_000_000) { "longitude is outside [-180, 180]" }
        require(accuracyCentimeters in 0..0xFFFF) { "accuracy must fit an unsigned 16-bit field" }
        require(timestampEpochMs >= 0) { "timestamp must be nonnegative" }
    }

    val latitude: Double get() = latitudeE7 / 10_000_000.0
    val longitude: Double get() = longitudeE7 / 10_000_000.0
    val accuracyMeters: Double?
        get() = if (accuracyCentimeters == UNKNOWN_ACCURACY) null else accuracyCentimeters / 100.0

    companion object {
        const val UNKNOWN_ACCURACY = 0xFFFF
    }
}

object GpsPayloadCodec {
    const val VERSION = 1
    const val ENCODED_LENGTH = 19

    fun encode(fix: GpsFixPayload): ByteArray =
        ByteBuffer.allocate(ENCODED_LENGTH)
            .order(ByteOrder.BIG_ENDIAN)
            .put(VERSION.toByte())
            .putInt(fix.latitudeE7)
            .putInt(fix.longitudeE7)
            .putShort(fix.accuracyCentimeters.toShort())
            .putLong(fix.timestampEpochMs)
            .array()

    fun decode(payload: ByteArray): GpsFixPayload {
        require(payload.size == ENCODED_LENGTH) {
            "GPS payload must be exactly $ENCODED_LENGTH bytes"
        }
        val buffer = ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN)
        val version = buffer.get().toInt() and 0xFF
        require(version == VERSION) { "unsupported GPS payload version $version" }
        val latitudeE7 = buffer.int
        val longitudeE7 = buffer.int
        val accuracy = buffer.short.toInt() and 0xFFFF
        val timestamp = buffer.long
        return GpsFixPayload(latitudeE7, longitudeE7, accuracy, timestamp)
    }
}
