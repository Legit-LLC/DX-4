"""Fair equal-information-rate Eb/N0 experiments for binary and quaternary FSK."""
from __future__ import annotations

from dataclasses import dataclass
import numpy as np

from .metrics import ber, symbols_to_bits
from .modem import FSKConfig, modulate
from .synchronization import acquire_and_demodulate, _analytic_signal


@dataclass(frozen=True)
class Scheme:
    name: str
    tones_hz: tuple[float, ...]
    bits_per_symbol: int


def schemes(bit_rate: float = 1200.0, sample_rate: float = 48000.0) -> dict[str, tuple[Scheme, FSKConfig]]:
    """Return 2-FSK and orthogonal uniform 4-FSK at the same bit rate.

    Both use the same nominal occupied audio span convention only as a
    reported outcome; bandwidth is not artificially forced equal. Tone
    separation is 1/Tsym, and all schemes carry 1200 information bits/s.
    """
    result = {}
    for name, m in (("2-FSK", 2), ("4-FSK", 4)):
        bps = int(np.log2(m))
        symbol_rate = bit_rate / bps
        sps = sample_rate / symbol_rate
        if not np.isclose(sps, round(sps)):
            raise ValueError("sample_rate / symbol_rate must be integral")
        spacing = symbol_rate
        tones = tuple(900.0 + i * spacing for i in range(m))
        cfg = FSKConfig(sample_rate=sample_rate, symbol_rate=symbol_rate,
                        tones_hz=tones)
        result[name] = (Scheme(name, tones, bps), cfg)
    # The current DX-4 CP4FSK prototype uses this same uniform four-tone
    # alphabet. Keep it as a separately named row to make the present lack
    # of a distinct waveform advantage explicit rather than imply one.
    base_cfg = result["4-FSK"][1]
    result["DX-4 CP4FSK"] = (
        Scheme("DX-4 CP4FSK", base_cfg.tones_hz, 2), base_cfg
    )
    return result


def add_awgn_ebn0(samples: np.ndarray, ebn0_db: float, bit_rate: float,
                  sample_rate: float, rng: np.random.Generator) -> np.ndarray:
    """Add real AWGN using sigma² = N0*Fs/2 and Eb = Psignal/Rb.

    This is passband real-sample noise. It assumes a constant-envelope
    sinusoidal signal and uses measured mean-square signal power.
    """
    x = np.asarray(samples, dtype=float)
    if x.size == 0:
        return x.copy()
    gamma = 10.0 ** (ebn0_db / 10.0)
    signal_power = float(np.mean(x * x))
    noise_variance = signal_power * sample_rate / (2.0 * bit_rate * gamma)
    return x + rng.normal(0.0, np.sqrt(noise_variance), size=x.shape)


