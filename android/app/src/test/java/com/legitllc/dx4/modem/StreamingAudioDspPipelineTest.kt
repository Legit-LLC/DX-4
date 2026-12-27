package com.legitllc.dx4.modem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

class StreamingAudioDspPipelineTest {
    private fun pcmTones(states: DoubleArray, samplesPerSymbol: Int, extra: Int): ShortArray {
        val sampleRate = 48_000.0
        val count = states.size * samplesPerSymbol + extra
        val output = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val symbol = (i / samplesPerSymbol).coerceAtMost(states.lastIndex)
            val frequency = states[symbol]
            output[i] = (sin(phase) * 24_000.0).roundToInt().toShort()
            phase += 2.0 * PI * frequency / sampleRate
        }
        return output
    }

    @Test
    fun pcmChunksProduceSameSymbolsAsSingleChunk() {
        val pcm = pcmTones(doubleArrayOf(1120.0, 1640.0, 2120.0, 2680.0), 80, 65)
        val whole = StreamingAudioDspPipeline().feed(pcm)
        val pipeline = StreamingAudioDspPipeline()
        val parts = mutableListOf<Double>()
        var offset = 0
        val sizes = intArrayOf(1, 17, 64, 3, 111, 29, 2, 80, 7, 71)
        var partIndex = 0
        while (offset < pcm.size) {
            val end = (offset + sizes[partIndex % sizes.size]).coerceAtMost(pcm.size)
            parts += pipeline.feed(pcm.copyOfRange(offset, end)).frequencyHz.toList()
            offset = end
            partIndex++
        }
        assertEquals(whole.frequencyHz.size, parts.size)
        whole.frequencyHz.indices.forEach {
            assertEquals(whole.frequencyHz[it], parts[it], 1e-9)
        }
        assertEquals(4, parts.size)
        assertEquals(385L, pipeline.inputSamples)
        assertEquals(4L, pipeline.emittedSymbols)
        assertTrue(parts.all { it.isFinite() })
    }

    @Test
    fun finishDiscardsIncompleteSymbolAndRejectsFurtherInput() {
        val pipeline = StreamingAudioDspPipeline()
        pipeline.feed(ShortArray(64))
        pipeline.feed(ShortArray(40))
        pipeline.finish()
        assertTrue(pipeline.isFinished)
        assertEquals(0L, pipeline.emittedSymbols)
        assertThrows(IllegalStateException::class.java) {
            pipeline.feed(shortArrayOf(1))
        }
    }

    @Test
    fun rejectsInvalidDiscriminatorLengthBeforeAllocation() {
        assertThrows(IllegalArgumentException::class.java) {
            StreamingFrequencyDiscriminator(halfLength = -1)
        }
    }
}
