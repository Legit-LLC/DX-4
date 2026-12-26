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

The wrapper derives the exact padded symbol count from the caller-supplied
input length. The length is therefore out-of-band at this stage; a future
burst header must carry a protected length so a receiver can discover it
without prior knowledge.

## Limitations

- This is an offline reference path, not a real-time streaming modem.
- Acquisition currently assumes the fixed 64-symbol preamble and default
  A0 configuration family.
- Hard-decision Viterbi decoding is used; soft metrics are not yet wired in.
- No channel coding selection, adaptive rate, retransmission, or application
  packet framing is integrated.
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
