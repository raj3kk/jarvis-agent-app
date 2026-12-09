# Keep OkHttp and JSON models
-dontwarn okhttp3.**
-keep class com.jarvis.autonomous.** { *; }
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
