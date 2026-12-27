package com.legitllc.dx4.protocol

/**
 * DX-4 application packet envelope.
 *
 * Wire layout (network byte order):
 *   sync[2] | version[1] | type[1] | source[2] | destination[2] |
 *   sequence[2] | payloadLength[2] | payload[n] | CRC-16/CCITT-FALSE[2]
 *
 * This is the application framing layer. The Android app connects it to the
 * experimental A0 audio encoder/decoder; radio PTT remains manual and the
 * application format is still a project-specific research convention.
 */
data class Dx4Packet(
    val type: Int,
    val source: Int,
    val destination: Int,
    val sequence: Int,
    val payload: ByteArray,
    val version: Int = PacketCodec.CURRENT_VERSION
) {
    init {
        require(type in 0..255) { "type must fit in one byte" }
        require(source in 0..65535) { "source must fit in two bytes" }
        require(destination in 0..65535) { "destination must fit in two bytes" }
        require(sequence in 0..65535) { "sequence must fit in two bytes" }
        require(version in 0..255) { "version must fit in one byte" }
        require(payload.size <= PacketCodec.MAX_PAYLOAD) { "payload exceeds ${PacketCodec.MAX_PAYLOAD} bytes" }
    }

    override fun equals(other: Any?): Boolean =
        other is Dx4Packet &&
            type == other.type && source == other.source &&
            destination == other.destination && sequence == other.sequence &&
            version == other.version && payload.contentEquals(other.payload)

    override fun hashCode(): Int =
        31 * (31 * (31 * type + source) + destination) + payload.contentHashCode()
}

object PacketCodec {
    const val CURRENT_VERSION = 1
    const val MAX_PAYLOAD = 1024

    // Initial application type assignments; payload formats remain versioned separately.
    const val TYPE_TEXT = 1
    const val TYPE_GPS = 2
    const val TYPE_ACK = 3
    private const val SYNC_A = 0xD3
    private const val SYNC_B = 0x91
    private const val HEADER_SIZE = 10
    private const val CRC_SIZE = 2

    fun encode(packet: Dx4Packet): ByteArray {
        val body = ByteArray(HEADER_SIZE + packet.payload.size)
        body[0] = packet.version.toByte()
        body[1] = packet.type.toByte()
        putU16(body, 2, packet.source)
        putU16(body, 4, packet.destination)
        putU16(body, 6, packet.sequence)
        putU16(body, 8, packet.payload.size)
        packet.payload.copyInto(body, HEADER_SIZE)

        val crc = crc16CcittFalse(body)
        return ByteArray(2 + body.size + CRC_SIZE).also { frame ->
            frame[0] = SYNC_A.toByte()
            frame[1] = SYNC_B.toByte()
            body.copyInto(frame, 2)
            putU16(frame, 2 + body.size, crc)
        }
    }

    fun decode(frame: ByteArray): Dx4Packet {
        require(frame.size >= 2 + HEADER_SIZE + CRC_SIZE) { "frame too short" }
        require(u8(frame[0]) == SYNC_A && u8(frame[1]) == SYNC_B) { "sync mismatch" }

        val payloadLength = getU16(frame, 2 + 8)
        require(payloadLength <= MAX_PAYLOAD) { "payload too large" }
        val expectedSize = 2 + HEADER_SIZE + payloadLength + CRC_SIZE
        require(frame.size == expectedSize) { "frame length mismatch" }

        val bodyEnd = frame.size - CRC_SIZE
        val body = frame.copyOfRange(2, bodyEnd)
        val expectedCrc = getU16(frame, bodyEnd)
        require(crc16CcittFalse(body) == expectedCrc) { "CRC mismatch" }

        val payload = frame.copyOfRange(2 + HEADER_SIZE, bodyEnd)
        return Dx4Packet(
            version = u8(frame[2]),
            type = u8(frame[3]),
            source = getU16(frame, 4),
            destination = getU16(frame, 6),
            sequence = getU16(frame, 8),
            payload = payload
        )
    }

    /** CRC-16/CCITT-FALSE: poly 0x1021, init 0xFFFF, no reflection, xorout 0. */
    fun crc16CcittFalse(data: ByteArray): Int {
        var crc = 0xFFFF
        for (byte in data) {
            crc = crc xor (u8(byte) shl 8)
            repeat(8) {
                crc = if ((crc and 0x8000) != 0) {
                    (crc shl 1) xor 0x1021
                } else {
                    crc shl 1
                }
                crc = crc and 0xFFFF
            }
        }
        return crc
    }

    private fun putU16(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value ushr 8).toByte()
        target[offset + 1] = value.toByte()
    }

    private fun getU16(source: ByteArray, offset: Int): Int =
        (u8(source[offset]) shl 8) or u8(source[offset + 1])

    private fun u8(value: Byte): Int = value.toInt() and 0xFF
}
