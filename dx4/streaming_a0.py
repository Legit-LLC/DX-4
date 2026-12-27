"""Chunk-safe bounded ingress for complete DX4-A0 bursts.

This is a transport-facing staging layer, not yet a streaming DSP receiver:
it accepts arbitrary audio chunk boundaries, bounds memory to one burst, and
runs the existing reference decoder only when the caller closes the burst.
"""
from __future__ import annotations

import numpy as np

from .burst_a0 import (
    DX4A0SelfDescribingBurstResult,
    decode_self_describing_burst,
)
from .candidate_a0 import DX4A0Config
from .coding import LinkConfig


class StreamingA0BurstDecoder:
    """Collect one bounded burst from arbitrary chunks, then decode it once.

    The caller supplies a burst boundary by calling finish. Until then,
    feed only validates and buffers samples; it does not claim acquisition,
    symbol decisions, or early packet delivery.
    """

    def __init__(
        self,
        waveform_config: DX4A0Config = DX4A0Config(),
        link_config: LinkConfig = LinkConfig(),
        *,
        max_burst_seconds: float = 1.0,
        max_start_samples: int = 24,
        frequency_offsets_hz: tuple[float, ...] = tuple(range(-80, 81, 4)),
        noise_variance_hz2: float = 100.0,
    ) -> None:
        if not np.isfinite(max_burst_seconds) or max_burst_seconds <= 0:
            raise ValueError("max_burst_seconds must be finite and positive")
        if max_start_samples < 0:
            raise ValueError("max_start_samples must be nonnegative")
        if not frequency_offsets_hz or any(
            not np.isfinite(value) for value in frequency_offsets_hz
        ):
            raise ValueError("frequency_offsets_hz must be nonempty and finite")
        if not np.isfinite(noise_variance_hz2) or noise_variance_hz2 <= 0:
            raise ValueError("noise_variance_hz2 must be finite and positive")
        self.waveform_config = waveform_config
        self.link_config = link_config
        self.max_samples = int(np.floor(
            waveform_config.sample_rate * max_burst_seconds + 1e-12
        ))
        self.max_start_samples = max_start_samples
        self.frequency_offsets_hz = tuple(float(v) for v in frequency_offsets_hz)
        self.noise_variance_hz2 = float(noise_variance_hz2)
        self._chunks: list[np.ndarray] = []
        self._sample_count = 0
        self._finished = False

    @property
    def samples_received(self) -> int:
        return self._sample_count

    @property
    def remaining_samples(self) -> int:
        return self.max_samples - self._sample_count

    @property
    def is_finished(self) -> bool:
        return self._finished

    def feed(self, samples: np.ndarray) -> int:
        """Append one audio chunk and return cumulative accepted sample count."""
        if self._finished:
            raise RuntimeError("burst collector is already finished")
        chunk = np.asarray(samples, dtype=float)
        if chunk.ndim != 1:
            raise ValueError("audio chunk must be one-dimensional")
        if not np.all(np.isfinite(chunk)):
            raise ValueError("audio chunk must contain only finite samples")
        if self._sample_count + chunk.size > self.max_samples:
            raise ValueError(
                f"burst exceeds {self.max_samples} sample limit "
                f"({self.max_samples / self.waveform_config.sample_rate:g} seconds)"
            )
        if chunk.size:
            self._chunks.append(chunk.copy())
            self._sample_count += int(chunk.size)
        return self._sample_count

    def finish(self) -> DX4A0SelfDescribingBurstResult:
        """Close ingress and decode the complete self-describing burst."""
        if self._finished:
            raise RuntimeError("burst collector is already finished")
        self._finished = True
        samples = (
            np.concatenate(self._chunks)
            if self._chunks
            else np.empty(0, dtype=float)
        )
        self._chunks.clear()
        return decode_self_describing_burst(
            samples,
            self.waveform_config,
            self.link_config,
            max_start_samples=self.max_start_samples,
            frequency_offsets_hz=self.frequency_offsets_hz,
            noise_variance_hz2=self.noise_variance_hz2,
        )
