"""Continuous-phase M-FSK reference modem.

The first implementation deliberately uses a transparent rectangular
frequency pulse and a symbol-synchronous noncoherent correlator. It is a
research baseline, not a production receiver or a claim of optimality.
"""
from __future__ import annotations

from dataclasses import dataclass
import numpy as np


@dataclass(frozen=True)
class FSKConfig:
    sample_rate: float = 48_000.0
    symbol_rate: float = 1_200.0
    # Positive audio frequencies avoid the +/- ambiguity of real cosines.
    tones_hz: tuple[float, ...] = (900.0, 1_500.0, 2_100.0, 2_700.0)
    amplitude: float = 0.8

    def __post_init__(self) -> None:
        if self.sample_rate <= 0 or self.symbol_rate <= 0:
            raise ValueError("sample_rate and symbol_rate must be positive")
        samples = self.samples_per_symbol
        if samples < 4 or not np.isclose(samples, round(samples)):
            raise ValueError("sample_rate / symbol_rate must be an integer >= 4")
        if len(self.tones_hz) < 2 or len(set(self.tones_hz)) != len(self.tones_hz):
            raise ValueError("tones_hz must contain at least two unique frequencies")
        if min(self.tones_hz) <= 0 or max(self.tones_hz) >= self.sample_rate / 2:
            raise ValueError("audio tone frequencies must lie between 0 and Nyquist")
        if not 0 < self.amplitude <= 1:
            raise ValueError("amplitude must be in (0, 1]")

    @property
    def samples_per_symbol(self) -> int:
        return int(round(self.sample_rate / self.symbol_rate))

    @property
    def bits_per_symbol(self) -> int:
        return int(np.ceil(np.log2(len(self.tones_hz))))


def modulate(symbols: np.ndarray, config: FSKConfig) -> np.ndarray:
    """Generate real, continuous-phase audio FSK samples from tone indices."""
    symbols = np.asarray(symbols, dtype=np.int64)
    if symbols.ndim != 1:
        raise ValueError("symbols must be one-dimensional")
    if np.any(symbols < 0) or np.any(symbols >= len(config.tones_hz)):
        raise ValueError("symbol index outside configured tone alphabet")
    sps = config.samples_per_symbol
    frequencies = np.asarray(config.tones_hz, dtype=float)[symbols]
    phase_steps = 2.0 * np.pi * frequencies / config.sample_rate
    phase = np.empty(len(symbols) * sps, dtype=float)
    current = 0.0
    for i, step in enumerate(phase_steps):
        start = i * sps
        phase[start:start + sps] = current + step * np.arange(sps)
        current = (current + step * sps) % (2.0 * np.pi)
    return config.amplitude * np.cos(phase)


def demodulate(samples: np.ndarray, config: FSKConfig) -> np.ndarray:
    """Symbol-synchronous noncoherent correlator; returns detected tone indices.

    Timing acquisition, carrier/audio offset tracking, and sample-clock
    tracking are not implemented. Each symbol is scored against every
    configured audio tone using complex correlation magnitude squared.
    """
    x = np.asarray(samples, dtype=float)
    if x.ndim != 1 or len(x) % config.samples_per_symbol:
        raise ValueError("sample count must be a 1-D whole number of symbols")
    sps = config.samples_per_symbol
    n = np.arange(sps)
    refs = np.exp(-2j * np.pi * np.asarray(config.tones_hz)[:, None] * n / config.sample_rate)
    out = np.empty(len(x) // sps, dtype=np.int64)
    for i in range(len(out)):
        block = x[i * sps:(i + 1) * sps]
        scores = np.abs(refs @ block) ** 2
        out[i] = int(np.argmax(scores))
    return out
