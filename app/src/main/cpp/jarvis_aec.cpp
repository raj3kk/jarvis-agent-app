// 1.36.0 — thin JNI wrapper over AecCore (aec_core.h).
// All logic lives in the core (host-testable); this file only
// translates between Java arrays and native handles. A handle is
// a raw AecCore* cast to jlong; the Kotlin side (AecNative)
// owns its lifetime (create -> destroy exactly once).
//
// Every entry point is exception-safe: a null handle or a short
// array degrades to a pass-through copy (mic returned unchanged)
// instead of crashing — the AEC path must never kill a turn.
#include <jni.h>

#include <cstdint>
#include <cstring>
#include <new> // std::nothrow (the NDK's libc++ does not pull it in
               // transitively; host g++ did — CI 47829570430 caught it)

#include "aec_core.h"

namespace {

AecCore* toCore(jlong handle) {
    if (handle == 0) return nullptr;
    return reinterpret_cast<AecCore*>(handle);
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_jarvis_autonomous_voice_AecNative_nativeCreate(JNIEnv* env, jclass) {
    (void)env;
    AecCore* core = new (std::nothrow) AecCore();
    if (core == nullptr || !core->ok()) {
        delete core;
        return 0;
    }
    return reinterpret_cast<jlong>(core);
}

JNIEXPORT void JNICALL
Java_com_jarvis_autonomous_voice_AecNative_nativeFeedFarEnd(
        JNIEnv* env, jclass, jlong handle, jshortArray farEnd,
        jint sampleRateHz) {
    AecCore* core = toCore(handle);
    if (core == nullptr || farEnd == nullptr) return;
    const jsize count = env->GetArrayLength(farEnd);
    if (count <= 0) return;
    jshort* samples = env->GetShortArrayElements(farEnd, nullptr);
    if (samples == nullptr) return;
    core->feedFarEnd(
        reinterpret_cast<const int16_t*>(samples),
        static_cast<int>(count), static_cast<int>(sampleRateHz));
    env->ReleaseShortArrayElements(farEnd, samples, JNI_ABORT);
}

JNIEXPORT jshortArray JNICALL
Java_com_jarvis_autonomous_voice_AecNative_nativeProcessFrame(
        JNIEnv* env, jclass, jlong handle, jshortArray mic) {
    AecCore* core = toCore(handle);
    jshortArray out = env->NewShortArray(AecCore::kFrameSize);
    if (out == nullptr) return nullptr;
    if (core == nullptr || mic == nullptr ||
        env->GetArrayLength(mic) < AecCore::kFrameSize) {
        // Pass-through: copy what we got (or silence) so the
        // caller still gets a full frame.
        if (mic != nullptr) {
            const jsize n = env->GetArrayLength(mic);
            const jsize copy = n < AecCore::kFrameSize ? n : AecCore::kFrameSize;
            if (copy > 0) {
                jshort* in = env->GetShortArrayElements(mic, nullptr);
                if (in != nullptr) {
                    env->SetShortArrayRegion(out, 0, copy, in);
                    env->ReleaseShortArrayElements(mic, in, JNI_ABORT);
                }
            }
        }
        return out;
    }
    jshort* micSamples = env->GetShortArrayElements(mic, nullptr);
    if (micSamples == nullptr) return out;
    int16_t cleaned[AecCore::kFrameSize];
    core->processFrame(
        reinterpret_cast<const int16_t*>(micSamples), cleaned);
    env->ReleaseShortArrayElements(mic, micSamples, JNI_ABORT);
    env->SetShortArrayRegion(
        out, 0, AecCore::kFrameSize,
        reinterpret_cast<const jshort*>(cleaned));
    return out;
}

JNIEXPORT void JNICALL
Java_com_jarvis_autonomous_voice_AecNative_nativeDestroy(
        JNIEnv* env, jclass, jlong handle) {
    (void)env;
    delete toCore(handle);
}

} // extern "C"
