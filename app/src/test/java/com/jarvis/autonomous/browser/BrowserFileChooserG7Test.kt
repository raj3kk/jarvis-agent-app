package com.jarvis.autonomous.browser

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.31.0 (G7): browser file-chooser camera-capture decision +
 * picker MIME types. Pure Kotlin — runs on the JVM harness and
 * in CI. The ActivityResult launchers + permission flow live in
 * MainActivity and are CI/phone-gated, not unit-testable here.
 */
class BrowserFileChooserG7Test {

    // ---- shouldOfferCameraCapture ----

    @Test
    fun `capture plus image accept offers camera`() {
        assertTrue(
            JarvisBrowserFileHost.shouldOfferCameraCapture(
                true, arrayOf("image/*")
            )
        )
    }

    @Test
    fun `capture plus no accept types offers camera`() {
        assertTrue(JarvisBrowserFileHost.shouldOfferCameraCapture(true, null))
        assertTrue(JarvisBrowserFileHost.shouldOfferCameraCapture(true, emptyArray()))
        assertTrue(
            JarvisBrowserFileHost.shouldOfferCameraCapture(
                true, arrayOf("", "   ")
            )
        )
    }

    @Test
    fun `no capture never offers camera even for images`() {
        assertFalse(
            JarvisBrowserFileHost.shouldOfferCameraCapture(
                false, arrayOf("image/*")
            )
        )
        assertFalse(JarvisBrowserFileHost.shouldOfferCameraCapture(false, null))
    }

    @Test
    fun `capture plus video accept does not offer camera`() {
        assertFalse(
            JarvisBrowserFileHost.shouldOfferCameraCapture(
                true, arrayOf("video/*")
            )
        )
    }

    @Test
    fun `capture plus audio accept does not offer camera`() {
        assertFalse(
            JarvisBrowserFileHost.shouldOfferCameraCapture(
                true, arrayOf("audio/*")
            )
        )
    }

    @Test
    fun `capture plus mixed image and video offers camera`() {
        assertTrue(
            JarvisBrowserFileHost.shouldOfferCameraCapture(
                true, arrayOf("video/*", "image/png")
            )
        )
    }

    @Test
    fun `capture plus specific image mime offers camera`() {
        assertTrue(
            JarvisBrowserFileHost.shouldOfferCameraCapture(
                true, arrayOf("image/jpeg")
            )
        )
    }

    // ---- pickerMimeTypes ----

    @Test
    fun `null accept types default to star-star`() {
        assertArrayEquals(arrayOf("*/*"), JarvisBrowserFileHost.pickerMimeTypes(null))
    }

    @Test
    fun `empty accept types default to star-star`() {
        assertArrayEquals(arrayOf("*/*"), JarvisBrowserFileHost.pickerMimeTypes(emptyArray()))
        assertArrayEquals(
            arrayOf("*/*"),
            JarvisBrowserFileHost.pickerMimeTypes(arrayOf("", "  "))
        )
    }

    @Test
    fun `accept types are honoured and trimmed`() {
        assertArrayEquals(
            arrayOf("image/*"),
            JarvisBrowserFileHost.pickerMimeTypes(arrayOf("  image/*  "))
        )
        assertArrayEquals(
            arrayOf("image/*", "application/pdf"),
            JarvisBrowserFileHost.pickerMimeTypes(
                arrayOf("image/*", "", "application/pdf")
            )
        )
    }
}
