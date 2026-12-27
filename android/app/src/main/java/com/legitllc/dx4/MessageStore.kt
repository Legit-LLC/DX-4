package com.legitllc.dx4

import android.content.Context
import android.util.Base64
import com.legitllc.dx4.protocol.Dx4Packet
import org.json.JSONArray
import org.json.JSONObject

/** Local-only persistence for the most recent message history. */
class MessageStore(context: Context) {
    private val preferences = context.getSharedPreferences("dx4_messages", Context.MODE_PRIVATE)

    fun load(): List<Message> {
        val raw = preferences.getString(KEY_MESSAGES, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val body = item.optString("body", "")
                    if (body.isEmpty()) continue
                    val direction = item.optString("direction", "Draft")
                    val packetObject = item.optJSONObject("packet")
                    val packet = packetObject?.let { decodePacket(it) }
                    add(Message(body, direction, packet))
                }
            }.takeLast(MAX_MESSAGES)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun save(messages: List<Message>) {
        val array = JSONArray()
        messages.takeLast(MAX_MESSAGES).forEach { message ->
            val item = JSONObject()
                .put("body", message.body)
                .put("direction", message.direction)
            message.packet?.let { item.put("packet", encodePacket(it)) }
            array.put(item)
        }
        preferences.edit().putString(KEY_MESSAGES, array.toString()).apply()
    }

    private fun encodePacket(packet: Dx4Packet): JSONObject =
        JSONObject()
            .put("type", packet.type)
            .put("source", packet.source)
            .put("destination", packet.destination)
            .put("sequence", packet.sequence)
            .put("version", packet.version)
            .put("payload", Base64.encodeToString(packet.payload, Base64.NO_WRAP))

    private fun decodePacket(value: JSONObject): Dx4Packet? = try {
        Dx4Packet(
            type = value.getInt("type"),
            source = value.getInt("source"),
            destination = value.getInt("destination"),
            sequence = value.getInt("sequence"),
            version = value.getInt("version"),
            payload = Base64.decode(value.getString("payload"), Base64.DEFAULT)
        )
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val KEY_MESSAGES = "messages_json"
        private const val MAX_MESSAGES = 200
    }
}
