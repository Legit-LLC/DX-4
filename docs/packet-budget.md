# DX-4 one-second packet budget

## Fixed engineering inputs

The current A0 research point is 600 symbols/s with two raw bits per symbol.
The burst ceiling is 1.0 second, and the minimum interval between
transmissions is 30 seconds. The packet envelope currently implemented by
the Android codec contains:

- 2-byte sync word;
- 10-byte header (version, type, source, destination, sequence, payload length);
- payload;
- 2-byte CRC-16/CCITT-FALSE.

The A0 receiver regression uses a 64-symbol known preamble. This document uses
that as a provisional framing assumption, not as a finalized synchronization
design. The preamble is separate from the packet codec's sync word.

## Capacity calculation

At 600 symbols/s, one second permits at most 600 symbols. Reserving 64 symbols
for the preamble leaves 536 symbols for the encoded packet. At two bits per
symbol, that is 1,072 encoded frame bits.

The fixed packet envelope is 14 bytes, or 112 information bits, before any
FEC. Under an idealized FEC rate R, the model charges
ceil(information_bits / R) coded bits, then rounds up to a whole two-bit
symbol. It searches for the largest whole-byte payload that fits. This is
deliberately explicit about the fact that real FEC encoders may add termination,
interleaver, or block-padding overhead.

| FEC information/coded rate | Maximum payload | Payload bits |
|---|---:|---:|
| 1 (uncoded) | 120 bytes | 960 |
| 3/4 | 86 bytes | 688 |
| 1/2 | 53 bytes | 424 |

These are theoretical framing budgets, not measured goodput or recommended
FEC rates. No FEC scheme has yet been selected. The values exclude any
additional training sequence, guard interval, retransmission, or application
metadata not already in the 10-byte header.

## Scheduling consequence

The design interval is 30 seconds between transmission starts, with each burst
limited to one second. A full one-second burst every 30 seconds corresponds to
a 1/30 (3.33%) transmit-time fraction under that schedule. This is a scheduling
ratio, not a statement about legal duty-cycle interpretation.

## Reproducibility

Run:

    python -m pytest -q tests/test_packet_budget.py

The arithmetic is implemented in dx4/packet_budget.py. It does not yet
include a concrete FEC encoder, bit interleaver, byte-to-symbol mapper,
streaming modem, or measured radio-audio impairments. Those are required
before the budget can be treated as an implemented link-layer capacity.


## Superseding implementation-level result

The figures above are idealized rate-accounting estimates, not the exact
capacity of the implemented convolutional encoder. The integrated A0 encoder
adds two link-CRC bytes, two trellis tail bits, and eight-row interleaver
padding. It also carries the existing 14-byte Android packet envelope as
input. Under the current 600-symbol/s, 64-symbol-preamble, one-second design,
that implementation fits **50 application payload bytes** (64 bytes total
including the Android envelope) in 596 symbols. A 51-byte application payload
would require 604 symbols and is rejected by the burst encoder. See
[a0-burst-integration.md](a0-burst-integration.md) for the exact calculation.
