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
