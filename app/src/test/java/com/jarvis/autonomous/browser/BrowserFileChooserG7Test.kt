package com.jarvis.autonomous.browser

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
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

    // ---- chooserMode (1.36.10 G7) ----

    @Test
    fun `capture plus image is direct camera`() {
        assertEquals(
            JarvisBrowserFileHost.FileChooserMode.CAMERA,
            JarvisBrowserFileHost.chooserMode(true, arrayOf("image/*"))
        )
        assertEquals(
            JarvisBrowserFileHost.FileChooserMode.CAMERA,
            JarvisBrowserFileHost.chooserMode(true, null)
        )
    }

    @Test
    fun `image-only accept without capture offers a choice`() {
        assertEquals(
            JarvisBrowserFileHost.FileChooserMode.CHOICE,
            JarvisBrowserFileHost.chooserMode(false, arrayOf("image/*"))
        )
        assertEquals(
            JarvisBrowserFileHost.FileChooserMode.CHOICE,
            JarvisBrowserFileHost.chooserMode(false, arrayOf("image/jpeg", ".png"))
        )
    }

    @Test
    fun `mixed or non-image accept without capture is the plain picker`() {
        assertEquals(
            JarvisBrowserFileHost.FileChooserMode.PICKER,
            JarvisBrowserFileHost.chooserMode(false, arrayOf("image/*", "video/*"))
        )
        assertEquals(
            JarvisBrowserFileHost.FileChooserMode.PICKER,
            JarvisBrowserFileHost.chooserMode(false, null)
        )
        assertEquals(
            JarvisBrowserFileHost.FileChooserMode.PICKER,
            JarvisBrowserFileHost.chooserMode(false, arrayOf(".pdf"))
        )
        assertEquals(
            JarvisBrowserFileHost.FileChooserMode.PICKER,
            JarvisBrowserFileHost.chooserMode(true, arrayOf("video/*"))
        )
    }
}
