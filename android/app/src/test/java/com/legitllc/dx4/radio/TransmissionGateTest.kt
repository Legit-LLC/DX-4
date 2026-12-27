package com.legitllc.dx4.radio

import org.junit.Assert.*
import org.junit.Test

class TransmissionGateTest {
    @Test
    fun permitsFirstBurstAndBlocksUntilThirtySecondsAfterItsStart() {
        val gate = TransmissionGate()
        assertTrue(gate.tryBegin(10_000L))
        assertFalse(gate.tryBegin(10_001L))
        assertEquals(500L, gate.finish(10_500L).durationMs)
        assertFalse(gate.tryBegin(39_999L))
        assertTrue(gate.tryBegin(40_000L))
    }

    @Test
    fun signalsStopAtOneSecond() {
        val gate = TransmissionGate()
        assertTrue(gate.tryBegin(0L))
        assertFalse(gate.mustStop(999L))
        assertTrue(gate.mustStop(1_000L))
        val completed = gate.finish(1_000L)
        assertEquals(1_000L, completed.durationMs)
        assertFalse(completed.exceededMaximum)
    }

    @Test
    fun reportsAnOverlongBurstIfTransportFailsToStop() {
        val gate = TransmissionGate()
        assertTrue(gate.tryBegin(1L))
        assertTrue(gate.mustStop(1_001L))
        assertTrue(gate.finish(1_050L).exceededMaximum)
    }

    @Test
    fun activeBurstCannotBeReentered() {
        val gate = TransmissionGate()
        assertTrue(gate.tryBegin(5L))
        assertFalse(gate.tryBegin(30_005L))
        assertTrue(gate.isActive())
        gate.finish(100L)
        assertFalse(gate.isActive())
    }

    @Test
    fun rejectsClockRegressionAndInvalidIntervals() {
        val gate = TransmissionGate()
        assertTrue(gate.tryBegin(20_000L))
        gate.finish(20_100L)
        assertFalse(gate.tryBegin(19_999L))
        assertThrows(IllegalArgumentException::class.java) {
            TransmissionGate(maximumBurstMs = 2_000L, minimumStartIntervalMs = 1_000L)
        }
    }
    @Test
    fun restoredStartTimePreservesIntervalAcrossProcessRestart() {
        val gate = TransmissionGate(initialLastStartMs = 10_000L)
        assertFalse(gate.tryBegin(39_999L))
        assertTrue(gate.tryBegin(40_000L))
    }

    @Test
    fun persistsStartBeforeGrantingTransmission() {
        var persisted: Long? = null
        val gate = TransmissionGate(onStart = { persisted = it })
        assertTrue(gate.tryBegin(123_456L))
        assertEquals(123_456L, persisted)
    }

    @Test
    fun persistenceFailureFailsClosedWithoutActivatingGate() {
        val gate = TransmissionGate(onStart = { error("storage unavailable") })
        assertThrows(IllegalStateException::class.java) {
            gate.tryBegin(1_000L)
        }
        assertFalse(gate.isActive())
    }

}
