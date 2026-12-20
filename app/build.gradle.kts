import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    // 1.12.0 FCM: applies app/google-services.json (Firebase project
    // omnijarvis-2bdd6, package com.jarvis.autonomous).
    id("com.google.gms.google-services")
}

// Production signing: if keystore.properties exists at the repo root
// (created in CI from GitHub Secrets, never committed — see .gitignore),
// use it. Otherwise fall back to the debug key so the APK stays
// installable, and the CI verify step labels it debug-signed.
// A debug-signed release must NOT be presented as production-signed:
// changing the key later forces users to uninstall/reinstall.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties()
val hasReleaseKeystore = keystorePropertiesFile.exists().also {
    if (it) keystorePropertiesFile.inputStream().use { stream -> keystoreProperties.load(stream) }
}

android {
    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                // keystore.properties lives at the REPO ROOT (CI writes it there),
                // so resolve storeFile against rootProject — plain file() would
                // look inside app/ and validateSigningRelease would fail.
                storeFile = rootProject.file(keystoreProperties["storeFile"] as String)
                storePassword = keystoreProperties["storePassword"] as String
                keyAlias = keystoreProperties["keyAlias"] as String
                keyPassword = keystoreProperties["keyPassword"] as String
            }
        }
    }

    namespace = "com.jarvis.autonomous"
    // 1.15.0 Gecko REMOVED (redesign R0): the checkAarMetadata
    // suppression left with the 160.x AARs. compileSdk stays 36
    // (no AC dep needs it any more; lowering it is a separate
    // decision, not churned into this release). The AGP 9.1 +
    // compileSdk 37 migration stays a deferred follow-up.
    compileSdk = 36

    defaultConfig {
        applicationId = "com.jarvis.autonomous"
        minSdk = 26
        targetSdk = 34
        versionCode = 190
        versionName = "2.4.0-PRO"

        // 2.0.3: AppAuth hataya — redirect scheme placeholder bhi gaya.

        // 1.20.0 (Gemma REMOVED, user order 2026-11-23): the on-device
        // Gemma model is gone entirely — no LiteRT-LM dep, no model
        // download, no HF token anywhere in the app or the workflow.
        // All chat runs on the cloud LLM only (Gemini BYOK).

        vectorDrawables {
            useSupportLibrary = true
        }

        // 1.4.12: ship native libs for arm64-v8a only.
        // ML Kit OCR still ships native code (the VAD engine AAR was
        // removed in 1.4.23-PRO step 2c; LiteRT-LM was removed in
        // 1.20.0), and the user's phone is arm64, so this does not
        // break it on the target device. It drops the x86_64
        // slice (emulator-only) and saves a few MB. CI GATE: if
        // the build fails with a missing-native-lib error, revert
        // this block first (keep both ABIs) before touching
        // anything else.
        ndk {
            // Release arm64 hi; emulator test ke liye -Pjarvis.abi=x86_64
            abiFilters += (project.findProperty("jarvis.abi") as String?) ?: "arm64-v8a"
        }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    }

    // 1.36.0 (AEC): native SpeexDSP echo canceller
    // (app/src/main/cpp/). The NDK/CMake versions are pinned
    // here AND installed by CI (see
    // .github/workflows/build-apk.yml) — the two must match, or
    // the build fails on a version skew instead of silently
    // using a different toolchain.
    ndkVersion = "27.2.12479018"
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildTypes {
        release {
            // 1.5.4-PRO: R8 on (keep-all app code — proguard-rules.pro
            // UNCHANGED, safe baseline; shrink sirf dependencies ka).
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // 2.3.2 D-12: signing fallback BAND — keystore na
            // mile to release debug key se chup-chaap sign nahi
            // hoga, build fail-loud hoga. Local dev ke liye
            // jaan-boojh kar -Pjarvis.debugSign=true dena padega
            // (CI kabhi nahi deta).
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                // Keystore nahi: signingConfig khaali chhodo,
                // neeche taskGraph gate release build ko
                // fail-loud karega (unit test nahi marega).
                null
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-DEBUG"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Kotlin 2.4: kotlinOptions.jvmTarget is an error — compilerOptions DSL only.
    kotlin {
        compilerOptions {
            jvmTarget = JvmTarget.JVM_17
        }
    }

    // 1.20.0: the Gemma/HF token note that lived here is deleted
    // with the on-device model — see defaultConfig above.
    buildFeatures {
        buildConfig = true
        compose = true
        // 1.25.0 (Shizuku): AIDL is REQUIRED for the Shizuku
        // UserService interface (IShizukuShellService.aidl). AGP 8.0+
        // ships with android.defaults.buildfeatures.aidl=false, so
        // without this line the aidl source set is silently ignored
        // and the generated IShizukuShellService.Stub does not exist.
        aidl = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            // 1.49.0 (P3 rebase): sherpa-onnx bundles its own
            // libonnxruntime.so AND onnxruntime-android 1.21.1 (1.40.0
            // M1 sentence-embeddings) ships the same path — without
            // this, mergeDebugNativeLibs fails on the duplicate
            // (CI run 48478630580). Both are the same onnxruntime C
            // library (the JNI API is stable across these versions);
            // keep the first copy.
            pickFirsts += "**/libonnxruntime.so"
        }
    }
}

