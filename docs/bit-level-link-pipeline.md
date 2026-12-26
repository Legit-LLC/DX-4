# DX-4 bit-level link pipeline (research reference)

This module establishes a deterministic digital path between application-frame
bytes and four-state symbols. It is intentionally separate from the A0 audio
modulator/receiver; a round trip here does **not** establish RF or audio-channel
performance.

## Processing order

1. Input bytes (for integration, the encoded application packet from
   Android's `PacketCodec`).
2. Append a link-layer CRC-16/CCITT-FALSE (poly `0x1021`, init `0xFFFF`,
   MSB-first). This is an additional integrity layer; it does not replace the
   packet codec's CRC.
3. Convert bytes to MSB-first bits.
4. Encode with a terminated K=3, rate-1/2 convolutional code using generator
   polynomials `(111, 101)`; two zero tail bits force the trellis to state zero.
5. Apply a rectangular block interleaver (row-major write, column-major read).
   The interleaver is padded with zeroes to a complete matrix.
6. Map each consecutive bit pair to symbol index `(b0 << 1) | b1`, producing
   indices 0 through 3. These indices are abstract labels, not the A0
   nonuniform frequency ordering or a claim that a particular state assignment
   has been optimized.
7. The receiver reverses mapping and interleaving, performs hard-decision
   Viterbi decoding, checks the CRC, and returns the original bytes.

## Current limits

- The decoder currently assumes the exact input byte length is known out of
  band. A future burst format must convey a protected length before decoding.
- Interleaver padding is deterministically discarded using the expected coded
  length; no padding bits are mistaken for information.
- Hard-decision Viterbi is a functional baseline. Soft-decision metrics are a
  planned improvement.
- The interleaver depth and code are research parameters, not finalized.
- No burst preamble/sync integration, A0 symbol mapper, waveform receiver,
  measured channel, or radio interface is connected yet.
- This code's CRC is applied to the bytes supplied to it. Passing the complete
  Android packet frame intentionally adds a second CRC layer for the experiment.

## Tests

Run `pytest -q`. Tests cover bit ordering, CRC, terminated convolutional
coding, interleaver inversion, four-state mapping, complete link round trips,
and CRC rejection after a symbol error.
