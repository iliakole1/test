#!/usr/bin/env python3
"""Turns MusicToys' Inductor voices (Mellotron tapes and vintage keys) into
Rompler packs under app/src/main/assets/roms/mt-<id>/.

    python3 scripts/import_musictoys_voices.py /path/to/MusicToys

Inductor keeps one Ogg Vorbis file per note (webtoy/Inductor/samples/<id>/<midi>.ogg).
To keep the APK small this takes about every third note and lets the
Rompler stretch each sample over its neighbours (+-1 semitone), which is
inaudible on these sounds. Each pack's .sfz header carries the voice's
category and its reverb, which the app applies when the voice is picked:

    // foldkeys: category=Mellotron reverb=38 revtime=55

The samples' licence is whatever MusicToys has for them: check before
publishing an APK built with them.
"""
import pathlib
import re
import shutil
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = ROOT / "app/src/main/assets/roms"
STEP = 3

# id: (name, category, attack s, release s, reverb mix 0-1023, reverb time 0-1023)
# Tape voices are the Mellotron: a short release like a tape lifting off the
# head, and a generous room. Pianos ring and get less reverb.
TAPE = "Mellotron"
KEYS = "Vintage keys"
VOICES = {
    "m300a": ("M300 Strings A", TAPE, 0.02, 0.18, 330, 560),
    "m300b": ("M300 Strings B", TAPE, 0.02, 0.18, 330, 560),
    "strings": ("String Section", TAPE, 0.03, 0.22, 330, 600),
    "violins": ("MK2 Violins", TAPE, 0.02, 0.20, 360, 600),
    "cello": ("Solo Cello", TAPE, 0.03, 0.20, 260, 500),
    "orchestra": ("Orchestra", TAPE, 0.03, 0.25, 360, 650),
    "flute": ("MK2 Flute", TAPE, 0.02, 0.15, 380, 620),
    "woodwinds": ("Woodwinds", TAPE, 0.02, 0.15, 300, 520),
    "bassoon": ("Bassoon", TAPE, 0.02, 0.12, 220, 450),
    "mk2brass": ("MK2 Brass", TAPE, 0.01, 0.15, 260, 480),
    "m300brass": ("M300 Brass", TAPE, 0.01, 0.15, 260, 480),
    "trumpet": ("Trumpet", TAPE, 0.01, 0.12, 240, 450),
    "trombone": ("Trombone", TAPE, 0.01, 0.12, 240, 450),
    "mixedbrass": ("Mixed Brass", TAPE, 0.01, 0.15, 260, 480),
    "brasscombo": ("Trombone & Trumpet", TAPE, 0.01, 0.15, 260, 480),
    "tenorsax": ("Tenor Sax", TAPE, 0.01, 0.12, 220, 450),
    "duosax": ("Tenor & Alto Sax", TAPE, 0.01, 0.12, 220, 450),
    "churchorgan": ("Church Organ", TAPE, 0.02, 0.25, 420, 760),
    "pipeorgan": ("Pipe Organ", TAPE, 0.02, 0.30, 460, 820),
    "accordion": ("Italian Accordion", TAPE, 0.01, 0.10, 180, 400),
    "vibes": ("Tape Vibes", TAPE, 0.005, 0.60, 320, 600),
    "choir": ("8-Voice Choir", TAPE, 0.04, 0.30, 420, 720),
    "femalechoir": ("Female Choir", TAPE, 0.04, 0.30, 420, 720),
    "boyschoir": ("Boys Choir", TAPE, 0.04, 0.30, 420, 720),
    "grandpiano": ("Splendid Grand", KEYS, 0.002, 0.45, 200, 520),
    "cp80": ("Yamaha CP-80", KEYS, 0.002, 0.35, 160, 420),
    "pianet": ("Pianet-T", KEYS, 0.002, 0.20, 140, 380),
    "rhodes": ("Fender Rhodes", KEYS, 0.002, 0.40, 180, 440),
}


def main():
    mt = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT.parent / "musictoys"
    src_root = mt / "webtoy/Inductor/samples"
    total = 0
    for vid, (name, cat, atk, rel, rev, revt) in VOICES.items():
        src = src_root / vid
        notes = sorted(int(m.group(1)) for f in src.glob("*.ogg") if (m := re.fullmatch(r"(\d+)\.ogg", f.name)))
        if not notes:
            print(f"skip {vid}: no samples")
            continue
        picked = [notes[0]]
        for n in notes[1:]:
            if n - picked[-1] >= STEP:
                picked.append(n)
        if picked[-1] != notes[-1] and notes[-1] - picked[-1] >= 2:
            picked.append(notes[-1])

        pack = OUT / f"mt-{vid}"
        if pack.exists():
            shutil.rmtree(pack)
        (pack / "samples").mkdir(parents=True)
        lines = [
            f"// {name}: from MusicToys Inductor, imported by scripts/import_musictoys_voices.py",
            f"// foldkeys: category={cat.replace(' ', '_')} reverb={rev} revtime={revt}",
            "<control> default_path=samples/",
            f"<global> loop_mode=no_loop ampeg_attack={atk} ampeg_release={rel}",
        ]
        for i, n in enumerate(picked):
            shutil.copyfile(src / f"{n}.ogg", pack / "samples" / f"{n}.ogg")
            total += (src / f"{n}.ogg").stat().st_size
            lo = 0 if i == 0 else (picked[i - 1] + n) // 2 + 1
            hi = 127 if i == len(picked) - 1 else (n + picked[i + 1]) // 2
            lines.append(f"<region> sample={n}.ogg lokey={lo} hikey={hi} pitch_keycenter={n}")
        (pack / f"{name}.sfz").write_text("\n".join(lines) + "\n")
        print(f"{vid:12s} {len(picked):2d} samples  {name}")
    print(f"total {total / 1e6:.1f} MB")


if __name__ == "__main__":
    main()
