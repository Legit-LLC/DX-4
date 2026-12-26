"""Bit-level DX-4 link coding primitives.

This is a deterministic reference implementation, not yet connected to A0 audio.
The convolutional code is K=3, rate 1/2, generators (111, 101), MSB-first.
"""
from __future__ import annotations

from dataclasses import dataclass
import math


@dataclass(frozen=True)
class LinkConfig:
    interleaver_rows: int = 8

    def __post_init__(self) -> None:
        if self.interleaver_rows < 2 or self.interleaver_rows % 2:
            raise ValueError("interleaver_rows must be a positive even number")


@dataclass(frozen=True)
class EncodedLinkFrame:
    symbols: tuple[int, ...]
    input_length_bytes: int
    coded_bits: int


def bytes_to_bits(data: bytes) -> list[int]:
    """Expand bytes MSB-first."""
    return [(byte >> shift) & 1 for byte in data for shift in range(7, -1, -1)]


def bits_to_bytes(bits: list[int] | tuple[int, ...]) -> bytes:
    """Pack MSB-first bits; require complete octets and binary values."""
    if len(bits) % 8:
        raise ValueError("bit count must be a multiple of eight")
    if any(bit not in (0, 1) for bit in bits):
        raise ValueError("bits must contain only zero and one")
    out = bytearray()
    for offset in range(0, len(bits), 8):
        value = 0
        for bit in bits[offset:offset + 8]:
            value = (value << 1) | bit
        out.append(value)
    return bytes(out)


def crc16_ccitt_false(data: bytes) -> int:
    crc = 0xFFFF
    for byte in data:
        crc ^= byte << 8
        for _ in range(8):
            crc = ((crc << 1) ^ 0x1021) & 0xFFFF if crc & 0x8000 else (crc << 1) & 0xFFFF
    return crc


def append_crc(data: bytes) -> bytes:
    crc = crc16_ccitt_false(data)
    return data + bytes((crc >> 8, crc & 0xFF))


def verify_and_strip_crc(frame: bytes) -> bytes:
    if len(frame) < 2:
        raise ValueError("CRC frame must contain at least two bytes")
    body, received = frame[:-2], int.from_bytes(frame[-2:], "big")
    if crc16_ccitt_false(body) != received:
        raise ValueError("CRC mismatch")
    return body


def convolutional_encode(bits: list[int] | tuple[int, ...]) -> list[int]:
    """Rate-1/2, constraint-length-3 code; append two zero tail bits."""
    if any(bit not in (0, 1) for bit in bits):
        raise ValueError("bits must contain only zero and one")
    state = 0
    encoded: list[int] = []
    for bit in list(bits) + [0, 0]:
        register = ((state << 1) | bit) & 0b111
        encoded.extend(((register >> 2 ^ register >> 1 ^ register) & 1,
                        (register >> 2 ^ register) & 1))
        state = register & 0b11
    return encoded


def convolutional_decode_hard(coded: list[int] | tuple[int, ...]) -> list[int]:
    """Hard-decision Viterbi decoder, terminated to state zero."""
    if len(coded) % 2:
        raise ValueError("rate-1/2 coded bit count must be even")
    if any(bit not in (0, 1) for bit in coded):
        raise ValueError("coded bits must contain only zero and one")
    steps = len(coded) // 2
    inf = 10**12
    metrics = [0] + [inf] * 3
    paths: list[list[tuple[int, int] | None]] = []
    for step in range(steps):
        pair = coded[2 * step:2 * step + 2]
        next_metrics = [inf] * 4
        predecessors: list[tuple[int, int] | None] = [None] * 4
        for state, metric in enumerate(metrics):
            if metric >= inf:
                continue
            for bit in (0, 1):
                register = ((state << 1) | bit) & 0b111
                next_state = register & 0b11
                expected = ((register >> 2 ^ register >> 1 ^ register) & 1,
                            (register >> 2 ^ register) & 1)
                candidate = metric + (pair[0] != expected[0]) + (pair[1] != expected[1])
                if candidate < next_metrics[next_state]:
                    next_metrics[next_state] = candidate
                    predecessors[next_state] = (state, bit)
        metrics = next_metrics
        paths.append(predecessors)
    state = 0
    decoded = [0] * steps
    for step in range(steps - 1, -1, -1):
        predecessor = paths[step][state]
        if predecessor is None:
            raise ValueError("no terminated trellis path")
        state, bit = predecessor
        decoded[step] = bit
    if len(decoded) < 2 or decoded[-2:] != [0, 0]:
        raise ValueError("decoded trellis did not terminate with zero tail")
    return decoded[:-2]


