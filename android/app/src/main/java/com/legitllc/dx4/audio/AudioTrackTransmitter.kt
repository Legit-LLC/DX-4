package com.legitllc.dx4.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import com.legitllc.dx4.radio.TransmissionGate

data class AudioTransmitResult(
    val samplesWritten: Int,
    val durationMilliseconds: Long,
    val stoppedAtOneSecondLimit: Boolean,
    val exceededMaximum: Boolean
)

/**
 * Plays one already-encoded DX4 PCM16 burst through Android's selected output.
 *
 * The monotonic TransmissionGate is acquired immediately before playback.
 * AudioTrack is written in small nonblocking chunks and is stopped/flushed
 * when the gate reaches its one-second limit. The 30-second start interval
 * is enforced by the same gate. This class does not key or control radio PTT.
 */
class AudioTrackTransmitter(
    private val gate: TransmissionGate = TransmissionGate()
) {
    companion object {
        const val SAMPLE_RATE_HZ = 48_000
        const val MAXIMUM_SAMPLES = SAMPLE_RATE_HZ
        const val WRITE_CHUNK_SAMPLES = 960
    }

    fun transmit(pcm16: ShortArray): AudioTransmitResult {
        require(pcm16.isNotEmpty()) { "audio burst must not be empty" }
        require(pcm16.size <= MAXIMUM_SAMPLES) {
            "audio burst exceeds the one-second PCM sample limit"
        }

        val minimumBufferBytes = AudioTrack.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        check(minimumBufferBytes > 0) {
            "48 kHz mono PCM16 playback is unsupported (code $minimumBufferBytes)"
        }

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE_HZ)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(minimumBufferBytes, WRITE_CHUNK_SAMPLES * 4))
            .build()

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            error("Android could not initialize 48 kHz audio playback")
        }

        val allowed = try {
            gate.tryBegin(SystemClock.elapsedRealtime())
        } catch (failure: Exception) {
            track.release()
            throw failure
        }
        if (!allowed) {
            track.release()
            throw IllegalStateException(
                "Transmission blocked: an active burst or the 30-second interval is still in effect"
            )
        }

        var written = 0
        var stoppedAtLimit = false
        var completed: TransmissionGate.CompletedBurst? = null
        try {
            track.play()
            while (written < pcm16.size) {
                if (gate.mustStop(SystemClock.elapsedRealtime())) {
                    stoppedAtLimit = true
                    break
                }
                val count = track.write(
                    pcm16,
                    written,
                    minOf(WRITE_CHUNK_SAMPLES, pcm16.size - written),
                    AudioTrack.WRITE_NON_BLOCKING
                )
                when {
                    count > 0 -> written += count
                    count == 0 -> SystemClock.sleep(1)
                    else -> error("AudioTrack write failed (code $count)")
                }
            }

            // Do not return while queued samples are still playing. If the
            // one-second gate expires, stop and flush instead of draining.
            while (!stoppedAtLimit && track.playbackHeadPosition < written) {
                if (gate.mustStop(SystemClock.elapsedRealtime())) {
                    stoppedAtLimit = true
                    break
                }
                SystemClock.sleep(1)
            }
        } finally {
            try {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
                track.flush()
                track.stop()
            } finally {
                try {
                    track.release()
                } finally {
                    completed = gate.finish(SystemClock.elapsedRealtime())
                }
            }
        }

        val finish = completed ?: error("transmission gate did not finish")
        return AudioTransmitResult(
            samplesWritten = written,
            durationMilliseconds = finish.durationMs,
            stoppedAtOneSecondLimit = stoppedAtLimit,
            exceededMaximum = finish.exceededMaximum
        )
    }
}
