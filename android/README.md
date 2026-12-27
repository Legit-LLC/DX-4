# DX-4 Android application

Native Android application using Kotlin and Jetpack Compose.

## Build

Requirements: JDK 17 and Android SDK platform 35.

From this directory, with Gradle 8.9 installed:

```bash
gradle testDebugUnitTest assembleDebug
```

## Implemented software path

- Compose screens: Home, Messages, GPS, Radio, Settings.
- Permission-gated 48 kHz mono PCM16 microphone capture through `AudioRecord`.
- Bounded rolling A0 receiver: preamble acquisition, protected length header,
  A0 sequence detection, link CRC, application packet CRC, and delivery to
  Messages.
- Kotlin link codec and self-describing A0 PCM16 burst encoder.
- Text message audio output through `AudioTrack`.
- Version-1 GPS fix payload (signed E7 coordinates, accuracy centimetres,
  epoch-millisecond timestamp) and user-triggered GPS audio packet.
- Manual ACK packets for received text/GPS messages; received ACKs are matched
  against stored outgoing sequence numbers, and unacknowledged packets can be
  manually resent.
- Local message history (up to 200 records), station IDs, and next outgoing
  sequence number persisted in app-private SharedPreferences.
- Monotonic transmission gate enforcing a 1,000 ms maximum burst and 30,000 ms
  minimum start-to-start interval. Last start is persisted across app restarts
  and the gate fails closed after a device reboot.
- Unit tests for packet codecs, link coding, A0 encode/decode, packet loopback,
  transmission timing, and streaming audio primitives.

## Important boundaries

- Audio playback does not control radio PTT. The user must manually key and
  release the radio. There is no direct RF control or background transmitter.
- The app's acoustic/wired route selector is informational; Android's current
  audio routing determines the actual input/output device.
- The live receiver uses buffered decoding, integer-sample acquisition, and
  fixed nominal symbol timing. Fractional timing recovery, sample-clock drift
  tracking, continuous carrier tracking, and calibrated noisy-channel
  performance are not implemented.
- ACKs are manual. Automatic ACK scheduling, retries, duplicate suppression,
  and delivery timeout state are not implemented.
- GPS is user-triggered. It is not continuous tracking and is not uploaded.
- Message history is local and not encrypted by this project-specific store.
- The Morse ID setting is a preference only; tone generation is not connected.

## Required validation before operational use

GitHub Actions compile the app, run JVM tests, and publish a debug APK artifact
for each successful build. They do not test Android
microphone/speaker hardware, actual acoustic or wired coupling, a real GMRS
radio, PTT timing, clipping/AGC behavior, RF emissions, or legal/certification
requirements. Device-level loopback and controlled radio-audio testing remain
mandatory before treating the prototype as operational.
