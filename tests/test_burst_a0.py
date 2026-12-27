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



def test_self_describing_burst_round_trip_without_out_of_band_length():
    from dx4.burst_a0 import (
        decode_self_describing_burst,
        encode_self_describing_burst,
    )

    waveform = DX4A0Config()
    link = LinkConfig()
    payload = b"length is carried in the protected header"
    burst = encode_self_describing_burst(payload, waveform, link)
    expected_symbols = (
        burst.preamble_symbols.size
        + burst.header_symbol_count
        + burst.payload_symbol_count
    )
    assert burst.samples.size == expected_symbols * waveform.samples_per_symbol
    decoded = decode_self_describing_burst(
        burst.samples,
        waveform,
        link,
        max_start_samples=0,
        frequency_offsets_hz=(0,),
        noise_variance_hz2=25.0,
    )
    assert decoded.payload == payload
    assert decoded.input_length_bytes == len(payload)
    assert decoded.start_sample == 0


def test_self_describing_burst_recovers_with_leading_silence_and_carrier_offset():
    from dx4.burst_a0 import (
        decode_self_describing_burst,
        encode_self_describing_burst,
    )
    from dx4.receiver_a0 import _analytic_signal

    waveform = DX4A0Config()
    payload = b"DX-4 protected length"
    burst = encode_self_describing_burst(payload, waveform)
    analytic = _analytic_signal(burst.samples, waveform.sample_rate)
    t = np.arange(burst.samples.size) / waveform.sample_rate
    shifted = np.real(analytic * np.exp(2j * np.pi * 24.0 * t))
    samples = np.concatenate((np.zeros(9), shifted))
    decoded = decode_self_describing_burst(
        samples,
        waveform,
        max_start_samples=12,
        frequency_offsets_hz=(16, 20, 24, 28, 32),
        noise_variance_hz2=25.0,
    )
    assert decoded.payload == payload
    assert decoded.start_sample == 9
    assert decoded.frequency_offset_hz == 24.0


def test_self_describing_burst_accounts_for_header_in_one_second_limit():
    from dx4.burst_a0 import encode_self_describing_burst

    accepted = encode_self_describing_burst(bytes(60))
    total_symbols = (
        accepted.preamble_symbols.size
        + accepted.header_symbol_count
        + accepted.payload_symbol_count
    )
    assert total_symbols == 600
    assert accepted.samples.size / DX4A0Config().sample_rate == 1.0
    with pytest.raises(ValueError, match="limit is 600 symbols"):
        encode_self_describing_burst(bytes(61))


def test_self_describing_decoder_rejects_truncated_declared_payload():
    from dx4.burst_a0 import (
        decode_self_describing_burst,
        encode_self_describing_burst,
    )

    burst = encode_self_describing_burst(b"truncation check")
    truncated = burst.samples[:-DX4A0Config().samples_per_symbol]
    with pytest.raises(ValueError, match="too short"):
        decode_self_describing_burst(
            truncated,
            max_start_samples=0,
            frequency_offsets_hz=(0,),
            noise_variance_hz2=25.0,
        )



def test_self_describing_burst_survives_combined_channel_impairments():
    from dx4.burst_a0 import (
        decode_self_describing_burst,
        encode_self_describing_burst,
    )
    from dx4.channel import (
        add_awgn,
        apply_frequency_offset,
        apply_gain_and_clip,
        apply_sample_clock_offset,
    )

    waveform = DX4A0Config()
    payload = b"combined impairment protected length"
    burst = encode_self_describing_burst(payload, waveform)
    impaired = apply_frequency_offset(burst.samples, 32.0, waveform.sample_rate)
    impaired = apply_sample_clock_offset(impaired, 50.0)
    impaired = apply_gain_and_clip(impaired, gain=1.4, limit=0.9)
    impaired = np.concatenate((np.zeros(11), impaired))
    noisy = add_awgn(impaired, 60.0, np.random.default_rng(20261227))
    decoded = decode_self_describing_burst(
        noisy,
        waveform,
        max_start_samples=24,
        frequency_offsets_hz=tuple(range(16, 49, 4)),
        noise_variance_hz2=100.0,
    )
    assert decoded.payload == payload
    assert decoded.input_length_bytes == len(payload)
    assert decoded.frequency_offset_hz == 32.0


def test_self_describing_burst_rejects_corrupted_protected_length_header():
    from dx4.burst_a0 import decode_self_describing_burst, known_preamble
    from dx4.candidate_a0 import modulate
    from dx4.coding import encode_link_frame

    waveform = DX4A0Config()
    payload = b"header integrity"
    header = encode_link_frame(len(payload).to_bytes(2, "big"))
    body = encode_link_frame(payload)
    damaged_header = tuple(symbol ^ 0b11 for symbol in header.symbols)
    symbols = np.concatenate((
        known_preamble(),
        np.asarray(damaged_header, dtype=np.int64),
        np.asarray(body.symbols, dtype=np.int64),
    ))
    samples = modulate(symbols, waveform)[:-1]
    with pytest.raises(ValueError, match="CRC mismatch"):
        decode_self_describing_burst(
            samples,
            waveform,
            max_start_samples=0,
            frequency_offsets_hz=(0,),
            noise_variance_hz2=25.0,
        )
