import numpy as np
import pytest

from dx4.burst_a0 import decode_burst, encode_burst
from dx4.candidate_a0 import DX4A0Config
from dx4.coding import LinkConfig


@pytest.mark.parametrize("payload", [b"", b"DX-4", bytes(range(32))])
def test_complete_a0_burst_round_trip(payload):
    waveform = DX4A0Config()
    link = LinkConfig(interleaver_rows=8)
    burst = encode_burst(payload, waveform, link)
    expected_symbols = burst.preamble_symbols.size + burst.payload_symbol_count
    assert burst.samples.size == expected_symbols * waveform.samples_per_symbol
    assert burst.samples.size / waveform.sample_rate <= 1.0
    decoded = decode_burst(
        burst.samples,
        len(payload),
        waveform,
        link,
        max_start_samples=0,
        frequency_offsets_hz=(0,),
        noise_variance_hz2=25.0,
    )
    assert decoded.payload == payload
    assert decoded.start_sample == 0
    assert decoded.frequency_offset_hz == 0.0


def test_complete_a0_burst_recovers_with_leading_silence_and_carrier_offset():
    waveform = DX4A0Config()
    link = LinkConfig()
    payload = b"DX4 integration"
    burst = encode_burst(payload, waveform, link)
    # Use the receiver's analytic-signal helper to apply a clean complex offset.
    from dx4.receiver_a0 import _analytic_signal
    analytic = _analytic_signal(burst.samples, waveform.sample_rate)
    t = np.arange(burst.samples.size) / waveform.sample_rate
    shifted = np.real(analytic * np.exp(2j * np.pi * 24.0 * t))
    samples = np.concatenate((np.zeros(9), shifted))
    decoded = decode_burst(
        samples,
        len(payload),
        waveform,
        link,
        max_start_samples=12,
        frequency_offsets_hz=(16, 20, 24, 28, 32),
        noise_variance_hz2=25.0,
    )
    assert decoded.payload == payload
    assert decoded.start_sample == 9
    assert decoded.frequency_offset_hz == 24.0


def test_decode_burst_rejects_too_short_input():
    with pytest.raises(ValueError):
        decode_burst(np.zeros(100), 4)



def test_burst_encoder_enforces_one_second_with_real_fec_overhead():
    # 64 bytes represents a 14-byte packet envelope plus 50 application bytes.
    accepted = encode_burst(bytes(64))
    assert accepted.samples.size / DX4A0Config().sample_rate <= 1.0
    with pytest.raises(ValueError, match="limit is 600 symbols"):
        encode_burst(bytes(65))
