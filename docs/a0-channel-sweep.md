# A0 passband channel sweep

`dx4/experiments_a0.py` runs repeatable end-to-end trials through the
real-valued A0 waveform, channel impairment helpers, burst acquisition,
Viterbi detection, FEC and CRC validation.

Example:

```python
from dx4.experiments_a0 import run_a0_snr_sweep

results = run_a0_snr_sweep(
    b"DX4 experiment",
    (-2.0, 0.0, 2.0, 4.0, 6.0, 8.0, 10.0, 12.0),
    trials_per_point=100,
    seed=2026,
    carrier_offset_hz=24.0,
    clock_error_ppm=100.0,
)
for point in results:
    print(point.snr_db, point.packet_error_rate, point.failure_rate)
```

## Metric definitions and present limitations

- SNR is measured as average real passband sample power divided by added
  real AWGN power. It is **not Eb/N0**.
- Packet error rate counts either a decoder/acquisition exception or a
  recovered payload that differs from the transmitted payload.
- Failure rate counts exceptions separately, distinguishing acquisition or
  decode failure from a silent wrong-payload result.
- A fixed RNG seed makes a run reproducible. The same transmitted burst is
  used at every SNR point; noise realizations advance through one seeded RNG.
- Optional carrier offset, static sample-clock error, leading silence, gain and
  hard clipping are applied before AWGN. Positive sample-clock ppm means the
  receiver clock is faster than the transmitter clock. The model uses linear
  interpolation; it does not model jitter or analog anti-alias filtering. The
  receiver searches carrier offsets in 4-Hz steps over ±80 Hz and supports
  integer-sample start acquisition.
- The receiver's `noise_variance_hz2` is a discriminator-domain Viterbi
  metric parameter. It is not estimated from the passband AWGN and is not
  interchangeable with the sample-domain SNR setting.

Each sweep point also reports two-sided 95% Wilson score intervals through
`packet_error_rate_wilson_95` and `failure_rate_wilson_95`. These remain
informative when zero errors are observed: zero observed errors in a small run
does not imply a zero underlying error probability. With no trials, the
interval is conservatively reported as `(0.0, 1.0)`.

This harness is an initial baseline, not a calibrated sensitivity result.
It does not yet implement fractional timing recovery, clock jitter,
multipath/fading, AGC dynamics, or acoustic transducer response. Static sample-
clock error is injectable, but the receiver has no timing-recovery loop. Do not compare
these SNR values directly with Eb/N0 curves from other modem designs.
