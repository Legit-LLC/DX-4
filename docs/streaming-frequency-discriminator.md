# Stateful streaming frequency discriminator

`dx4.streaming_discriminator.StreamingFrequencyDiscriminator` is the first
stateful DSP stage in the DX4-A0 Python receiver path. The same algorithm is
ported to `com.legitllc.dx4.modem.StreamingFrequencyDiscriminator` for Android.

## Operation

- Uses a windowed FIR Hilbert transformer and a matching delayed in-phase
  branch to construct an analytic signal from real audio.
- Retains FIR input history and the previous analytic sample across calls to
  `feed()`.
- Produces sample-to-sample phase-difference frequency estimates with the
  original input-stream sample index at the end of each phase interval.
- Uses a fixed group delay of `half_length` samples (64 by default). Because
  the symmetric Hilbert FIR needs future samples to form its delayed analytic
  output, the newest reported sample index trails the latest input by that
  fixed delay. No artificial tail is emitted by `finish()`.
- Retains only fixed-size FIR history and one complex phase reference; memory
  use does not grow with stream duration.
- Rejects non-finite input and rejects calls after `finish()`.

## Verified behavior

Python and Android unit tests compare one-shot processing with arbitrary chunk
partitions, including one-sample chunks and boundaries inside FIR warm-up.
They verify identical concatenated estimates and sample indices, phase
continuity across chunk boundaries, and recovery of the four A0 audio states
(1120, 1640, 2120, and 2680 Hz) to within 1 Hz median error in clean synthetic
tone tests. This is a component-level test, not a noisy-channel performance
claim.

## Limits and next steps

This is a stateful DSP primitive, not yet a complete streaming modem receiver.
It does not perform burst detection, preamble correlation, carrier-offset
tracking, fractional symbol timing recovery, symbol-rate integration,
sequence detection, or packet CRC validation. Its FIR group delay and
frequency ripple must be characterized across the full A0 audio band, with
noise, clipping, AGC, sample-clock error, and real radio audio.

Next, build stateful symbol-timing and acquisition on these indexed frequency
observations, then connect symbol decisions to the existing Viterbi detector
and self-describing burst decoder. The Android implementation must then be
connected to `AudioRecord` with lifecycle-safe start/stop, permission handling,
and measured processing latency. Only after those stages are tested together
should this be described as a streaming packet receiver.
