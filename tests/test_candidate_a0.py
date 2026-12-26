import numpy as np
import pytest

from dx4.candidate_a0 import (DX4A0Config, decode_frequency_observations, frequency_trajectory, modulate as dx4a0_modulate)
from dx4.comparison import schemes
from dx4.modem import modulate as fsk_modulate


def test_benchmark_suite_contains_controls_only_until_dx4_receiver_exists():
    assert set(schemes()) == {"2-FSK", "4-FSK"}


def test_dx4_a0_uses_nonuniform_states_and_finite_memory_shaping():
    cfg = DX4A0Config()
    symbols = np.array([0, 3, 0, 2, 1, 3, 1, 0])
    trajectory = frequency_trajectory(symbols, cfg)
    assert trajectory.shape == symbols.shape
    assert np.all(trajectory >= min(cfg.tone_frequencies_hz))
    assert np.all(trajectory <= max(cfg.tone_frequencies_hz))
    spacings = np.diff(cfg.tone_frequencies_hz)
    assert len(set(np.round(spacings, 8))) > 1
    changed = symbols.copy()
    changed[2] = 1
    assert not np.array_equal(trajectory, frequency_trajectory(changed, cfg))


def test_dx4_a0_waveform_is_distinct_from_uniform_four_fsk_control():
    cfg = DX4A0Config()
    symbols = np.tile(np.array([0, 3, 1, 2, 2, 0, 3, 1]), 4)
    dx4 = dx4a0_modulate(symbols, cfg)
    control = fsk_modulate(symbols, schemes()["4-FSK"][1])
    # A0 includes one terminal sample so a phase discriminator can observe
    # the complete final symbol interval; compare the common sample span.
    assert dx4[:-1].shape == control.shape
    assert not np.allclose(dx4[:-1], control)


def test_dx4_a0_audio_frequency_ceiling_and_phase_continuity():
    cfg = DX4A0Config()
    assert max(cfg.tone_frequencies_hz) < 3_125.0
    symbols = np.array([0, 3, 1, 2, 0, 2, 3, 1])
    waveform = dx4a0_modulate(symbols, cfg)
    assert np.max(np.abs(waveform)) == pytest.approx(cfg.amplitude)
    assert np.max(np.abs(np.diff(waveform))) < 0.5


def test_dx4_a0_viterbi_detector_models_frequency_pulse_memory():
    cfg = DX4A0Config()
    symbols = np.array([0, 3, 0, 2, 1, 3, 1, 0, 2, 3, 2, 1, 0, 1])
    observations = frequency_trajectory(symbols, cfg)
    decoded = decode_frequency_observations(observations, cfg)
    assert np.array_equal(decoded, symbols)


def test_dx4_a0_viterbi_detector_recovers_low_noise_frequency_observations():
    cfg = DX4A0Config()
    symbols = np.random.default_rng(9).integers(0, 4, size=300)
    clean = frequency_trajectory(symbols, cfg)
    noisy = clean + np.random.default_rng(10).normal(0.0, 8.0, size=clean.size)
    decoded = decode_frequency_observations(noisy, cfg, noise_variance_hz2=64.0)
    assert np.array_equal(decoded, symbols)