def run_ideal_comparison(
    ebn0_points: tuple[float, ...] = (0., 2., 4., 6., 8., 10.),
    *,
    bit_count: int = 120000,
    seed: int = 20261226,
) -> list[dict[str, float | str | int]]:
    """Common-random-bit ideal timing comparison; no sync overhead included."""
    if bit_count <= 0 or bit_count % 2:
        raise ValueError("bit_count must be a positive even number")
    rng_bits = np.random.default_rng(seed)
    bits = rng_bits.integers(0, 2, size=bit_count, dtype=np.uint8)
    rows: list[dict[str, float | str | int]] = []
    for name, (scheme, cfg) in schemes().items():
        usable = (bit_count // scheme.bits_per_symbol) * scheme.bits_per_symbol
        source_bits = bits[:usable]
        weights = 1 << np.arange(scheme.bits_per_symbol - 1, -1, -1)
        symbols = (source_bits.reshape(-1, scheme.bits_per_symbol) @ weights).astype(np.int64)
        tx = modulate(symbols, cfg)
        for ebn0 in ebn0_points:
            rx = add_awgn_ebn0(tx, ebn0, 1200.0, cfg.sample_rate,
                               np.random.default_rng(seed + int(ebn0 * 100) + scheme.bits_per_symbol))
            # Use the analytic passband representation so negative-frequency
            # image leakage does not bias short-symbol real-tone correlations.
            rx = _analytic_signal(rx)
            # Symbol-synchronous noncoherent correlator, deliberately isolated
            # from synchronization loss so the theoretical baseline is visible.
            sps = cfg.samples_per_symbol
            n = np.arange(sps)
            refs = np.exp(-2j * np.pi * np.asarray(cfg.tones_hz)[:, None]
                          * n[None, :] / cfg.sample_rate)
            blocks = rx.reshape(-1, sps)
            detected = np.empty(len(symbols), dtype=np.int64)
            for i, block in enumerate(blocks):
                detected[i] = int(np.argmax(np.abs(refs @ block) ** 2))
            detected_bits = symbols_to_bits(detected, scheme.bits_per_symbol)
            error_count = int(np.count_nonzero(source_bits != detected_bits))
            estimate = error_count / usable
            # Two-sided 95% Wilson interval upper endpoint, avoiding a
            # misleading zero-width interval when no errors are observed.
            z = 1.959963984540054
            denom = 1.0 + z * z / usable
            center = (estimate + z * z / (2.0 * usable)) / denom
            half = z * np.sqrt(
                estimate * (1.0 - estimate) / usable +
                z * z / (4.0 * usable * usable)
            ) / denom
            rows.append({"scheme": name, "ebn0_db": float(ebn0),
                         "ber": estimate, "ber_upper_95": center + half,
                         "errors": error_count, "bits": usable, "bit_rate": 1200,
                         "symbol_rate": cfg.symbol_rate,
                         "tone_span_hz": max(cfg.tones_hz) - min(cfg.tones_hz)})
    return rows


def run_synchronized_trial(
    scheme_name: str,
    ebn0_db: float,
    *,
    payload_bits: int = 12000,
    seed: int = 20261226,
    timing_offset_samples: int = 3,
    frequency_offset_hz: float = 25.0,
    clock_error_ppm: float = 100.0,
) -> dict[str, float | str | int]:
    """One acquisition-inclusive burst trial with common framing overhead."""
    choices = schemes()
    if scheme_name not in choices:
        raise ValueError("unknown FSK scheme")
    scheme, cfg = choices[scheme_name]
    rng = np.random.default_rng(seed)
    nbits = payload_bits - payload_bits % scheme.bits_per_symbol
    bits = rng.integers(0, 2, size=nbits, dtype=np.uint8)
    weights = 1 << np.arange(scheme.bits_per_symbol - 1, -1, -1)
    payload = (bits.reshape(-1, scheme.bits_per_symbol) @ weights).astype(np.int64)
    # Equal 64-bit known preamble for every modulation order. This makes
    # acquisition overhead equal in seconds at the common information rate.
    preamble_bits = np.random.default_rng(0).integers(0, 2, size=1024, dtype=np.uint8)
    preamble = (preamble_bits.reshape(-1, scheme.bits_per_symbol) @ weights).astype(np.int64)
    tx_symbols = np.concatenate((preamble, payload))
    tx = modulate(tx_symbols, cfg)
    # Apply controlled sample-clock drift by interpolation, then frequency offset.
    sps = cfg.samples_per_symbol
    positions = np.arange(int(len(tx) / (1 + clock_error_ppm * 1e-6))) * (
        1 + clock_error_ppm * 1e-6)
    distorted = np.interp(positions, np.arange(len(tx)), tx)
    t = np.arange(len(distorted)) / cfg.sample_rate
    # For real passband audio, model offset by translating each tone through
    # an analytic-signal phase rotation implemented by a quadrature FIR-free
    # FFT Hilbert transform.
    spectrum = np.fft.fft(distorted)
    h = np.zeros(len(spectrum))
    if len(spectrum) % 2 == 0:
        h[0] = h[len(spectrum)//2] = 1
        h[1:len(spectrum)//2] = 2
    else:
        h[0] = 1
        h[1:(len(spectrum)+1)//2] = 2
    analytic = np.fft.ifft(spectrum * h)
    distorted = np.real(analytic * np.exp(2j * np.pi * frequency_offset_hz * t))
    rng_noise = np.random.default_rng(seed + 999)
    distorted = add_awgn_ebn0(distorted, ebn0_db, 1200.0, cfg.sample_rate, rng_noise)
    # prepend silence to exercise frame-start search
    waveform = np.concatenate((np.zeros(timing_offset_samples), distorted))
    result = acquire_and_demodulate(
        waveform, cfg, preamble, len(payload),
        max_start_samples=timing_offset_samples + sps,
        frequency_offsets_hz=tuple(np.arange(-60., 61., 5.)),
        clock_errors_ppm=tuple(np.arange(-200., 201., 50.)),
    )
    detected_bits = symbols_to_bits(result.symbols, scheme.bits_per_symbol)
    errors = int(np.count_nonzero(bits != detected_bits))
    return {"scheme": scheme_name, "ebn0_db": ebn0_db, "ber": errors / nbits,
            "errors": errors, "bits": nbits, "start_sample": result.start_sample,
            "frequency_offset_hz": result.frequency_offset_hz,
            "clock_error_ppm": result.clock_error_ppm}


def main() -> None:
    """Print a compact, reproducible ideal-synchronization BER table."""
    for row in run_ideal_comparison():
        print(
            f"{row['scheme']:14s} Eb/N0={row['ebn0_db']:5.1f} dB "
            f"BER={row['ber']:.6g} upper95={row['ber_upper_95']:.6g} "
            f"Rs={row['symbol_rate']:.0f}/s span={row['tone_span_hz']:.0f}Hz "
            f"({row['errors']}/{row['bits']})"
        )


if __name__ == "__main__":
    main()
