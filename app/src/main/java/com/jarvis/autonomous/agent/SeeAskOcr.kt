package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.MlKitOcrEngine
import com.jarvis.autonomous.data.OcrEngineResult

/**
 * See & Ask (demand-audit top slice, D7) — the OCR adapter.
 * The shipped ML Kit path (Latin + Devanagari, the same merge as
 * TrainedIngestion.ingestImage) behind the [SeeAskOcrFn] shape, so
 * [SeeAskEngine] never imports an OCR SDK. One call, no policy —
 * the fallback decision lives in the engine. The local harness
 * compiles the engine against a stub of this one function (same
 * signature); CI compiles this real file.
 */
fun mlKitSeeAskOcr(pixels: IntArray, width: Int, height: Int): OcrEngineResult =
    MlKitOcrEngine().recognize(pixels, width, height)
