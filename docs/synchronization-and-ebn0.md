# DX-4 experimental plan

## Candidate under test

The first candidate is continuous-phase four-state FSK (CP4FSK). Tone offsets are
configurable so uniform and deliberately nonuniform alphabets can be compared.
The initial default is a symmetric, uniformly spaced four-tone alphabet. This
is a control, not a claim that the proposed nonuniform design is superior.

## Fair-comparison rules

1. Use identical payload bits, packet lengths, channel realizations, and random
   seeds for every candidate.
2. Compare at equal information bit rate and report occupied bandwidth as well
   as sample rate.
3. Normalize noise using a documented Eb/N0 definition for final curves.
   The current CLI reports measured real-sample-power SNR only; do not compare
   its numbers directly with published Eb/N0 curves.
4. Include confidence intervals or enough bits to resolve low BER values.
5. Separate ideal symbol-synchronous results from acquisition/impairment tests.
6. Record configuration, software revision, seed, and all channel parameters.

## Required next experiments

- Uniform 4-FSK versus nonuniform 4-FSK spacing optimization.
- 2-FSK, 4-FSK, GMSK and differential baselines under equal information rate.
- Timing error, carrier/audio frequency offset, sample-clock mismatch.
- Audio band limiting, pre/de-emphasis, clipping, companding and AGC.
- Multipath/echo, fading, impulsive noise and acoustic coupling.
- Preamble acquisition, symbol timing recovery and packet-level PER.
- Spectral occupancy and adjacent-channel leakage with pulse shaping.

## Interpretation limits

The present receiver assumes exact symbol boundaries and known tone frequencies.
It is a diagnostic detector, not a complete modem. Simulation results do not
establish performance over a particular radio's audio path or authorize RF
transmission. Hardware and regulatory validation remain separate gates.


## Synchronization and fair Eb/N0 baseline (December 2026)

The `dx4.synchronization` module converts real passband samples to an analytic
signal and performs known-preamble burst acquisition. It searches fractional
frame start (quarter-sample grid by default), audio-frequency offset, and
sample-clock error jointly, then demodulates payload symbols using the recovered
clock trajectory. The vectorized correlator includes an onset-energy prior to
avoid mistaking analytic-signal pre-ringing for an earlier frame start. This is
batch burst acquisition and clock recovery, not yet a continuous early/late
timing loop or carrier-tracking PLL. Its automated clock-error test uses a
deliberately large 1000 ppm offset; fine 100 ppm tracking remains open validation
work and may require longer training or a tracking loop.

The `dx4.comparison` module adds a real-passband AWGN generator normalized by
`Eb/N0`, using `sigma² = N0 Fs / 2` and `Eb = Psignal / Rb`. The first
comparison holds information bit rate at 1200 bit/s, uses 120,000 common
payload bits per curve, and reports the upper endpoint of a 95% Wilson BER
interval. The 2-FSK and 4-FSK tone separations are one symbol-rate (orthogonal
spacing). Tone span and symbol rate are reported; occupied bandwidth is not
yet measured, and the comparison is not silently presented as equal-bandwidth. Ideal symbol-synchronous curves are kept separate from burst
acquisition trials.

**Important interpretation:** the present DX-4 CP4FSK prototype has the same
uniform four-tone alphabet as the conventional 4-FSK control. Its separately
labelled row is intentionally an identical control today. It cannot show an
algorithmic advantage until DX-4 specifies a genuinely different tone-spacing
or frequency-pulse design. The next experiment must optimize that design
against the uniform 4-FSK control, with equal bit rate, equal preamble and
packet overhead, and both equal-`Eb/N0` and equal-bandwidth views.

Run `python -m dx4.comparison` for the ideal synchronized curve table.


## First ideal synchronized result

The CI comparison run used 120,000 information bits per curve, common payload
bits, and common AWGN sample sequences across schemes. At 10 dB Eb/N0 it measured:

| Scheme | BER | Errors / bits | 95% Wilson upper bound | Symbol rate | Tone span |
|---|---:|---:|---:|---:|---:|
| 2-FSK | 0.0030250 | 363 / 120,000 | 0.0033520 | 1,200 sym/s | 1,200 Hz |
| Uniform 4-FSK | 0.00006667 | 8 / 120,000 | 0.0001316 | 600 sym/s | 1,800 Hz |
| DX-4 CP4FSK (current control) | 0.00006667 | 8 / 120,000 | 0.0001316 | 600 sym/s | 1,800 Hz |

The uniform 4-FSK control measured about 45 times lower BER than 2-FSK in this
ideal, symbol-synchronous run, but its tone span is 50% wider. The detector
uses an analytic representation of the real passband waveform to remove
negative-frequency image bias before noncoherent tone correlation. This is an equal
information-rate and equal-Eb/N0 comparison, **not** an equal-bandwidth
comparison. Occupied bandwidth has not yet been measured with a specified
spectral mask/measurement method, so tone span must not be presented as
occupied bandwidth.

The current DX-4 row is bit-for-bit identical to uniform 4-FSK. It shows no
DX-4-specific advantage. The next decisive work is (1) validate the acquisition
receiver under offset and clock error, (2) measure occupied bandwidth, and
(3) optimize a genuinely nonuniform/pulse-shaped DX-4 candidate under both
equal-Eb/N0 and equal-bandwidth constraints.
