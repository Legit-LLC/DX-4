import numpy as np
import pytest

from dx4.streaming_discriminator import FrequencyChunk, StreamingFrequencyDiscriminator
from dx4.streaming_symbol_integrator import StreamingSymbolIntegrator


def _chunk(values, start=1):
    values = np.asarray(values, dtype=float)
    return FrequencyChunk(values, np.arange(start, start + values.size, dtype=np.int64))


def test_integrator_emits_only_complete_symbols_and_keeps_partial_state():
    integrator = StreamingSymbolIntegrator(80)
    first = integrator.feed(_chunk(np.full(37, 1120.0)))
    assert first.frequency_hz.size == 0
    assert integrator.partial_sample_count == 37
    second = integrator.feed(_chunk(np.full(43, 1120.0), start=38))
    assert second.frequency_hz.tolist() == [1120.0]
    assert second.symbol_indices.tolist() == [0]
    assert second.end_sample_indices.tolist() == [80]
    assert integrator.partial_sample_count == 0


def test_integrator_averages_four_dx4_tone_states():
    levels = [1120.0, 1640.0, 2120.0, 2680.0]
    values = np.concatenate([np.full(80, level) for level in levels])
    result = StreamingSymbolIntegrator(80).feed(_chunk(values))
    assert np.allclose(result.frequency_hz, levels)
    assert result.symbol_indices.tolist() == [0, 1, 2, 3]
    assert result.end_sample_indices.tolist() == [80, 160, 240, 320]


def test_integrator_is_invariant_to_arbitrary_chunk_boundaries():
    values = np.linspace(1000.0, 2700.0, 997)
    whole = StreamingSymbolIntegrator(80).feed(_chunk(values))
    chunked = StreamingSymbolIntegrator(80)
    outputs = []
    start = 0
    for size in [1, 17, 63, 80, 2, 191, 3, 211, 429]:
        if start >= values.size:
            break
        stop = min(values.size, start + size)
        outputs.append(chunked.feed(_chunk(values[start:stop], start=start + 1)))
        start = stop
    if start < values.size:
        outputs.append(chunked.feed(_chunk(values[start:], start=start + 1)))
    means = np.concatenate([x.frequency_hz for x in outputs])
    symbols = np.concatenate([x.symbol_indices for x in outputs])
    ends = np.concatenate([x.end_sample_indices for x in outputs])
    assert np.allclose(means, whole.frequency_hz)
    assert np.array_equal(symbols, whole.symbol_indices)
    assert np.array_equal(ends, whole.end_sample_indices)
    assert chunked.partial_sample_count == values.size % 80


def test_integrator_rejects_discontinuity_and_nonfinite_values():
    integrator = StreamingSymbolIntegrator(8)
    integrator.feed(_chunk(np.ones(3)))
    with pytest.raises(ValueError, match="non-contiguous"):
        integrator.feed(_chunk(np.ones(5), start=5))
    with pytest.raises(ValueError, match="finite"):
        StreamingSymbolIntegrator(8).feed(_chunk([1.0, np.nan]))


def test_integrator_discards_partial_symbol_on_finish_and_rejects_reuse():
    integrator = StreamingSymbolIntegrator(8)
    integrator.feed(_chunk(np.ones(5)))
    integrator.finish()
    assert integrator.partial_sample_count == 5
    with pytest.raises(RuntimeError, match="already finished"):
        integrator.feed(_chunk(np.ones(3), start=6))
    with pytest.raises(RuntimeError, match="already finished"):
        integrator.finish()


def test_integrator_validates_symbol_size():
    for value in (0, -1, 1.5, True):
        with pytest.raises(ValueError):
            StreamingSymbolIntegrator(value)


def test_discriminator_output_connects_directly_to_integrator():
    sample_rate = 48_000.0
    tone = np.cos(2 * np.pi * 1640.0 * np.arange(80 * 4 + 64) / sample_rate)
    discriminator = StreamingFrequencyDiscriminator(sample_rate, half_length=64)
    integrator = StreamingSymbolIntegrator(80)
    a = discriminator.feed(tone[:113])
    b = discriminator.feed(tone[113:])
    first = integrator.feed(a)
    second = integrator.feed(b)
    observed = np.concatenate((first.frequency_hz, second.frequency_hz))
    assert observed.size == 4
    assert abs(float(np.median(observed)) - 1640.0) < 1.0
