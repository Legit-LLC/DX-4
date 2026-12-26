import math
import pytest

from dx4.packet_budget import PacketBudgetConfig, calculate_packet_budget


def test_default_uncoded_budget_accounts_for_preamble_and_packet_envelope():
    result = calculate_packet_budget()
    assert result.maximum_payload_bytes == 120
    assert result.fixed_frame_bits == (2 + 10 + 2) * 8
    assert result.total_symbols <= 600
    assert result.burst_duration_seconds <= 1.0


@pytest.mark.parametrize(("rate", "expected_bytes"), [(1.0, 120), (0.75, 86), (0.5, 53)])
def test_fec_rate_reduces_payload_capacity(rate, expected_bytes):
    result = calculate_packet_budget(fec_rate=rate)
    assert result.maximum_payload_bytes == expected_bytes
    assert result.encoded_frame_bits <= 1072
    assert result.total_symbols <= 600


def test_one_byte_more_would_exceed_the_burst_budget():
    cfg = PacketBudgetConfig()
    result = calculate_packet_budget(cfg, 0.5)
    next_info_bits = result.fixed_frame_bits + (result.maximum_payload_bytes + 1) * 8
    next_coded_bits = math.ceil(next_info_bits / 0.5 - 1e-12)
    next_symbols = cfg.preamble_symbols + math.ceil(next_coded_bits / cfg.bits_per_symbol)
    assert next_symbols > cfg.maximum_symbols


def test_custom_preamble_directly_reduces_payload():
    short = calculate_packet_budget(PacketBudgetConfig(preamble_symbols=32))
    long = calculate_packet_budget(PacketBudgetConfig(preamble_symbols=96))
    assert short.maximum_payload_bytes > long.maximum_payload_bytes


def test_invalid_fec_rate_rejected():
    with pytest.raises(ValueError):
        calculate_packet_budget(fec_rate=0.0)


def test_transmit_fraction_is_burst_duration_over_minimum_interval():
    cfg = PacketBudgetConfig()
    assert cfg.maximum_average_transmit_fraction == pytest.approx(1 / 30)


def test_fixed_overhead_that_cannot_fit_is_rejected():
    cfg = PacketBudgetConfig(preamble_symbols=600)
    with pytest.raises(ValueError, match="do not fit"):
        calculate_packet_budget(cfg)