def interleave(bits: list[int] | tuple[int, ...], rows: int) -> list[int]:
    """Write row-major into a padded matrix, read column-major."""
    if rows < 1:
        raise ValueError("rows must be positive")
    if not bits:
        return []
    columns = math.ceil(len(bits) / rows)
    padded = list(bits) + [0] * (rows * columns - len(bits))
    return [padded[r * columns + c] for c in range(columns) for r in range(rows)]


def deinterleave(bits: list[int] | tuple[int, ...], rows: int, original_length: int) -> list[int]:
    if rows < 1 or original_length < 0:
        raise ValueError("invalid interleaver dimensions")
    if original_length == 0:
        if bits:
            raise ValueError("unexpected interleaver data")
        return []
    columns = math.ceil(original_length / rows)
    if len(bits) != rows * columns:
        raise ValueError("interleaved length does not match dimensions")
    matrix = [0] * len(bits)
    index = 0
    for c in range(columns):
        for r in range(rows):
            matrix[r * columns + c] = bits[index]
            index += 1
    return matrix[:original_length]


def bits_to_4ary_symbols(bits: list[int] | tuple[int, ...]) -> tuple[int, ...]:
    """Map consecutive MSB-first bit pairs to symbol indices 0..3."""
    if len(bits) % 2:
        raise ValueError("four-state mapping requires an even bit count")
    if any(bit not in (0, 1) for bit in bits):
        raise ValueError("bits must contain only zero and one")
    return tuple((bits[i] << 1) | bits[i + 1] for i in range(0, len(bits), 2))


def fourary_symbols_to_bits(symbols: tuple[int, ...] | list[int]) -> list[int]:
    if any(symbol not in (0, 1, 2, 3) for symbol in symbols):
        raise ValueError("four-state symbol must be in 0..3")
    return [bit for symbol in symbols for bit in (symbol >> 1, symbol & 1)]


def coded_symbol_count(input_length_bytes: int, config: LinkConfig = LinkConfig()) -> int:
    """Return exact four-state symbol count including CRC, trellis tail and padding."""
    if input_length_bytes < 0:
        raise ValueError("input_length_bytes must be nonnegative")
    information_bits = 8 * (input_length_bytes + 2)
    coded_bits = 2 * (information_bits + 2)
    padded_bits = config.interleaver_rows * math.ceil(coded_bits / config.interleaver_rows)
    return padded_bits // 2


def encode_link_frame(data: bytes, config: LinkConfig = LinkConfig()) -> EncodedLinkFrame:
    protected = append_crc(data)
    information = bytes_to_bits(protected)
    coded = convolutional_encode(information)
    shuffled = interleave(coded, config.interleaver_rows)
    symbols = bits_to_4ary_symbols(shuffled)
    return EncodedLinkFrame(symbols, len(data), len(coded))


def decode_link_frame(
    symbols: tuple[int, ...] | list[int],
    input_length_bytes: int,
    config: LinkConfig = LinkConfig(),
) -> bytes:
    if input_length_bytes < 0:
        raise ValueError("input_length_bytes must be nonnegative")
    expected_coded = 2 * (8 * (input_length_bytes + 2) + 2)
    if len(symbols) * 2 < expected_coded:
        raise ValueError("not enough symbols for declared frame length")
    bits = fourary_symbols_to_bits(symbols)
    padded_length = config.interleaver_rows * math.ceil(expected_coded / config.interleaver_rows)
    if len(bits) != padded_length:
        raise ValueError("symbol count does not match interleaver dimensions")
    coded = deinterleave(bits, config.interleaver_rows, expected_coded)
    information = convolutional_decode_hard(coded)
    protected = bits_to_bytes(information)
    if len(protected) != input_length_bytes + 2:
        raise ValueError("decoded frame length mismatch")
    return verify_and_strip_crc(protected)
