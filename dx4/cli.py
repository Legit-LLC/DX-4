"""Command-line AWGN sweep for the reference M-FSK modem."""
from __future__ import annotations
import argparse
import numpy as np
from .channel import add_awgn
from .metrics import ber, symbols_to_bits
from .modem import FSKConfig, demodulate, modulate


def run_sweep(seed: int = 20261226, symbols_count: int = 20_000) -> list[tuple[float, float]]:
    rng = np.random.default_rng(seed)
    cfg = FSKConfig()
    symbols = rng.integers(0, len(cfg.tones_hz), size=symbols_count)
    tx = modulate(symbols, cfg)
    reference = symbols_to_bits(symbols, cfg.bits_per_symbol)
    rows = []
    for snr_db in (-10.0, -5.0, 0.0, 5.0, 10.0, 15.0):
        rx = add_awgn(tx, snr_db, np.random.default_rng(seed + int(snr_db * 10) + 1000))
        detected = demodulate(rx, cfg)
        rows.append((snr_db, ber(reference, symbols_to_bits(detected, cfg.bits_per_symbol))))
    return rows


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--seed", type=int, default=20261226)
    parser.add_argument("--symbols", type=int, default=20_000)
    args = parser.parse_args()
    for snr, error in run_sweep(args.seed, args.symbols):
        print(f"sample-SNR={snr:6.1f} dB  BER={error:.6g}")


if __name__ == "__main__":
    main()
