# Android DX4-A0 burst receiver

The Android app now has a packet-level receive path from captured microphone
audio through the self-describing A0 frame format and the application packet
envelope.

## Receive chain

1. `AudioRecordCapture` captures mono PCM16 at 48 kHz in 960-sample chunks.
2. `StreamingA0PacketReceiver` feeds the FIR frequency discriminator
   incrementally across microphone chunks and retains a bounded rolling window
   of up to 57,600 samples.
3. Every 4,800 new samples, `A0BurstDecoder` reuses those indexed frequency
   observations, detects a preamble candidate, and searches integer sample offsets,
   and selects a carrier offset from -80 through +80 Hz in 4 Hz increments.
4. The known 64-symbol preamble initializes the A0 finite-memory sequence
   detector. The protected 36-symbol length header is decoded first.
5. The declared payload symbol count is checked against the 600-symbol /
   one-second limit. The payload is sequence-detected with the pulse-shaping
   history carried across the preamble/header/payload boundaries.
6. `LinkCodec` verifies the link CRC and reconstructs the application bytes.
7. `PacketCodec` verifies the application packet sync, length, and CRC.
   Valid packets are delivered to the Messages screen.

The decoder requires 65 samples of post-burst audio to provide the streaming
Hilbert discriminator's fixed look-ahead. When integer-sample acquisition
selects a start one sample late at the end of a finite capture, it clamps the
analysis start to the latest position that still contains the full declared
frame. Tests cover this boundary.

## Tests

JVM tests exercise:
- self-describing burst decoding after leading silence;
- the full 600-symbol / one-second payload;
- rejection when discriminator post-roll is absent;
- detection across arbitrary microphone chunk boundaries;
- bounded rolling-buffer behavior; and
- no false payload from digital silence.

GitHub Actions run 187 passed both Python and Android jobs after the receiver
and rolling-buffer tests were added.

## Explicit limitations

This is a buffered receive implementation, not yet a fully streaming
soft-decision receiver. It has integer-sample acquisition and fixed nominal
symbol timing; fractional timing recovery, sample-clock drift tracking,
continuous carrier tracking, and calibrated noisy-channel performance remain
outstanding. Device microphone and radio-audio tests are still required.
