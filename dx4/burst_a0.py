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


@dataclass(frozen=True)
class DX4A0SelfDescribingBurst:
    """Burst whose protected fixed-size header carries the payload byte length."""
    samples: np.ndarray
    preamble_symbols: np.ndarray
    header_symbol_count: int
    payload_symbol_count: int
    input_length_bytes: int


@dataclass(frozen=True)
class DX4A0SelfDescribingBurstResult:
    payload: bytes
    input_length_bytes: int
    start_sample: int
    frequency_offset_hz: float
    preamble_mse_hz2: float


def encode_self_describing_burst(
    data: bytes,
    waveform_config: DX4A0Config = DX4A0Config(),
    link_config: LinkConfig = LinkConfig(),
    preamble_length: int = 64,
    max_burst_seconds: float = 1.0,
) -> DX4A0SelfDescribingBurst:
    """Encode a fixed two-byte length header before the independently coded payload."""
    if len(data) > 0xFFFF:
        raise ValueError("payload length exceeds the two-byte burst header")
    if not math.isfinite(max_burst_seconds) or max_burst_seconds <= 0:
        raise ValueError("max_burst_seconds must be finite and positive")
    preamble = known_preamble(preamble_length)
    header = encode_link_frame(len(data).to_bytes(2, "big"), link_config)
    payload = encode_link_frame(data, link_config)
    total_symbols = len(preamble) + len(header.symbols) + len(payload.symbols)
    maximum_symbols = math.floor(
        waveform_config.symbol_rate * max_burst_seconds + 1e-12
    )
    if total_symbols > maximum_symbols:
        raise ValueError(
            f"encoded burst requires {total_symbols} symbols; "
            f"limit is {maximum_symbols} symbols"
        )
    symbols = np.concatenate((
        preamble,
        np.asarray(header.symbols, dtype=np.int64),
        np.asarray(payload.symbols, dtype=np.int64),
    ))
    samples = modulate(symbols, waveform_config)[:-1]
    return DX4A0SelfDescribingBurst(
        samples=samples,
        preamble_symbols=preamble,
        header_symbol_count=len(header.symbols),
        payload_symbol_count=len(payload.symbols),
        input_length_bytes=len(data),
    )


def decode_self_describing_burst(
    samples: np.ndarray,
    waveform_config: DX4A0Config = DX4A0Config(),
    link_config: LinkConfig = LinkConfig(),
    *,
    max_start_samples: int = 24,
    frequency_offsets_hz: tuple[float, ...] = tuple(range(-80, 81, 4)),
    noise_variance_hz2: float = 100.0,
    preamble_length: int = 64,
) -> DX4A0SelfDescribingBurstResult:
    """Acquire preamble, decode protected length, then decode exactly that payload."""
    from .candidate_a0 import decode_frequency_observations
    from .receiver_a0 import discriminator_observations

    preamble = known_preamble(preamble_length)
    header_symbol_count = coded_symbol_count(2, link_config)
    header_detected = receive(
        samples,
        preamble,
        header_symbol_count,
        waveform_config,
        max_start_samples=max_start_samples,
        frequency_offsets_hz=frequency_offsets_hz,
        noise_variance_hz2=noise_variance_hz2,
    )
    header_bytes = decode_link_frame(
        tuple(int(v) for v in header_detected.payload_symbols), 2, link_config
    )
    payload_length = int.from_bytes(header_bytes, "big")
    payload_symbol_count = coded_symbol_count(payload_length, link_config)
    total_symbols = len(preamble) + header_symbol_count + payload_symbol_count
    required_samples = total_symbols * waveform_config.samples_per_symbol
    if np.asarray(samples).ndim != 1 or np.asarray(samples).size < required_samples:
        raise ValueError("waveform is too short for the declared payload length")

    # Integer-sample preamble acquisition can be one sample late. When the
    # burst ends exactly at the available buffer boundary, clamp to the
    # latest start that still contains the complete declared frame.
    sample_count = np.asarray(samples).size
    analysis_start_sample = min(
        header_detected.start_sample,
        sample_count - total_symbols * waveform_config.samples_per_symbol,
    )
    observations = discriminator_observations(
        samples, waveform_config, analysis_start_sample, total_symbols
    )
    payload_start = len(preamble) + header_symbol_count
    payload_observations = observations[payload_start:] - header_detected.frequency_offset_hz
    combined_known = np.concatenate((preamble, header_detected.payload_symbols))
    memory = len(waveform_config.pulse_taps) - 1
    history = tuple(int(v) for v in combined_known[-memory:][::-1]) if memory else ()
    payload_symbols = decode_frequency_observations(
        payload_observations,
        waveform_config,
        noise_variance_hz2,
        initial_history=history,
    )
    payload = decode_link_frame(
        tuple(int(v) for v in payload_symbols), payload_length, link_config
    )
    return DX4A0SelfDescribingBurstResult(
        payload=payload,
        input_length_bytes=payload_length,
        start_sample=header_detected.start_sample,
        frequency_offset_hz=header_detected.frequency_offset_hz,
        preamble_mse_hz2=header_detected.preamble_mse_hz2,
    )
