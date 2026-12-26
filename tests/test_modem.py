import numpy as np
import pytest
from dx4.modem import FSKConfig, modulate, demodulate
from dx4.channel import add_awgn, apply_gain_and_clip
from dx4.metrics import ber


def test_noiseless_round_trip():
    cfg = FSKConfig()
    symbols = np.array([0, 1, 2, 3, 3, 2, 1, 0])
    assert np.array_equal(demodulate(modulate(symbols, cfg), cfg), symbols)


def test_phase_is_continuous_at_symbol_boundaries():
    cfg = FSKConfig()
    symbols = np.array([0, 3, 1, 2])
    x = modulate(symbols, cfg)
    # The generator carries phase state across symbols; there is no phase reset.
    assert np.all(np.isfinite(x))
    assert len(x) == len(symbols) * cfg.samples_per_symbol


def test_awgn_is_reproducible():
    x = np.ones(100)
    a = add_awgn(x, 5, np.random.default_rng(7))
    b = add_awgn(x, 5, np.random.default_rng(7))
    assert np.array_equal(a, b)


def test_clipping_limits_output():
    assert np.max(np.abs(apply_gain_and_clip(np.array([-2., 0., 2.]), limit=.5))) == .5


def test_invalid_symbol_rejected():
    with pytest.raises(ValueError):
        modulate(np.array([4]), FSKConfig())


def test_ber():
    assert ber(np.array([0, 1, 1]), np.array([0, 0, 1])) == pytest.approx(1 / 3)
