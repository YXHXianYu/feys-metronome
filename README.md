# feys-metronome

Lightweight Android floating-overlay metronome designed for drum practice (single/double strokes, rudiments, and steady-tempo workouts while watching videos or listening to backing tracks).

## Features

- **Sample-accurate 48 kHz PCM Audio Engine (`AudioTrack`)**: Zero cumulative tempo drift, live BPM/meter/subdivision/accent/timbre updates without restarting, mixes seamlessly with Bilibili / music players (does not hijack AudioFocus), with independent software volume control.
- **Edge Floating Overlay**:
  - Collapses to a draggable edge pill (auto-snaps left/right, remembers position, Android 10+ edge-back gesture exclusion) showing live BPM, beat LED pulse, remaining countdown, and one-tap play/pause.
  - Expands into a compact translucent control card (`FLAG_NOT_FOCUSABLE` so background apps keep playing/responding) with optional Pin lock and portrait/landscape boundary adaptation.
- **Practice Timer**: Quick `∞ / 1m / 2m / 3m / 5m / 10m` + custom minutes; finishes cleanly at the bar boundary with a gentle completion chime.
- **Presets**: Save and recall BPM + meter + subdivision + accents + timer in one tap.
- **GitHub Release Auto-Updater**: Checks `releases/latest` (no GitHub API rate limit), supports optional HTTP/SOCKS proxy with direct fallback, SHA-256 verification via `checksums.txt`, and in-app APK installation.

## Build Locally

```bash
./gradlew assembleRelease
```
