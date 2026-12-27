package com.legitllc.dx4.modem

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingSymbolIntegratorTest {
    private fun chunk(values: DoubleArray, start: Long = 1L) = FrequencyChunk(
        values, LongArray(values.size) { start + it }
    )

    @Test
    fun retainsPartialSymbolUntilAllSamplesArrive() {
        val integrator = StreamingSymbolIntegrator(80)
        val first = integrator.feed(chunk(DoubleArray(37) { 1120.0 }))
        assertEquals(0, first.frequencyHz.size)
        assertEquals(37, integrator.partialSampleCount)
        val second = integrator.feed(chunk(DoubleArray(43) { 1120.0 }, start = 38L))
        assertArrayEquals(doubleArrayOf(1120.0), second.frequencyHz, 1e-9)
        assertArrayEquals(longArrayOf(0L), second.symbolIndices)
        assertArrayEquals(longArrayOf(80L), second.endSampleIndices)
        assertEquals(0, integrator.partialSampleCount)
    }

    @Test
    fun integratesAllFourDx4ToneStates() {
        val levels = doubleArrayOf(1120.0, 1640.0, 2120.0, 2680.0)
        val values = DoubleArray(80 * levels.size) { levels[it / 80] }
        val result = StreamingSymbolIntegrator(80).feed(chunk(values))
        assertArrayEquals(levels, result.frequencyHz, 1e-9)
        assertArrayEquals(longArrayOf(0, 1, 2, 3), result.symbolIndices)
        assertArrayEquals(longArrayOf(80, 160, 240, 320), result.endSampleIndices)
    }

    @Test
    fun outputIsInvariantToArbitraryChunkBoundaries() {
        val values = DoubleArray(997) { 1000.0 + it * 1.7 }
        val whole = StreamingSymbolIntegrator(80).feed(chunk(values))
        val integrator = StreamingSymbolIntegrator(80)
        val means = ArrayList<Double>()
        val numbers = ArrayList<Long>()
        val ends = ArrayList<Long>()
        val sizes = intArrayOf(1, 17, 63, 80, 2, 191, 3, 211, 429)
        var start = 0
        for (size in sizes) {
            if (start >= values.size) break
            val stop = minOf(values.size, start + size)
            val part = integrator.feed(chunk(values.copyOfRange(start, stop), start + 1L))
            means.addAll(part.frequencyHz.toList())
            numbers.addAll(part.symbolIndices.toList())
            ends.addAll(part.endSampleIndices.toList())
            start = stop
        }
        assertArrayEquals(whole.frequencyHz, means.toDoubleArray(), 1e-9)
        assertArrayEquals(whole.symbolIndices, numbers.toLongArray())
        assertArrayEquals(whole.endSampleIndices, ends.toLongArray())
        assertEquals(values.size % 80, integrator.partialSampleCount)
    }

    @Test
    fun rejectsMissingRepeatedOrOutOfOrderIndices() {
        val integrator = StreamingSymbolIntegrator(8)
        integrator.feed(chunk(doubleArrayOf(1.0, 2.0, 3.0)))
        val missing = FrequencyChunk(DoubleArray(5), longArrayOf(5, 6, 7, 8, 9))
        assertThrows(IllegalArgumentException::class.java) { integrator.feed(missing) }
        val duplicate = FrequencyChunk(doubleArrayOf(1.0, 2.0), longArrayOf(4, 4))
        assertThrows(IllegalArgumentException::class.java) {
            StreamingSymbolIntegrator(8).feed(duplicate)
        }
    }

    @Test
    fun rejectsNonFiniteValuesAndUseAfterFinish() {
        val integrator = StreamingSymbolIntegrator(8)
        assertThrows(IllegalArgumentException::class.java) {
            integrator.feed(chunk(doubleArrayOf(1.0, Double.NaN)))
        }
        integrator.feed(chunk(DoubleArray(5)))
        integrator.finish()
        assertEquals(5, integrator.partialSampleCount)
        assertThrows(IllegalStateException::class.java) {
            integrator.feed(chunk(DoubleArray(3), start = 6L))
        }
        assertThrows(IllegalStateException::class.java) { integrator.finish() }
    }

    @Test
    fun requiresPositiveSymbolLength() {
        assertThrows(IllegalArgumentException::class.java) { StreamingSymbolIntegrator(0) }
        assertThrows(IllegalArgumentException::class.java) { StreamingSymbolIntegrator(-1) }
    }

    @Test
    fun connectsDirectlyToStreamingDiscriminator() {
        val sampleRate = 48_000.0
        val tone = DoubleArray(80 * 4 + 64) { index ->
            kotlin.math.cos(2.0 * Math.PI * 1640.0 * index / sampleRate)
        }
        val discriminator = StreamingFrequencyDiscriminator(sampleRate, halfLength = 64)
        val integrator = StreamingSymbolIntegrator(80)
        val first = integrator.feed(discriminator.feed(tone.copyOfRange(0, 113)))
        val second = integrator.feed(discriminator.feed(tone.copyOfRange(113, tone.size)))
        val observations = first.frequencyHz.toList() + second.frequencyHz.toList()
        assertEquals(4, observations.size)
        assertTrue(kotlin.math.abs(observations.sorted()[2] - 1640.0) < 1.0)
    }
}
