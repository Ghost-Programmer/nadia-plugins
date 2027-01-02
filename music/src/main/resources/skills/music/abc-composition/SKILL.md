---
name: AbcCompositionSkill
description: Composing original music in valid ABC Notation (v2.1) with General MIDI %%MIDI program instrument assignments, multi-voice ensembles, key signatures, time signatures, and idiomatic ranges.
tools: [listMidiInstruments, validateAbcNotation, saveAbcScore, importSheetMusic, openMusicStudio]
---

# ABC Notation Composition Skill

## 1. Required ABC 2.1 Header Structure

Every ABC composition MUST start with these standard headers in order:

```abc
X:1
T:Title of the Piece
C:Musician (Nadia)
M:4/4
L:1/8
Q:1/4=120
K:C
%%MIDI program 0
```

- `X:` — Reference tune number (`1`).
- `T:` — Descriptive original title.
- `C:` — Composer attribution.
- `M:` — Time signature (`4/4`, `3/4`, `6/8`, `2/4`, etc.).
- `L:` — Unit note length (`1/8` or `1/4`).
- `Q:` — Tempo (`Q:1/4=120`).
- `K:` — Key signature (MUST be the last header before music body; e.g., `C`, `G`, `D`, `Am`, `Dm`, `Bb`).
- `%%MIDI program <N>` — 0-based General MIDI instrument program (`0..127`).

## 2. Common General MIDI Program Numbers

- `0` Acoustic Grand Piano | `4` Electric Piano | `6` Harpsichord
- `19` Church Organ | `21` Accordion
- `24` Acoustic Guitar (Nylon) | `25` Acoustic Guitar (Steel) | `26` Jazz Electric Guitar
- `32` Acoustic Bass | `33` Electric Bass (Finger)
- `40` Violin | `41` Viola | `42` Cello | `46` Orchestral Harp | `48` String Ensemble
- `52` Choir Aahs | `56` Trumpet | `57` Trombone | `60` French Horn
- `65` Alto Sax | `66` Tenor Sax | `68` Oboe | `71` Clarinet | `73` Flute
- `105` Banjo | `109` Bagpipe | `110` Fiddle

Call `listMidiInstruments` for the full curated catalog.

## 3. Multi-Voice Ensemble Notation

When multiple instruments are requested, declare each voice with its own clef and `%%MIDI program`:

```abc
X:1
T:Evening Duet
C:Musician (Nadia)
M:3/4
L:1/8
Q:1/4=104
K:G
V:1 name="Violin" clef=treble
%%MIDI program 40
| G2 B2 d2 | g4 f2 | e2 d2 B2 | A6 |
V:2 name="Cello" clef=bass
%%MIDI program 42
| G,4 B,2 | D4 D,2 | C,4 G,2 | D,6 |
```

## 4. Pitch & Rhythm Rules

- Middle C octave: `C D E F G A B` (C4–B4).
- Upper octave: `c d e f g a b` (C5–B5); add `'` for each higher octave (`c'`).
- Lower octave: add `,` for each lower octave (`G,`, `C,,`).
- Accidentals: `^` sharp, `_` flat, `=` natural.
- Durations: `C2` (double `L:`), `C/` (half `L:`), `C3/2` (dotted), `z2` (rest).
- Chords: `[CEG]2`.
- Always wrap the final score in a Markdown ` ```abc ` fenced code block.
