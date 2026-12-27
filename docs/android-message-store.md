# Android local message history

The Android app stores the most recent 200 message records in app-private
SharedPreferences. The store persists message text, direction/status text, and
the packet metadata and payload needed to offer a manual ACK action after an
app restart.

Packet payload bytes are Base64-encoded inside the local JSON representation.
Malformed individual packet metadata is discarded while the message text is
retained. A malformed history document is treated as an empty history.

This storage is local to the app installation and is not uploaded. It is not
encrypted by DX-4; users should not treat it as secure storage for sensitive
content. The timing preferences also persist the local source/destination IDs and next
outgoing sequence number. Received ACKs update matching outgoing message
status, and unacknowledged packets can be manually resent. The app does not
yet synchronize messages across devices, deduplicate received packets, or
automatically schedule ACK/retransmission state.
