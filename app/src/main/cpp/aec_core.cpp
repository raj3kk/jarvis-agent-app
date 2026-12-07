// 1.36.0 — SpeexDSP AEC core implementation (see aec_core.h).
//
// Notes on the Speex calls:
// - speex_echo_state_init(frame_size=160, filter_length=2048):
//   2048 taps @ 16 kHz = 128 ms of tail. That covers the
//   AudioTrack -> speaker -> mic path (speaker + room + the
//   AudioTrack write-ahead) on a phone held in the hand; a
//   longer tail costs CPU per frame for no measured gain here.
// - speex_resampler_init(1, in_rate, 16000, quality=3):
//   quality 3 (VOIP) is plenty for a far-end REFERENCE (it is
//   never heard, only subtracted); quality 0 would alias, 10
//   would burn CPU for nothing. The resampler is recreated
//   when the incoming rate changes (Swara is always 24 kHz;
//   the recreate path is defence, not an expected event).
// - The far-end ring is a plain circular buffer of 16-bit
//   samples at 16 kHz. processFrame() reads exactly one frame
//   from the head (advancing it); feedFarEnd() writes at the
//   tail, dropping the OLDEST samples when full (a stale
//   reference is worse than a short one — the echo canceller
//   adapts to the current tail, not to history).
#include "aec_core.h"

#include <algorithm>
#include <cstring>

#include <speex/speex_echo.h>
#include <speex/speex_resampler.h>

struct AecCore::Impl {
    SpeexEchoState* echo = nullptr;
    SpeexResamplerState* resampler = nullptr;
    int resamplerInRate = 0;
    // Far-end ring (16 kHz mono int16).
    int16_t ring[AecCore::kFarEndRingSize];
    int ringHead = 0;  // read position (oldest sample)
    int ringCount = 0; // samples currently held
    // Scratch buffers, sized for one frame / one resample chunk.
    // NOTE: the Speex echo API takes spx_int16_t samples even in
    // the FLOAT build (it converts internally) — these are int16,
    // not float, on purpose.
    int16_t micS[kFrameSize];
    int16_t refS[kFrameSize];
    int16_t outS[kFrameSize];
    int16_t resampled[4096];
};

AecCore::AecCore() : impl_(new Impl()) {
    impl_->echo = speex_echo_state_init(kFrameSize, kFilterLength);
    if (impl_->echo == nullptr) return;
    // NOTE: no speex_preprocess stage. The denoiser was measured
    // on the host test to attenuate a steady tone by ~11 dB
    // (it learns stationary signals as noise) — that is an
    // unacceptable risk to real speech for an unproven benefit.
    // The echo canceller alone is the deliverable; noise
    // suppression, if ever wanted, needs a real-speech test
    // first. The recognizer does its own front-end processing.
    ok_ = true;
}

AecCore::~AecCore() {
    if (impl_ == nullptr) return;
    if (impl_->echo != nullptr) speex_echo_state_destroy(impl_->echo);
    if (impl_->resampler != nullptr) speex_resampler_destroy(impl_->resampler);
    delete impl_;
}

void AecCore::feedFarEnd(const int16_t* samples, int count, int sampleRateHz) {
    if (!ok_ || samples == nullptr || count <= 0) return;
    if (sampleRateHz <= 0) sampleRateHz = kSampleRateHz;
    // (Re)create the resampler for the incoming rate. Equal
    // rates still go through it (pass-through cost ~nil) so
    // there is exactly one resample path, not two.
    if (impl_->resampler == nullptr || impl_->resamplerInRate != sampleRateHz) {
        if (impl_->resampler != nullptr) speex_resampler_destroy(impl_->resampler);
        int err = 0;
        impl_->resampler = speex_resampler_init(
            1, static_cast<spx_uint32_t>(sampleRateHz),
            static_cast<spx_uint32_t>(kSampleRateHz), 3, &err);
        if (impl_->resampler == nullptr || err != 0) {
            if (impl_->resampler != nullptr) {
                speex_resampler_destroy(impl_->resampler);
                impl_->resampler = nullptr;
            }
            impl_->resamplerInRate = 0;
            return;
        }
        impl_->resamplerInRate = sampleRateHz;
    }
    // Resample in chunks (the resampler takes short arrays).
    int offset = 0;
    while (offset < count) {
        const int chunk = std::min(count - offset, 2048);
        spx_uint32_t inLen = static_cast<spx_uint32_t>(chunk);
        spx_uint32_t outLen = 4096;
        speex_resampler_process_int(
            impl_->resampler, 0, samples + offset, &inLen,
            impl_->resampled, &outLen);
        offset += static_cast<int>(inLen);
        // Append resampled output to the ring, dropping the
        // oldest samples when full.
        for (spx_uint32_t i = 0; i < outLen; i++) {
            if (impl_->ringCount == kFarEndRingSize) {
                impl_->ringHead = (impl_->ringHead + 1) % kFarEndRingSize;
                impl_->ringCount--;
                farEndDropped_++;
            }
            const int tail = (impl_->ringHead + impl_->ringCount) % kFarEndRingSize;
            impl_->ring[tail] = impl_->resampled[i];
            impl_->ringCount++;
        }
        if (inLen == 0 && outLen == 0) break;  // no progress guard
    }
}

void AecCore::processFrame(const int16_t* mic, int16_t* out) {
    if (!ok_ || mic == nullptr || out == nullptr) {
        if (out != nullptr && mic != nullptr) {
            std::memcpy(out, mic, kFrameSize * sizeof(int16_t));
        }
        return;
    }
    // Pull exactly one frame of far-end reference from the ring;
    // starved tail = silence (no echo to cancel in that window).
    // The echo API takes int16 samples even in the FLOAT build
    // (Speex converts internally) — no float buffers.
    bool starved = false;
    for (int i = 0; i < kFrameSize; i++) {
        if (impl_->ringCount > 0) {
            impl_->refS[i] = impl_->ring[impl_->ringHead];
            impl_->ringHead = (impl_->ringHead + 1) % kFarEndRingSize;
            impl_->ringCount--;
        } else {
            impl_->refS[i] = 0;
            starved = true;
        }
        impl_->micS[i] = mic[i];
    }
    if (starved) starvedFrames_++;
    speex_echo_cancellation(impl_->echo, impl_->micS, impl_->refS, impl_->outS);
    std::memcpy(out, impl_->outS, kFrameSize * sizeof(int16_t));
}
