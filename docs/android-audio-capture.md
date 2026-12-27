# Android live audio receive path

The Radio screen requests Android's `RECORD_AUDIO` permission and captures
microphone audio through `AudioRecord`.

## Capture contract

- Input: mono, signed PCM16 at 48,000 samples/second.
- Read chunk: 960 samples (20 ms nominal).
- Capture runs on a dedicated worker thread.
- Capture is stopped and released when the Radio screen leaves composition.
- Audio chunks are passed into a bounded rolling A0 packet receiver.
- A decoded burst is passed through the Android application packet codec;
  valid packets are added to the Messages screen.

The capture implementation is
`android/app/src/main/java/com/legitllc/dx4/audio/AudioRecordCapture.kt`.
The rolling receiver is
`android/app/src/main/java/com/legitllc/dx4/modem/StreamingA0PacketReceiver.kt`.
The packet-level decoder is
`android/app/src/main/java/com/legitllc/dx4/modem/A0BurstDecoder.kt`.

## Packet receive behavior

The rolling receiver retains up to 57,600 samples (1.2 seconds) and retries
packet acquisition at 4,800-sample (100 ms) intervals. The rolling receiver feeds the streaming FIR frequency discriminator
incrementally across chunks, then retries buffered preamble acquisition and
packet decoding every 100 ms. The decoder searches integer-sample burst starts
around the detected audio onset, estimates carrier offset from the known
preamble, decodes the protected two-byte length header, then performs A0
sequence detection and both link/application CRC checks. It needs 65 samples
of post-burst audio for the discriminator's fixed look-ahead.

Valid application packet types currently have initial identifiers:
- `1`: text, interpreted as UTF-8.
- `2`: GPS, decoded as a version-1 fix payload and displayed as coordinates.
- `3`: acknowledgement, displayed with its packet sequence number.

The GPS screen can request a fresh location update or use Android's cached
last-known fix. GPS transmission is user-triggered and uses the shared source
and destination IDs. Received non-ACK packets expose a manual Send ACK action;
the acknowledgement uses the received packet's sequence number.

These type assignments and the GPS payload representation are initial
application-layer conventions, not a finalized interoperability specification.

## Remaining receive limitations

- Acquisition is integer-sample only; no fractional timing recovery.
- Symbol integration uses the nominal 80 samples/symbol; sample-clock drift
  tracking and timing-loop recovery are not implemented.
- Carrier offset search is a coarse grid, not a continuous tracker.
- The rolling receiver retries a buffered/offline decode; it is not a fully
  streaming soft-decision Viterbi implementation.
- False-alarm and missed-packet performance in noisy real radio audio has not
  been measured.
- Automatic ACK generation, retransmission state, and ACK timeout handling
  are not yet implemented. Message history is persisted locally in app-private
  SharedPreferences; it is not encrypted by this project-specific store.

## Transmit boundary

The Kotlin A0 encoder generates PCM16 bursts and enforces the 600-symbol /
one-second limit. `AudioTrackTransmitter` plays the encoded samples and uses
`TransmissionGate` to enforce the one-second maximum and 30-second minimum
start interval. The last start time is persisted across app process restarts;
a device reboot fails closed for at least 30 seconds. Radio PTT is not
controlled by the app and must be operated manually. The selected route in
the app is informational; Android's active audio route determines the actual
output device.

## Device validation still required

CI compiles the Android application and runs JVM unit tests, but cannot verify
physical microphone behavior. Device testing must measure actual capture
sample rate, read overruns, callback latency, device-specific 48 kHz support,
and behavior through acoustic and wired radio audio paths. No RF performance
or legal radio operation is established by the simulation or JVM tests.
