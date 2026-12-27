# Chunked A0 burst ingress

`dx4.streaming_a0.StreamingA0BurstDecoder` adds a bounded, chunk-oriented
ingress boundary for a complete self-describing DX4-A0 burst.

## Current behavior

- Accepts arbitrary one-dimensional audio chunks, including chunks that split
  at any sample boundary.
- Copies accepted chunks and tracks the cumulative sample count.
- Rejects non-finite samples, multidimensional input, writes after close, and
  any input that would exceed the configured burst duration.
- Defaults to a hard 48,000-sample ceiling at 48 kHz: one second.
- On `finish()`, concatenates the buffered burst and invokes the existing
  offline self-describing decoder.
- `finish()` closes the collector even if decoding fails; a failed burst cannot
  be resumed or appended to.

## Important limitation

This is **not yet a real-time streaming demodulator**. `feed()` does not perform
carrier acquisition, timing recovery, symbol decisions, or early header decode.
All DSP and packet decoding still occur in `finish()` using the batch reference
receiver. The module establishes chunk-safe transport ingress and a strict
bounded buffer without pretending that the offline receiver is already
continuous or low-latency.

## Next receiver milestone

Replace the buffered batch decode with a stateful front end that preserves
filter, phase, timing, and carrier-tracking state across calls to `feed()`. It
must produce the same packet result for arbitrary chunk partitions, acquire
the preamble without knowing the burst start in advance, and stop accepting
samples at the configured one-second boundary. That implementation needs
separate tests for chunk invariance, acquisition latency, clock/frequency
offset tracking, and bounded memory.

The independent transmission policy remains separate: this collector does not
enforce the 30-second start-to-start interval or physically stop a radio.
Those controls belong in the transport/PTT integration layer.