dependencies {
    // 2.3.0: GeminiBrainSDK v1.0.0 (user ka apna SDK, 15,719 B,
    // SHA-256 a3a879de...410) — guest Gemini text lane, sirf
    // INTERNET permission jo pehle se hai. ProGuard keep AAR me hai.
    implementation(files("libs/GeminiBrainSDK-v1.0.0.aar"))
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.3")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Coroutines & Networking
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // 1.4.21 Agent Mode: encrypted storage for write-capable
    // provider tokens (GitHub PAT / Supabase PAT / Vercel token).
    // EncryptedSharedPreferences (MasterKey AES256_GCM) — the ONLY
    // new dependency in this build. If it ever fails to resolve,
    // the build FAILS loudly; there is deliberately NO fallback
    // to plain SharedPreferences for these tokens.
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    // 1.17.0 (R2 Trained Jarvis): ML Kit on-device text recognition
    // for photo ingestion (Latin + Devanagari). BUNDLED 16.0.1 both
    // scripts — the model ships inside the APK, so OCR works offline
    // at first use with no Play Services model download (the
    // unbundled Play-Services form is 19.0.2/19.0.1 and downloads on
    // first use, which can fail offline). Cost ~4 MB per script per
    // arch (~8 MB total on arm64-v8a); APK ~25 MB -> ~33 MB, well
    // under the 100 MB cap. Apache-2.0 (Google ML Kit, proprietary
    // models but free, no card). Task.await() comes from the
    // kotlinx-coroutines-play-services dep already in the tree.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:text-recognition-devanagari:16.0.1")

    // 1.68.0 (3D character, vc 133): Google Filament 1.75.1 +
    // gltfio-android + filament-utils-android (Apache-2.0) — the
    // real-time PBR engine that renders the bundled GLB
    // (src/main/assets/jarvis_3d.glb, ~1 MB, navy/gold character
    // approved 2026-12-11). Maven Central, minSdk 26 is fine
    // (Filament needs 21); single ABI arm64-v8a bounds the native
    // size to ~2–3 MB. No new permission (pure rendering). The HUD
    // does NOT use a second engine — it plays pre-rendered frames
    // (§1.5).
    // VERSION (recorded deviation from the spec's 1.81.1 pin):
    // Filament 1.76.0+ AARs carry minCompileSdk=37 (verified
    // from the AAR metadata of 1.76.0–1.81.1 — all three
    // artifacts), and this app stays on compileSdk 36 (the AGP
    // 9.1 + compileSdk 37 migration is a recorded deferred
    // follow-up above), so 1.81.1 fails CI at
    // :app:checkDebugAarMetadata. 1.75.1 is the newest 1.75.x
    // (minCompileSdk=1, verified) and its ModelViewer/Animator
    // API is identical for everything Jarvis3DCharacter uses
    // (loadModelGlb, transformToUnitCube, animator, render,
    // destroy, applyAnimation/applyCrossFade/updateBoneMatrices,
    // getAnimationCount/Name/Duration — verified from the
    // 1.75.1 sources jar). If the compileSdk 37 migration ever
    // lands, re-pin to the newest 1.81.x — never a second engine.
    implementation("com.google.android.filament:filament-android:1.75.1")
    implementation("com.google.android.filament:gltfio-android:1.75.1")
    implementation("com.google.android.filament:filament-utils-android:1.75.1")

    // 1.37.0 (YouTube Live v1): RootEncoder (pedroSG94, Apache-2.0)
    // — the on-device RTMP/RTMPS publisher (MediaCodec hardware
    // H.264/AAC). Verified live 2026-12-09 from GitHub tag 2.8.2:
    // coordinate com.github.pedroSG94.RootEncoder:library:2.8.2 via
    // JitPack (already configured in settings.gradle.kts); the
    // JitPack POM resolves and lists the transitive encoder/rtmp/
    // rtsp/srt/udp/whip/common 2.8.2 modules. Only the library
    // module is used (GenericStream + ScreenSource/Camera2Source +
    // BufferAudioSource) — no sample app, no RTSP/SRT server.
    // 1.53.0 (L2/L3 + camera): the same GenericStream is started
    // once per destination (YouTube + Facebook fan-out) and the
    // camera source is Camera2Source.
    // NOTE: its POM pulls kotlinx-coroutines-android 1.11.0, newer
    // than the app's 1.8.1 — Gradle resolves to the newest (1.11.0),
    // which is backward-compatible for the app's coroutines use;
    // CI is the proof (see BUILD_NOTES §6).
    implementation("com.github.pedroSG94.RootEncoder:library:2.8.2")
    // 1.42.0 (N7 translation): ML Kit Translate (offline, free,
    // proprietary-but-free on-device — same standing as the OCR
    // above; LibreTranslate is AGPL and needs a server, so it is
    // reference-only). Language packs download on first use
    // (Wi-Fi-only, one tap) — the app never bundles them. Language
    // Identification is the auto-detect path ("auto" source).
    // Versions are the latest stable on Google Maven, verified
    // live 2026-12-09 (translate 17.0.3, language-id 17.0.6).
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.mlkit:language-id:17.0.6")

    // 1.42.0 (N5 routines, location triggers): Play Services
    // Location — GeofencingClient only (hardware geofence, no
    // polling; no FusedLocationProviderClient, no continuous
    // tracking — a routine fires on enter/exit, nothing is ever
    // logged). Latest stable on Google Maven, verified live
    // 2026-12-09 (21.4.0).
    implementation("com.google.android.gms:play-services-location:21.4.0")
    // 1.46.0 (Memory M3 — OSS OCR + on-device PDF): ML Kit STAYS
    // shipped — the OSS path must prove equal on the Vivo first
    // (A/B record, OssOcrAbRecord). New OSS deps, all Apache-2.0:
    // - Tesseract4Android 4.9.0 (JitPack; bundles Tesseract 5.5.1 —
    //   the plan's "5.5.5" is the engine version, not the library
    //   version; Maven Central only has stale 4.1.1a). Screenshots /
    //   clean docs. Traineddata downloads at runtime (tessdata_fast).
    // - ONNX Runtime 1.21.1 (PaddleOCR PP-OCRv6 tiny det+rec — the
    //   official ppocr-sdk is source/AAR-only and needs OpenCV, so
    //   the pipeline is implemented directly on ORT here).
    // - PdfBox-Android 2.0.27.0 (on-device PDF text extraction —
    //   replaces the Vercel worker for text-layer PDFs).
    // API signatures verified by javap on the real AARs before
    // landing (see work/1.46.0/BUILD_NOTES.md §0).
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.21.1")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")

    // 1.15.0 (R0 Whop browser): androidx.webkit for
    // WebSettingsCompat.setUserAgentMetadata — desktop Client Hints
    // (Sec-CH-UA-Mobile: ?0) need it; a UA string alone is not
    // enough (the server keeps serving the mobile bundle).
    implementation("androidx.webkit:webkit:1.12.1")

    // 1.33.1: Chrome Custom Tabs for Google sign-in — Google
    // blocks sign-in inside a WebView (disallowed_useragent),
    // so sign-in URLs open in the system browser instead. No
    // WebView User-Agent spoofing anywhere.
    implementation("androidx.browser:browser:1.8.0")

    // 1.36.4: native Google Sign-In — Credential Manager (account
    // sheet + ID token) + Authorization API (server auth code for
    // the hub). Google blocks OAuth in a WebView; WhopClip defeats
    // that check by stripping "; wv" from the UA — Jarvis does NOT
    // replicate that. Versions are the latest stable on Google
    // Maven, verified live 2026-12-08 (credentials 1.7.0 is
    // alpha-only; googleid 1.2.1 and play-services-auth 22.0.0 are
    // the current releases). API signatures were verified by javap
    // against the AARs before landing (see BUILD_NOTES §6):
    // CredentialManager.getCredential(Context, GetCredentialRequest)
    // has NO Activity overload in 1.6.0 (the Activity is passed as
    // the Context); authorize() failures are ApiException, not
    // AuthorizationException (that class does not exist in
    // play-services-auth 22.0.0).
    implementation("androidx.credentials:credentials:1.6.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.6.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.2.1")
    implementation("com.google.android.gms:play-services-auth:22.0.0")

    // 1.15.0 (R0 Whop browser): DSBridge (MIT, wendux/DSBridge-Android
    // via JitPack) — the JobEngine's 1-method JS bridge (DWebView +
    // addJavascriptObject). Pinned to the master-HEAD commit
    // 22b19ffaf1 ("fix #85") — NOT the README's 3.0-SNAPSHOT: CI
    // 45132051346 PROVED the SNAPSHOT unresolvable (JitPack builds API
    // says master=Error; the 3.0.0 tag has a pom but NO aar). The
    // commit-pinned coordinate is verified live: JitPack builds API
    // "22b19ffaf1":"ok", pom 200 (1,397 B) + aar 200 (37,056 B).
    // The page-side half (dsbridge.js v3.1.3, MIT) is vendored in
    // app/src/main/assets/ and injected per page by the engine — no
    // CDN load at runtime. If CI ever fails to resolve this pinned
    // commit, the fallback is vendoring the AAR source — never a
    // second bridge implementation.
    // TRANSITIVE-DEPS FIX (CI 45135413509 + 45136651748): DSBridge's
    // pom depends on appcompat-v7:23.4.0, which pulls
    // support-v4:23.4.0 — whose android.support.v4.os.ResultReceiver
    // / INotificationSideChannel classes ALSO ship in
    // androidx.core:1.13.1, so :app:checkDebugDuplicateClasses fails.
    // Jetifier alone does NOT fix it (commit #6 PROVED it): those
    // AIDL classes are deliberately excluded from Jetifier rewriting
    // (their package is part of the Binder wire protocol), so the
    // duplicates survive in the original package. The fix is
    // exclusion: support-v4 + appcompat-v7 are BOTH excluded from
    // DSBridge (its classes reference ONLY android.support.v7.app
    // .AlertDialog + android.support.annotation.Keep — verified by
    // reading its classes.jar constant pool), and androidx.appcompat
    // is added directly below. Jetifier (gradle.properties) STAYS ON:
    // it rewrites DSBridge's AlertDialog/Keep references to the
    // androidx equivalents. A blanket exclude of com.android.support
    // would be wrong for the same reason as before — DWebView calls
    // AlertDialog.Builder at runtime.
    implementation("com.github.wendux:DSBridge-Android:22b19ffaf1") {
        exclude(group = "com.android.support", module = "support-v4")
        exclude(group = "com.android.support", module = "appcompat-v7")
    }
    // 1.15.0 (R0): AndroidX replacement for DSBridge's excluded
    // appcompat-v7 (its AlertDialog, rewritten by Jetifier, needs it).
    implementation("androidx.appcompat:appcompat:1.7.0")

    // 1.15.0 (R0 parity spec §5 #10): WorkManager backstop — the Vivo
    // kills background WebViews/services, so a periodic worker re-arms
    // the foreground service when a plan or browser job is pending.
    // 15-min minimum interval (WorkManager floor); the user must allow
    // the battery exemption once (already prompted, A-M8) or the OS
    // may still defer the worker — see BUILD_NOTES phone preconditions.
    implementation("androidx.work:work-runtime-ktx:2.9.0")

    // 1.36.10 (audit 0031 §3 gap #5): Health Connect client for
    // the cat-health-connect executor — 1.1.0 is the first
    // stable release (Oct 2025); the 1.2.0 alpha was deliberately
    // not taken. Read-only: SleepSessionRecord, StepsRecord,
    // ExerciseSessionRecord (no insert/update/delete anywhere).
    implementation("androidx.health.connect:connect-client:1.1.0")

    // 1.25.0 (Shizuku): lets Jarvis bind to the Shizuku app (already
    // installed on the user's phone) and run shell commands as the
    // ADB shell identity (UID 2000) — used to enable Jarvis's own
    // Accessibility service + Doze whitelist + standby bucket +
    // appops + pm grants with ONE tap, instead of the user tapping
    // through Settings. Shizuku is NOT bundled inside Jarvis: it is
    // a separate app with its own privileged server process, and it
    // cannot be embedded in another APK. Pinned 13.1.5 — the newest
    // artifact on Maven Central (verified 2026-11-25; server
    // v13.6.0). minSdk is 26, so the 13.1.0 desugaring requirement
    // (minSdk 23 only) does NOT apply. The provider AAR merges
    // moe.shizuku.manager.permission.API_V23 into the manifest
    // automatically — no manual <uses-permission> is needed.
    // See ShizukuManager.kt + SHIZUKU_SPEC.md (work/1.25.0/).
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    // 1.20.0: the on-device LLM dep (LiteRT-LM 0.18.0) was REMOVED
    // here with the Gemma model (user order 2026-11-23) — no
    // on-device engine remains. All chat is cloud-only (Gemini BYOK).
    // Localhost preview uses plain java.net ServerSocket (no dependency):
    // org.nanohttpd:nanohttpd:2.3.2 does not exist on Maven Central and
    // broke CI dependency resolution on 2026-11-02, so it is NOT used.

    // 1.19.0 (R4.4 AppAuth plumbing): AppAuth-Android, the reference
    // OAuth 2.0 / OIDC client for native apps (RFC 8252). Pinned
    // 0.11.1 — the current Maven Central release (Dec 2021; verified
    // 2026-11-23). Plumbing only: AuthorizationService +
    // AuthState + token vault (AppAuthClient.kt). NO provider is
    // configured — provider #2 stays DEFER (user provider name de
    // tabhi); the Google flow stays hub-mediated (GoogleClient).
    // AppAuth's manifest declares RedirectUriReceiverActivity with
    // the ${appAuthRedirectScheme} placeholder (defaultConfig above).
    // 2.0.3: AppAuthClient hataya (koi OAuth provider
    // kabhi configure nahi hua, Google hub-mediated
    // hai) — appauth dependency bhi gayi.

    // 1.12.0 FCM: kotlinx-coroutines-play-services provides the
    // `Task.await()` extension used by FcmTokenClient (Firebase token
    // fetch). Same version as kotlinx-coroutines-android (1.8.1).
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")

    // 1.12.0 FCM: Firebase Cloud Messaging for hub -> phone push
    // (data-only messages; the app renders the notification). Direct
    // pin, no BOM, so resolution cannot drift. google-services.json
    // (Firebase project omnijarvis-2bdd6) is client config, not a secret.
    implementation("com.google.firebase:firebase-messaging:24.0.0")

    // 1.40.0 (M1) local semantic memory: bge-small-en-v1.5 INT8
    // embedder (ONNX Runtime) + sqlite-vec vector store. Maven
    // Central, Apache-2.0. The model itself (~33 MB) is NEVER
    // bundled — it downloads on Wi-Fi only, resumable +
    // SHA-256-verified (see data/SemanticModelDownloader.kt).
    // Do NOT use sqlite-vec 0.1.10-alpha (ANN data-leak bugs
    // admitted) or Vec1 (pre-1.0). ksqlite 0.1.6 publishes both
    // debug + release AAR variants, so AGP selects the AAR (not
    // the plain JVM jar) for both build types.
    // NOTE: sentence-embeddings is pinned to v6, NOT v6.1 — the
    // README's install snippet says v6.1, but Maven Central only
    // publishes v6 and 0.0.6 (v6.1 was GitLab-Packages-only and
    // does not resolve; CI run 48330407728 failed on exactly
    // this). v6's SentenceEmbedding.init takes 7 params — the
    // 7th, normalizeEmbeddings, is REQUIRED (no default) and the
    // README's 6-arg example predates it; LocalEmbedder passes
    // normalizeEmbeddings = true (verified against the v6 tag
    // source + javap on the v6 AAR's classes.jar).
    implementation("io.gitlab.shubham0204:sentence-embeddings:v6")
    implementation("pw.binom.db:ksqlite:0.1.6")
    // 1.49.0 (P3, offline STT): sherpa-onnx + Moonshine Tiny
    // (Apache-2.0, plan §3.1 — offline FALLBACK, cloud STT stays
    // primary). 1.81.0 (vc146, GPL removal): pinned to v2.0.4 —
    // upstream 2.0.0 removed the GPL-3.0 phonemizer component
    // from the runtime; Jarvis uses only OfflineRecognizer
    // (Moonshine config unchanged in 2.x), so offline STT keeps
    // working with no GPL code in the APK. JitPack repo is
    // already declared in
    // settings.gradle.kts (DSBridge). The AAR is self-contained
    // (static-linked onnxruntime — it bundles its own libonnxruntime.so,
    // which duplicates onnxruntime-android 1.21.1's copy; the packaging
    // jniLibs pickFirst above resolves the mergeDebugNativeLibs clash).
    // The MODEL is never bundled (see voice/OfflineSttPolicy —
    // ~118 MB, Wi-Fi-only download, SHA-256-verified). If CI ever
    // fails to resolve this pin, the fallback is the GitHub
    // release AAR — never a second STT engine.
    implementation("com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v2.0.4")

    // 1.7.1 (I1): unit tests for on-device document memory
    // (DocumentMemoryTest). JUnit4 for the pure search/chunk logic;
    // Robolectric so the file-backed store can be tested with a real
    // Context (filesDir) on the JVM — no emulator, no device.
    // 1.8.0 (I2): same JUnit4 covers the Talker/Executor protocol,
    // bus, dispatcher and reply policy (pure-Kotlin modules).
    // 2.0.5-PRO (vc170): Brain hybrid — embedded Automation Brain
    // SDK AAR (v0.4.6, asal SHA256 1b711271...10dc4; andar bandha
    // webkit-1.12.1.jar hataya gaya kyunki app me wahi version pehle
    // se hai — duplicate class; repack SHA256 b1f17789...d655)
    // koi alag app nahi. ChatGPT/Flow/Gemini/AI Mode login+guest
    // lane phone ke background WebView se; executor BYOK rehta hai.
    // Manifest merge se BrainLoginActivity + BrainService +
    // FOREGROUND_SERVICE_DATA_SYNC + VIBRATE judte hain (baaki
    // permission pehle se hain). Licence kagaz abhi nahi hai —
    // bechne se pehle likhit adhikar chahiye (APP_NOTES 2.0.5).

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    testImplementation("org.robolectric:robolectric:4.11.1")
    // 1.14.0 (M-I-30): real org.json on the TEST classpath only.
    // android.jar's org.json is a stub that throws RuntimeException
    // ("Stub!") in local unit tests, so any test that builds a
    // JSONObject (CronJobClientTest) fails without this. The real jar
    // shadows the stub on the unit-test classpath; production code
    // still uses the device's org.json — nothing ships differently.
    testImplementation("org.json:json:20240303")
}


// 2.3.2 D-12: release APK bina production keystore ke bane
// hi nahi — debug-sign fallback band. Local dev jaan-boojh
// kar -Pjarvis.debugSign=true de to debug key lagegi (CI
// kabhi nahi deta). Unit test/debug build isse nahi rukte.
gradle.taskGraph.whenReady {
    val releaseKaam = allTasks.any {
        it.name.contains("Release") &&
            (it.name.startsWith("assemble") ||
                it.name.startsWith("package") ||
                it.name.startsWith("bundle"))
    }
    if (releaseKaam && !hasReleaseKeystore &&
        project.findProperty("jarvis.debugSign") != "true") {
        throw GradleException(
            "Release signing keystore nahi mila — debug " +
            "fallback band hai (2.3.2 D-12). " +
            "keystore.properties do, ya local dev ke liye " +
            "-Pjarvis.debugSign=true lagao.")
    }
    if (releaseKaam && !hasReleaseKeystore) {
        android.buildTypes.getByName("release").signingConfig =
            android.signingConfigs.getByName("debug")
    }
}
