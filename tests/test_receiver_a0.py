import numpy as np
import pytest
from dx4.candidate_a0 import DX4A0Config, frequency_trajectory, modulate
from dx4.receiver_a0 import receive, discriminator_observations, _analytic_signal

def test_passband_receiver_recovers_payload_with_offset_and_leading_samples():
    cfg = DX4A0Config()
    rng = np.random.default_rng(20261226)
    preamble = rng.integers(0, 4, size=64, dtype=np.int64)
    payload = rng.integers(0, 4, size=96, dtype=np.int64)
    tx = modulate(np.concatenate((preamble, payload)), cfg)
    analytic = _analytic_signal(tx)
    t = np.arange(tx.size) / cfg.sample_rate
    shifted = np.real(analytic * np.exp(2j * np.pi * 32.0 * t))
    waveform = np.concatenate((np.zeros(11), shifted))
    result = receive(waveform, preamble, len(payload), cfg, max_start_samples=16,
                     frequency_offsets_hz=tuple(range(16, 49, 4)),
                     noise_variance_hz2=25.0)
    assert result.start_sample == pytest.approx(11, abs=1)
    assert result.frequency_offset_hz == 32.0
    assert np.array_equal(result.payload_symbols, payload)

def test_discriminator_tracks_designed_frequency_trajectory():
    cfg = DX4A0Config()
    symbols = np.array([0, 1, 3, 2, 0, 3, 1, 2], dtype=np.int64)
    observed = discriminator_observations(modulate(symbols, cfg), cfg, 0, len(symbols))
    expected = frequency_trajectory(symbols, cfg)
    assert np.mean(np.abs(observed - expected)) < 3.0

def test_receiver_rejects_too_short_burst():
    with pytest.raises(ValueError):
        receive(np.zeros(100), np.zeros(8, dtype=np.int64), 10, DX4A0Config())


def test_receiver_rejects_nonfinite_samples():
    preamble = np.zeros(8, dtype=np.int64)
    samples = np.zeros(8 * DX4A0Config().samples_per_symbol)
    samples[10] = np.nan
    with pytest.raises(ValueError, match="finite"):
        receive(samples, preamble, 0)


def test_receiver_rejects_invalid_preamble_symbol():
    preamble = np.zeros(8, dtype=np.int64)
    preamble[-1] = 4
    samples = np.zeros(8 * DX4A0Config().samples_per_symbol)
    with pytest.raises(ValueError, match="preamble symbols"):
        receive(samples, preamble, 0)


@pytest.mark.parametrize("offsets", [(float("nan"),), (float("inf"),)])
def test_receiver_rejects_nonfinite_frequency_offset(offsets):
    preamble = np.zeros(8, dtype=np.int64)
    samples = modulate(preamble)
    with pytest.raises(ValueError, match="frequency offsets"):
        receive(samples, preamble, 0, frequency_offsets_hz=offsets)


@pytest.mark.parametrize("variance", [0.0, -1.0, float("nan"), float("inf")])
def test_receiver_rejects_invalid_metric_noise_variance(variance):
    preamble = np.zeros(8, dtype=np.int64)
    samples = modulate(preamble)
    with pytest.raises(ValueError, match="noise_variance_hz2"):
        receive(samples, preamble, 0, noise_variance_hz2=variance)
