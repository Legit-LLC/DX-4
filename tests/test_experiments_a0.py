import pytest

from dx4.experiments_a0 import run_a0_snr_sweep


def test_high_snr_sweep_is_repeatable_and_decodes_clean_payload():
    kwargs = dict(
        payload=b"DX4",
        snr_values_db=(60.0,),
        trials_per_point=2,
        seed=1234,
    )
    first = run_a0_snr_sweep(**kwargs)
    second = run_a0_snr_sweep(**kwargs)
    assert first == second
    assert first[0].packet_errors == 0
    assert first[0].failure_rate == 0.0


def test_sweep_rejects_invalid_trial_count():
    with pytest.raises(ValueError, match="trials_per_point"):
        run_a0_snr_sweep(b"x", (20.0,), trials_per_point=0)


def test_sweep_reports_packet_error_rate():
    point = run_a0_snr_sweep(
        b"DX4", (60.0,), trials_per_point=3, seed=9
    )[0]
    assert point.packet_error_rate == point.packet_errors / 3
    assert 0.0 <= point.failure_rate <= point.packet_error_rate <= 1.0

def test_wilson_intervals_are_bounded_and_nonzero_with_zero_observed_errors():
    point = run_a0_snr_sweep(
        b"DX4", (60.0,), trials_per_point=3, seed=17
    )[0]
    lower, upper = point.packet_error_rate_wilson_95
    assert lower == 0.0
    assert 0.0 < upper < 1.0
    assert lower <= point.packet_error_rate <= upper

    failure_lower, failure_upper = point.failure_rate_wilson_95
    assert failure_lower == 0.0
    assert 0.0 < failure_upper < 1.0


def test_wilson_interval_handles_no_trials_and_rejects_invalid_counts():
    from dx4.experiments_a0 import SweepPoint

    assert SweepPoint(0.0, 0, 0, 0).packet_error_rate_wilson_95 == (0.0, 1.0)
    with pytest.raises(ValueError, match="between zero and trials"):
        SweepPoint(0.0, 2, 3, 0).packet_error_rate_wilson_95

def test_sweep_rejects_invalid_sample_clock_error():
    with pytest.raises(ValueError, match="clock_error_ppm"):
        run_a0_snr_sweep(b"DX4", (20.0,), clock_error_ppm=-1_000_000.0)



def test_high_snr_sweep_decodes_with_combined_carrier_clock_and_start_offsets():
    point = run_a0_snr_sweep(
        b"DX4",
        (60.0,),
        trials_per_point=1,
        seed=20261226,
        carrier_offset_hz=32.0,
        clock_error_ppm=50.0,
        leading_silence_samples=11,
    )[0]
    assert point.packet_errors == 0
    assert point.acquisition_or_decode_failures == 0
