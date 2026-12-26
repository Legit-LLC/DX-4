"""DX-4-A0: exploratory GMRS-audio-shaped continuous-phase waveform.

This is a research candidate, not a validated or deployable modem. It uses a
nonuniform four-state frequency alphabet and a finite-memory symbol-domain
frequency shaper. The resulting instantaneous-frequency trajectory depends on
neighboring symbols, unlike memoryless uniform 4-FSK. A matching sequence
detector and channel optimization are still required.
"""
from __future__ import annotations

from dataclasses import dataclass
import numpy as np


@dataclass(frozen=True)
class DX4A0Config:
    sample_rate: float = 48_000.0
    symbol_rate: float = 600.0
    center_hz: float = 1_900.0
    # Deliberately nonuniform spacings: 520, 480, and 560 Hz.
    frequency_offsets_hz: tuple[float, ...] = (-780.0, -260.0, 220.0, 780.0)
    # Symmetric, finite-memory frequency pulse; normalized to unity DC gain.
    pulse_taps: tuple[float, ...] = (1.0, 2.0, 3.0, 2.0, 1.0)
    amplitude: float = 0.8

    def __post_init__(self) -> None:
        if self.sample_rate <= 0 or self.symbol_rate <= 0:
            raise ValueError("sample_rate and symbol_rate must be positive")
        ratio = self.sample_rate / self.symbol_rate
        if ratio < 4 or not np.isclose(ratio, round(ratio)):
            raise ValueError("sample_rate / symbol_rate must be an integer >= 4")
        if len(self.frequency_offsets_hz) != 4:
            raise ValueError("DX4-A0 requires exactly four frequency states")
        if tuple(sorted(self.frequency_offsets_hz)) != self.frequency_offsets_hz:
            raise ValueError("frequency offsets must be strictly increasing")
        if len(set(self.frequency_offsets_hz)) != 4:
            raise ValueError("frequency offsets must be unique")
        if not self.pulse_taps or any(t < 0 for t in self.pulse_taps):
            raise ValueError("pulse_taps must be nonempty and nonnegative")
        if sum(self.pulse_taps) <= 0:
            raise ValueError("pulse_taps must have positive sum")
        low = self.center_hz + min(self.frequency_offsets_hz)
        high = self.center_hz + max(self.frequency_offsets_hz)
        if low <= 0 or high >= min(self.sample_rate / 2, 3_125.0):
            raise ValueError("candidate audio frequencies must be positive and below 3125 Hz")
        if not 0 < self.amplitude <= 1:
            raise ValueError("amplitude must be in (0, 1]")

    @property
    def samples_per_symbol(self) -> int:
        return int(round(self.sample_rate / self.symbol_rate))

    @property
    def tone_frequencies_hz(self) -> tuple[float, ...]:
        return tuple(self.center_hz + x for x in self.frequency_offsets_hz)


def frequency_trajectory(symbols: np.ndarray,
                         config: DX4A0Config = DX4A0Config()) -> np.ndarray:
    """Return one shaped instantaneous-frequency value per input symbol.

    Edge extension avoids inventing a zero-frequency pre/postamble at the
    beginning and end. The causal interpretation is intentionally not hidden:
    this reference routine is an offline burst generator; a streaming version
    must preserve FIR state across calls.
    """
    s = np.asarray(symbols, dtype=np.int64)
    if s.ndim != 1:
        raise ValueError("symbols must be one-dimensional")
    if np.any(s < 0) or np.any(s > 3):
        raise ValueError("DX4-A0 symbol indices must be in [0, 3]")
    levels = np.asarray(config.tone_frequencies_hz, dtype=float)[s]
    taps = np.asarray(config.pulse_taps, dtype=float)
    taps /= np.sum(taps)
    left = (len(taps) - 1) // 2
    right = len(taps) - 1 - left
    padded = np.pad(levels, (left, right), mode="edge") if levels.size else levels
    return np.convolve(padded, taps, mode="valid")


def modulate(symbols: np.ndarray,
             config: DX4A0Config = DX4A0Config()) -> np.ndarray:
    """Generate a real, constant-envelope, phase-continuous DX4-A0 burst."""
    shaped = frequency_trajectory(symbols, config)
    if shaped.size == 0:
        return np.empty(0, dtype=float)
    sps = config.samples_per_symbol
    instantaneous_hz = np.repeat(shaped, sps)
    phase_increments = 2.0 * np.pi * instantaneous_hz / config.sample_rate
    phase = np.empty(phase_increments.size, dtype=float)
    phase[0] = 0.0
    if phase.size > 1:
        phase[1:] = np.cumsum(phase_increments[:-1])
    return config.amplitude * np.cos(phase)
