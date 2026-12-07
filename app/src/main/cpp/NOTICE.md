# Native AEC — vendored third-party code

`speexdsp/` is SpeexDSP 1.2.1, vendored from the upstream release
tarball (https://www.speex.org/downloads/ — `speexdsp-1.2.1.tar.gz`,
SHA-256 `8c777343e4a6399569c72abc38a95b24db56882c83dbdb6c6424a5f4aeb54d3d`).
Only the echo-canceller / resampler sources are
included (`mdf.c`, `resample.c` + their FFT and
support files); `preprocess.c` (denoise — measured to eat steady
tones, see `aec_core.cpp`), `jitter.c` and the `test*.c` programs
are NOT vendored. The files are unmodified except for the two generated
headers this tree provides by hand (see below).

License: BSD-3-Clause (Xiph.org Foundation) — full text in
`speexdsp/speexdsp-COPYING` (copied from the tarball). The
copyright notices inside each vendored file are intact.

Hand-written headers (not upstream — upstream generates them
with `./configure`, which this tree never runs):

- `config.h` — float build, stdint/stdlib/string available,
  `USE_KISS_FFT`, no SIMD, no VLAs.
- `speexdsp/include/speex/speexdsp_config_types.h` — stdint
  typedefs, spelled out from `speexdsp_config_types.h.in`.
