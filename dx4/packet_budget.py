"""One-burst DX-4 packet capacity accounting.

This module is arithmetic only: it does not imply that a packet can be
transmitted over a radio or that any FEC choice has been selected.
"""
from __future__ import annotations

from dataclasses import dataclass
import math


@dataclass(frozen=True)
class PacketBudgetConfig:
    symbol_rate: float = 600.0
    bits_per_symbol: int = 2
    max_burst_seconds: float = 1.0
    minimum_interval_seconds: float = 30.0
    preamble_symbols: int = 64
    sync_bytes: int = 2
    header_bytes: int = 10
    crc_bytes: int = 2

    def __post_init__(self) -> None:
        if not math.isfinite(self.symbol_rate) or self.symbol_rate <= 0:
            raise ValueError("symbol_rate must be finite and positive")
        if self.bits_per_symbol <= 0:
            raise ValueError("bits_per_symbol must be positive")
        if not math.isfinite(self.max_burst_seconds) or self.max_burst_seconds <= 0:
            raise ValueError("max_burst_seconds must be finite and positive")
        if (not math.isfinite(self.minimum_interval_seconds)
                or self.minimum_interval_seconds < self.max_burst_seconds):
            raise ValueError("minimum_interval_seconds must be finite and >= burst duration")
        for name in ("preamble_symbols", "sync_bytes", "header_bytes", "crc_bytes"):
            if getattr(self, name) < 0:
                raise ValueError(f"{name} must be nonnegative")

    @property
    def maximum_symbols(self) -> int:
        return math.floor(self.symbol_rate * self.max_burst_seconds + 1e-12)

    @property
    def fixed_frame_bits(self) -> int:
        return 8 * (self.sync_bytes + self.header_bytes + self.crc_bytes)

    @property
    def available_frame_symbols(self) -> int:
        return max(0, self.maximum_symbols - self.preamble_symbols)

    @property
    def available_encoded_bits(self) -> int:
        return self.available_frame_symbols * self.bits_per_symbol

    @property
    def maximum_average_transmit_fraction(self) -> float:
        """Burst-duration / minimum-start-to-start interval design ratio."""
        return self.max_burst_seconds / self.minimum_interval_seconds


@dataclass(frozen=True)
class PacketBudget:
    fec_rate: float
    maximum_payload_bytes: int
    fixed_frame_bits: int
    information_frame_bits: int
    encoded_frame_bits: int
    frame_symbols: int
    preamble_symbols: int
    total_symbols: int
    burst_duration_seconds: float
    remaining_symbols: int

    @property
    def payload_bits(self) -> int:
        return self.maximum_payload_bytes * 8


def calculate_packet_budget(
    config: PacketBudgetConfig = PacketBudgetConfig(),
    fec_rate: float = 1.0,
) -> PacketBudget:
    """Find the largest whole-byte payload fitting after coding and symbol padding.

    fec_rate is information bits / coded bits (e.g. 0.5 or 0.75).
    The FEC model assumes ideal rate accounting and does not include a real
    encoder's termination bits, puncturing granularity, interleaver padding,
    or block headers. Those must be added when an implementation is chosen.
    """
    if not math.isfinite(fec_rate) or not 0 < fec_rate <= 1:
        raise ValueError("fec_rate must be finite and in (0, 1]")

    max_uncoded_bits = math.floor(config.available_encoded_bits * fec_rate)
    max_payload = max(0, (max_uncoded_bits - config.fixed_frame_bits) // 8)
    best = None
    for payload_bytes in range(max_payload, -1, -1):
        info_bits = config.fixed_frame_bits + payload_bytes * 8
        coded_bits = math.ceil(info_bits / fec_rate - 1e-12)
        frame_symbols = math.ceil(coded_bits / config.bits_per_symbol)
        if frame_symbols <= config.available_frame_symbols:
            best = (payload_bytes, info_bits, coded_bits, frame_symbols)
            break

    if best is None:
        raise ValueError("preamble and fixed packet overhead do not fit in the burst")
    payload_bytes, info_bits, coded_bits, frame_symbols = best
    total_symbols = config.preamble_symbols + frame_symbols
    duration = total_symbols / config.symbol_rate
    return PacketBudget(
        fec_rate=fec_rate,
        maximum_payload_bytes=payload_bytes,
        fixed_frame_bits=config.fixed_frame_bits,
        information_frame_bits=info_bits,
        encoded_frame_bits=coded_bits,
        frame_symbols=frame_symbols,
        preamble_symbols=config.preamble_symbols,
        total_symbols=total_symbols,
        burst_duration_seconds=duration,
        remaining_symbols=config.maximum_symbols - total_symbols,
    )
