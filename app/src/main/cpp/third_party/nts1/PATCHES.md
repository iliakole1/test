# Local patches to the vendored nts1-mkii-lab code

Everything here is copied unmodified from nts1-mkii-lab (commit in
`UPSTREAM_COMMIT`) except the lines below. Each one should go back upstream.

1. `units/modfx/ensemble/dsp.h`, `read()`: `i0` is now masked with
   `kLineSize - 1`. When `write_ - delay` is a tiny negative number, adding
   `kLineSize` rounds to exactly `kLineSize` in single precision and the read
   lands one sample past the right-hand delay line. AddressSanitizer caught it
   in `host/tests.cpp`. On the NTS-1 it reads one float past the SDRAM block.
2. `units/revfx/shimmer/dsp.h`, `readLine()`: same rounding case. FoldKeys no
   longer ships the shimmer reverb (replaced by a plain delay + reverb in
   `engine/Effects.h`), but the bug is still upstream and worth fixing there.
   (`pluck` and `common/shifter.h` already mask their index.)
