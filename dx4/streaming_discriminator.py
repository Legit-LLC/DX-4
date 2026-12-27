"""Stateful chunk-invariant quadrature discriminator for DX4-A0 audio.

The FIR Hilbert transformer and phase reference persist across feed() calls.
This produces per-sample instantaneous-frequency estimates after a fixed
group-delay warm-up. Symbol timing, carrier acquisition, and packet decoding
are deliberately outside this low-level DSP primitive.
"""
from __future__ import annotations

from dataclasses import dataclass
import numpy as np


@dataclass(frozen=True)
class FrequencyChunk:
    """Frequency estimates and their ending sample indices in the input stream."""

    frequency_hz: np.ndarray
    sample_indices: np.ndarray


class StreamingFrequencyDiscriminator:
    """Causal FIR analytic-signal discriminator with persistent chunk state.

    A 2*half_length+1 tap windowed Hilbert transformer is paired with a
    matching delayed in-phase branch. The first half_length input samples
    are consumed as filter warm-up and do not produce frequency estimates.
    Thereafter, concatenating outputs from arbitrary chunks is equivalent
    to processing the same samples in one call (up to floating-point error).
    """

    def __init__(
        self,
        sample_rate: float = 48_000.0,
        *,
        half_length: int = 64,
        minimum_envelope: float = 1e-8,
    ) -> None:
        if not np.isfinite(sample_rate) or sample_rate <= 0:
            raise ValueError("sample_rate must be finite and positive")
        if half_length < 4:
            raise ValueError("half_length must be at least 4")
        if not np.isfinite(minimum_envelope) or minimum_envelope <= 0:
            raise ValueError("minimum_envelope must be finite and positive")
        self.sample_rate = float(sample_rate)
        self.half_length = int(half_length)
        self.minimum_envelope = float(minimum_envelope)
        self._taps = self._make_hilbert_taps(self.half_length)
        self._history = np.zeros(2 * self.half_length, dtype=float)
        self._input_count = 0
        self._previous_analytic: complex | None = None
        self._finished = False

    @staticmethod
    def _make_hilbert_taps(half_length: int) -> np.ndarray:
        length = 2 * half_length + 1
        offsets = np.arange(length, dtype=float) - half_length
        taps = np.zeros(length, dtype=float)
        odd = (np.abs(offsets).astype(int) % 2) == 1
        taps[odd] = 2.0 / (np.pi * offsets[odd])
        taps *= np.blackman(length)
        return taps

    @property
    def input_samples(self) -> int:
        return self._input_count

    @property
    def warmup_remaining(self) -> int:
        return max(0, self.half_length - self._input_count)

    @property
    def is_finished(self) -> bool:
        return self._finished

    def feed(self, samples: np.ndarray) -> FrequencyChunk:
        """Consume a finite real-audio chunk and return new frequency estimates."""
        if self._finished:
            raise RuntimeError("discriminator is already finished")
        chunk = np.asarray(samples, dtype=float)
        if chunk.ndim != 1:
            raise ValueError("audio chunk must be one-dimensional")
        if not np.all(np.isfinite(chunk)):
            raise ValueError("audio chunk must contain only finite samples")
        if chunk.size == 0:
            return FrequencyChunk(np.empty(0), np.empty(0, dtype=np.int64))

        prior_count = self._input_count
        combined = np.concatenate((self._history, chunk))
        # valid convolution yields one causal FIR output for each new sample.
        quadrature = np.convolve(combined, self._taps, mode="valid")
        positions = self._history.size + np.arange(chunk.size) - self.half_length
        in_phase = combined[positions]
        analytic = in_phase + 1j * quadrature

        first_valid = max(0, self.half_length - prior_count)
        analytic = analytic[first_valid:]
        first_index = prior_count + first_valid
        if analytic.size == 0:
            frequencies = np.empty(0, dtype=float)
            indices = np.empty(0, dtype=np.int64)
        else:
            if self._previous_analytic is None:
                pairs = analytic[1:] * np.conj(analytic[:-1])
                end_indices = np.arange(
                    first_index + 1, first_index + analytic.size, dtype=np.int64
                )
            else:
                pairs = np.concatenate((
                    np.asarray([analytic[0] * np.conj(self._previous_analytic)]),
                    analytic[1:] * np.conj(analytic[:-1]),
                ))
                end_indices = np.arange(
                    first_index, first_index + analytic.size, dtype=np.int64
                )
            envelope_ok = np.abs(pairs) >= self.minimum_envelope ** 2
            frequencies = np.zeros(pairs.size, dtype=float)
            frequencies[envelope_ok] = (
                np.angle(pairs[envelope_ok]) * self.sample_rate / (2.0 * np.pi)
            )
            indices = end_indices
            self._previous_analytic = complex(analytic[-1])

        self._history = combined[-(2 * self.half_length):].copy()
        self._input_count += int(chunk.size)
        return FrequencyChunk(frequencies, indices)

    def finish(self) -> None:
        """Close the stream; no synthetic tail samples are appended."""
        if self._finished:
            raise RuntimeError("discriminator is already finished")
        self._finished = True
