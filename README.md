# VocaDroid

Android prototype in **Kotlin** (`minSdk 26`, `targetSdk 34`, `v0.2`) for vocal synthesis targeting community UTAU-style voicebanks (`.wav` + `oto*.ini`), featuring a **Piano Roll** editor, carousel voicebank management, and a retro diagnostic console.

> **Scope & compliance:** Built solely for experimentation with open/community formats. It does not include, distribute, or support proprietary or encrypted commercial formats (e.g., Yamaha-encrypted voicebanks).

## What the code actually implements (for technical review)

- **Voicebank import & management (`VoicebankManager.kt`):**
  - Imports folders via Storage Access Framework (`OpenDocumentTree`) and archives (`OpenDocument`), supporting ZIP and native extraction through `7-Zip-JBinding-4Android` (`.7z` / `.rar`).
  - Handles legacy Japanese voicebank encoding issues (`Shift_JIS`, `CP437`, `ISO-8859-1` / mojibake in paths).
  - Groups voice blocks, normalizes `character.txt`, banners, and `sample_map.txt`, and persists the active bank in `SharedPreferences`.
- **Parser & synthesis engine (`SynthEngine.kt`):**
  - Reads `oto_*.ini` files (preferring `Shift_JIS` with `UTF-8` fallback) and maps romaji/hiragana phonemes, including basic VCV transitions.
  - Parses WAV `fmt ` and `data` chunks (16-bit PCM, mono/stereo) and computes cut points (`offset`, `consonant`, `cutoff`, `preutterance`).
  - Estimates F0 via normalized autocorrelation with parabolic refinement and subharmonic checks, extracts RMS-gain-normalized pitch marks, and runs PSOLA-style granular synthesis with portamento, vibrato, and legato crossfades.
  - Applies separate low-pass filtering for consonants and vowels, `tanh` soft clipping, and static-mode `AudioTrack` playback.
- **Editor & UI (`PianoRollView.kt`, `PianoRollEditor.kt`, `Models.kt`, `RetroConsole.kt`):**
  - 37-note (MIDI 84 downward) by 64-step piano roll with pinch-to-zoom, panning, drag-moving, collision-aware resizing, a vibrato lane, and phoneme/expression dialogs.
  - Bottom console with marquee text, play/stop wheel, playhead rewind, and voicebank switcher.

## Edge cases & engineering decisions

- **Encoding & naming:** older packages mix Windows paths (`\`), mojibake, and pitch/direction suffixes; normalized with NFC and a `sample_map.txt` index.
- **Loop pitch stability:** uses per-pitch-mark RMS gain normalization, ping-pong traversal, and subtle organic drift to reduce cyclic tremolo.
- **Reference tone disabled:** `SynthEngine.playReferenceTone()` is currently a no-op.
- **Local diagnostics:** `SynthEngine` appends load diagnostics to `/sdcard/Download/vocadroid_diag.txt` (verify permissions and privacy before sharing builds or screenshots).

## Current status & known limitations

- **Status:** Functional in manual testing (synthesis, import, and note editing work).
- **Observed limitations in the codebase:**
  - **Variable audio quality:** some voicebanks still exhibit artifacts, abrupt transitions, or pitch drift.
  - **No offline export:** playback relies on in-memory `AudioTrack` rather than rendering a project/WAV to disk.
  - **Paths & picker scope:** diagnostics write to a hardcoded external path (`/sdcard/Download/vocadroid_diag.txt`) and `MainActivity` accepts `*/*` when picking archives.
  - **No automated tests:** no unit or instrumentation test suite is included yet.

## Build & environment

- Android Gradle Plugin / Kotlin Android (`compileSdk 34`, Java/Kotlin `17`).
- Key dependencies: `androidx.core:core-ktx`, `androidx.appcompat:appcompat`, `7-Zip-JBinding-4Android`.
- **Authorship note:** Built with AI assistance for boilerplate and exploration; timing/piano sync, tuning, archive/`oto.ini` handling, and edge-case debugging were manually validated.
