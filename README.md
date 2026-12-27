# DX-4

DX-4 is a hardware-independent research project for robust digital data
communications over constrained audio/radio channels. Development begins with
reproducible simulation and measured comparisons before hardware integration.

## Current state: 0.1 research foundation

The repository contains a Python reference laboratory with:

- configurable continuous-phase M-FSK waveform generation;
- a symbol-synchronous, noncoherent correlator receiver;
- deterministic AWGN, frequency-offset, gain and clipping channel helpers;
- BER/PER metrics and a repeatable command-line SNR sweep;
- initial tests and an experimental plan.

Conventional 2-FSK and uniform 4-FSK are benchmark controls only. The first
distinct exploratory waveform, DX4-A0, is implemented separately with
nonuniform frequency states and finite-memory frequency shaping. It is a
research candidate, not a validated or optimized modem.

## Quick start

```bash
python -m pip install -e ".[dev]"
pytest
dx4-sweep --symbols 20000
```

## Important limitations

The current detector assumes known symbol timing and configured tone offsets.
The CLI reports **sample-power SNR**, not Eb/N0. Its results are useful for
smoke testing only and must not be presented as a fair comparison with published
Eb/N0 curves or as real-radio performance.

See [docs/experiment-plan.md](docs/experiment-plan.md) for controlled comparison
rules and the next engineering milestones.


## Synchronization and Eb/N0 research

The modem research now includes a batch known-preamble acquisition receiver
with fractional-sample start search, audio-frequency offset search, and
sample-clock error estimation. It also includes a reproducible 1200 bit/s
Eb/N0 comparison against 2-FSK and uniform 4-FSK.

Run the ideal symbol-synchronous baseline with:

```bash
python -m pip install -e ".[dev]"
python -m dx4.comparison
pytest -q
```

See [the synchronization and Eb/N0 methodology](docs/synchronization-and-ebn0.md)
for the control-only measured baseline and remaining validation work. See
[the DX-4 waveform design](docs/dx4-waveform-design.md) for the candidate A0
definition and its current receiver/validation gaps. No performance advantage
is claimed before a matched receiver and fair comparison exist.



## One-second packet and transmission scheduling

The current A0 framing assumptions and theoretical payload limits are documented
in [the one-second packet budget](docs/packet-budget.md). Android audio playback
is now connected to a monotonic-clock transmission gate that enforces the
one-second burst ceiling and 30-second minimum start interval. The last start
time is persisted across app process restarts. Audio is played through
`AudioTrack`; radio PTT remains manual and is not controlled by the app. See
[the Android transmitter notes](docs/android-audio-transmitter.md).


## Bit-level link coding

A reference byte-to-four-state-symbol pipeline now lives in
[`dx4/coding.py`](dx4/coding.py), with its processing order and limitations
documented in [the bit-level link pipeline](docs/bit-level-link-pipeline.md).
It includes an additional CRC-16/CCITT-FALSE, a terminated rate-1/2 K=3
convolutional code, a rectangular block interleaver, four-state bit-pair
mapping, and hard-decision Viterbi reconstruction. The pipeline is not yet
connected to the A0 waveform, and its FEC/interleaver parameters remain
experimental. No RF-channel performance is implied by its digital loopback.


## DX4-A0 end-to-end burst loopback

The `dx4/burst_a0.py` wrapper connects the byte-level FEC/interleaver
pipeline to the A0 modulator and offline preamble-acquisition receiver. It
provides both a legacy fixed-length path and a self-describing path with a
protected two-byte payload-length header, so the latter does not require
out-of-band knowledge of the payload length. See
[the A0 burst integration notes](docs/a0-burst-integration.md). This remains
a simulated offline reference; it is not a streaming implementation or a
real-radio validation.


For the current 600-symbol/s A0 candidate, the self-describing encoder's
calculated maximum payload is 46 application bytes when carrying the existing
14-byte Android packet envelope. This includes a 64-symbol preamble, 36-symbol
protected length header, link CRC, convolutional-code tail bits, and
interleaver padding. The legacy format without the on-air length header allows
50 application bytes under the same packet-envelope assumption. See the
integration notes for the exact arithmetic.


The A0 burst wrapper emits exactly one sample per configured sample-clock
instant within the symbol intervals; its receiver-only terminal extrapolation
is not included in the transmitted buffer. This keeps the digital burst
duration aligned with the symbol count rather than adding an extra sample.


## A0 passband channel experiments

The end-to-end A0 burst path now has a deterministic real-passband AWGN
sweep harness with packet-error and acquisition/decode-failure accounting.
It can also apply carrier offset, leading silence, gain, and clipping before
noise is added. SNR is measured from waveform sample power, **not Eb/N0**;
the receiver's discriminator-domain Viterbi noise parameter is a separate
quantity. See [the A0 channel sweep methodology](docs/a0-channel-sweep.md).
These are initial simulation tools, not calibrated sensitivity or radio
performance results.


## Project closeout

The current implementation boundary, verified software scope, and remaining device/release blockers are tracked in [the project closeout report](docs/project-closeout.md).

## Current protocol specification

The current packet envelope, link coding, A0 waveform, GPS payload, ACK semantics, Android receive/transmit behavior, and explicit limitations are consolidated in [DX-4 protocol v1](docs/dx4-protocol-v1.md).

## Android live packet reception

The Android Radio screen now captures permission-gated 48 kHz mono PCM16
audio, buffers microphone chunks, acquires self-describing DX4-A0 bursts,
decodes the protected length header and payload, verifies both link and
application CRCs, and delivers valid packets to Messages. The app also has a
versioned 19-byte GPS fix payload, fresh-location acquisition, and user-triggered
ACK packets. Acquisition is integer-sample with fixed nominal symbol timing;
fractional timing recovery, sample-clock tracking, automatic ACK/retry logic,
and noisy real-radio validation remain outstanding. See
[Android live audio ingress](docs/android-audio-capture.md),
[the A0 packet receiver notes](docs/android-a0-burst-receiver.md),
[the GPS/ACK payload notes](docs/android-gps-and-ack.md), and
[the local message-store notes](docs/android-message-store.md). Received ACKs
are matched to stored outgoing packet sequences; users can manually resend
unacknowledged packets, while automatic ACKs and retries are not implemented.


## Android link coding

The Android app now includes a Kotlin port of the Python link layer: CRC-16,
terminated rate-1/2 convolutional coding, block interleaving, four-state
mapping, and hard-decision Viterbi decoding. It has JVM tests for round trips,
single coded-bit correction, CRC rejection, and A0 symbol-budget counts. It is connected to the Android A0 packet receiver and PCM burst encoder.
See [the Android link codec notes](docs/android-link-codec.md).


## Android DX4-A0 PCM burst encoder

The Android implementation now encodes a self-describing A0 burst from
application bytes through the Kotlin link codec and into 48 kHz PCM16 audio.
It enforces the 600-symbol / one-second ceiling; 60 link-input bytes fit
exactly, while 61 are rejected. The generated PCM16 is played through
`AudioTrack` under the persistent one-second/30-second gate. PTT remains
manual. See [the Android A0 burst encoder notes](docs/android-a0-burst-encoder.md)
and [the transmitter notes](docs/android-audio-transmitter.md).
