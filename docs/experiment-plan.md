# DX-4 experimental plan

## Waveform status

Conventional 2-FSK and uniform 4-FSK are benchmark controls only. They are not
the proposed DX-4 waveform. The first distinct exploratory candidate is DX4-A0,
specified in docs/dx4-waveform-design.md and implemented in
dx4/candidate_a0.py. It combines nonuniform frequency states with finite-memory
frequency shaping and continuous phase accumulation.

DX4-A0 has an offline transmitter and a Viterbi detector for ideal per-symbol
frequency observations. Passband frequency discrimination, burst synchronization,
a calibrated observation-noise model, FEC integration, and measured radio-audio
channel validation remain outstanding. Do not report a DX-4 BER advantage until
those pieces permit a fair comparison.

## Fair-comparison rules

1. Use identical payload bits, packet lengths, channel realizations, and random
   seeds for every candidate.
2. Compare at equal information bit rate and report occupied bandwidth as well
   as sample rate.
3. Normalize noise using a documented Eb/N0 definition for final curves.
   The legacy dx4-sweep CLI reports measured real-sample-power SNR only.
   Use dx4-compare for the Eb/N0-normalized conventional control baseline.
4. Include confidence intervals or enough bits to resolve low BER values.
5. Separate ideal symbol-synchronous results from acquisition/impairment tests.
6. Record configuration, software revision, seed, and all channel parameters.
7. Compare both equal-information-rate and equal-occupied-bandwidth cases;
   tone span is not a substitute for measured occupied bandwidth.

## GMRS-oriented project envelope

Use the project requirements supplied by the user without silently replacing
them: maximum 1-second transmission duration; one transmission per 30 seconds
elapsed; 25 kHz bandwidth on 462 MHz main/interstitial channels; 12.5 kHz on
467 MHz interstitial channels; maximum deviation +/-5 kHz on 462 MHz main and
interstitial channels and +/-2.5 kHz on 467 MHz interstitial channels; maximum
audio frequency 3.125 kHz. These are design inputs, not a substitute for
independent review of the complete transmitter configuration and applicable
rules.

## Required next experiments

- Integrate and validate the DX4-A0 Viterbi detector with passband frequency discrimination.
- Optimize nonuniform state locations and pulse coefficients jointly.
- Add packet preamble acquisition and timing/frequency recovery for DX4-A0.
- Compare against 2-FSK and uniform 4-FSK at equal information rate and
  equal measured occupied bandwidth.
- Add FEC, interleaving, packet error rate, and one-second burst payload budget.
- Model audio band limiting, response ripple, high-pass coupling,
  pre/de-emphasis, compression, limiting, clipping, and AGC.
- Add frequency error, sample-clock error, impulsive noise, echo, and acoustic
  coupling.
- Measure occupied spectrum and adjacent-channel behavior with a documented
  measurement method.
- Validate with captured audio from actual radio paths before making
  real-radio performance claims.

## Interpretation limits

The current synchronization receiver is a batch acquisition and clock
estimator, not a continuous timing/carrier tracking loop. DX4-A0 is not yet a
complete modem. Simulation results do not establish performance over a
particular radio's audio path or authorize RF transmission. Hardware and
regulatory validation remain separate gates.
