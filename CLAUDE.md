# Working in FoldKeys

Android app (Kotlin + Compose UI, C++ engine on Oboe) for the Galaxy Z Fold 7's
Flex mode. Read README.md for the map.

## Rules

- **engine/ has no Android headers.** It must build with `make -C host test`.
  Android-only code goes in `cpp/android/`. That split is what lets the host
  tests cover the code the app ships.
- **Audio thread:** no locks, no allocation, no freeing. Control threads post
  events through `Synth`; sample programs come back through `retired_` and are
  freed by `collectGarbage()`.
- **Vendored nts1 code is a copy, not a fork.** Change it only for bugs, record
  each change in `third_party/nts1/PATCHES.md`, and send it upstream.
- **Parameters come from header.c.** After touching a vendored unit, run
  `python3 scripts/gen_logue_params.py`. Do not hand-edit `logue_params.gen.h`.
- **Check by measuring, not by theory.** Add a host test for any DSP change
  (see `testLoopSeams` and `testSamplerTuning`). Passing host tests do not cover
  touch, latency or posture handling on the phone: say so when reporting.
- Bundled ROM packs are generated: change `host/bake_rom.cpp`, then run `make -C host bake`.
