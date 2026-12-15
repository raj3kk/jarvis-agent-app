# Keep OkHttp and JSON models
-dontwarn okhttp3.**
-keep class com.jarvis.autonomous.** { *; }
# 1.46.0 (Memory M3): the OSS OCR / PDF libs are referenced
# directly, but their JNI entry points + model classes must survive
# R8 (the app's own code is keep-all above; these are the libs).
-keep class com.googlecode.tesseract.android.** { *; }
-keep class com.googlecode.leptonica.android.** { *; }
-keep class com.tom_roush.pdfbox.** { *; }
-keep class ai.onnxruntime.** { *; }
-dontwarn com.tom_roush.pdfbox.**
# 1.49.0 (offline STT): sherpa-onnx JNI reads the Kotlin config
# data-class fields (OfflineMoonshineModelConfig, OfflineModelConfig,
# OfflineRecognizerConfig) by name from native code — R8 must not
# rename or strip them (or the com.k2fsa.sherpa.onnx API itself).
-keep class com.k2fsa.sherpa.onnx.** { *; }
# 1.13.0 Gecko browser: Android Components' service-nimbus (transitive
# via feature-tabs / feature-downloads) references Glean telemetry
# classes that are not on the classpath, so release R8 fails with
# "Missing class mozilla.telemetry.glean.Glean". Nimbus is never used
# (no experiments, no telemetry) and nothing references it, so R8
# strips it; the dontwarn only lets R8 past analysis. (Spike-proven,
# CI run 44990580965.) Follow-up: add the Glean dep or keep this.
-dontwarn mozilla.telemetry.glean.**
# 1.40.0 (M1) local semantic memory: keep the two new libraries'
# public APIs (their JNI entry points are reached by reflection /
# native code, so R8 must not strip or rename them). The app's own
# code is already kept by the com.jarvis.autonomous.** rule above.
-keep class com.ml.shubham0204.sentence_embeddings.** { *; }
-keep class pw.binom.db.ksqlite.** { *; }
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**
# 2.0.5 Brain hybrid: embedded Brain SDK ke andar JS bridge /
# WebView reflection hai — pura package keep, R8 rename/strip nahi.
-keep class com.raj.alagbrain.** { *; }
-dontwarn com.raj.alagbrain.**
