"""Burst acquisition and open-loop timing/frequency estimation for FSK.

The receiver searches a known preamble over fractional sample phase, a bounded
sample-clock error grid, and a bounded audio-frequency-offset grid. Vectorized
noncoherent tone correlations score each hypothesis; the recovered clock
trajectory is then used for payload decisions. This is batch burst acquisition
and clock recovery, not yet a continuously tracking PLL.
"""
from __future__ import annotations

from dataclasses import dataclass
import numpy as np

from .modem import FSKConfig


@dataclass(frozen=True)
class SyncResult:
    symbols: np.ndarray
    start_sample: float
    frequency_offset_hz: float
    clock_error_ppm: float
    timing_score: float


def _analytic_signal(samples: np.ndarray) -> np.ndarray:
    """FFT-based analytic representation of a real passband burst."""
    spectrum = np.fft.fft(samples)
    multiplier = np.zeros(len(spectrum), dtype=float)
    if len(spectrum) % 2 == 0:
        multiplier[0] = multiplier[len(spectrum) // 2] = 1.0
        multiplier[1:len(spectrum) // 2] = 2.0
    else:
        multiplier[0] = 1.0
        multiplier[1:(len(spectrum) + 1) // 2] = 2.0
    return np.fft.ifft(spectrum * multiplier)


def acquire_and_demodulate(
    samples: np.ndarray,
    config: FSKConfig,
    preamble: np.ndarray,
    payload_symbols: int,
    *,
    max_start_samples: int | None = None,
    frequency_offsets_hz: tuple[float, ...] = (-60., -40., -20., 0., 20., 40., 60.),
    clock_errors_ppm: tuple[float, ...] = (-200., -100., 0., 100., 200.),
    timing_step_samples: float = 0.25,
) -> SyncResult:
    """Acquire a known preamble and demodulate a fixed-length payload.

    The waveform must contain preamble followed by payload. Acquisition
    hypotheses are scored only on the known preamble; payload bits are not
    used to tune timing or frequency estimates.
    """
    real_samples = np.asarray(samples, dtype=float)
    x = _analytic_signal(real_samples)
    known = np.asarray(preamble, dtype=np.int64)
    if x.ndim != 1 or known.ndim != 1 or known.size < 8:
        raise ValueError("samples and a preamble of at least 8 symbols are required")
    if payload_symbols < 0:
        raise ValueError("payload_symbols must be nonnegative")
    if np.any(known < 0) or np.any(known >= len(config.tones_hz)):
        raise ValueError("preamble symbol outside tone alphabet")
    sps = float(config.samples_per_symbol)
    if timing_step_samples <= 0:
        raise ValueError("timing_step_samples must be positive")
    max_start = min(max_start_samples if max_start_samples is not None else
                    config.samples_per_symbol - 1, len(x) - 1)
    start_candidates = np.arange(0.0, max_start + timing_step_samples * 0.5,
                                 timing_step_samples)
    tones = np.asarray(config.tones_hz, dtype=float)
    sample_n = np.arange(config.samples_per_symbol, dtype=float)
    symbol_n = np.arange(known.size, dtype=float)
    sample_axis = np.arange(len(x), dtype=float)
    best: tuple[float, float, float, float] | None = None

    # Vectorize the preamble correlations for each timing/clock hypothesis.
    # This keeps the full CFO grid affordable even with long clock-recovery
    # preambles.
    for start in start_candidates:
        for ppm in clock_errors_ppm:
            actual_sps = sps / (1.0 + ppm * 1e-6)
            required = start + (known.size + payload_symbols) * actual_sps
            if required > len(x):
                continue
            positions = (
                start + symbol_n[:, None] * actual_sps
                + sample_n[None, :] * (actual_sps / sps)
            )
            if positions[-1, -1] >= len(x) - 1:
                continue
            blocks = np.interp(positions.reshape(-1), sample_axis, x).reshape(
                known.size, config.samples_per_symbol
            )
            for offset in frequency_offsets_hz:
                refs = np.exp(
                    -2j * np.pi * (tones[:, None] + offset)
                    * sample_n[None, :] / config.sample_rate
                )
                energies = np.abs(blocks @ refs.T) ** 2
                score = float(np.sum(energies[np.arange(known.size), known])
                              / (config.samples_per_symbol ** 2))
                # Reject hypotheses that begin materially before the burst.
                # Analytic conversion is non-causal and spreads some energy
                # ahead of an onset, so the first-symbol energy is compared
                # with the median preamble-symbol energy as an onset prior.
                symbol_energy = np.mean(np.abs(blocks) ** 2, axis=1)
                onset_ratio = float(
                    symbol_energy[0] / (np.median(symbol_energy) + 1e-15)
                )
                score -= 10.0 * max(0.0, 1.0 - onset_ratio)
                if best is None or score > best[0]:
                    best = (score, float(start), float(offset), float(ppm))

    if best is None:
        raise ValueError("waveform is too short for preamble and payload")
    score, start, offset, ppm = best
    actual_sps = sps / (1.0 + ppm * 1e-6)
    payload_n = np.arange(payload_symbols, dtype=float)
    payload_positions = (
        start + (known.size + payload_n[:, None]) * actual_sps
        + sample_n[None, :] * (actual_sps / sps)
    )
    if payload_symbols and payload_positions[-1, -1] >= len(x):
        raise ValueError("not enough samples for payload at acquired timing")
    if payload_symbols:
        payload_blocks = np.interp(
            payload_positions.reshape(-1), sample_axis, x
        ).reshape(payload_symbols, config.samples_per_symbol)
        refs = np.exp(
            -2j * np.pi * (tones[:, None] + offset)
            * sample_n[None, :] / config.sample_rate
        )
        decisions = np.argmax(np.abs(payload_blocks @ refs.T) ** 2, axis=1)
    else:
        decisions = np.empty(0, dtype=np.int64)
    return SyncResult(decisions, start, offset, ppm,
                      score / known.size)
