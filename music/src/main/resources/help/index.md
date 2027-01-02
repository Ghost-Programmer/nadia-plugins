# Music Plugin

Compose original music with the **Musician** staff specialist in **ABC Notation**, preview musical staves directly in Nadia's Markdown preview, choose General MIDI instruments, and play compositions aloud via `abc2midi` and `javax.sound.midi`.

## Features

- **Musician Staff Specialist (`@Musician`)**: Composes original melodies, harmonies, and multi-voice arrangements in ABC Notation (v2.1) honoring any instruments specified in your prompt.
- **Markdown Sheet Music Preview**: Any fenced ` ```abc ` block in Chat, Markdown Document Preview, or Music Studio renders as crisp SVG musical staves (powered by `abcjs`) with an inline Play/Stop button and instrument selector.
- **Music Studio Workspace**: Dockable window (`♪ Music Studio`) featuring:
  - Prompt Composer with multi-instrument picker that embeds selected General MIDI instruments (`%%MIDI program <N>`) directly into the prompt sent to `@Musician`.
  - Split ABC Notation code editor, live pageable musical staves preview, and side-by-side **Original Sheet Image** tab for proofreading imported PDFs/images.
  - **Import PDF / Image (`.pdf`, `.png`, `.jpg`)**: Rasterizes sheet music PDFs or images and transcribes them page-by-page into ABC Notation via `@Musician` Vision AI (supports drag-and-drop and `importSheetMusic` tool).
  - Play/Stop via `abc2midi` + `javax.sound.midi` (with live progress bar and automatic pure-Java `javax.sound.midi` fallback if `abc2midi` is not installed).
  - Save `.abc`, Save `.md`, and Export `.mid`.

## Configuration

In **Settings → Properties**, you can optionally configure:
- `music.abc2midiPath`: Full path to your `abc2midi` executable (auto-detected from `PATH` and common install locations if left blank).
- `music.defaultInstrument`: Default General MIDI instrument for Music Studio.
- `music.defaultTempo`: Default tempo in BPM.
- `music.defaultKey`: Default key signature.
