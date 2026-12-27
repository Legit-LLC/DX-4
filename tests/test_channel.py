import numpy as np
import pytest

from dx4.channel import apply_sample_clock_offset


def test_positive_receiver_clock_error_increases_sample_count():
    samples = np.sin(2.0 * np.pi * 0.03 * np.arange(100_000))
    faster = apply_sample_clock_offset(samples, 100.0)
    slower = apply_sample_clock_offset(samples, -100.0)
    assert len(faster) > len(samples)
    assert len(slower) < len(samples)
    assert np.isfinite(faster).all()
    assert np.isfinite(slower).all()


def test_zero_clock_error_is_an_exact_copy():
    samples = np.array([0.0, 1.0, -1.0])
    result = apply_sample_clock_offset(samples, 0.0)
    np.testing.assert_array_equal(result, samples)
    assert result is not samples


@pytest.mark.parametrize("ppm", [float("nan"), float("inf"), -1_000_000.0])
def test_rejects_invalid_clock_error(ppm):
    with pytest.raises(ValueError, match="clock_error_ppm"):
        apply_sample_clock_offset(np.arange(10.0), ppm)


def test_rejects_non_vector_input():
    with pytest.raises(ValueError, match="one-dimensional"):
        apply_sample_clock_offset(np.zeros((2, 2)), 10.0)
