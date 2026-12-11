package com.jarvis.autonomous.data

/**
 * 1.81.0-PRO (vc146) — licence attribution + privacy/terms/DPDP
 * surface. Pure Kotlin (JVM-testable); rendered by ui/LegalScreen
 * inside the Licence tab.
 *
 * GPL status: the offline-STT runtime was upgraded to the 2.x
 * line, which removed the GPL-3.0 phonemizer component upstream
 * (v2.0.0). Jarvis only uses the speech-recognition half, whose
 * API is unchanged, so no feature was removed. No GPL/AGPL
 * component is bundled; the release APK native/DEX scan is the
 * proof (FINAL_AUDIT_1.81.0.md).
 */
object LegalInfo {

    data class Attribution(
        val name: String,
        val licence: String,
        val note: String
    )

    /** Everything bundled in the APK (libraries + assets). */
    val BUNDLED: List<Attribution> = listOf(
        Attribution("AndroidX + Jetpack Compose + Material3", "Apache-2.0", "UI toolkit (Google)"),
        Attribution("Kotlin + kotlinx-coroutines", "Apache-2.0", "Language runtime (JetBrains)"),
        Attribution("OkHttp", "Apache-2.0", "HTTP client (Square)"),
        Attribution("AndroidX Security Crypto", "Apache-2.0", "Encrypted preferences"),
        Attribution("Google ML Kit (OCR, Translate, Language ID)", "Google ML Kit Terms", "On-device models, proprietary-but-free"),
        Attribution("Google Play Services (Location, Auth) + Firebase Messaging", "Google APIs Terms", "Geofence, sign-in, push"),
        Attribution("Filament + gltfio", "Apache-2.0", "3D character renderer (Google)"),
        Attribution("RootEncoder", "Apache-2.0", "Live streaming publisher"),
        Attribution("Tesseract4Android + Tesseract + Leptonica", "Apache-2.0 / BSD", "Offline OCR engine"),
        Attribution("ONNX Runtime", "MIT", "On-device model runtime (Microsoft)"),
        Attribution("PdfBox-Android", "Apache-2.0", "On-device PDF text extraction"),
        Attribution("DSBridge-Android + dsbridge.js", "MIT", "WebView JS bridge"),
        Attribution("AndroidX WebKit / Browser / Credentials / WorkManager / Health Connect", "Apache-2.0", "Platform libraries"),
        Attribution("Shizuku API", "Apache-2.0", "Optional shell bridge (separate app, not bundled)"),
        Attribution("AppAuth-Android", "Apache-2.0", "OAuth plumbing"),
        Attribution("sentence-embeddings + HF tokenizer", "Apache-2.0 / MIT", "Local semantic memory embedder"),
        Attribution("ksqlite + sqlite-vec + SQLite", "MIT / Apache-2.0 / Public Domain", "Vector store"),
        Attribution("sherpa-onnx 2.x (offline STT runtime)", "Apache-2.0", "Speech recognition; GPL phonemizer removed upstream in 2.0.0"),
        Attribution("kaldi-native-fbank + OpenFst (inside sherpa-onnx)", "Apache-2.0", "Audio features / FST"),
        Attribution("Eigen (inside sherpa-onnx)", "MPL-2.0", "Linear algebra headers"),
        Attribution("kissfft / utf8proc (inside sherpa-onnx)", "BSD-3-Clause / MIT", "FFT / Unicode"),
        Attribution("SpeexDSP", "BSD-style", "Echo cancellation (native, vendored)"),
        Attribution("Silero VAD model (bundled asset)", "MIT", "Voice activity detection"),
        Attribution("xterm.js (bundled asset)", "MIT", "Terminal view"),
        Attribution("Montserrat + Playfair Display fonts", "SIL OFL 1.1", "Bundled fonts; licence texts in assets/licenses"),
        Attribution("Jarvis 3D character (GLB asset)", "Own asset", "Bundled character model")
    )

    /** Downloaded at runtime only on user need — never in the APK. */
    val DOWNLOADABLE: List<Attribution> = listOf(
        Attribution("Moonshine Tiny int8 (offline STT model)", "MIT", "Wi-Fi download, SHA-256 verified"),
        Attribution("bge-small-en-v1.5 INT8 (embedder model)", "MIT", "Wi-Fi download, SHA-256 verified"),
        Attribution("PaddleOCR PP-OCRv6 tiny (OCR model)", "Apache-2.0", "Downloaded on first OCR use"),
        Attribution("Tesseract traineddata (tessdata_fast)", "Apache-2.0", "Downloaded on first OCR use"),
        Attribution("ML Kit language packs", "Google ML Kit Terms", "Downloaded on first translate use")
    )

    const val PRIVACY_TITLE = "Privacy — tumhara data kahan hai"
    val PRIVACY_LINES: List<String> = listOf(
        "Chat, memory summaries, documents aur settings pehle is phone par rehte hain (app-private storage).",
        "Jawab ke liye tumhari baat tumhari apni Gemini API key se Google ko jaati hai (BYOK) — Jarvis ka apna server tumhari chat nahi padhta.",
        "Hub (licence/skills server) par sirf licence, device pairing aur skill catalogue jaisi zaroori cheezein jaati hain.",
        "Seekhe hue kaam ke pattern hub par ja sakte hain — sirf kaam ka tareeka, kabhi personal details nahi (naam, number, OTP, password kabhi nahi). Licence tab se ye band bhi kar sakte ho.",
        "Password, OTP aur PIN Jarvis kabhi chat me nahi mangta aur kabhi khud nahi bharta — ye hamesha tumhare haath me hai.",
        "Paisa: payment hamesha tum khud confirm karke karte ho. Jarvis khud paisa nahi bhejta.",
        "Mic sirf tab sunta hai jab tum chalao; Jarvis apni awaaz khud nahi sunta."
    )

    const val TERMS_TITLE = "Terms — seedhi baat"
    val TERMS_LINES: List<String> = listOf(
        "Jarvis tumhara personal assistant hai — kaam tumhare kehne par, tumhare phone par karta hai.",
        "Galti ho sakti hai: bhejne, kharidne ya delete karne jaise kaam se pehle Jarvis confirm karega, aur final faisla tumhara hai.",
        "Kisi site ke niyam todne wala kaam Jarvis nahi karega (captcha tumhe khud solve karna hoga, nakli document kabhi nahi).",
        "Licence owner se milti hai; app bina licence ke bhi warn-only mode me chalta hai jab tak owner enforcement na bole.",
        "Update hamesha purane version ke upar install karo — uninstall karne se phone ka data ja sakta hai."
    )

    const val DPDP_TITLE = "DPDP — tumhare haq"
    val DPDP_LINES: List<String> = listOf(
        "Dekho: is phone par kya save hai, ye upar privacy me likha hai; Memory tab me summaries dikhte hain.",
        "Delete: neeche ke button se memory summaries (section-wise ya saari) turant delete kar sakte ho — count ke saath confirm hoga.",
        "Chat section delete karne se us section ki baat-cheet phone se hat jaati hai.",
        "Hub par gaya pattern-data band karna ho to Licence tab ka global-learning opt-out ON karo.",
        "Unified erasure: neeche ek hi action se phone + hub + Qdrant ka user-data mit sakta hai — pehle counts dikhenge, confirm ke baad hi mitega. Licence aur billing record account ke liye rehte hain, ye saaf bataya jayega.",
        "Backup: passphrase se encrypted backup file bana sakte ho (naye phone par restore ke liye). Password/API key backup me kabhi nahi jaate — naye phone par wo dobara bharne honge."
    )
}
