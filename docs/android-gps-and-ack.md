# Android GPS and acknowledgement packets

## GPS payload version 1

The GPS application packet uses type identifier `2` and a fixed 19-byte
big-endian payload:

| Field | Size | Encoding |
|---|---:|---|
| Payload version | 1 byte | Unsigned, currently 1 |
| Latitude | 4 bytes | Signed integer, degrees × 10^7 |
| Longitude | 4 bytes | Signed integer, degrees × 10^7 |
| Horizontal accuracy | 2 bytes | Unsigned centimetres; 0xFFFF means unknown |
| Fix timestamp | 8 bytes | UTC Unix epoch milliseconds |

`GpsPayloadCodec` validates coordinate ranges and payload length. The GPS
screen can request a fresh Android location update or load a cached last-known
fix. The fix is not transmitted until the user presses the GPS send button.
The user supplies source and destination IDs, shared with the Messages screen.

The GPS payload is 19 bytes; with the existing 14-byte application envelope
it fits comfortably inside the one-second A0 burst budget.

## Acknowledgements

Application packet type `3` is the initial ACK type. The current manual ACK
action sends an empty payload and places the acknowledged packet's sequence
number in the ACK packet's sequence field. Source and destination are reversed
from the received unicast packet. For a broadcast packet, the user-provided
local source ID is used.

ACKs use the same A0 encoder, AudioTrack output, and persistent 30-second
transmission gate as text and GPS packets. They are user-triggered. Received
ACKs update matching outgoing message status. Unacknowledged outgoing packets
can be manually resent with the original sequence number; the same 30-second
gate applies. Automatic ACK generation, automatic retries, timeout state,
duplicate suppression, and delivery confirmation are not implemented. These
packet-type assignments and ACK semantics are initial project conventions,
not a finalized interoperability specification.
