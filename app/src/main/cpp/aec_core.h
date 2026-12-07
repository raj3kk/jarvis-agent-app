// 1.36.0 — real on-device acoustic echo cancellation (SpeexDSP).
//
// Plain C++ core: NO JNI, NO Android headers, so the exact code
// that ships in the APK compiles and runs on the host too (see
// work/1.36.0/host-test/ — synthetic echo-reduction test).
// The JNI wrapper (jarvis_aec.cpp) is a thin translation layer
// over this class.
//
// Pipeline: mic frame (160 samples @ 16 kHz) + far-end reference
// (Swara PCM, resampled to 16 kHz) -> speex_echo_cancellation ->
// cleaned 160-sample frame. NO denoise/preprocess stage: the
// Speex denoiser was measured on the host test to attenuate a
// steady tone by ~11 dB (it learns stationary signals as noise)
// — an unacceptable risk to real speech for an unproven benefit.
// The echo canceller alone is the deliverable; the recognizer
// does its own front-end processing.
// The far-end reference arrives at the TTS rate (24 kHz) and at
// TTS-buffer granularity, so it is resampled and held in a ring
// buffer; processFrame() pulls exactly one frame from it (zeros
// when starved — the canceller treats silence as no echo, which
// is correct: no far-end audio means nothing to cancel).
//
// Threading: ONE writer thread calls feedFarEnd()/processFrame()
// (the Kotlin pipeline guarantees single-threaded access); the
// ring buffer is NOT internally synchronised.
#ifndef JARVIS_AEC_CORE_H
#define JARVIS_AEC_CORE_H

#include <cstddef>
#include <cstdint>

class AecCore {
public:
    static constexpr int kSampleRateHz = 16000;
    static constexpr int kFrameSize = 160;          // 10 ms @ 16 kHz
    static constexpr int kFilterLength = 2048;      // 128 ms tail
    // Ring holds 1 s of far-end reference; older samples are
    // dropped (a reference older than the echo tail is useless).
    static constexpr int kFarEndRingSize = 16000;

    AecCore();
    ~AecCore();

    AecCore(const AecCore&) = delete;
    AecCore& operator=(const AecCore&) = delete;

    bool ok() const { return ok_; }

    // Far-end PCM (Swara TTS output). sampleRateHz is the rate
    // the samples arrive at (24 kHz from the decoder); channels
    // is 1 or 2 (the Kotlin side downmixes stereo to mono, so
    // this normally sees 1 — the parameter is a safety net).
    void feedFarEnd(const int16_t* samples, int count, int sampleRateHz);

    // One mic frame in, one cleaned frame out. out must hold
    // kFrameSize int16 samples. Never throws.
    void processFrame(const int16_t* mic, int16_t* out);

    // Diagnostics (host test + JNI): how many far-end samples
    // were dropped because the ring was full, and how many
    // process calls ran with a starved (empty) reference.
    int farEndDropped() const { return farEndDropped_; }
    int starvedFrames() const { return starvedFrames_; }

private:
    struct Impl;
    Impl* impl_;
    bool ok_ = false;
    int farEndDropped_ = 0;
    int starvedFrames_ = 0;
};

#endif // JARVIS_AEC_CORE_H
