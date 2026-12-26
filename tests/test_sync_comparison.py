import numpy as np
import pytest

from dx4.comparison import add_awgn_ebn0, run_ideal_comparison, schemes
from dx4.modem import modulate
from dx4.synchronization import acquire_and_demodulate


def test_comparison_schemes_have_equal_information_rate():
    choices = schemes()
    assert set(choices) == {"2-FSK", "4-FSK", "DX-4 CP4FSK"}
    for _, (scheme, cfg) in choices.items():
        assert cfg.symbol_rate * scheme.bits_per_symbol == pytest.approx(1200.0)


def test_ebn0_noise_power_uses_bit_rate_and_sample_rate():
    x = np.ones(48000) * 0.5
    # With a fixed RNG, variance should be close to sigma² = P*Fs/(2*Rb*gamma).
    gamma = 10 ** (6 / 10)
    expected = 0.25 * 48000 / (2 * 1200 * gamma)
    y = add_awgn_ebn0(x, 6.0, 1200.0, 48000.0, np.random.default_rng(5))
    measured = np.var(y - x)
    assert measured == pytest.approx(expected, rel=0.04)


def test_ideal_comparison_returns_both_baselines():
    rows = run_ideal_comparison((4.0,), bit_count=2400, seed=3)
    assert {r["scheme"] for r in rows} == {"2-FSK", "4-FSK", "DX-4 CP4FSK"}
    assert all(0 <= r["ber"] <= 1 for r in rows)
    assert all(r["ber"] < r["ber_upper_95"] <= 1 for r in rows)
    assert all(r["symbol_rate"] * 2 == 1200 for r in rows if r["scheme"] != "2-FSK")
    assert all(r["tone_span_hz"] > 0 for r in rows)
    ber_by_scheme = {r["scheme"]: r["ber"] for r in rows}
    assert ber_by_scheme["4-FSK"] == ber_by_scheme["DX-4 CP4FSK"]


def test_preamble_acquisition_finds_frame_start_and_payload():
    _, cfg = schemes()["2-FSK"]
    preamble = np.tile(np.array([0, 1]), 8)
    payload = np.array([1, 0, 1, 1, 0, 0, 1, 0])
    tx = modulate(np.concatenate((preamble, payload)), cfg)
    waveform = np.concatenate((np.zeros(3), tx))
    result = acquire_and_demodulate(
        waveform, cfg, preamble, len(payload), max_start_samples=5,
        frequency_offsets_hz=(0.0,), clock_errors_ppm=(0.0,),
    )
    assert result.start_sample == 3
    assert np.array_equal(result.symbols, payload)



def test_joint_acquisition_handles_audio_offset_and_clock_error():
    from dx4.synchronization import _analytic_signal

    _, cfg = schemes()["2-FSK"]
    preamble = np.random.default_rng(123).integers(0, 2, size=256, dtype=np.int64)
    payload = np.array([1, 0, 1, 1, 0, 0, 1, 0])
    tx = modulate(np.concatenate((preamble, payload)), cfg)
    ppm = 1000.0
    positions = np.arange(len(tx)) * (1.0 + ppm * 1e-6)
    clocked = np.interp(positions, np.arange(len(tx)), tx, left=0.0, right=0.0)
    t = np.arange(len(clocked)) / cfg.sample_rate
    shifted = np.real(_analytic_signal(clocked) * np.exp(2j * np.pi * 25.0 * t))
    waveform = np.concatenate((np.zeros(3), shifted))

    result = acquire_and_demodulate(
        waveform, cfg, preamble, len(payload), max_start_samples=5,
        frequency_offsets_hz=(0.0, 25.0, 50.0),
        clock_errors_ppm=(0.0, 1000.0, 2000.0),
    )
    assert result.start_sample == pytest.approx(3.0, abs=1.0)
    assert result.frequency_offset_hz == 25.0
    assert result.clock_error_ppm == 1000.0
    assert np.array_equal(result.symbols, payload)



def test_fractional_sample_start_is_recovered():
    _, cfg = schemes()["2-FSK"]
    preamble = np.random.default_rng(456).integers(0, 2, size=32, dtype=np.int64)
    payload = np.array([1, 0, 1, 1, 0, 0, 1, 0])
    tx = modulate(np.concatenate((preamble, payload)), cfg)
    start = 3.5
    positions = np.arange(len(tx) + 8, dtype=float) - start
    waveform = np.interp(positions, np.arange(len(tx)), tx, left=0.0, right=0.0)
    result = acquire_and_demodulate(
        waveform, cfg, preamble, len(payload), max_start_samples=6,
        frequency_offsets_hz=(0.0,), clock_errors_ppm=(0.0,),
        timing_step_samples=0.25,
    )
    assert result.start_sample == pytest.approx(start, abs=0.5)
    assert np.array_equal(result.symbols, payload)
