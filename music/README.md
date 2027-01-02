# Nadia Music Plugin (`music`)

Compose original music with the **Musician** staff specialist (`@Musician`), render ABC Notation as interactive pageable musical staves in Nadia's Markdown preview, choose General MIDI instruments, import sheet music from **PDF, PNG, and JPG** files, and play scores aloud via `abc2midi` and `javax.sound.midi`.

---

## Features

- **Musician Staff Specialist (`@Musician`)**: Composes original melodies, harmonies, and multi-voice arrangements in ABC Notation (v2.1) honoring any General MIDI instruments you select in the prompt.
- **Pageable Live Sheet Music Preview**: Any fenced ` ```abc ` block in Chat, Markdown Document Preview, or Music Studio renders as crisp SVG musical staves (`abcjs`) with pagination (`Prev`, `Page X / Y`, `Next`, `All Pages`), zoom, raw ABC code toggle, instrument selector, and a live MIDI playback progress bar.
- **Music Studio Workspace (`♪ Music Studio`)**:
  - Instrument-aware prompt composer with 60+ curated General MIDI instruments sorted alphabetically by category (`Bass`, `Brass`, `Ensemble`, `Ethnic`, `Guitar`, `Organ`, `Percussion`, `Piano`, `Strings`, `Synth`, `Woodwind`).
  - Live composing indicator with spinner and elapsed timer.
  - Side-by-side **Original Sheet Image** tab for proofreading imported PDFs/images right beside the ABC editor and rendered staves.
  - Save `.abc`, Save `.md`, and Export `.mid`.
- **Sheet Music Import (`.pdf`, `.png`, `.jpg`, `.jpeg`)**:
  - **Auto Mode (Default)**: Uses **Audiveris OMR → pure-Java MusicXML → ABC** when Audiveris is installed, and **automatically falls back to Vision AI (`@Musician`)** when Audiveris is not installed or fails.
  - Supports toolbar import (`Import PDF / Image`), drag-and-drop onto Music Studio, and the `importSheetMusic` AI tool in Chat.

---

## Optional External Tool Setup

Both **Audiveris** (for deterministic sheet music OMR) and **`abc2midi`** (for full ABC ornaments/repeats MIDI conversion) are **100% optional** — Nadia automatically detects them when installed and falls back cleanly to **Vision AI (`@Musician`)** and the **built-in `javax.sound.midi` synthesizer** when absent.

### Audiveris OMR Setup (Optional — Windows, macOS, Linux)

Audiveris is an open-source Java Optical Music Recognition engine ideal for dense, typeset multi-page scores. Nadia converts Audiveris's exported MusicXML (`.mxl` / `.musicxml`) into ABC Notation in pure Java (no Python required).

#### Windows
1. Download the latest Windows installer (`.exe` / `.msi`) from [Audiveris GitHub Releases](https://github.com/Audiveris/audiveris/releases).
2. Run the installer (default location: `C:\Program Files\Audiveris\`).
3. Verify CLI batch mode in PowerShell:
   ```powershell
   & "C:\Program Files\Audiveris\bin\Audiveris.bat" -help
   ```
4. Nadia automatically checks `PATH`, `C:\Program Files\Audiveris\bin\Audiveris.bat`, and `C:\Program Files\Audiveris\Audiveris.exe`. If installed elsewhere, set `music.audiverisPath` in **Settings → Properties**.

#### macOS
1. Install via Homebrew or download the `.dmg` from [Audiveris GitHub Releases](https://github.com/Audiveris/audiveris/releases):
   ```bash
   brew install --cask audiveris
   ```
2. Verify CLI batch mode:
   ```bash
   /Applications/Audiveris.app/Contents/MacOS/Audiveris -help
   ```
3. Nadia automatically checks `/Applications/Audiveris.app/Contents/MacOS/Audiveris`, `/opt/homebrew/bin/audiveris`, `/usr/local/bin/audiveris`, and `PATH`.

#### Linux
1. Install the `.deb` or `.rpm` package from [Audiveris GitHub Releases](https://github.com/Audiveris/audiveris/releases) (or build from source with Gradle):
   ```bash
   # Debian / Ubuntu example
   sudo apt install ./Audiveris-*.deb
   audiveris -help
   ```
2. Nadia automatically checks `/usr/bin/audiveris`, `/usr/local/bin/audiveris`, `/opt/audiveris/bin/Audiveris`, and `PATH`.

### `abc2midi` Setup (Optional)
- **Windows**: Install EasyABC (`C:\Program Files\EasyABC\bin\abc2midi.exe`) or `abcmidi` via Chocolatey/Scoop, or set `music.abc2midiPath`.
- **macOS**: `brew install abcmidi`
- **Linux**: `sudo apt install abcmidi` (Debian/Ubuntu) or `sudo dnf install abcmidi` (Fedora)

---

## Configuration Properties (`Settings → Properties`)

| Property | Description |
| :--- | :--- |
| `music.abc2midiPath` | Optional full path to the `abc2midi` executable (auto-detected if blank). |
| `music.audiverisPath` | Optional full path to the Audiveris CLI executable (auto-detected if blank). |
| `music.pdfImportEngine` | Preferred sheet music import engine: `AUTO` (default — Audiveris if installed, else Vision AI), `AUDIVERIS`, or `VISION_LLM`. |
| `music.defaultInstrument` | Default General MIDI instrument name in Music Studio (e.g., `Acoustic Grand Piano`, `Violin`). |
| `music.defaultTempo` | Default composition tempo in BPM (e.g., `120`). |
| `music.defaultKey` | Default musical key signature (e.g., `C`, `G`, `D`, `Am`). |

Check **Diagnostics → Plugins** in Nadia at any time to verify `Music: abc2midi Converter`, `Music: javax.sound.midi Sequencer`, and `Music: Audiveris OMR Engine`.
