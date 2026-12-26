"""End-to-end DX4-A0 burst assembly and decoding."""
from __future__ import annotations

from dataclasses import dataclass
import math
import numpy as np

from .candidate_a0 import DX4A0Config, modulate
from .coding import LinkConfig, coded_symbol_count, decode_link_frame, encode_link_frame
from .receiver_a0 import receive


def known_preamble(length: int = 64) -> np.ndarray:
    """Deterministic 4-state LFSR-derived preamble shared by both endpoints."""
    if length < 8:
        raise ValueError("preamble must contain at least eight symbols")
    state = 0b101101
    output = []
    for _ in range(length):
        output.append(state & 0b11)
        feedback = ((state >> 5) ^ (state >> 4)) & 1
        state = ((state << 1) & 0b111111) | feedback
    return np.asarray(output, dtype=np.int64)


@dataclass(frozen=True)
class DX4A0Burst:
    samples: np.ndarray
    preamble_symbols: np.ndarray
    payload_symbol_count: int
    input_length_bytes: int
    coded_bit_count: int


@dataclass(frozen=True)
class DX4A0BurstResult:
    payload: bytes
    start_sample: int
    frequency_offset_hz: float
    preamble_mse_hz2: float


def encode_burst(
    data: bytes,
    waveform_config: DX4A0Config = DX4A0Config(),
    link_config: LinkConfig = LinkConfig(),
    preamble_length: int = 64,
    max_burst_seconds: float = 1.0,
) -> DX4A0Burst:
    """Encode bytes into one continuous-phase preamble + coded A0 waveform."""
    if not math.isfinite(max_burst_seconds) or max_burst_seconds <= 0:
        raise ValueError("max_burst_seconds must be finite and positive")
    encoded = encode_link_frame(data, link_config)
    preamble = known_preamble(preamble_length)
    total_symbols = len(preamble) + len(encoded.symbols)
    maximum_symbols = math.floor(
        waveform_config.symbol_rate * max_burst_seconds + 1e-12
    )
    if total_symbols > maximum_symbols:
        raise ValueError(
            f"encoded burst requires {total_symbols} symbols; "
            f"limit is {maximum_symbols} symbols"
        )
    symbols = np.concatenate((preamble, np.asarray(encoded.symbols, dtype=np.int64)))
    # modulate() appends one analysis guard sample for its discriminator.
    # Do not include that sample in the transmitted burst duration.
    samples = modulate(symbols, waveform_config)[:-1]
    return DX4A0Burst(
        samples=samples,
        preamble_symbols=preamble,
        payload_symbol_count=len(encoded.symbols),
        input_length_bytes=len(data),
        coded_bit_count=encoded.coded_bits,
    )


def decode_burst(
    samples: np.ndarray,
    input_length_bytes: int,
    waveform_config: DX4A0Config = DX4A0Config(),
    link_config: LinkConfig = LinkConfig(),
    *,
    max_start_samples: int = 24,
    frequency_offsets_hz: tuple[float, ...] = tuple(range(-80, 81, 4)),
    noise_variance_hz2: float = 100.0,
    preamble_length: int = 64,
) -> DX4A0BurstResult:
    """Acquire known preamble, detect coded symbols, and reconstruct bytes."""
    if input_length_bytes < 0:
        raise ValueError("input_length_bytes must be nonnegative")
    symbol_count = coded_symbol_count(input_length_bytes, link_config)
    preamble = known_preamble(preamble_length)
    detected = receive(
        samples,
        preamble,
        symbol_count,
        waveform_config,
        max_start_samples=max_start_samples,
        frequency_offsets_hz=frequency_offsets_hz,
        noise_variance_hz2=noise_variance_hz2,
    )
    payload = decode_link_frame(
        tuple(int(x) for x in detected.payload_symbols),
        input_length_bytes,
        link_config,
    )
    return DX4A0BurstResult(
        payload=payload,
        start_sample=detected.start_sample,
        frequency_offset_hz=detected.frequency_offset_hz,
        preamble_mse_hz2=detected.preamble_mse_hz2,
    )
