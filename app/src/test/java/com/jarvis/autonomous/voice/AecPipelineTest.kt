package com.jarvis.autonomous.voice

import android.os.ParcelFileDescriptor
import java.io.ByteArrayOutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.0 — pure-JVM tests for the AEC path: eligibility, RMS,
 * and the pipeline lifecycle with fakes (fake engine / fake
 * mic source / fake pipe). No Android, no native .so, no mic:
 * the real JNI engine and AudioRecord are replaced, so every
 * fallback path is exercisable on the JVM. CI runs the same
 * suite on the full app (where the real engine + pipe are
 * wired); the NDK build itself is proven by the CI native-lib
 * gate, not here.
 */
class AecPipelineTest {

    // ---- Eligibility (pure) ----

    @Test
    fun apiBelow33IsIneligible() {
        assertEquals(
            AecUnavailableReason.API_TOO_LOW,
            AecEligibility.decide(sdkInt = 32, nativeAvailable = true, latchedOff = false)
        )
    }

    @Test
    fun api33WithNativeIsEligible() {
        assertNull(
            AecEligibility.decide(sdkInt = 33, nativeAvailable = true, latchedOff = false)
        )
    }

    @Test
    fun api34WithNativeIsEligible() {
        assertNull(
            AecEligibility.decide(sdkInt = 34, nativeAvailable = true, latchedOff = false)
        )
    }

    @Test
    fun nativeMissingIsIneligible() {
        assertEquals(
            AecUnavailableReason.NATIVE_MISSING,
            AecEligibility.decide(sdkInt = 33, nativeAvailable = false, latchedOff = false)
        )
    }

    @Test
    fun latchedOffIsIneligible() {
        assertEquals(
            AecUnavailableReason.LATCHED_OFF,
            AecEligibility.decide(sdkInt = 33, nativeAvailable = true, latchedOff = true)
        )
    }

    // ---- RMS (pure) ----

    @Test
    fun silenceIsFloor() {
        assertEquals(-120f, AecRms.rmsDb(ShortArray(160)), 0.001f)
    }

    @Test
    fun emptyIsFloor() {
        assertEquals(-120f, AecRms.rmsDb(ShortArray(0)), 0.001f)
    }

    @Test
    fun fullScaleIsZeroDb() {
        val full = ShortArray(160) { 32767 }
        assertEquals(0f, AecRms.rmsDb(full), 0.1f)
    }

    @Test
    fun halfScaleIsMinusSixDb() {
        val half = ShortArray(160) { 16384 }
        assertEquals(-6.02f, AecRms.rmsDb(half), 0.05f)
    }

    // ---- Pipeline lifecycle (fakes) ----

    private class FakeEngine(
        var createResult: Long = 1L
    ) : AecEngine {
        var created = 0
        var destroyed = 0
        val feedCalls = mutableListOf<Pair<ShortArray, Int>>()
        var processCalls = 0

        override fun create(): Long {
            created++
            return createResult
        }

        override fun feedFarEnd(handle: Long, samples: ShortArray, sampleRateHz: Int) {
            feedCalls.add(samples.copyOf() to sampleRateHz)
        }

        override fun processFrame(handle: Long, mic: ShortArray): ShortArray {
            processCalls++
            return mic.copyOf()
        }

        override fun destroy(handle: Long) {
            destroyed++
        }
    }

    private class FakeSource : AecAudioSource {
        var startResult: Boolean = true
        var started = false
        var stopped = false
        var serveLimit: Int = Int.MAX_VALUE
        private var served = 0
        private val queue = LinkedBlockingQueue<ShortArray>()

        @Volatile
        private var closed = false

        fun enqueue(frame: ShortArray) {
            queue.add(frame)
        }

        override fun start(): Boolean {
            started = true
            return startResult
        }

        override fun readFrame(frame: ShortArray): Int {
            while (!closed) {
                if (served >= serveLimit) return -1
                val next = queue.poll(50, TimeUnit.MILLISECONDS) ?: continue
                served++
                next.copyInto(frame)
                return next.size
            }
            return -1
        }

        override fun stop() {
            stopped = true
            closed = true
        }
    }

    private class FakePipe : AecPipe {
        val written = ByteArrayOutputStream()
        var maxBytes: Int = Int.MAX_VALUE
        var breakAfterBytes: Int = Int.MAX_VALUE
        var closed = false

        override fun readFd(): ParcelFileDescriptor? = null

