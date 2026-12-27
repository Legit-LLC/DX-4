package com.legitllc.dx4.modem

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class StreamingFrequencyDiscriminatorTest {
    private fun tone(frequencyHz: Double, count: Int, sampleRate: Double): DoubleArray =
        DoubleArray(count) { index ->
            kotlin.math.cos(2.0 * Math.PI * frequencyHz * index / sampleRate)
        }

    @Test
    fun outputIsInvariantToArbitraryChunkBoundaries() {
        val sampleRate = 48_000.0
        val samples = tone(1900.0, 8192, sampleRate)
        val whole = StreamingFrequencyDiscriminator(sampleRate, halfLength = 64).feed(samples)
        val chunked = StreamingFrequencyDiscriminator(sampleRate, halfLength = 64)
        val cuts = intArrayOf(0, 1, 17, 64, 65, 511, 2048, 4097, 7001, samples.size)
        val frequencyParts = mutableListOf<DoubleArray>()
        val indexParts = mutableListOf<LongArray>()
        for (i in 0 until cuts.lastIndex) {
            val part = chunked.feed(samples.copyOfRange(cuts[i], cuts[i + 1]))
            frequencyParts += part.frequencyHz
            indexParts += part.sampleIndices
        }
        val actualFrequencies = frequencyParts.flatMap { it.toList() }.toDoubleArray()
        val actualIndices = indexParts.flatMap { it.toList() }.toLongArray()
        assertArrayEquals(whole.sampleIndices, actualIndices)
        assertEquals(whole.frequencyHz.size, actualFrequencies.size)
        whole.frequencyHz.indices.forEach {
            assertEquals(whole.frequencyHz[it], actualFrequencies[it], 1e-10)
        }
        assertEquals(1L, actualIndices.first())
        assertEquals((samples.size - 64 - 1).toLong(), actualIndices.last())
        assertEquals(samples.size.toLong(), chunked.inputSamples)
        assertEquals(0, chunked.warmupRemaining)
    }

    @Test
    fun coversAllFourDx4AudioStates() {
        for (frequency in doubleArrayOf(1120.0, 1640.0, 2120.0, 2680.0)) {
            val samples = tone(frequency, 12_000, 48_000.0)
            val result = StreamingFrequencyDiscriminator().feed(samples)
            val steady = result.frequencyHz.drop(500).sorted()
            assertTrue(kotlin.math.abs(steady[steady.size / 2] - frequency) < 1.0)
        }
    }

    @Test
    fun estimatesPositiveAudioCarrier() {
        val samples = tone(1900.0, 12_000, 48_000.0)
        val result = StreamingFrequencyDiscriminator().feed(samples)
        val steady = result.frequencyHz.drop(500).sorted()
        assertTrue(kotlin.math.abs(steady[steady.size / 2] - 1900.0) < 1.0)
    }

    @Test
    fun phaseReferencePersistsAcrossChunkBoundary() {
        val samples = tone(2137.0, 4096, 48_000.0)
        val discriminator = StreamingFrequencyDiscriminator(halfLength = 48)
        val first = discriminator.feed(samples.copyOfRange(0, 777))
        val second = discriminator.feed(samples.copyOfRange(777, samples.size))
        val frequencies = first.frequencyHz.toList() + second.frequencyHz.toList()
        val indices = first.sampleIndices.toList() + second.sampleIndices.toList()
        assertEquals(samples.size - 48 - 1, frequencies.size)
        assertEquals(1L, indices.first())
        assertEquals((samples.size - 48 - 1).toLong(), indices.last())
        val sorted = frequencies.drop(200).sorted()
        assertTrue(kotlin.math.abs(sorted[sorted.size / 2] - 2137.0) < 1.0)
    }

    @Test
    fun rejectsNonFiniteInputAndUseAfterFinish() {
        val discriminator = StreamingFrequencyDiscriminator()
        assertThrows(IllegalArgumentException::class.java) {
            discriminator.feed(doubleArrayOf(0.0, Double.NaN))
        }
        assertEquals(0L, discriminator.inputSamples)
        discriminator.feed(DoubleArray(100))
        discriminator.finish()
        assertThrows(IllegalStateException::class.java) {
            discriminator.feed(doubleArrayOf(0.0))
        }
        assertThrows(IllegalStateException::class.java) { discriminator.finish() }
    }

    @Test
    fun rejectsInvalidConfiguration() {
        assertThrows(IllegalArgumentException::class.java) {
            StreamingFrequencyDiscriminator(sampleRate = 0.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            StreamingFrequencyDiscriminator(halfLength = 3)
        }
    }
}
