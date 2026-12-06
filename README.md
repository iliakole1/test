# FoldKeys

A playable instrument for the Galaxy Z Fold 7. Open the phone halfway, turn it
landscape (Flex mode), and the bottom half becomes a multi-touch keyboard of
piano-roll lanes. The top half holds the sound controls, with a live piano
roll against the hinge: the lanes carry on up the standing half, and every
note you play rises out of the fold as a bar.

Every sound engine is C++ running on a low-latency Oboe stream:

| Family | Instruments | Where it comes from |
|---|---|---|
| FM | **FM6** (6-operator FM, 8 presets), **PD8** (Casio CZ-style phase distortion) | `nts1-mkii-lab` |
| Keys | **E-Piano**, **Piano**, **Organ**, **PT-20** (the seven Casio tones) | `nts1-mkii-lab` |
| Synth | **Poly8** (subtractive), **Wave** (wavetable) | `nts1-mkii-lab` |
| Physical | **Pluck** (Karplus-Strong), **Flute** | `nts1-mkii-lab` |
| Rompler | Multisampled SFZ programs: four bundled packs, plus any SFZ folder you import | new |
| Sampler | One WAV of your own across the keyboard, with start point and loop region | new |

Master effects: the `ensemble` chorus from `nts1-mkii-lab`, then a plain stereo
delay (free or synced to the rhythm tempo, ping-pong) and a Freeverb-style
reverb (`engine/Effects.h`). Every voice sets its own envelope and reverb when
you pick it (`VoiceDefaults.kt`, or the `// foldkeys:` line in an SFZ).

Mellotron and vintage-keys voices come from MusicToys' Inductor
(`scripts/import_musictoys_voices.py`), as Ogg Vorbis, decoded by stb_vorbis.

## Why the nts1 code drops straight in

The NTS-1 units were written so their `dsp.h` never includes the logue SDK:
48 kHz, mono out, own voice pool, note callbacks. That is the same contract a
phone synth needs. `third_party/nts1/` is a plain copy (see `UPSTREAM_COMMIT`),
and `scripts/gen_logue_params.py` reads each unit's `header.c`, so parameter
ranges have one source of truth. Two small fixes are applied locally and
listed in `third_party/nts1/PATCHES.md`. They are real bugs that also affect
the hardware build, so they are worth sending upstream.

## Playing

- **Strike position = velocity.** Near you is loud, near the hinge is soft.
- **Slide up/down after the strike = expression.** It maps to tone on FM6/PD8/keys,
  shape on Poly8, and filter on Rompler/Sampler. It is measured from where you
  landed, so it starts neutral.
- **Slide sideways = glide** into the next lane (retriggers, glissando).
- **Drag the piano roll sideways** to move the keyboard's range.
- **Keys tab:** octave, lane count (8–48), scale highlight or **scale lock**
  (out-of-scale lanes disappear, so every lane is a right note), root, haptics.
- **USB/Bluetooth MIDI keyboards** play it too: notes, mod wheel → expression,
  pitch bend ±2.

Layouts: Flex (tabletop), book (hinge vertical), and flat. The flat layout is
used for the fully open inner screen and the cover screen.

## Layout of the code

```
app/src/main/cpp/
  engine/            platform-independent: Synth, instruments, sampler, SFZ, WAV
    Synth.*            event queue in, stereo out; frees programs off the audio thread
    LogueInstrument.h  wraps any nts1 dsp.h engine as an Instrument
    Instruments.cpp    the catalogue (one line per instrument)
    SamplerInstrument.* Rompler + Sampler voice engine (Hermite interp, loops, SVF)
    Sfz.*              SFZ v1 subset loader
  android/           Oboe stream + JNI only
  third_party/nts1/  vendored nts1-mkii-lab DSP
app/src/main/java/com/iliakole/foldkeys/
  fold/Posture.kt      WindowManager FoldingFeature → Tabletop / Book / Flat
  keys/LaneLayout.kt   shared lane geometry (scale lock lives here)
  keys/LaneKeyboard.kt the playing surface
  keys/NoteWaterfall.kt the live piano roll
  ui/                  panel, theme, posture-driven layout
  library/RomLibrary.kt bundled + imported SFZ, imported WAVs
  midi/MidiInput.kt
host/                tests + ROM baker, built natively with g++ (no Android needed)
```

## Build

Open the folder in Android Studio and run on the Fold. Versions are in
`gradle/libs.versions.toml` (AGP 9.2, Compose BOM 2026.08, Oboe 1.9.3,
compileSdk 37). The NDK and CMake 3.22.1 install from the SDK Manager on first
sync.

## Get the APK without Android Studio

Push this folder to a GitHub repo. `.github/workflows/build-apk.yml` builds a
debug APK on every push and attaches it to a release called **latest**. On the
phone, open the repo, then Releases, then tap `FoldKeys.apk`. Allow your browser
to install unknown apps when Android asks.

## Tests (no phone needed)

```
make -C host test   # all engines, presets, sampler tuning, SFZ parsing,
                    # ROM packs, loop seams, program swaps; runs under ASan+UBSan
make -C host bake   # re-render the bundled ROM packs from the nts1 engines
```

WAVs of every instrument land in `host/out/`, so you can listen without a device.

## Bundled ROMs

`assets/roms/baked-*` are rendered by `host/bake_rom.cpp` from the nts1 engines:
Rhodes, a looped jazz organ, FM bells and a looped PT-20 "Fantasy". There are
no third-party samples, so they are GPLv3 like the engines. For real multisampled
instruments, import any SFZ folder. These free libraries load:
Versilian Community Sample Library (CC0) and Salamander Grand Piano
(CC-BY). The importer copies the folder into app storage, so sample paths keep
working.

**SFZ support today:** key/velocity zones, round robin (`seq_*`), tune/transpose,
volume, offset/end, loops (from the opcode or the WAV `smpl` chunk), and the amp
envelope. Not yet supported: release triggers, filters per region, stereo
samples (they are summed to mono), FLAC/OGG.

## Next steps

1. **Per-note expression (MPE-style).** Bend and expression are global today.
   The lane keyboard already tracks every finger, so per-voice pitch slide is
   mainly an engine change.
2. **Save state:** the last instrument, preset, layout and FX between launches.
3. **Stereo sampler path**, and FLAC decoding for bigger libraries.
4. **Record a sample from the mic** straight into the Sampler.
5. **MusicToys Live Link**, so this can play the web toys and the toys can play it.
6. A **record/loop lane** on the piano roll: the roll already has every note with
   timestamps.

## License

GPLv3. The DSP comes from `nts1-mkii-lab`, which is GPLv3.
