"""Burst acquisition and open-loop timing/frequency estimation for FSK.

The receiver searches a known preamble over integer sample phase, a bounded
sample-clock error grid, and a bounded audio-frequency-offset grid. It then
uses the acquired timing trajectory for payload decisions. This is a
reproducible batch acquisition baseline, not yet a continuously tracking PLL.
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


def _sample_symbol(x: np.ndarray, start: float, sps: float, count: int,
                   sample_rate: float) -> np.ndarray:
    """Linearly interpolate count complete symbols onto nominal sample grid."""
    n = np.arange(count * int(round(sps)), dtype=float)
    # The output grid retains nominal samples/symbol while input positions
    # follow the estimated receiver clock trajectory.
    nominal_sps = int(round(sps))
    positions = start + n * (sps / nominal_sps)
    if positions[-1] >= len(x) - 1:
        raise ValueError("not enough samples for requested symbols")
    return np.interp(positions, np.arange(len(x)), x)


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


def _tone_scores(block: np.ndarray, tones: np.ndarray, fs: float,
                 frequency_offset_hz: float) -> np.ndarray:
    n = np.arange(len(block), dtype=float)
    refs = np.exp(-2j * np.pi * (tones[:, None] + frequency_offset_hz)
                  * n[None, :] / fs)
    return np.abs(refs @ block) ** 2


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
    best: tuple[float, int, float, float] | None = None

    for start in start_candidates:
        for ppm in clock_errors_ppm:
            actual_sps = sps / (1.0 + ppm * 1e-6)
            required = start + (known.size + payload_symbols) * actual_sps
            if required > len(x):
                continue
            # Sample one symbol at a time at the estimated clock trajectory.
            for offset in frequency_offsets_hz:
                score = 0.0
                valid = True
                for i, expected in enumerate(known):
                    pos = start + i * actual_sps + np.arange(config.samples_per_symbol) * (
                        actual_sps / sps)
                    if pos[-1] >= len(x) - 1:
                        valid = False
                        break
                    block = np.interp(pos, np.arange(len(x)), x)
                    energies = _tone_scores(block, tones, config.sample_rate, offset)
                    # Keep the score on a fixed full-symbol scale. Dividing
                    # by measured block energy makes a partly silent symbol
                    # look deceptively good during frame-start search.
                    score += float(energies[expected] /
                                   (config.samples_per_symbol ** 2))
                if valid and (best is None or score > best[0]):
                    best = (score, start, float(offset), float(ppm))

    if best is None:
        raise ValueError("waveform is too short for preamble and payload")
    score, start, offset, ppm = best
    actual_sps = sps / (1.0 + ppm * 1e-6)
    decisions = np.empty(payload_symbols, dtype=np.int64)
    for j in range(payload_symbols):
        i = known.size + j
        pos = start + i * actual_sps + np.arange(config.samples_per_symbol) * (
            actual_sps / sps)
        block = np.interp(pos, np.arange(len(x)), x)
        decisions[j] = int(np.argmax(_tone_scores(
            block, tones, config.sample_rate, offset)))
    return SyncResult(decisions, start, offset, ppm,
                      score / known.size)
