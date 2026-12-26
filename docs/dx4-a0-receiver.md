# DX4-A0 passband receiver milestone

The A0 receiver now provides an offline passband chain: analytic-signal
conversion, phase-difference frequency discrimination, integer-sample burst
search, known-preamble frequency-offset fitting, and Viterbi payload detection.

The preamble's final finite-impulse-response history is passed into the payload
detector. This avoids an incorrect filter reset at the preamble/payload
boundary, which would otherwise corrupt the first several payload decisions.

A deterministic software test exercises a 32 Hz audio offset, an 11-sample
burst start, a 64-symbol known preamble, and a 96-symbol payload. Another test
checks discriminator calibration against the generated frequency trajectory.

This is an offline reference receiver, not a real-time or validated radio
receiver. Start search is integer-sample, offset search is a finite grid, and
analytic-signal processing uses a whole-burst FFT. Fractional timing recovery,
continuous frequency tracking, FEC, measured audio-channel response, and
real-radio validation remain open.
