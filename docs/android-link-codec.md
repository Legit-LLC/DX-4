# Android link coding port

Android now has a Kotlin implementation of the same experimental link coding
chain as the Python reference in `dx4/coding.py`.

## Wire-level processing

1. Append CRC-16/CCITT-FALSE (polynomial `0x1021`, initial value `0xFFFF`).
2. Expand bytes MSB-first.
3. Apply terminated K=3, rate-1/2 convolutional coding with generators
   `111` and `101`, followed by two zero tail bits.
4. Rectangular block interleave (row-major write, column-major read), with
   zero padding to a complete matrix.
5. Map each bit pair to state index `(b0 << 1) | b1`.
6. Reverse these operations at the receiver, use hard-decision Viterbi
   decoding, and verify the link CRC.

The implementation is
`android/app/src/main/java/com/legitllc/dx4/modem/LinkCodec.kt`.
Its API is `LinkCodec.encode`, `LinkCodec.decode`, and
`LinkCodec.codedSymbolCount`.

## Validation and remaining integration

JVM tests cover the CRC check vector, empty/short/60-byte round trips,
one coded-bit error correction, damaged-frame CRC rejection, and the symbol
counts used by the one-second A0 packet budget. The 60-byte maximum here is
for the link-coded payload input, not 60 application text bytes; when that
input is the existing 14-byte Android packet envelope, the remaining
application payload is 46 bytes under the current self-describing A0 budget.

This codec is not yet connected to an Android A0 waveform receiver or
transmitter. It does not by itself acquire bursts, recover symbol timing,
demodulate audio, or enforce radio scheduling. It is a tested Kotlin link
layer component intended to be connected to those stages.
