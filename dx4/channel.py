"""Deterministic channel impairments for repeatable modem experiments."""
from __future__ import annotations

import numpy as np


def add_awgn(samples: np.ndarray, snr_db: float, rng: np.random.Generator) -> np.ndarray:
    """Add real AWGN at measured sample-power SNR (not Eb/N0)."""
    x = np.asarray(samples, dtype=float)
    if not np.isfinite(snr_db):
        raise ValueError("snr_db must be finite")
    if x.size == 0:
        return x.copy()
    signal_power = float(np.mean(x * x))
    noise_power = signal_power / (10.0 ** (snr_db / 10.0))
    return x + rng.normal(0.0, np.sqrt(noise_power), size=x.shape)


def apply_frequency_offset(samples: np.ndarray, offset_hz: float, sample_rate: float) -> np.ndarray:
    """Shift a real passband waveform using its analytic representation."""
    x = np.asarray(samples, dtype=float)
    if x.ndim != 1:
        raise ValueError("samples must be one-dimensional")
    if not np.isfinite(offset_hz) or not np.isfinite(sample_rate) or sample_rate <= 0:
        raise ValueError("offset_hz must be finite and sample_rate positive")
    if offset_hz == 0 or x.size == 0:
        return x.copy()
    # Import lazily to keep channel primitives independent at module load.
    from .receiver_a0 import _analytic_signal
    analytic = _analytic_signal(x, sample_rate)
    n = np.arange(x.size, dtype=float)
    shifted = analytic * np.exp(2j * np.pi * offset_hz * n / sample_rate)
    return np.real(shifted)


def apply_gain_and_clip(samples: np.ndarray, gain: float = 1.0, limit: float = 1.0) -> np.ndarray:
    if not np.isfinite(gain) or not np.isfinite(limit) or gain < 0 or limit <= 0:
        raise ValueError("gain must be finite and nonnegative; limit must be finite and positive")
    return np.clip(np.asarray(samples, dtype=float) * gain, -limit, limit)


def apply_sample_clock_offset(samples: np.ndarray, clock_error_ppm: float) -> np.ndarray:
    """Resample for receiver clock error relative to the transmitter.

    Positive ppm means the receiver sampling clock is faster. Linear
    interpolation is sufficient for small clock-error experiments, but is
    not a production sample-rate converter and does not model clock jitter.
    """
    x = np.asarray(samples, dtype=float)
    if x.ndim != 1:
        raise ValueError("samples must be one-dimensional")
    if not np.isfinite(clock_error_ppm) or clock_error_ppm <= -1_000_000:
        raise ValueError("clock_error_ppm must be finite and greater than -1e6")
    if x.size < 2 or clock_error_ppm == 0:
        return x.copy()

    source_step = 1.0 / (1.0 + clock_error_ppm * 1e-6)
    positions = np.arange(0.0, x.size - 1.0 + source_step * 1e-9, source_step)
    return np.interp(positions, np.arange(x.size, dtype=float), x)
