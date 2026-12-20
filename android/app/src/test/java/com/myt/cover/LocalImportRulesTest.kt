package com.myt.cover

import com.myt.cover.data.LocalImportRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalImportRulesTest {
    @Test
    fun parseLinkAcceptsOnlyValidHttpLinks() {
        assertEquals("https://cdn.example.com/ep.mp3?x=1", LocalImportRules.parseLink("  https://cdn.example.com/ep.mp3?x=1  "))
        assertEquals("http://127.0.0.1:18082/a.m4a", LocalImportRules.parseLink("http://127.0.0.1:18082/a.m4a"))
        assertNull(LocalImportRules.parseLink(""))
        assertNull(LocalImportRules.parseLink("ftp://example.com/a.mp3"))
        assertNull(LocalImportRules.parseLink("javascript:alert(1)"))
        assertNull(LocalImportRules.parseLink("https:///no-host.mp3"))
        assertNull(LocalImportRules.parseLink("https://example.com/a b.mp3"))
        assertNull(LocalImportRules.parseLink("https://example.com/" + "a".repeat(2100)))
    }

    @Test
    fun suggestNamePrefersUrlAudioNameThenContentType() {
        assertEquals("Episode 12.mp3", LocalImportRules.suggestName("https://cdn.example.com/pod/Episode%2012.mp3?token=1", "audio/mpeg"))
        assertEquals("12345.m4a", LocalImportRules.suggestName("https://cdn.example.com/stream/12345?token=1", "audio/mp4; charset=binary"))
        assertEquals("file.wav", LocalImportRules.suggestName("https://cdn.example.com/download/file.php", "audio/x-wav"))
        assertEquals("链接音频.mp3", LocalImportRules.suggestName("https://cdn.example.com/", null))
        assertTrue(LocalImportRules.suggestName("https://cdn.example.com/a/b:bad?.mp3", null).none { it in "\\/:*?\"<>|" })
    }

    @Test
    fun contentTypeHelpersDetectAudioAndHtml() {
        assertEquals("mp3", LocalImportRules.extensionForContentType("audio/mpeg; charset=UTF-8"))
        assertEquals("m4a", LocalImportRules.extensionForContentType("audio/x-m4a"))
        assertEquals("", LocalImportRules.extensionForContentType("text/html"))
        assertTrue(LocalImportRules.looksLikeNonAudio("text/html; charset=utf-8"))
        assertTrue(LocalImportRules.looksLikeNonAudio("application/json"))
        assertFalse(LocalImportRules.looksLikeNonAudio("audio/mpeg"))
        assertFalse(LocalImportRules.looksLikeNonAudio("application/ogg"))
        assertFalse(LocalImportRules.looksLikeNonAudio(null))
    }

    @Test
    fun displayExtensionFallsBackForUnknown() {
        assertEquals("mp3", LocalImportRules.displayExtension("Episode.MP3"))
        assertEquals("audio", LocalImportRules.displayExtension("noext"))
        assertEquals("audio", LocalImportRules.displayExtension("bad.verylongext"))
    }
}