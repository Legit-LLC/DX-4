# Android DX4-A0 burst encoder

The Kotlin Android code now has a deterministic PCM16 encoder for the
self-describing DX4-A0 research burst. It mirrors the Python reference's
symbol mapping, preamble generator, protected two-byte length header,
independently protected payload, pulse shaping, and continuous-phase audio
generation.

## Current parameters

- Sample rate: 48,000 Hz.
- Symbol rate: 600 symbols/second.
- Samples per symbol: 80.
- Center audio frequency: 1,900 Hz.
- Frequency offsets: -780, -260, +220, +780 Hz.
- Pulse-shaping taps: 1, 2, 3, 2, 1, normalized.
- Preamble: 64 four-state symbols.
- Protected length header: 36 symbols.
- Hard maximum burst: 600 symbols / 48,000 PCM samples / 1 second.

The implementation is `A0BurstCodec.encodeSelfDescribing`. Its PCM16 output is
played by `AudioTrackTransmitter`, which applies the monotonic transmission
gate. The app does not key or control radio PTT.

## Capacity

The link layer needs 500 payload symbols for a 60-byte input. Together with
the 64-symbol preamble and 36-symbol length header, this is exactly 600
symbols. A 61-byte input needs 508 payload symbols and is rejected because
the total would exceed the one-second ceiling.

If the 60-byte link input is the existing 14-byte Android packet envelope,
46 bytes remain for application data.

## Remaining transmitter work

This is digital waveform generation only. It has not been connected to
Android `AudioTrack`, wired/acoustic routing, a supported PTT mechanism, or
the transmission scheduling gate. No RF transmission is performed by this
encoder. A later transmitter controller must enforce the one-second maximum
and 30-second minimum start interval at the actual output/PTT boundary.
