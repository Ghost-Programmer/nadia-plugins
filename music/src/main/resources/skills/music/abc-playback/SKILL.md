---
name: AbcPlaybackSkill
description: Validating ABC notation scores, playing them aloud via abc2midi and javax.sound.midi with optional instrument overrides, and saving/exporting .abc, .md, and .mid files.
tools: [validateAbcNotation, playAbcMusic, stopAbcMusic, saveAbcScore, readAbcScore, exportAbcToMidi, openMusicStudio]
---

# ABC Playback & Export Skill

## 1. Workflow

1. **Validate**: Call `validateAbcNotation(abcNotation)` to verify `X:`, `T:`, `M:`, `K:`, `%%MIDI program`, and playable notes.
2. **Play**: Call `playAbcMusic(abcNotation, instrumentOverride)` to convert the ABC score via `abc2midi` (or the built-in `javax.sound.midi` fallback if `abc2midi` is not installed) and play it aloud through the JVM MIDI sequencer.
   - Leave `instrumentOverride` blank to honor the score's `%%MIDI program` directive(s).
   - Pass an instrument name (e.g., `"Violin"`, `"Acoustic Guitar (Nylon)"`) or GM number (`0..127`) to audition the score on a different instrument.
3. **Stop**: Call `stopAbcMusic()` to halt active playback immediately.
4. **Save & Export**:
   - Call `saveAbcScore(filePath, abcNotation, true)` to save a Markdown document with a fenced ` ```abc ` block that renders as musical staves in Nadia's Markdown preview.
   - Call `saveAbcScore(filePath, abcNotation, false)` to save a standalone `.abc` file.
   - Call `exportAbcToMidi(abcNotation, outputPath, instrumentOverride)` to generate a `.mid` Standard MIDI File.
