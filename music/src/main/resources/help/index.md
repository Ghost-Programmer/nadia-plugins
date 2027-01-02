# Music Plugin

Compose original music with the **Musician** staff specialist in **ABC Notation**, preview pageable musical staves directly in Nadia's Markdown preview, choose General MIDI instruments, import sheet music from **PDF, PNG, and JPG** files, and play compositions aloud via `abc2midi` and `javax.sound.midi`.

## Features

- **Musician Staff Specialist (`@Musician`)**: Composes original melodies, harmonies, and multi-voice arrangements in ABC Notation (v2.1) honoring any instruments specified in your prompt.
- **Pageable Markdown Sheet Music Preview**: Any fenced ` ```abc ` block in Chat, Markdown Document Preview, or Music Studio renders as crisp SVG musical staves (powered by `abcjs`) with pagination (`Prev`, `Page X / Y`, `Next`, `All Pages`), an inline Play/Stop button, live playback progress bar, and instrument selector.
- **Music Studio Workspace (`♪ Music Studio`)**:
  - Prompt Composer with alphabetically sorted General MIDI instruments (`Bass`, `Brass`, `Ensemble`, `Ethnic`, `Guitar`, `Organ`, `Percussion`, `Piano`, `Strings`, `Synth`, `Woodwind`) embedded directly into the prompt sent to `@Musician`.
  - Split ABC Notation code editor, live pageable musical staves preview, and side-by-side **Original Sheet Image** tab for proofreading imported PDFs/images.
  - **Import PDF / Image (`.pdf`, `.png`, `.jpg`)**: Supports **Auto** mode (uses Audiveris OMR when installed, and automatically falls back to `@Musician` Vision AI when absent), drag-and-drop, and the `importSheetMusic` AI tool.
  - Play/Stop via `abc2midi` + `javax.sound.midi` (with live progress bar and automatic pure-Java `javax.sound.midi` fallback if `abc2midi` is not installed).
  - Save `.abc`, Save `.md`, and Export `.mid`.

## Optional Audiveris OMR Setup (Windows, macOS, Linux)

Audiveris is optional — if not installed, Nadia automatically falls back to **Vision AI (`@Musician`)**.
- **Windows**: Install from [Audiveris Releases](https://github.com/Audiveris/audiveris/releases) (auto-detected at `C:\Program Files\Audiveris\bin\Audiveris.bat` or `Audiveris.exe`).
- **macOS**: `brew install --cask audiveris` or `.dmg` installer (auto-detected at `/Applications/Audiveris.app/Contents/MacOS/Audiveris`).
- **Linux**: Install `.deb`/`.rpm` package from Audiveris Releases (auto-detected at `/usr/bin/audiveris` or `/opt/audiveris/bin/Audiveris`).

## Configuration (`Settings → Properties`)

- `music.abc2midiPath`: Full path to your `abc2midi` executable (auto-detected if blank).
- `music.audiverisPath`: Full path to your Audiveris CLI executable (auto-detected if blank).
- `music.pdfImportEngine`: `AUTO` (Audiveris if installed, else Vision AI), `AUDIVERIS`, or `VISION_LLM`.
- `music.defaultInstrument`: Default General MIDI instrument for Music Studio.
- `music.defaultTempo`: Default tempo in BPM.
- `music.defaultKey`: Default key signature.
