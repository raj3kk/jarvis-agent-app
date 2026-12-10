package com.jarvis.autonomous.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HeadlessUploadPolicyTest {

    private fun root(): File {
        val dir = File.createTempFile("staging", "").let { f ->
            f.delete()
            File(f.parentFile, "staging-${System.nanoTime()}").apply { mkdirs() }
        }
        return dir
    }

    private fun fileIn(dir: File, name: String, bytes: Int = 10): File =
        File(dir, name).apply { writeBytes(ByteArray(bytes) { 65 }) }

    @Test fun bareNameResolvesUnderFirstRoot() {
        val dir = root()
        fileIn(dir, "photo.jpg")
        val r = HeadlessUploadPolicy.stage("photo.jpg", listOf(dir.absolutePath))
        assertTrue(r.ok)
        assertEquals("image/jpeg", r.file!!.mimeType)
        assertEquals("photo.jpg", r.file.name)
    }

    @Test fun absolutePathInsideRootIsAccepted() {
        val dir = root()
        val f = fileIn(dir, "doc.pdf")
        val r = HeadlessUploadPolicy.stage(f.absolutePath, listOf(dir.absolutePath))
        assertTrue(r.ok)
        assertEquals("application/pdf", r.file!!.mimeType)
    }

    @Test fun pathOutsideRootIsRefused() {
        val dir = root()
        val outside = File.createTempFile("evil", ".jpg").apply { writeBytes(ByteArray(10)) }
        val r = HeadlessUploadPolicy.stage(outside.absolutePath, listOf(dir.absolutePath))
        assertFalse(r.ok)
        assertTrue(r.reason!!.contains("staging area ke bahar"))
    }

    @Test fun traversalOutOfRootIsRefused() {
        val dir = root()
        val r = HeadlessUploadPolicy.stage("../secret.jpg", listOf(dir.absolutePath))
        assertFalse(r.ok)
        assertTrue(r.reason!!.contains("staging area ke bahar"))
    }

    @Test fun missingFileIsRefused() {
        val r = HeadlessUploadPolicy.stage("nope.jpg", listOf(root().absolutePath))
        assertFalse(r.ok)
        assertTrue(r.reason!!.contains("nahi mili"))
    }

    @Test fun disallowedTypeIsRefused() {
        val dir = root()
        fileIn(dir, "run.exe")
        val r = HeadlessUploadPolicy.stage("run.exe", listOf(dir.absolutePath))
        assertFalse(r.ok)
        assertTrue(r.reason!!.contains("allowed nahi"))
    }

    @Test fun oversizeFileIsRefused() {
        val dir = root()
        fileIn(dir, "big.png", bytes = 100)
        val r = HeadlessUploadPolicy.stage("big.png", listOf(dir.absolutePath), maxBytes = 50)
        assertFalse(r.ok)
        assertTrue(r.reason!!.contains("bahut badi"))
    }

    @Test fun blankFileArgIsRefused() {
        val r = HeadlessUploadPolicy.stage("   ", listOf(root().absolutePath))
        assertFalse(r.ok)
    }

    @Test fun noRootsIsRefused() {
        val r = HeadlessUploadPolicy.stage("photo.jpg", emptyList())
        assertFalse(r.ok)
    }

    @Test fun extensionIsCaseInsensitive() {
        val dir = root()
        fileIn(dir, "PHOTO.JPG")
        val r = HeadlessUploadPolicy.stage("PHOTO.JPG", listOf(dir.absolutePath))
        assertTrue(r.ok)
        assertEquals("image/jpeg", r.file!!.mimeType)
    }
}
