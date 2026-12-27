"""Repeatable end-to-end A0 passband impairment experiments.

SNR is measured from real waveform sample power. It is deliberately not
labelled Eb/N0: burst energy accounting and receiver-equivalent noise
bandwidth have not yet been calibrated.
"""
from __future__ import annotations

from dataclasses import dataclass
import math
import numpy as np

from .burst_a0 import decode_burst, encode_burst
from .candidate_a0 import DX4A0Config
from .channel import (
    add_awgn, apply_frequency_offset, apply_gain_and_clip,
    apply_sample_clock_offset,
)
from .coding import LinkConfig


@dataclass(frozen=True)
class SweepPoint:
    snr_db: float
    trials: int
    packet_errors: int
    acquisition_or_decode_failures: int

    @property
    def packet_error_rate(self) -> float:
        return self.packet_errors / self.trials if self.trials else 0.0

    @property
    def failure_rate(self) -> float:
        return self.acquisition_or_decode_failures / self.trials if self.trials else 0.0

    @property
    def packet_error_rate_wilson_95(self) -> tuple[float, float]:
        """Two-sided 95% Wilson score interval for packet error probability."""
        return _wilson_interval(self.packet_errors, self.trials)

    @property
    def failure_rate_wilson_95(self) -> tuple[float, float]:
        """Two-sided 95% Wilson score interval for acquisition/decode failures."""
        return _wilson_interval(self.acquisition_or_decode_failures, self.trials)


def _wilson_interval(successes: int, trials: int, z: float = 1.959963984540054) -> tuple[float, float]:
    if trials <= 0:
        return (0.0, 1.0)
    if not 0 <= successes <= trials:
        raise ValueError("successes must be between zero and trials")
    proportion = successes / trials
    z2 = z * z
    denominator = 1.0 + z2 / trials
    center = (proportion + z2 / (2.0 * trials)) / denominator
    half_width = z * math.sqrt(
        proportion * (1.0 - proportion) / trials
        + z2 / (4.0 * trials * trials)
    ) / denominator
    lower = 0.0 if successes == 0 else max(0.0, center - half_width)
    upper = 1.0 if successes == trials else min(1.0, center + half_width)
    return (lower, upper)


def run_a0_snr_sweep(
    payload: bytes,
    snr_values_db: tuple[float, ...],
    *,
    trials_per_point: int = 20,
    seed: int = 0,
    waveform_config: DX4A0Config = DX4A0Config(),
    link_config: LinkConfig = LinkConfig(),
    carrier_offset_hz: float = 0.0,
    clock_error_ppm: float = 0.0,
    leading_silence_samples: int = 0,
    gain: float = 1.0,
    clip_limit: float = 1.0,
    receiver_metric_noise_variance_hz2: float = 100.0,
) -> tuple[SweepPoint, ...]:
    """Run deterministic impaired real-passband trials through the full decoder.

    Packet errors include both decoder exceptions and incorrect recovered
    payloads. Acquisition/decode failures are separately counted as the
    subset that raised an exception. A single encoded burst is reused so
    each SNR point measures the same transmitted bit sequence.
    """
    if trials_per_point <= 0:
        raise ValueError("trials_per_point must be positive")
    if leading_silence_samples < 0:
        raise ValueError("leading_silence_samples must be nonnegative")
    if not math.isfinite(carrier_offset_hz):
        raise ValueError("carrier_offset_hz must be finite")
    if not math.isfinite(clock_error_ppm) or clock_error_ppm <= -1_000_000:
        raise ValueError("clock_error_ppm must be finite and greater than -1e6")
    if not math.isfinite(receiver_metric_noise_variance_hz2) or receiver_metric_noise_variance_hz2 <= 0:
        raise ValueError("receiver metric noise variance must be finite and positive")
    if not snr_values_db or any(not math.isfinite(v) for v in snr_values_db):
        raise ValueError("snr_values_db must contain finite values")

    burst = encode_burst(payload, waveform_config, link_config)
    shifted = apply_frequency_offset(
        burst.samples, carrier_offset_hz, waveform_config.sample_rate
    ) if carrier_offset_hz else burst.samples.copy()
    clocked = apply_sample_clock_offset(shifted, clock_error_ppm)
    shaped = apply_gain_and_clip(clocked, gain=gain, limit=clip_limit)
    if leading_silence_samples:
        shaped = np.concatenate((np.zeros(leading_silence_samples), shaped))

    rng = np.random.default_rng(seed)
    points = []
    for snr_db in snr_values_db:
        errors = failures = 0
        for _ in range(trials_per_point):
            noisy = add_awgn(shaped, snr_db, rng)
            try:
                result = decode_burst(
                    noisy, len(payload), waveform_config, link_config,
                    max_start_samples=max(24, leading_silence_samples),
                    frequency_offsets_hz=tuple(range(-80, 81, 4)),
                    noise_variance_hz2=receiver_metric_noise_variance_hz2,
                )
                if result.payload != payload:
                    errors += 1
            except (ValueError, RuntimeError, FloatingPointError):
                errors += 1
                failures += 1
        points.append(SweepPoint(float(snr_db), trials_per_point, errors, failures))
    return tuple(points)
