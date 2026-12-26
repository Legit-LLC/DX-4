"""Bit and packet error metrics."""
from __future__ import annotations
import numpy as np


def symbols_to_bits(symbols: np.ndarray, bits_per_symbol: int) -> np.ndarray:
    s = np.asarray(symbols, dtype=np.int64)
    shifts = np.arange(bits_per_symbol - 1, -1, -1)
    return ((s[:, None] >> shifts) & 1).astype(np.uint8).reshape(-1)


def ber(reference: np.ndarray, detected: np.ndarray) -> float:
    a = np.asarray(reference, dtype=np.uint8).reshape(-1)
    b = np.asarray(detected, dtype=np.uint8).reshape(-1)
    if a.shape != b.shape:
        raise ValueError("bit arrays must have equal length")
    return float(np.mean(a != b)) if a.size else 0.0


def per(reference: np.ndarray, detected: np.ndarray, packet_symbols: int) -> float:
    a = np.asarray(reference).reshape(-1)
    b = np.asarray(detected).reshape(-1)
    if a.shape != b.shape or packet_symbols <= 0 or len(a) % packet_symbols:
        raise ValueError("arrays must match and contain whole positive-sized packets")
    if len(a) == 0:
        return 0.0
    a = a.reshape(-1, packet_symbols)
    b = b.reshape(-1, packet_symbols)
    return float(np.mean(np.any(a != b, axis=1)))
