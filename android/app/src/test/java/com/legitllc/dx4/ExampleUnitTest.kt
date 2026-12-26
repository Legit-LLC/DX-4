package com.legitllc.dx4

import org.junit.Assert.assertEquals
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun versionNameIsCurrentFoundation() {
        assertEquals(1, com.legitllc.dx4.protocol.PacketCodec.CURRENT_VERSION)
    }
}
