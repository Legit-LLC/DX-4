import numpy as np
import pytest

from dx4.burst_a0 import encode_self_describing_burst
from dx4.candidate_a0 import DX4A0Config
from dx4.streaming_a0 import StreamingA0BurstDecoder


def test_chunked_ingress_decodes_independently_of_chunk_boundaries():
    payload = b"DX-4 stream ingress"
    burst = encode_self_describing_burst(payload)
    stream = StreamingA0BurstDecoder(
        max_start_samples=0,
        frequency_offsets_hz=(0,),
        noise_variance_hz2=25.0,
    )
    cuts = (0, 1, 79, 801, 4097, len(burst.samples) - 3, len(burst.samples))
    for left, right in zip(cuts, cuts[1:]):
        assert stream.feed(burst.samples[left:right]) == right
    assert stream.samples_received == burst.samples.size
    assert stream.remaining_samples == 48_000 - burst.samples.size
    result = stream.finish()
    assert result.payload == payload
    assert stream.is_finished


def test_stream_ingress_accepts_exactly_one_second_and_rejects_overrun():
    stream = StreamingA0BurstDecoder()
    assert stream.feed(np.zeros(47_999)) == 47_999
    assert stream.feed(np.zeros(1)) == 48_000
    assert stream.remaining_samples == 0
    with pytest.raises(ValueError, match="48000 sample limit"):
        stream.feed(np.zeros(1))
    assert stream.samples_received == 48_000


def test_stream_ingress_rejects_invalid_chunks_without_mutating_state():
    stream = StreamingA0BurstDecoder()
    with pytest.raises(ValueError, match="one-dimensional"):
        stream.feed(np.zeros((2, 2)))
    bad = np.zeros(10)
    bad[4] = np.nan
    with pytest.raises(ValueError, match="finite"):
        stream.feed(bad)
    assert stream.samples_received == 0
    assert stream.feed(np.zeros(3)) == 3


def test_stream_ingress_rejects_feed_or_second_finish_after_close():
    stream = StreamingA0BurstDecoder()
    stream.feed(np.zeros(1))
    with pytest.raises(ValueError, match="too short"):
        stream.finish()
    assert stream.is_finished
    with pytest.raises(RuntimeError, match="already finished"):
        stream.feed(np.zeros(1))
    with pytest.raises(RuntimeError, match="already finished"):
        stream.finish()


@pytest.mark.parametrize("seconds", [0.0, -1.0, float("nan"), float("inf")])
def test_stream_ingress_rejects_invalid_burst_duration(seconds):
    with pytest.raises(ValueError, match="max_burst_seconds"):
        StreamingA0BurstDecoder(max_burst_seconds=seconds)
