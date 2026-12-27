"""Offline passband receiver for the DX4-A0 research waveform."""
from __future__ import annotations
from dataclasses import dataclass
import numpy as np
from .candidate_a0 import DX4A0Config, decode_frequency_observations, frequency_trajectory

@dataclass(frozen=True)
class DX4A0ReceiveResult:
    payload_symbols: np.ndarray
    start_sample: int
    frequency_offset_hz: float
    preamble_mse_hz2: float

def _sinusoid_guard(edge: np.ndarray, count: int, sample_rate: float, *, before: bool) -> np.ndarray:
    """Extrapolate a locally constant-frequency edge to guard the FFT Hilbert transform."""
    window = np.asarray(edge, dtype=float)
    n = np.arange(window.size, dtype=float)
    # A 2-Hz coarse grid is sufficient to initialize a local 0.1-Hz refinement.
    coarse = np.arange(800.0, 3000.1, 2.0)
    def fit_grid(freqs: np.ndarray):
        angles = 2.0 * np.pi * freqs[:, None] * n[None, :] / sample_rate
        c = np.cos(angles) @ window
        s = np.sin(angles) @ window
        score = c * c + s * s
        return freqs[int(np.argmax(score))]
    best = fit_grid(coarse)
    fine = np.arange(max(700.0, best - 2.0), min(3100.0, best + 2.0) + 0.05, 0.1)
    frequency = fit_grid(fine)
    angle = 2.0 * np.pi * frequency * n / sample_rate
    design = np.column_stack((np.cos(angle), np.sin(angle)))
    coefficients, *_ = np.linalg.lstsq(design, window, rcond=None)
    future_n = (np.arange(-count, 0, dtype=float) if before
                else np.arange(window.size, window.size + count, dtype=float))
    future_angle = 2.0 * np.pi * frequency * future_n / sample_rate
    return (coefficients[0] * np.cos(future_angle) +
            coefficients[1] * np.sin(future_angle))

def _analytic_signal(samples: np.ndarray, sample_rate: float = 48_000.0) -> np.ndarray:
    """FFT analytic signal with sinusoidally extrapolated guards at burst edges."""
    x = np.asarray(samples, dtype=float)
    if x.ndim != 1:
        raise ValueError("samples must be one-dimensional")
    if x.size < 8:
        return x.astype(complex)
    guard = min(64, x.size // 4)
    window = min(80, x.size)
    prefix = _sinusoid_guard(x[:window], guard, sample_rate, before=True)
    suffix = _sinusoid_guard(x[-window:], guard, sample_rate, before=False)
    padded = np.concatenate((prefix, x, suffix))
    spectrum = np.fft.fft(padded)
    h = np.zeros(padded.size, dtype=float)
    if padded.size % 2 == 0:
        h[0] = h[padded.size // 2] = 1.0
        h[1:padded.size // 2] = 2.0
    else:
        h[0] = 1.0
        h[1:(padded.size + 1) // 2] = 2.0
    analytic = np.fft.ifft(spectrum * h)
    return analytic[guard:guard + x.size]

def discriminator_observations(samples: np.ndarray, config: DX4A0Config,
                                start_sample: int, symbol_count: int) -> np.ndarray:
    """Estimate mean instantaneous frequency for each symbol interval."""
    x = np.asarray(samples, dtype=float)
    if x.ndim != 1:
        raise ValueError("samples must be one-dimensional")
    if start_sample < 0 or symbol_count < 0:
        raise ValueError("start_sample and symbol_count must be nonnegative")
    sps = config.samples_per_symbol
    needed = start_sample + symbol_count * sps
    if needed > x.size:
        raise ValueError("not enough samples for requested symbols")
    if needed == x.size:
        edge = x[-min(80, x.size):]
        terminal = _sinusoid_guard(edge, 1, config.sample_rate, before=False)
        x = np.concatenate((x, terminal))
    analytic = _analytic_signal(x, config.sample_rate)
    phase_step = np.angle(analytic[1:] * np.conj(analytic[:-1]))
    inst_hz = phase_step * config.sample_rate / (2.0 * np.pi)
    blocks = inst_hz[start_sample:needed].reshape(symbol_count, sps)
    return np.mean(blocks, axis=1) if symbol_count else np.empty(0)

def receive(samples: np.ndarray, preamble: np.ndarray, payload_symbols: int,
            config: DX4A0Config = DX4A0Config(), *,
            max_start_samples: int = 24,
            frequency_offsets_hz: tuple[float, ...] = tuple(range(-80, 81, 4)),
            noise_variance_hz2: float = 100.0) -> DX4A0ReceiveResult:
    """Acquire a known preamble and sequence-detect the following payload.

    Burst-start search is integer-sample. Frequency offset is fitted against
    the known shaped preamble. Its final FIR history is carried into payload
    detection, so the frequency pulse is not reset at the packet boundary.
    """
    x = np.asarray(samples, dtype=float)
    known = np.asarray(preamble, dtype=np.int64)
    if x.ndim != 1 or known.ndim != 1 or known.size < 8:
        raise ValueError("one-dimensional samples and >=8 preamble symbols required")
    if not np.all(np.isfinite(x)):
        raise ValueError("samples must contain only finite values")
    if np.any(known < 0) or np.any(known > 3):
        raise ValueError("preamble symbols must be in [0, 3]")
    if payload_symbols < 0 or max_start_samples < 0:
        raise ValueError("payload_symbols and max_start_samples must be nonnegative")
    if not frequency_offsets_hz:
        raise ValueError("frequency_offsets_hz must not be empty")
    if any(not np.isfinite(value) for value in frequency_offsets_hz):
        raise ValueError("frequency offsets must be finite")
    if not np.isfinite(noise_variance_hz2) or noise_variance_hz2 <= 0:
        raise ValueError("noise_variance_hz2 must be finite and positive")
    total = known.size + payload_symbols
    sps = config.samples_per_symbol
    required_samples = total * sps
    if x.size < required_samples:
        raise ValueError("waveform is too short for preamble and payload")
    expected = frequency_trajectory(known, config)
    peak = float(np.max(np.abs(x)))
    if peak <= 1e-12:
        raise ValueError("input contains no detectable signal")
    active = np.flatnonzero(np.abs(x) >= max(peak * 0.05, 1e-9))
    if active.size == 0:
        raise ValueError("input contains no detectable burst onset")
    onset = int(active[0])
    radius = min(max_start_samples, 3)
    first_start = max(0, onset - radius)
    last_start = min(onset + radius, x.size - total * sps)
    best = None
    for start in range(first_start, last_start + 1):
        observed = discriminator_observations(x, config, start, total)
        preamble_obs = observed[:known.size]
        for offset in frequency_offsets_hz:
            mse = float(np.mean((preamble_obs - offset - expected) ** 2))
            if best is None or mse < best[0]:
                best = (mse, start, float(offset), observed)
    assert best is not None
    mse, start, offset, observations = best
    memory = len(config.pulse_taps) - 1
    history = tuple(int(v) for v in known[-memory:][::-1]) if memory else ()
    payload_obs = observations[known.size:] - offset
    decoded = decode_frequency_observations(
        payload_obs, config, noise_variance_hz2, initial_history=history
    )
    return DX4A0ReceiveResult(decoded, start, offset, mse)
