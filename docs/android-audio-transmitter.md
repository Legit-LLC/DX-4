# Android audio transmitter and scheduling gate

The Messages screen can encode a text packet into a self-describing A0 burst
and play its PCM16 waveform through Android `AudioTrack`.

## Send path

1. User enters a UTF-8 text message (maximum 46 bytes), source ID, and
   destination ID.
2. `PacketCodec` builds the application envelope with type, addressing,
   sequence, length, and application CRC.
3. `LinkCodec` adds link CRC and terminated convolutional FEC, interleaving,
   and four-state mapping.
4. `A0BurstCodec` adds the known preamble and protected two-byte length
   header, pulse-shapes the four-state sequence, and generates 48 kHz PCM16.
5. `AudioTrackTransmitter` plays the PCM16 data in 960-sample nonblocking
   writes and waits for the playback head or the hard stop.
6. `TransmissionGate` allows one active burst, enforces a 1,000 ms maximum,
   and enforces a 30,000 ms minimum start-to-start interval using
   `SystemClock.elapsedRealtime()`.

The transmitter refuses input longer than 48,000 PCM samples. It checks the
gate while writing and while waiting for queued audio to play, then pauses,
flushes, and releases the AudioTrack. A gate overrun is surfaced to the UI.

## Persistence

The last accepted start time is committed to private SharedPreferences before
playback is allowed. The app stores the Android boot count alongside the
monotonic timestamp. A process restart during the same boot restores the
previous start time. If the boot count changed, the gate fails closed for at
least 30 seconds after boot rather than trusting a timestamp from the previous
boot. If persistence fails, the transmission start is rejected.

The gate is also covered by JVM tests for restored timestamps, persistence
callbacks, failure-closed behavior, active-burst exclusion, the one-second
boundary, and the 30-second interval.

## PTT and radio boundary

This implementation outputs audio only. It does not key, monitor, or release
radio PTT. The user must manually key the radio before starting playback and
release it afterward. Android's currently selected audio device determines
the physical output route; the app's acoustic/wired selector is currently
informational and does not programmatically select a device.

No direct RF transmission, radio hardware control, or regulatory compliance
is claimed. The AudioTrack path still requires physical-device testing for
sample-rate behavior, buffering, latency, clipping, and actual acoustic/wired
coupling to a radio microphone input. The one-second and 30-second software
gate is not a substitute for validating the complete radio transport.
