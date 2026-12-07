/* Hand-written config for the vendored SpeexDSP 1.2.1 float build.
 * Upstream generates this with ./configure; this tree never runs
 * it, so the values are fixed here. The app builds SpeexDSP as
 * FLOATING_POINT (the NDK target has a hardware FPU; the fixed-
 * point path is for DSPs without one). VAR_ARRAYS is deliberately
 * NOT defined: the C sources use the conservative non-VLA
 * fallback branches. No SIMD (no USE_SSE/USE_NEON): the generic
 * C fallback runs on every arm64 device identically — the AEC
 * must behave the same on all Android mobiles, not just one
 * model's CPU features. */
#ifndef JARVIS_AEC_CONFIG_H
#define JARVIS_AEC_CONFIG_H

#define FLOATING_POINT 1
#define HAVE_STDINT_H 1
#define HAVE_STDLIB_H 1
#define HAVE_STRING_H 1
#define HAVE_SYS_TYPES_H 1
#define SIZEOF_SHORT 2
#define SIZEOF_INT 4
#define USE_KISS_FFT 1
#define EXPORT

#endif /* JARVIS_AEC_CONFIG_H */
