"""DX-4-A0 exploratory GMRS-audio-shaped continuous-phase waveform."""
from __future__ import annotations
from dataclasses import dataclass
import numpy as np

@dataclass(frozen=True)
class DX4A0Config:
    sample_rate: float = 48_000.0
    symbol_rate: float = 600.0
    center_hz: float = 1_900.0
    frequency_offsets_hz: tuple[float, ...] = (-780.0, -260.0, 220.0, 780.0)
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
        if not self.pulse_taps or any(t < 0 for t in self.pulse_taps) or sum(self.pulse_taps) <= 0:
            raise ValueError("pulse_taps must be nonempty, nonnegative, and have positive sum")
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
    """Return one shaped instantaneous-frequency value per input symbol."""
    s = np.asarray(symbols, dtype=np.int64)
    if s.ndim != 1:
        raise ValueError("symbols must be one-dimensional")
    if np.any(s < 0) or np.any(s > 3):
        raise ValueError("DX4-A0 symbol indices must be in [0, 3]")
    levels = np.asarray(config.tone_frequencies_hz, dtype=float)[s]
    taps = np.asarray(config.pulse_taps, dtype=float)
    taps /= np.sum(taps)
    padded = np.pad(levels, (len(taps) - 1, 0), mode="edge") if levels.size else levels
    return np.convolve(padded, taps, mode="valid")

def modulate(symbols: np.ndarray,
             config: DX4A0Config = DX4A0Config()) -> np.ndarray:
    """Generate real, constant-envelope, phase-continuous DX4-A0 samples."""
    shaped = frequency_trajectory(symbols, config)
    if shaped.size == 0:
        return np.empty(0, dtype=float)
    sps = config.samples_per_symbol
    instantaneous_hz = np.repeat(shaped, sps)
    increments = 2.0 * np.pi * instantaneous_hz / config.sample_rate
    # Emit one trailing sample so the discriminator can measure the final
    # sample-to-sample phase increment of the last symbol interval.
    phase = np.concatenate(([0.0], np.cumsum(increments)))
    return config.amplitude * np.cos(phase)

def decode_frequency_observations(
    observations_hz: np.ndarray, config: DX4A0Config = DX4A0Config(),
    noise_variance_hz2: float = 1.0, *,
    initial_history: tuple[int, ...] | None = None,
) -> np.ndarray:
    """Viterbi-detect discriminator observations with optional prior FIR state.

    initial_history is ordered newest first. When omitted, edge extension is
    assumed at the beginning of a complete burst.
    """
    obs = np.asarray(observations_hz, dtype=float)
    if obs.ndim != 1:
        raise ValueError("observations_hz must be one-dimensional")
    if noise_variance_hz2 <= 0:
        raise ValueError("noise_variance_hz2 must be positive")
    if obs.size == 0:
        return np.empty(0, dtype=np.int64)
    levels = np.asarray(config.tone_frequencies_hz, dtype=float)
    taps = np.asarray(config.pulse_taps, dtype=float)
    taps = taps / np.sum(taps)
    memory = len(taps) - 1
    if initial_history is not None and len(initial_history) != memory:
        raise ValueError("initial_history length must equal frequency-pulse memory")
    if initial_history is not None and any(v < 0 or v > 3 for v in initial_history):
        raise ValueError("initial_history symbols must be in [0, 3]")
    costs: dict[tuple[int, ...], float] = {}
    paths: dict[tuple[int, ...], list[int]] = {}
    for first in range(4):
        history = tuple(initial_history) if initial_history is not None else tuple([first] * memory)
        predicted = taps[0] * levels[first]
        for j in range(memory):
            predicted += taps[j + 1] * levels[history[j]]
        state = (first,) + history[:max(0, memory - 1)]
        metric = (obs[0] - predicted) ** 2 / noise_variance_hz2
        if metric < costs.get(state, float("inf")):
            costs[state], paths[state] = metric, [first]
    for k in range(1, obs.size):
        next_costs: dict[tuple[int, ...], float] = {}
        next_paths: dict[tuple[int, ...], list[int]] = {}
        for history, prior in costs.items():
            for symbol in range(4):
                predicted = taps[0] * levels[symbol]
                for j in range(memory):
                    predicted += taps[j + 1] * levels[history[j]]
                metric = prior + (obs[k] - predicted) ** 2 / noise_variance_hz2
                state = (symbol,) + history[:max(0, memory - 1)]
                if metric < next_costs.get(state, float("inf")):
                    next_costs[state], next_paths[state] = metric, paths[history] + [symbol]
        costs, paths = next_costs, next_paths
    return np.asarray(paths[min(costs, key=costs.get)], dtype=np.int64)
