package com.myt.cover.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptMirrorTest {
    private val raw =
        "https://raw.githubusercontent.com/lzoreal/MyTranscript/data/json/99%25-invisible/100_Objects_24.json"

    @Test fun rawGithubCandidatesTryJsdelivrMirrorsBeforeOriginal() {
        val urls = TranscriptMirror.candidates(raw)
        assertEquals(4, urls.size)
        assertEquals(
            "https://fastly.jsdelivr.net/gh/lzoreal/MyTranscript@data/json/99%25-invisible/100_Objects_24.json",
            urls[0],
        )
        assertEquals(
            "https://testingcf.jsdelivr.net/gh/lzoreal/MyTranscript@data/json/99%25-invisible/100_Objects_24.json",
            urls[1],
        )
        assertEquals(
            "https://gcore.jsdelivr.net/gh/lzoreal/MyTranscript@data/json/99%25-invisible/100_Objects_24.json",
            urls[2],
        )
        assertEquals(raw, urls.last())
    }

    @Test fun nonGithubUrlStaysSingleCandidate() {
        val rss = "https://example.com/transcripts/ep1.json"
        assertEquals(listOf(rss), TranscriptMirror.candidates(rss))
        assertTrue(TranscriptMirror.candidates("   ").isEmpty())
    }
}