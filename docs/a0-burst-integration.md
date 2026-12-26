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
