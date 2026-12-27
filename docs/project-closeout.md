# DX-4 software closeout status

## Implemented in the repository

- Python reference modem, channel models, synchronization, coding, packet
  budgeting, and synthetic experiment tooling.
- DX4-A0 four-state continuous-phase audio waveform candidate with pulse
  shaping and a self-describing preamble/length/payload burst.
- CRC-16/CCITT-FALSE, terminated rate-1/2 convolutional coding, interleaving,
  and terminated Viterbi decoding in the link layer.
- Kotlin packet codec and matching A0 encode/decode path.
- Android `AudioRecord` microphone capture and incremental FIR frequency
  discriminator feeding a bounded packet receiver.
- Text, GPS, and ACK packet handling; manual ACK and manual resend.
- Local message history, station IDs, and outgoing sequence persistence.
- Android `AudioTrack` playback with a monotonic one-second/30-second
  transmission gate. Last start time is persisted and the gate fails closed
  after reboot.
- GitHub Actions Python tests, Android JVM tests, debug APK assembly, and
  downloadable debug APK artifact publication.

## Current software boundary

The app can create text/GPS/ACK packets, encode them into DX4-A0 audio, play
the audio through Android's selected output, capture audio, decode valid
packets, and store message history. This is a software prototype. The user
must manually key/release radio PTT. The app does not control radio hardware
or transmit RF directly.

## Not yet complete

1. Physical Android device validation of 48 kHz AudioRecord/AudioTrack,
   buffering, latency, clipping, and actual acoustic/wired radio loopback.
2. Fractional symbol timing recovery, sample-clock drift tracking, and
   continuous carrier tracking.
3. Measured BER/PER and acquisition performance over representative noisy
   radio audio channels, including fading, squelch tails, AGC, and frequency
   error.
4. Automatic ACK scheduling, timeout policy, retransmission queue, and
   duplicate suppression. Current ACK and resend actions are manual.
5. A radio-specific PTT interface, if automatic PTT is required.
6. Security design (authentication, replay protection, and any required
   confidentiality) before sending sensitive content.
7. Final protocol interoperability review and any required radio/equipment
   certification or regulatory review.

## CI acceptance

The most recent completed full-stack test run before the CI artifact change is
GitHub Actions run **#223**, which passed both Python and Android jobs. That
run includes full Android text/GPS application-to-A0 loopback tests, including
a maximum-size one-second text packet. The incremental discriminator receiver
was subsequently validated in run **#230**, which also passed both jobs.

The workflow now uploads `app-debug.apk` as the `dx4-android-debug`
artifact. GitHub Actions run **#236** passed both jobs and successfully
published the latest verified artifact:
[download the DX-4 Android debug artifact](https://github.com/Legit-LLC/DX-4/actions/runs/52080169613/artifacts/17964585720).
The artifact is a debug build, not a production-signed release, and is retained
for 14 days.

## Release decision

The repository is ready for continued device-level prototype testing, not
operational release. CI success proves software compilation and synthetic
unit/loopback behavior only; it does not prove radio interoperability,
on-air performance, or regulatory compliance.
