# Stateful symbol integration

`dx4.streaming_symbol_integrator.StreamingSymbolIntegrator` is the next
receiver stage after the indexed streaming frequency discriminator.

## Timing model

The current A0 research configuration uses 48,000 audio samples/s and 600
symbols/s, or 80 samples per symbol. The discriminator labels each frequency
observation with the ending sample index of its phase interval. The integrator
uses the stream origin as its fixed timing reference: indices 1 through 80
form symbol 0, 81 through 160 form symbol 1, etc. It averages the frequency
observations in each complete symbol and emits the zero-based symbol number
and ending sample index.

Partial symbols persist across arbitrary `feed()` calls. The integrator
requires contiguous, strictly increasing sample indices; a missing, repeated,
or out-of-order observation is rejected rather than silently shifting later
symbol boundaries. On `finish()`, an incomplete final symbol is discarded.

## Verification and limits

Tests cover partial-symbol retention, all four A0 tone levels, arbitrary input
chunk partitions, discontinuity rejection, invalid values, and direct chaining
from the streaming discriminator. The integration test uses clean synthetic
audio and the nominal 80-sample clock.

This is **fixed-rate symbol integration, not timing recovery**. It does not
search for burst onset, correlate the preamble, estimate fractional timing,
track sample-clock drift, or compensate for symbol-clock error. Its boundaries
are correct only when the stream has already been aligned to the assumed
sample origin and nominal symbol rate. The next receiver stage must acquire
and align the preamble, then pass correctly indexed observations into this
integrator before sequence detection and protected header/payload decoding.
