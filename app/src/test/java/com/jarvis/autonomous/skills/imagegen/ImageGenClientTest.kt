package com.jarvis.autonomous.skills.imagegen

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.42.0 (N6 image-generation): the client's pure JSON helpers (no network, no key). */
class ImageGenClientTest {

    @Test
    fun buildRequestJsonCarriesPromptAndImageModality() {
        val json = JSONObject(ImageGenClient.buildRequestJson("a royal golden emblem"))
        val parts = json.getJSONArray("contents")
            .getJSONObject(0).getJSONArray("parts")
        assertEquals("a royal golden emblem", parts.getJSONObject(0).getString("text"))
        val modalities = json.getJSONObject("generationConfig").getJSONArray("responseModalities")
        assertEquals(2, modalities.length())
        assertEquals("TEXT", modalities.getString(0))
        assertEquals("IMAGE", modalities.getString(1))
    }

    @Test
    fun extractImageFindsInlineData() {
        // "aGVsbG8=" is base64 for "hello".
        val json = """{"candidates": [{"content": {"parts": [
            {"text": "Here is your image."},
            {"inlineData": {"mimeType": "image/png", "data": "aGVsbG8="}}
        ]}}]}"""
        val image = ImageGenClient.extractImage(json)
        assertTrue(image != null)
        assertArrayEquals("hello".toByteArray(Charsets.UTF_8), image!!.first)
        assertEquals("image/png", image.second)
    }

    @Test
    fun extractImageReturnsNullWithoutImage() {
        val textOnly = """{"candidates": [{"content": {"parts": [
            {"text": "I cannot make that image."}
        ]}}]}"""
        assertNull(ImageGenClient.extractImage(textOnly))
        assertNull(ImageGenClient.extractImage("{}"))
        assertNull(ImageGenClient.extractImage("not json"))
        assertNull(ImageGenClient.extractImage(""))
        // Empty data is not an image.
        val empty = """{"candidates": [{"content": {"parts": [
            {"inlineData": {"mimeType": "image/png", "data": ""}}
        ]}}]}"""
        assertNull(ImageGenClient.extractImage(empty))
        // Bad base64 is not an image.
        val bad = """{"candidates": [{"content": {"parts": [
            {"inlineData": {"mimeType": "image/png", "data": "!!!not-base64!!!"}}
        ]}}]}"""
        assertNull(ImageGenClient.extractImage(bad))
    }

    @Test
    fun extractImageSkipsEmptyPartsAndFindsLaterOne() {
        val json = """{"candidates": [
            {"content": {"parts": [{"text": "no image here"}]}},
            {"content": {"parts": [
                {"inlineData": {"mimeType": "image/jpeg", "data": "aGk="}}
            ]}}
        ]}"""
        val image = ImageGenClient.extractImage(json)
        assertTrue(image != null)
        assertArrayEquals("hi".toByteArray(Charsets.UTF_8), image!!.first)
        assertEquals("image/jpeg", image.second)
    }

    @Test
    fun fileNameShape() {
        val name = ImageGenClient.fileNameFor(1_766_000_000_000L)
        assertTrue(name.matches(Regex("jarvis-\\d{8}-\\d{6}\\.png")))
        // Two different times never collide.
        assertTrue(ImageGenClient.fileNameFor(1_766_000_000_000L) != ImageGenClient.fileNameFor(1_766_000_001_000L))
    }
}
