import numpy as np
import pytest

from dx4.streaming_discriminator import StreamingFrequencyDiscriminator


def _tone(frequency_hz: float, count: int, sample_rate: float, start: int = 0):
    n = np.arange(start, start + count)
    return np.cos(2.0 * np.pi * frequency_hz * n / sample_rate)


def test_streaming_discriminator_is_invariant_to_chunk_boundaries():
    sample_rate = 48_000.0
    samples = _tone(1900.0, 8192, sample_rate)
    whole = StreamingFrequencyDiscriminator(sample_rate, half_length=64)
    expected = whole.feed(samples)

    chunked = StreamingFrequencyDiscriminator(sample_rate, half_length=64)
    frequencies = []
    indices = []
    cuts = [0, 1, 17, 64, 65, 511, 2048, 4097, 7001, len(samples)]
    for left, right in zip(cuts, cuts[1:]):
        part = chunked.feed(samples[left:right])
        frequencies.append(part.frequency_hz)
        indices.append(part.sample_indices)
    actual_frequencies = np.concatenate(frequencies)
    actual_indices = np.concatenate(indices)
    assert np.array_equal(actual_indices, expected.sample_indices)
    assert np.allclose(actual_frequencies, expected.frequency_hz, atol=1e-10)
    assert actual_indices[0] == 1
    assert actual_indices[-1] == samples.size - 64 - 1
    assert chunked.input_samples == samples.size
    assert chunked.warmup_remaining == 0


@pytest.mark.parametrize("frequency_hz", [1120.0, 1640.0, 2120.0, 2680.0])
def test_streaming_discriminator_covers_all_four_dx4_audio_states(frequency_hz):
    samples = _tone(frequency_hz, 12_000, 48_000.0)
    result = StreamingFrequencyDiscriminator().feed(samples)
    assert abs(float(np.median(result.frequency_hz[500:])) - frequency_hz) < 1.0


def test_streaming_discriminator_estimates_positive_audio_carrier():
    sample_rate = 48_000.0
    samples = _tone(1900.0, 12_000, sample_rate)
    discriminator = StreamingFrequencyDiscriminator(sample_rate, half_length=64)
    result = discriminator.feed(samples)
    steady = result.frequency_hz[500:]
    assert abs(float(np.median(steady)) - 1900.0) < 1.0


def test_streaming_discriminator_retains_phase_across_chunk_boundary():
    sample_rate = 48_000.0
    samples = _tone(2137.0, 4096, sample_rate)
    discriminator = StreamingFrequencyDiscriminator(sample_rate, half_length=48)
    first = discriminator.feed(samples[:777])
    second = discriminator.feed(samples[777:])
    combined = np.concatenate((first.frequency_hz, second.frequency_hz))
    combined_indices = np.concatenate((first.sample_indices, second.sample_indices))
    assert combined.size == samples.size - 48 - 1
    assert combined_indices[0] == 1
    assert combined_indices[-1] == samples.size - 48 - 1
    assert abs(float(np.median(combined[200:])) - 2137.0) < 1.0


def test_streaming_discriminator_rejects_bad_input_and_closed_stream():
    discriminator = StreamingFrequencyDiscriminator()
    with pytest.raises(ValueError, match="one-dimensional"):
        discriminator.feed(np.zeros((2, 2)))
    invalid = np.zeros(16)
    invalid[3] = np.inf
    with pytest.raises(ValueError, match="finite"):
        discriminator.feed(invalid)
    assert discriminator.input_samples == 0
    discriminator.feed(np.zeros(100))
    discriminator.finish()
    with pytest.raises(RuntimeError, match="already finished"):
        discriminator.feed(np.zeros(1))
    with pytest.raises(RuntimeError, match="already finished"):
        discriminator.finish()


@pytest.mark.parametrize("kwargs", [
    {"sample_rate": 0},
    {"sample_rate": float("nan")},
    {"half_length": 3},
    {"minimum_envelope": 0},
])
def test_streaming_discriminator_rejects_invalid_configuration(kwargs):
    with pytest.raises(ValueError):
        StreamingFrequencyDiscriminator(**kwargs)
