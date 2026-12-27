package com.legitllc.dx4.audio

import org.junit.Assert.assertThrows
import org.junit.Test

class AudioTrackTransmitterTest {
    @Test
    fun rejectsEmptyAudioBeforeOpeningDevice() {
        assertThrows(IllegalArgumentException::class.java) {
            AudioTrackTransmitter().transmit(ShortArray(0))
        }
    }

    @Test
    fun rejectsAudioLongerThanOneSecondBeforeOpeningDevice() {
        assertThrows(IllegalArgumentException::class.java) {
            AudioTrackTransmitter().transmit(ShortArray(48_001))
        }
    }
}
