package com.legitllc.dx4

import com.legitllc.dx4.protocol.Dx4Packet

data class Message(
    val body: String,
    val direction: String = "Draft",
    val packet: Dx4Packet? = null
)
