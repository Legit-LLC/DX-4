# Stateful streaming frequency discriminator

`dx4.streaming_discriminator.StreamingFrequencyDiscriminator` is the first
stateful DSP stage in the DX4-A0 receiver path.

## Operation

- Uses a causal, windowed FIR Hilbert transformer and a matching delayed
  in-phase branch to construct an analytic signal from real audio.
- Retains the FIR input history and previous analytic sample across calls to
  `feed()`.
- Produces sample-to-sample phase-difference frequency estimates with the
  input-stream sample index at the end of each phase interval.
- Uses a fixed group-delay warm-up of `half_length` samples (64 by default).
- Retains only a fixed-size FIR history and one complex phase reference;
  memory use does not grow with stream duration.
- Rejects non-finite or non-one-dimensional chunks and rejects input after
  `finish()`.

## Verified behavior

Tests compare one-shot processing with many arbitrary chunk partitions,
including one-sample chunks and boundaries inside the FIR warm-up. They check
that the concatenated frequency estimates and sample indices are invariant
to chunking, that positive audio tones produce positive frequency estimates,
and that phase continuity is preserved across chunk boundaries.

## Limits and next steps

This stage is not yet a complete streaming modem receiver. The current
implementation does not perform burst detection, preamble correlation,
carrier-offset tracking, fractional symbol timing recovery, symbol-rate
integration, sequence detection, or packet CRC validation. Its FIR group
delay and frequency ripple must be characterized across the entire A0 audio
band, with noise, clipping, AGC, sample-clock error, and real radio audio.

Next, build a stateful symbol-timing and acquisition layer on these indexed
frequency observations, then connect its symbol decisions to the existing
Viterbi detector and self-describing burst decoder. Only after those stages
are tested together should this be described as a streaming packet receiver.
