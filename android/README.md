# DX-4 Android application

Native Android application foundation using Kotlin and Jetpack Compose.

## Build

Requirements: JDK 17 and Android SDK platform 35.

From this directory, with Gradle 8.9 installed:

```bash
gradle testDebugUnitTest assembleDebug
```

## Current implementation

- Compose navigation shell: Home, Messages, Radio, Settings.
- Local message drafts (not transmitted).
- Radio route selection for acoustic coupling or wired audio.
- Receive-monitor UI state (audio capture is not connected yet).
- Optional audible Morse ID preference (tone generation is not connected yet).
- Versioned application packet envelope with CRC-16/CCITT-FALSE and unit tests.

## Deliberate non-features in this build

There is no RF transmit path, PTT control, background transmission, audio modem,
GPS acquisition, or network upload. The visible controls are honest UI scaffolding,
not claims that those hardware functions are already implemented.

## Planned implementation sequence

1. Wire microphone capture and audio playback behind explicit user actions.
2. Add audio-device selection, level metering, clipping detection and loopback tests.
3. Integrate the Python-validated modem design in a portable DSP core.
4. Add preamble detection, symbol timing recovery and frequency-offset correction.
5. Add permission-gated location acquisition and location packet encoding.
6. Add acknowledgement/retry state machine and packet queue.
7. Implement audible-tone Morse ID as a separately user-triggered audio feature.
8. Add end-to-end tests with recorded audio fixtures before any radio interface.