        override fun write(bytes: ByteArray, offset: Int, length: Int): AecPipe.WriteResult {
            if (closed) return AecPipe.WriteResult.BROKEN
            if (written.size() >= breakAfterBytes) return AecPipe.WriteResult.BROKEN
            if (written.size() + length > maxBytes) return AecPipe.WriteResult.DROPPED
            written.write(bytes, offset, length)
            return AecPipe.WriteResult.OK
        }

        override fun close() {
            closed = true
        }
    }

    private class StopCapture {
        val calls = mutableListOf<Pair<AecUnavailableReason, Boolean>>()
        fun handler(reason: AecUnavailableReason, requested: Boolean) {
            synchronized(calls) { calls.add(reason to requested) }
        }
    }

    private fun frame(value: Short = 1000): ShortArray = ShortArray(160) { value }

    private fun waitUntil(timeoutMs: Long = 3000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(20)
        }
        assertTrue("condition not met within ${timeoutMs}ms", condition())
    }

    private fun buildPipeline(
        engine: FakeEngine,
        source: FakeSource,
        pipe: FakePipe,
        stops: StopCapture,
        rmsCalls: AtomicInteger = AtomicInteger(0)
    ): AecAudioPipeline {
        return AecAudioPipeline(
            engine = engine,
            source = source,
            pipeFactory = { pipe },
            onRms = { rmsCalls.incrementAndGet() },
            onStopped = { reason, requested -> stops.handler(reason, requested) }
        )
    }

    @Test
    fun engineCreateFailureReportsNativeMissing() {
        val engine = FakeEngine(createResult = 0L)
        val stops = StopCapture()
        val pipeline = buildPipeline(engine, FakeSource(), FakePipe(), stops)
        assertNull(pipeline.start())
        assertFalse(pipeline.isRunning)
        assertEquals(1, stops.calls.size)
        assertEquals(AecUnavailableReason.NATIVE_MISSING, stops.calls[0].first)
    }

    @Test
    fun micStartFailureReportsMicFailed() {
        val source = FakeSource().apply { startResult = false }
        val stops = StopCapture()
        val pipeline = buildPipeline(FakeEngine(), source, FakePipe(), stops)
        assertNull(pipeline.start())
        assertFalse(pipeline.isRunning)
        assertEquals(1, stops.calls.size)
        assertEquals(AecUnavailableReason.MIC_START_FAILED, stops.calls[0].first)
        assertTrue(source.started)
    }

    @Test
    fun pipeFactoryNullReportsPipeFailed() {
        val stops = StopCapture()
        val pipeline = AecAudioPipeline(
            engine = FakeEngine(),
            source = FakeSource(),
            pipeFactory = { null },
            onStopped = { reason, requested -> stops.handler(reason, requested) }
        )
        assertNull(pipeline.start())
        assertFalse(pipeline.isRunning)
        assertEquals(1, stops.calls.size)
        assertEquals(AecUnavailableReason.PIPE_FAILED, stops.calls[0].first)
    }

    @Test
    fun happyPathWritesCleanedFramesAndStopsOnce() {
        val engine = FakeEngine()
        val source = FakeSource()
        val pipe = FakePipe()
        val stops = StopCapture()
        val pipeline = buildPipeline(engine, source, pipe, stops)
        repeat(20) { source.enqueue(frame()) }
        pipeline.start()
        assertTrue(pipeline.isRunning)
        waitUntil { pipe.written.size() >= 20 * 320 }
        assertEquals(20 * 320, pipe.written.size())
        // Passthrough engine: the bytes are the LE encoding of 1000.
        val bytes = pipe.written.toByteArray()
        assertEquals(0xE8.toByte(), bytes[0])
        assertEquals(0x03.toByte(), bytes[1])
        pipeline.stop(AecUnavailableReason.PIPELINE_BROKEN)
        waitUntil { stops.calls.size == 1 }
        assertEquals(1, stops.calls.size)
        assertEquals(AecUnavailableReason.PIPELINE_BROKEN, stops.calls[0].first)
        assertTrue(stops.calls[0].second) // requested stop
        assertFalse(pipeline.isRunning)
        assertEquals(1, engine.destroyed)
        // Second stop is a no-op: still exactly one onStopped.
        pipeline.stop(AecUnavailableReason.PIPELINE_BROKEN)
        Thread.sleep(100)
        assertEquals(1, stops.calls.size)
    }

    @Test
    fun sourceEndingAloneStopsWithPipelineBroken() {
        val source = FakeSource().apply { serveLimit = 5 }
        val pipe = FakePipe()
        val stops = StopCapture()
        val pipeline = buildPipeline(FakeEngine(), source, pipe, stops)
        repeat(10) { source.enqueue(frame()) }
        pipeline.start()
        waitUntil { stops.calls.size == 1 }
        assertEquals(AecUnavailableReason.PIPELINE_BROKEN, stops.calls[0].first)
        assertFalse(stops.calls[0].second) // NOT requested — the source broke
        assertFalse(pipeline.isRunning)
        assertEquals(5 * 320, pipe.written.size())
    }

    @Test
    fun brokenPipeStopsWithPipelineBroken() {
        val pipe = FakePipe().apply { breakAfterBytes = 3 * 320 }
        val source = FakeSource()
        val stops = StopCapture()
        val pipeline = buildPipeline(FakeEngine(), source, pipe, stops)
        repeat(20) { source.enqueue(frame()) }
        pipeline.start()
        waitUntil { stops.calls.size == 1 }
        assertEquals(AecUnavailableReason.PIPELINE_BROKEN, stops.calls[0].first)
        assertFalse(stops.calls[0].second)
        assertFalse(pipeline.isRunning)
        assertEquals(3 * 320, pipe.written.size())
    }

    @Test
    fun fullPipeDropsFramesButKeepsRunning() {
        val pipe = FakePipe().apply { maxBytes = 2 * 320 }
        val source = FakeSource()
        val stops = StopCapture()
        val pipeline = buildPipeline(FakeEngine(), source, pipe, stops)
        repeat(20) { source.enqueue(frame()) }
        pipeline.start()
        waitUntil { pipeline.framesProcessed >= 20 }
        assertTrue(pipeline.isRunning)
        assertTrue(pipeline.droppedFrames > 0)
        assertEquals(0, stops.calls.size)
        assertEquals(2 * 320, pipe.written.size())
        pipeline.stop(AecUnavailableReason.PIPELINE_BROKEN)
    }

    @Test
    fun rmsIsReportedEveryTenFrames() {
        val source = FakeSource()
        val rmsCalls = AtomicInteger(0)
        val stops = StopCapture()
        val pipeline = buildPipeline(FakeEngine(), source, FakePipe(), stops, rmsCalls)
        repeat(30) { source.enqueue(frame()) }
        pipeline.start()
        waitUntil { rmsCalls.get() >= 3 }
        assertEquals(3, rmsCalls.get())
        pipeline.stop(AecUnavailableReason.PIPELINE_BROKEN)
    }

    @Test
    fun farEndDownmixesStereoToMono() {
        val engine = FakeEngine()
        val source = FakeSource()
        val pipeline = buildPipeline(engine, source, FakePipe(), StopCapture())
        repeat(5) { source.enqueue(frame()) }
        pipeline.start()
        assertTrue(pipeline.isRunning)
        // Stereo PCM: L=1000, R=3000 -> mono 2000, at 24 kHz.
        val stereo = ByteArray(160 * 2 * 2)
        for (i in 0 until 160) {
            val l = 1000
            val r = 3000
            stereo[i * 4] = (l and 0xFF).toByte()
            stereo[i * 4 + 1] = ((l shr 8) and 0xFF).toByte()
            stereo[i * 4 + 2] = (r and 0xFF).toByte()
            stereo[i * 4 + 3] = ((r shr 8) and 0xFF).toByte()
        }
        pipeline.feedFarEnd(stereo, 24000, 2)
        waitUntil { engine.feedCalls.isNotEmpty() }
        assertEquals(1, engine.feedCalls.size)
        val (samples, rate) = engine.feedCalls[0]
        assertEquals(24000, rate)
        assertEquals(160, samples.size)
        assertEquals(2000.toShort(), samples[0])
        pipeline.stop(AecUnavailableReason.PIPELINE_BROKEN)
    }

    @Test
    fun farEndBeforeStartIsDropped() {
        val engine = FakeEngine()
        val pipeline = buildPipeline(engine, FakeSource(), FakePipe(), StopCapture())
        val mono = ByteArray(320) { 0 }
        pipeline.feedFarEnd(mono, 24000, 1)
        Thread.sleep(100)
        assertTrue(engine.feedCalls.isEmpty())
    }

    @Test
    fun farEndWithOddByteCountIsDropped() {
        val engine = FakeEngine()
        val source = FakeSource()
        val pipeline = buildPipeline(engine, source, FakePipe(), StopCapture())
        repeat(5) { source.enqueue(frame()) }
        pipeline.start()
        assertTrue(pipeline.isRunning)
        pipeline.feedFarEnd(ByteArray(321) { 0 }, 24000, 1)
        Thread.sleep(100)
        assertTrue(engine.feedCalls.isEmpty())
        pipeline.stop(AecUnavailableReason.PIPELINE_BROKEN)
    }
}
