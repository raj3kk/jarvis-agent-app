package com.jarvis.autonomous.shizuku;

// 1.25.0 (Shizuku): the privileged shell runner. This interface is
// implemented by ShizukuShellService, which the Shizuku server loads
// directly from this APK (via classLoader) and runs in a separate
// process as the shell identity (UID 2000 on a non-root phone, UID 0
// on a rooted phone). The app process talks to it over Binder.
//
// Transaction ids are explicit (AIDL ids are transactionCode -
// FIRST_CALL_TRANSACTION(1); when one method has an explicit id, all
// of them must — this mirrors the Shizuku demo's IUserService.aidl).
interface IShizukuShellService {
    // Reserved by the Shizuku server: transaction 16777115
    // == 16777114 + FIRST_CALL_TRANSACTION. The server sends this
    // (oneway) when the service is removed; the implementation must
    // terminate the process (System.exit).
    void destroy() = 16777114;

    // User-defined exit: same as destroy().
    void exit() = 1;

    // Runs `sh -c <command>` in the shell-uid process. Returns a
    // Bundle with "code" (int: the process exit code; 124 = timeout,
    // 127 = spawn failure), "out" (String: stdout), "err" (String:
    // stderr). The call blocks until the command finishes or
    // timeoutMs elapses; the caller serialises calls with a Mutex
    // (the service is single-flight).
    Bundle exec(String command, int timeoutMs) = 2;

    // 1.26.0 (M0 probe P3): asks the hidden
    // AudioManager.isPstnCallAudioInterceptable() in THIS process
    // (the shell UID holds the CALL_AUDIO_INTERCEPTION permission).
    // Returns a Bundle with "supported" (boolean: the hidden API
    // could be called at all), "interceptable" (boolean: the system
    // says a call-audio tap is possible), "error" (String: why not,
    // when supported is false). The probe treats supported=false as
    // UNKNOWN — never as a pass, never as a fail.
    Bundle isCallAudioInterceptable() = 3;

    // 1.64.0 (call receive — Mika route): the two-way call-audio
    // engine, hosted in THIS shell-uid process (Mika's Shizuku
    // transport — the same ShellService over a Shizuku UserService).
    // All five run in the shell process (uid 2000); the app never
    // opens the AudioRecord/AudioTrack itself.
    //
    // probeCallAudio(mode): Bundle with "ok" (boolean: this backend
    // can run here), "backend" (String: DIRECT / REDIRECT),
    // "interceptable" (boolean, redirect only), "error" (String).
    // mode: 0 = AUTO (try DIRECT then REDIRECT), 1 = DIRECT,
    // 2 = REDIRECT.
    Bundle probeCallAudio(int mode) = 4;

    // openCallAudio(mode, owner): starts the session and returns a
    // Bundle with "ok", "backend", "captureRate" (16000),
    // "playRate" (24000), "downlink" (ParcelFileDescriptor: caller
    // -> app, 16 kHz PCM16 mono), "uplink" (ParcelFileDescriptor:
    // app -> caller, 24 kHz PCM16 mono), "error". Fails with
    // "cellular_audio_not_ready" when AudioManager is not in
    // MODE_IN_CALL yet. Only one session at a time per owner.
    Bundle openCallAudio(int mode, String owner) = 5;

    // stopCallAudio(owner): stops the pump, closes both pipes,
    // releases the AudioRecord/AudioTrack. Returns "ok".
    Bundle stopCallAudio(String owner) = 6;

    // flushCallAudio(owner): drains the uplink pipe and re-primes
    // the track with silence (interrupt the AI mid-utterance).
    // Returns "ok".
    Bundle flushCallAudio(String owner) = 7;

    // callAudioStats(owner): Bundle with "active" (boolean),
    // "backend", "downBytes"/"upBytes" (long), "downStallMs",
    // "rebuilds" (int), "silenced" (boolean), "error".
    Bundle callAudioStats(String owner) = 8;
}
