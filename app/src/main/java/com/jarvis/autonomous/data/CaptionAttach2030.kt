package com.jarvis.autonomous.data

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Environment
import java.io.File
import java.nio.ByteBuffer

/**
 * 2.0.3-PRO (vc168) — caption video par LAGANA (attach path).
 *
 * Kaam-test jad: CreatorMcp caption draft/cues/safe-zone policy
 * thi, par video par lagane ka raasta hi nahi tha. Ye asal
 * attach hai: MediaExtractor se asal video/audio track padho,
 * MediaMuxer se nayi MP4 likho jisme caption subtitle track
 * (tx3g/subrip) juda ho. Re-encode nahi — quality waisi ki
 * waisi, kaam tez, battery kam. Player caption on kare to
 * caption dikhega; SRT file bhi saath banti hai (jahan subtitle
 * track na chale, wahan SRT kaam aayegi).
 *
 * Imaandaari: output verify hota hai (MediaExtractor se track
 * gin kar). Subtitle track na bane to FAIL saaf bolta hai,
 * aadhi file "ho gaya" kehkar nahi deta. Burn-in (pixel me
 * ghusana) ye nahi hai — wo re-encode mangta hai; attach track
 * hi sahi raasta hai, aur line me wahi kaha jaata hai.
 */
object CaptionAttach2030 {

    data class Sample(val ptsUs: Long, val text: String)

    data class Result(
        val ok: Boolean,
        val lineHinglish: String,
        val outputFile: File? = null,
        val srtFile: File? = null,
        val cueCount: Int = 0
    )

    /**
     * Cue -> subtitle samples. Har cue ek sample; aakhri cue ke
     * baad ek khaali clear sample taaki caption screen par atka
     * na rahe. Video duration se aage ke cue kat-te hain.
     */
    fun planSamples(
        cues: List<CreatorMcp.CaptionCue>,
        durationMs: Long
    ): List<Sample> {
        val clean = cues
            .filter { it.text.isNotBlank() && it.endMs > it.startMs }
            .filter { durationMs <= 0 || it.startMs < durationMs }
            .sortedBy { it.startMs }
        if (clean.isEmpty()) return emptyList()
        val out = ArrayList<Sample>()
        for (cue in clean) {
            out += Sample(cue.startMs * 1000L, cue.text.trim())
        }
        val lastEnd = clean.maxOf { it.endMs }
            .let { if (durationMs > 0) minOf(it, durationMs) else it }
        out += Sample(lastEnd * 1000L, "")
        return out
    }

    fun outputName(inputName: String): String {
        val base = inputName.substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9._-]+"), "-")
            .trim('-', '.', '_')
            .ifBlank { "video" }
        return "$base-caption.mp4"
    }

    /**
     * Asal attach. [input] user ki chuni video (SAF Uri — koi
     * storage permission nahi), [script] caption lines.
     * Output: external-files Movies/JarvisCaption/ + .srt saath.
     */
    fun attach(
        context: Context,
        input: Uri,
        inputName: String,
        script: String
    ): Result {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            val pfd = context.contentResolver.openFileDescriptor(input, "r")
                ?: return Result(false,
                    "Video khul nahi payi bhai — dobara chuno.")
            pfd.use { extractor.setDataSource(it.fileDescriptor) }
            var durationMs = 0L
            val trackMap = HashMap<Int, Int>()
            val outDir = File(
                context.getExternalFilesDir(Environment.DIRECTORY_MOVIES),
                "JarvisCaption"
            ).apply { mkdirs() }
            val outFile = File(outDir, outputName(inputName))
            if (outFile.exists()) outFile.delete()
            muxer = MediaMuxer(
                outFile.absolutePath,
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            )
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    trackMap[i] = muxer.addTrack(format)
                    extractor.selectTrack(i)
                    if (format.containsKey(MediaFormat.KEY_DURATION)) {
                        durationMs = maxOf(
                            durationMs,
                            format.getLong(MediaFormat.KEY_DURATION) / 1000L
                        )
                    }
                }
            }
            if (trackMap.isEmpty()) {
                return Result(false,
                    "Is file me video/audio track nahi mila bhai — " +
                        "dusri video chuno.")
            }
            if (durationMs <= 0L) durationMs = 30_000L
            val cues = CreatorMcp.captionCues(script, durationMs)
            val samples = planSamples(cues, durationMs)
            if (samples.isEmpty()) {
                return Result(false,
                    "Caption lines likho pehle bhai — khaali caption " +
                        "video par nahi lagega.")
            }
            val subFormat = MediaFormat.createSubtitleFormat(
                MediaFormat.MIMETYPE_TEXT_SUBRIP, "hi"
            )
            val subTrack = muxer.addTrack(subFormat)
            muxer.start()
            // Asal A/V samples copy (re-encode nahi).
            val buffer = ByteBuffer.allocate(1024 * 1024)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val track = extractor.sampleTrackIndex
                if (track < 0) break
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = extractor.sampleTime
                info.flags = extractor.sampleFlags
                trackMap[track]?.let { muxer.writeSampleData(it, buffer, info) }
                extractor.advance()
            }
            // Caption samples.
            for (sample in samples) {
                val bytes = sample.text.toByteArray(Charsets.UTF_8)
                val buf = ByteBuffer.wrap(bytes)
                val bi = MediaCodec.BufferInfo()
                bi.offset = 0
                bi.size = bytes.size
                bi.presentationTimeUs = sample.ptsUs
                bi.flags = 0
                muxer.writeSampleData(subTrack, buf, bi)
            }
            muxer.stop()
            muxer.release(); muxer = null
            // SRT saath me (har player subtitle track nahi padhta).
            val srtFile = File(
                outDir, outFile.nameWithoutExtension + ".srt")
            srtFile.writeText(CreatorMcp.toSrt(cues))
            // Verify: output me subtitle track asal hai ya nahi.
            val verify = MediaExtractor()
            var hasSubtitle = false
            var hasVideo = false
            try {
                verify.setDataSource(outFile.absolutePath)
                for (i in 0 until verify.trackCount) {
                    val mime = verify.getTrackFormat(i)
                        .getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("video/")) hasVideo = true
                    if (mime.contains("subrip") || mime.contains("tx3g") ||
                        mime.startsWith("text/") ||
                        mime.contains("subtitle")) hasSubtitle = true
                }
            } finally {
                verify.release()
            }
            if (!hasVideo || !hasSubtitle || outFile.length() == 0L) {
                outFile.delete()
                return Result(
                    false,
                    "Caption track is video me jud nahi paya bhai — " +
                        "SRT file bana di hai (${srtFile.name}), use " +
                        "player me caption ke roop me lagao. Video " +
                        "format badal kar dobara koshish kar sakte ho.",
                    srtFile = srtFile, cueCount = cues.size
                )
            }
            return Result(
                true,
                "Caption video par lag gaya bhai — ${cues.size} caption " +
                    "line subtitle track me jud gayi. Nayi video: " +
                    "${outFile.name} (Movies/JarvisCaption). Player me " +
                    "caption/CC on karne se dikhega; SRT bhi saath hai.",
                outputFile = outFile, srtFile = srtFile,
                cueCount = cues.size
            )
        } catch (e: Exception) {
            return Result(false,
                "Caption lagate waqt atka bhai: ${e.message?.take(90)} — " +
                    "dusri video se dobara koshish karo.")
        } finally {
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }
}
