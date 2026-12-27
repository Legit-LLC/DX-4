# Android live audio ingress

The Radio screen now requests Android's `RECORD_AUDIO` permission and can
capture microphone audio through `AudioRecord`.

## Capture contract

- Input: mono, signed PCM16 at 48,000 samples/second.
- Read chunk: 960 samples (20 ms nominal).
- Capture runs on a dedicated worker thread.
- Capture is stopped and released when the Radio screen leaves composition.
- The audio callback normalizes PCM16 to floating point and feeds
  `StreamingFrequencyDiscriminator`, then `StreamingSymbolIntegrator`,
  through `StreamingAudioDspPipeline`.
- DSP state is retained across arbitrary microphone read boundaries.

The capture implementation is in
`android/app/src/main/java/com/legitllc/dx4/audio/AudioRecordCapture.kt`.
The DSP ingress is in
`android/app/src/main/java/com/legitllc/dx4/modem/StreamingAudioDspPipeline.kt`.

## What this milestone does not do

The live path currently ends at fixed-clock symbol-frequency observations.
It does not yet acquire a burst from continuous audio, recover fractional
symbol timing or sample-clock drift, decode the A0 Viterbi/FEC/CRC frame,
parse an application packet, or deliver a message. Those are the next receiver
integration stages. The UI's capture switch controls microphone capture only;
it does not play audio, key PTT, or transmit RF.

The A0 offline receiver remains the reference implementation for complete
preamble/header/payload acquisition and CRC-checked loopback. The streaming
front end is not yet claimed to have equivalent packet-level behavior.

## Device validation still required

CI compiles the Android application and runs JVM unit tests, but cannot verify
physical microphone behavior. Device validation must measure actual capture
sample rate, read overruns, callback latency, device-specific 48 kHz support,
and behavior through acoustic and wired radio audio paths. No radio hardware
or RF transmission is required for this receive-only test.
