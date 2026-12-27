# DX4-A0 end-to-end burst integration

`dx4/burst_a0.py` joins the digital link pipeline to the A0 waveform:

`bytes -> CRC -> convolutional FEC -> block interleaver -> 4-state symbols -> A0 waveform`

The receive wrapper uses the shared 64-symbol known preamble, A0 passband
acquisition/discriminator/Viterbi detector, then reverses the link coding and
checks the link CRC.

## Frame length accounting

For an input of N bytes, the current link encoder appends two CRC bytes,
encodes 8(N+2) information bits plus two trellis-tail bits at rate 1/2,
then pads the coded stream to an interleaver-row multiple. With the current
eight-row interleaver, the coded length is 16N+36 bits before padding.
Four-state mapping carries two bits per symbol.

The legacy `encode_burst()` / `decode_burst()` pair derives the exact
padded symbol count from a caller-supplied input length. For reception without
out-of-band length knowledge, use the self-describing pair documented below:
`encode_self_describing_burst()` / `decode_self_describing_burst()`. The
self-describing path sends a separately protected fixed-size length field
after the preamble.

## Limitations

- This is an offline reference path, not a real-time streaming modem.
- Acquisition currently assumes the fixed 64-symbol preamble and default
  A0 configuration family.
- Hard-decision Viterbi decoding is used; soft metrics are not yet wired in.
- No channel coding selection, adaptive rate, retransmission, or application
  message-type/address framing is integrated. The self-describing length field
  only conveys the byte count; it is not a complete application packet header.
- Passing an application packet envelope as input adds this link CRC on top
  of the packet codec's CRC.
- No measured radio, acoustic coupling, or real GMRS equipment validation is
  claimed.

Run `pytest -q` for digital loopback tests.


## Actual one-second capacity with this implementation

With 600 symbols/s, a 64-symbol preamble leaves 536 four-state symbols.
For N input bytes, the current encoder produces
`16*N + 36` coded bits before interleaver padding. The eight-row
interleaver rounds that to a multiple of eight bits, then four-state mapping
uses two bits per symbol.

If the input is the complete Android packet envelope, its current fixed
overhead is 14 bytes (sync, header, packet CRC). The link layer adds another
two CRC bytes. Under these exact assumptions, the largest application payload
that fits is **50 bytes**:
- 50 application bytes + 14 packet-envelope bytes = 64 input bytes.
- Link encoder: 16*64 + 36 = 1060 coded bits.
- Interleaver pads to 1064 bits = 532 four-state symbols.
- 532 data symbols + 64 preamble symbols = 596 symbols = 0.9933 seconds.
- 51 application bytes requires 540 data symbols; with preamble that is
  604 symbols, exceeding the 600-symbol burst budget.

This is a calculated capacity for the current implementation, not measured
goodput. It supersedes the earlier idealized 1/2-rate budget figure when
evaluating this actual encoder because it includes trellis termination and
interleaver padding. It still excludes any additional burst-level length
field, sync field, or other framing not yet implemented.


## Exact transmitted sample duration

`modulate()` retains one extra analysis sample so standalone discriminator
experiments can measure the final phase increment. The burst wrapper removes
that sample before exposing `DX4A0Burst.samples`. A transmitted burst therefore
contains exactly `symbol_count * samples_per_symbol` samples, with no
one-sample overrun beyond its symbol duration. The offline receiver estimates
one terminal analysis-only sample from the final symbol's locally constant
sinusoid when needed; that synthetic sample is not part of the transmitted
burst. The edge extrapolator uses the configured sample rate.


## Protected self-describing burst format (prototype)

The self-describing prototype adds a fixed two-byte unsigned big-endian
application-data length field between the known preamble and payload. The
length field is itself passed through the existing link protection pipeline:
CRC-16, rate-1/2 K=3 convolutional coding with termination, eight-row block
interleaving, and four-state mapping. Its encoded size is fixed at 36 symbols
with the current link configuration. The application payload is then encoded
as a separate protected link frame.

The receiver first acquires the known preamble and decodes the fixed-size
length header. It uses the recovered byte count to calculate the exact payload
symbol count, then detects the payload while carrying the frequency-pulse
history across both the preamble/header and header/payload boundaries. The
public entry points are `encode_self_describing_burst()` and
`decode_self_describing_burst()`; the original `encode_burst()` and
`decode_burst()` remain available as the earlier out-of-band-length format.

### Revised one-second capacity

At 600 symbols/s, the one-second ceiling is 600 symbols. The fixed preamble
uses 64 symbols and the protected two-byte length header uses 36, leaving
500 symbols for the independently protected payload frame.

For N payload bytes, the current encoder requires
`ceil_to_8(16*N + 36) / 2` four-state symbols. Therefore 60 bytes fit exactly:
the payload occupies 500 symbols and the complete burst occupies 600 symbols.
61 bytes require 508 payload symbols, producing a 608-symbol burst, and are
rejected by the encoder.

When the payload is a complete Android packet envelope, its existing 14-byte
fixed overhead leaves **46 bytes for application data**. This is a calculated
limit for this prototype, not measured goodput. The header is protected against
random errors by the current CRC/FEC pipeline, but there is no independent
header CRC beyond that link-frame CRC, no authentication, and no recovery
mechanism for a corrupted length header.

### Current framing limitations

- The length is limited to 0..65535 bytes by its two-byte representation;
  the one-second airtime limit is much smaller in practice.
- Header and payload are separate convolutionally coded link frames. The
  receiver carries the A0 frequency-shaping state across the boundary, but
  the framing has not yet been evaluated under measured radio/audio channels.
- The offline receiver still uses integer-sample acquisition and a configured
  frequency-offset search grid.
- This prototype does not add an application message type, source/destination
  addressing, retransmission, or authentication.
