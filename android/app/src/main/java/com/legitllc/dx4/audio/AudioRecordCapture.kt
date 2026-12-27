package com.legitllc.dx4.audio

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder

/**
 * Lifecycle-controlled mono PCM16 microphone capture at the modem sample rate.
 *
 * The caller must obtain RECORD_AUDIO permission before start(). Audio is
 * delivered on a dedicated worker thread in independent chunks. This class
 * never plays audio, keys PTT, or transmits RF.
 */
class AudioRecordCapture(
    private val onPcm: (ShortArray) -> Unit,
    private val onFailure: (String) -> Unit = {}
) {
    companion object {
        const val SAMPLE_RATE_HZ = 48_000
        const val CHANNEL_COUNT = 1
        const val READ_CHUNK_SAMPLES = 960
    }

    @Volatile
    private var running = false
    private var recorder: AudioRecord? = null
    private var worker: Thread? = null

    val isRunning: Boolean get() = running

    @Synchronized
    fun start() {
        check(!running) { "audio capture is already running" }
        val minimumBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        check(minimumBytes > 0) { "48 kHz mono PCM16 capture is unsupported (code $minimumBytes)" }

        val bufferBytes = maxOf(minimumBytes, READ_CHUNK_SAMPLES * 2 * 2)
        val audioRecord = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferBytes
        )
        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            error("Android could not initialize the microphone at 48 kHz")
        }

        try {
            audioRecord.startRecording()
        } catch (failure: RuntimeException) {
            audioRecord.release()
            throw failure
        }

        recorder = audioRecord
        running = true
        worker = Thread({
            val buffer = ShortArray(READ_CHUNK_SAMPLES)
            try {
                while (running) {
                    val count = audioRecord.read(
                        buffer, 0, buffer.size, AudioRecord.READ_BLOCKING
                    )
                    when {
                        count > 0 -> onPcm(buffer.copyOf(count))
                        count == 0 -> Unit
                        else -> {
                            onFailure("AudioRecord read failed (code $count)")
                            break
                        }
                    }
                }
            } catch (failure: Exception) {
                if (running) onFailure(failure.message ?: "Microphone capture failed")
            } finally {
                running = false
            }
        }, "DX4-AudioRecord").apply {
            isDaemon = true
            start()
        }
    }

    @Synchronized
    fun stop() {
        running = false
        val activeRecorder = recorder
        recorder = null
        if (activeRecorder != null) {
            try {
                if (activeRecorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    activeRecorder.stop()
                }
            } catch (_: IllegalStateException) {
                // The worker may already have observed a device-side stop.
            }
        }
        val activeWorker = worker
        worker = null
        if (activeWorker != null && activeWorker !== Thread.currentThread()) {
            try {
                activeWorker.join(1_500)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        activeRecorder?.release()
    }
}
