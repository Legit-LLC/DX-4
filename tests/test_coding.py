import random

import pytest

from dx4.coding import (
    LinkConfig, append_crc, bits_to_4ary_symbols, bits_to_bytes, coded_symbol_count,
    bytes_to_bits, convolutional_decode_hard, convolutional_encode,
    decode_link_frame, deinterleave, encode_link_frame, fourary_symbols_to_bits,
    interleave, verify_and_strip_crc,
)


def test_byte_bit_conversion_is_msb_first():
    assert bytes_to_bits(bytes([0xA5])) == [1, 0, 1, 0, 0, 1, 0, 1]
    assert bits_to_bytes([1, 0, 1, 0, 0, 1, 0, 1]) == bytes([0xA5])


def test_crc_known_check_value():
    assert append_crc(b"123456789") == b"123456789\\x29\\xB1"


def test_crc_rejects_corruption():
    frame = bytearray(append_crc(b"DX-4"))
    frame[1] ^= 0x40
    with pytest.raises(ValueError, match="CRC mismatch"):
        verify_and_strip_crc(bytes(frame))


def test_convolutional_code_round_trip():
    rng = random.Random(7)\n    source = [rng.randint(0, 1) for _ in range(64)]
    assert convolutional_decode_hard(convolutional_encode(source)) == source


def test_interleaver_is_invertible_with_padding():
    source = [i & 1 for i in range(37)]
    assert deinterleave(interleave(source, 8), 8, len(source)) == source


def test_four_state_mapping_is_msb_first():
    bits = [1, 0, 0, 1, 1, 1, 0, 0]
    symbols = bits_to_4ary_symbols(bits)
    assert symbols == (2, 1, 3, 0)
    assert fourary_symbols_to_bits(symbols) == bits


@pytest.mark.parametrize("size", [0, 1, 2, 17, 64, 120])
def test_complete_link_round_trip(size):
    rng = random.Random(size)
    payload = bytes(rng.randrange(256) for _ in range(size))
    config = LinkConfig(interleaver_rows=8)
    encoded = encode_link_frame(payload, config)
    decoded = decode_link_frame(encoded.symbols, encoded.input_length_bytes, config)
    assert decoded == payload


def test_link_pipeline_detects_corrupted_coded_bit():
    encoded = encode_link_frame(b"payload")
    damaged = list(encoded.symbols)
    damaged[3] ^= 1
    with pytest.raises(ValueError, match="CRC mismatch"):
        decode_link_frame(damaged, encoded.input_length_bytes)


def test_invalid_symbol_rejected():
    with pytest.raises(ValueError):
        fourary_symbols_to_bits([4])


def test_interleaver_rows_must_preserve_symbol_pairing():
    with pytest.raises(ValueError, match="even"):
        LinkConfig(interleaver_rows=3)



def test_exact_symbol_count_includes_tail_and_interleaver_padding():
    assert coded_symbol_count(64, LinkConfig(interleaver_rows=8)) == 532
    assert coded_symbol_count(65, LinkConfig(interleaver_rows=8)) == 540
