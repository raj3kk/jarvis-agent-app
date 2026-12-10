package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.46.0 (Memory M3): TarReader — minimal ustar extraction,
 * exercised with a tar built in-test (no fixture files).
 */
class TarReaderTest {

    /** One ustar header + data (512-padded), as bytes. */
    private fun tarFile(name: String, data: ByteArray): ByteArray {
        val header = ByteArray(512)
        val nameBytes = name.toByteArray(Charsets.UTF_8)
        nameBytes.copyInto(header, 0)
        // ustar size field is bytes 124..136 (12 bytes: 11 octal
        // digits + NUL/space); 148..156 is the CHECKSUM field.
        val sizeOctal = "%011o".format(data.size).toByteArray(Charsets.UTF_8)
        sizeOctal.copyInto(header, 124)
        header[156] = '0'.code.toByte()
        "ustar".toByteArray(Charsets.UTF_8).copyInto(header, 257)
        header[263] = '0'.code.toByte()
        // Checksum field: spaces while summing, then the octal sum.
        for (i in 148 until 156) header[i] = ' '.code.toByte()
        var sum = 0
        for (b in header) sum += b.toInt() and 0xFF
        val sumOctal = "%06o".format(sum).toByteArray(Charsets.UTF_8)
        sumOctal.copyInto(header, 148)
        header[154] = 0
        header[155] = ' '.code.toByte()
        val padded = ByteArray(((data.size + 511) / 512) * 512)
        data.copyInto(padded)
        return header + padded
    }

    @Test
    fun extractsTwoFilesInOrder() {
        val tar = tarFile("a/inference.onnx", byteArrayOf(1, 2, 3)) +
            tarFile("a/dict.txt", "x\ny".toByteArray(Charsets.UTF_8)) +
            ByteArray(1024) // end blocks
        val entries = TarReader.extract(tar)
        assertEquals(2, entries.size)
        assertEquals("a/inference.onnx", entries[0].name)
        assertEquals(3, entries[0].bytes.size)
        assertEquals("a/dict.txt", entries[1].name)
        assertEquals("x\ny", entries[1].bytes.toString(Charsets.UTF_8))
    }

    @Test
    fun garbageReturnsEmpty() {
        assertTrue(TarReader.extract(ByteArray(0)).isEmpty())
        assertTrue(TarReader.extract("not a tar".toByteArray(Charsets.UTF_8)).isEmpty())
        assertTrue(TarReader.extract(ByteArray(1024)).isEmpty())
    }

    @Test
    fun truncatedDataDoesNotCrash() {
        val full = tarFile("a/b.bin", ByteArray(1000) { it.toByte() })
        val cut = full.copyOf(700) // header + part of the data
        val entries = TarReader.extract(cut)
        assertEquals(1, entries.size)
        assertEquals(700 - 512, entries[0].bytes.size)
    }
}
