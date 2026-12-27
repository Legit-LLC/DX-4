""""Stateful fixed-clock symbol integration for indexed frequency observations."""
from __future__ import annotations

from dataclasses import dataclass
import numpy as np

from .streaming_discriminator import FrequencyChunk


@dataclass(frozen=True)
class SymbolChunk:
    """Completed symbol means and their zero-based symbol numbers."""

    frequency_hz: np.ndarray
    symbol_indices: np.ndarray
    end_sample_indices: np.ndarray


class StreamingSymbolIntegrator:
    """Integrate contiguous frequency estimates into fixed-length symbols.

    The input indices are phase-interval end indices from the streaming
    discriminator. With the standard stream origin, indices 1..S belong to
    symbol 0, S+1..2S to symbol 1, and so on. Partial symbols are retained
    between calls and are never emitted. This is nominal fixed-clock timing,
    not symbol timing recovery.
    """

    def __init__(self, samples_per_symbol: int = 80) -> None:
        if isinstance(samples_per_symbol, bool) or int(samples_per_symbol) != samples_per_symbol or samples_per_symbol <= 0:
            raise ValueError("samples_per_symbol must be a positive integer")
        self.samples_per_symbol = int(samples_per_symbol)
        self._expected_sample_index = 1
        self._sum_hz = 0.0
        self._count = 0
        self._symbol_index = 0
        self._finished = False

    @property
    def partial_sample_count(self) -> int:
        return self._count

    @property
    def next_sample_index(self) -> int:
        return self._expected_sample_index

    @property
    def is_finished(self) -> bool:
        return self._finished

    def feed(self, chunk: FrequencyChunk) -> SymbolChunk:
        """Consume one discriminator output chunk and emit complete symbols."""
        if self._finished:
            raise RuntimeError("symbol integrator is already finished")
        frequencies = np.asarray(chunk.frequency_hz, dtype=float)
        indices = np.asarray(chunk.sample_indices)
        if frequencies.ndim != 1 or indices.ndim != 1:
            raise ValueError("frequency observations and indices must be one-dimensional")
        if frequencies.size != indices.size:
            raise ValueError("frequency observations and indices must have equal lengths")
        if not np.all(np.isfinite(frequencies)):
            raise ValueError("frequency observations must be finite")
        if indices.size == 0:
            return SymbolChunk(np.empty(0), np.empty(0, dtype=np.int64), np.empty(0, dtype=np.int64))
        if not np.issubdtype(indices.dtype, np.integer):
            raise ValueError("sample indices must be integers")
        if int(indices[0]) != self._expected_sample_index:
            raise ValueError(f"non-contiguous sample index: expected {self._expected_sample_index}, got {int(indices[0])}")
        if indices.size > 1 and not np.all(np.diff(indices) == 1):
            raise ValueError("sample indices must be contiguous and strictly increasing")

        means: list[float] = []
        symbol_numbers: list[int] = []
        end_indices: list[int] = []
        for frequency, sample_index in zip(frequencies, indices):
            self._sum_hz += float(frequency)
            self._count += 1
            self._expected_sample_index += 1
            if self._count == self.samples_per_symbol:
                means.append(self._sum_hz / self.samples_per_symbol)
                symbol_numbers.append(self._symbol_index)
                end_indices.append(int(sample_index))
                self._symbol_index += 1
                self._sum_hz = 0.0
                self._count = 0
        return SymbolChunk(np.asarray(means), np.asarray(symbol_numbers, dtype=np.int64),
                           np.asarray(end_indices, dtype=np.int64))

    def finish(self) -> None:
        """Close the integrator; an incomplete final symbol is discarded."""
        if self._finished:
            raise RuntimeError("symbol integrator is already finished")
        self._finished = True
