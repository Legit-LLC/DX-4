# DX-4 waveform design: candidate A0

## Design target

DX-4 is being developed as an audio data modem for the user's stated GMRS
operating envelope. These are project requirements and are not silently
substituted with alternate values:

- Burst duration: no more than 1.0 second.
- Minimum interval: 30 seconds between transmissions.
- 462 MHz main/interstitial bandwidth target: 25 kHz.
- 467 MHz interstitial bandwidth target: 12.5 kHz.
- Maximum deviation: +/-5 kHz on 462 MHz main/interstitial and +/-2.5 kHz
  on 467 MHz interstitial.
- Audio-frequency ceiling: 3.125 kHz.

The waveform is an audio signal supplied to a compatible radio interface. It
does not itself redefine the radio's RF modulation. The complete radio,
interface, and operating configuration require separate compliance review.

## Candidate A0: shaped nonuniform four-state CPM

The dx4.candidate_a0 module implements the first distinct exploratory waveform:

- Four nonuniform nominal frequency states: 1120, 1640, 2120, and 2680 Hz.
- 600 symbols/s, two information bits per symbol before coding.
- A causal five-symbol finite-memory frequency-shaping pulse with taps
  proportional to [1, 2, 3, 2, 1].
- Phase is accumulated continuously sample by sample; it is never reset at a
  symbol boundary.
- The shaped instantaneous frequency depends on neighboring symbols, so the
  waveform is not the memoryless uniform 4-FSK control.

This is a concrete research candidate, not a claim of novelty in the wider
modulation literature, optimality, regulatory compliance, or demonstrated
performance. The chosen state locations and pulse are initial design points
for a search, not final optimized parameters.

The implementation now includes an offline burst generator and a Viterbi
detector for ideal per-symbol frequency-discriminator observations. The
detector explicitly models the five-tap pulse memory. It is not yet a complete
passband receiver: timing recovery, phase/frequency acquisition, a measured
observation-noise model, streaming FIR state, preamble acquisition for this
waveform, FEC, packet framing integration, and radio-path calibration remain
outstanding.

## Required optimization and measurement

Search jointly over:

1. Four frequency-state locations and nonuniform spacing.
2. Frequency-pulse duration and coefficients.
3. Symbol rate and burst framing overhead.
4. Preamble sequence and acquisition strategy.
5. FEC rate, interleaver depth, and packet payload size.

Evaluate equal information rate and equal occupied-bandwidth cases separately.
Report BER, PER, net payload bits per burst, acquisition failures, Eb/N0,
measured occupied bandwidth, and adjacent-channel behavior. Do not use tone
span as a substitute for occupied bandwidth.

The channel model must grow beyond AWGN to include audio band-limiting,
frequency response ripple, high-pass coupling, pre/de-emphasis, compression,
limiting, clipping, AGC, frequency error, sample-clock error, impulsive noise,
echo, and acoustic coupling. Validate against recorded or measured radio
audio paths before making real-radio performance claims.

## Benchmark policy

Conventional 2-FSK and uniform 4-FSK are controls only. They are not DX-4
candidates. The Eb/N0 benchmark table therefore contains only those controls
until a DX-4 candidate has a compatible receiver and can be compared fairly.
