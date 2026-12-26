# DX-4

DX-4 is a hardware-independent research project for robust digital data
communications over constrained audio/radio channels. Development begins with
reproducible simulation and measured comparisons before hardware integration.

## Current state: 0.1 research foundation

The repository contains a Python reference laboratory with:

- configurable continuous-phase M-FSK waveform generation;
- a symbol-synchronous, noncoherent correlator receiver;
- deterministic AWGN, frequency-offset, gain and clipping channel helpers;
- BER/PER metrics and a repeatable command-line SNR sweep;
- initial tests and an experimental plan.

The initial four-tone profile is a control configuration. Nonuniform tone
spacing is a research variable, not a proven improvement.

## Quick start

```bash
python -m pip install -e ".[dev]"
pytest
dx4-sweep --symbols 20000
```

## Important limitations

The current detector assumes known symbol timing and configured tone offsets.
The CLI reports **sample-power SNR**, not Eb/N0. Its results are useful for
smoke testing only and must not be presented as a fair comparison with published
Eb/N0 curves or as real-radio performance.

See [docs/experiment-plan.md](docs/experiment-plan.md) for controlled comparison
rules and the next engineering milestones.
