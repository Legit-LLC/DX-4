"""Deterministic channel impairments for repeatable modem experiments."""
from __future__ import annotations

import numpy as np


def add_awgn(samples: np.ndarray, snr_db: float, rng: np.random.Generator) -> np.ndarray:
    """Add real AWGN at a measured sample-power SNR (not Eb/N0)."""
    x = np.asarray(samples, dtype=float)
    if x.size == 0:
        return x.copy()
    signal_power = float(np.mean(x * x))
    noise_power = signal_power / (10.0 ** (snr_db / 10.0))
    return x + rng.normal(0.0, np.sqrt(noise_power), size=x.shape)


def apply_frequency_offset(samples: np.ndarray, offset_hz: float, sample_rate: float) -> np.ndarray:
    """Apply a real passband-equivalent frequency offset to the analytic signal."""
    x = np.asarray(samples, dtype=float)
    n = np.arange(x.size)
    analytic = x.astype(complex)
    shifted = analytic * np.exp(2j * np.pi * offset_hz * n / sample_rate)
    return np.real(shifted)


def apply_gain_and_clip(samples: np.ndarray, gain: float = 1.0, limit: float = 1.0) -> np.ndarray:
    if gain < 0 or limit <= 0:
        raise ValueError("gain must be nonnegative and limit positive")
    return np.clip(np.asarray(samples, dtype=float) * gain, -limit, limit)
