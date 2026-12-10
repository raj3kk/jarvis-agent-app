package com.jarvis.autonomous.data

/**
 * 1.46.0 (Memory M3 — OSS OCR): a minimal TAR reader (ustar) —
 * the PaddleOCR model tars are plain tars, and the app has no
 * Commons-Compress dependency. Pure Kotlin, harness-tested.
 *
 * Format: 512-byte blocks. Header: name bytes 0..100
 * (NUL-terminated), size octal ASCII at 124..136, typeflag at
 * 156 ('0' or NUL = regular file, '5' = dir, 'L' = GNU longname
 * for the NEXT entry), ustar prefix at 345..500. A file's data
 * follows its header, padded to a 512 multiple. Two zero blocks
 * end the archive (also stop on a short/truncated read). A
 * truncated file still yields its partial bytes (the downloader
 * only ever extracts fully SHA-verified tars; the partial entry
 * is for a corrupt/truncated read to fail soft, not silently).
 */
object TarReader {

    data class TarEntry(val name: String, val bytes: ByteArray)

    /** All regular-file entries, in archive order. Empty on garbage. */
    fun extract(tar: ByteArray): List<TarEntry> {
        val out = ArrayList<TarEntry>()
        var offset = 0
        var pendingLongName: String? = null
        while (offset + 512 <= tar.size) {
            val header = tar.copyOfRange(offset, offset + 512)
            if (header.all { it == 0.toByte() }) break
            val name = readString(header, 0, 100)
            val prefix = readString(header, 345, 155)
            val fullName = if (prefix.isNotEmpty()) "$prefix/$name" else name
            val sizeText = readString(header, 124, 12).trim()
            // GNU base-256 sizes (high bit set) are not used by the
            // PaddleOCR tars — treat as unsupported, stop cleanly.
            if (sizeText.isEmpty() || sizeText.any { it !in '0'..'7' }) return out
            val size = sizeText.toLongOrNull(8) ?: return out
            if (size < 0) return out
            val typeflag = header[156].toInt().toChar()
            val dataStart = offset + 512
            val dataEnd = (dataStart + size).coerceAtMost(tar.size.toLong()).toInt()
            if (typeflag == 'L') {
                pendingLongName = tar.copyOfRange(dataStart, dataEnd)
                    .toString(Charsets.UTF_8).trimEnd('\u0000')
            } else if (typeflag == '0' || typeflag == '\u0000') {
                val entryName = pendingLongName ?: fullName
                pendingLongName = null
                if (entryName.isNotEmpty()) {
                    out.add(TarEntry(entryName, tar.copyOfRange(dataStart, dataEnd)))
                }
            } else {
                pendingLongName = null
            }
            // A truncated file ends the archive: its partial bytes
            // are already in `out` (above); nothing more can follow.
            if (dataStart + size > tar.size) break
            val blocks = ((size + 511) / 512).toInt()
            offset = dataStart + blocks * 512
        }
        return out
    }

    private fun readString(bytes: ByteArray, start: Int, len: Int): String {
        var end = start
        while (end < start + len && bytes[end] != 0.toByte()) end++
        return bytes.copyOfRange(start, end).toString(Charsets.UTF_8)
    }
}
