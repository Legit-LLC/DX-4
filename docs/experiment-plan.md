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
   The legacy `dx4-sweep` CLI reports measured real-sample-power SNR only.
   Use `dx4-compare` for the new Eb/N0-normalized baseline; do not compare
   legacy sample-SNR values directly with published Eb/N0 curves.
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

The original symbol-synchronous detector assumes exact symbol boundaries and
known tone frequencies. A batch preamble acquisition and clock-estimation
receiver has since been added, but it is not yet a continuous timing/carrier
tracking receiver. It remains a research baseline, not a complete modem. Simulation results do not
establish performance over a particular radio's audio path or authorize RF
transmission. Hardware and regulatory validation remain separate gates.
