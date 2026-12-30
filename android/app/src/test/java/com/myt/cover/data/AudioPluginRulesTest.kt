package com.myt.cover.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AudioPluginRulesTest {

    private val openverseSpec = AudioPluginRules.parseSpec(
        JSONObject(
            """
            {
              "media":"music",
              "search":{
                "url":"https://api.openverse.org/v1/audio/?q={query}&page_size=24",
                "items":"results",
                "map":{"id":"id","title":"title","artist":"creator","stream":"url"}
              }
            }
            """.trimIndent(),
        ),
    )!!

    private val archiveSpec = AudioPluginRules.parseSpec(
        JSONObject(
            """
            {
              "media":"music",
              "search":{
                "url":"https://archive.org/advancedsearch.php?q={query}&fl[]=identifier&fl[]=title&rows=24&output=json",
                "items":"response.docs",
                "map":{"id":"identifier","title":"title"}
              },
              "detail":{
                "url":"https://archive.org/metadata/{id}",
                "items":"files",
                "filter":{"path":"format","endsWith":"MP3"},
                "map":{"id":"name","title":"title","stream":"https://archive.org/download/{workId}/{name}","durationSeconds":"length"}
              }
            }
            """.trimIndent(),
        ),
    )!!

    @Test fun searchUrlEncodesQueryAsPercent20() {
        val url = AudioPluginRules.searchUrl(openverseSpec, "feel it still")
        assertTrue(url.contains("q=feel%20it%20still"))
        assertTrue(!url.contains("+"))
    }

    @Test fun parseWorksUsesFieldMapAndSkipsInvalid() {
        val root = AudioPluginRules.parseJson(
            """{"results":[
                {"id":"a1","title":"Track A","creator":"Artist","url":"https://cdn.example/a.mp3"},
                {"id":"a2","title":"","creator":"x","url":"https://cdn.example/b.mp3"},
                {"id":"a3","title":"Bad","creator":"x","url":"http://cdn.example/c.mp3"}
            ]}""",
        )
        val works = AudioPluginRules.parseWorks("openverse", openverseSpec, root)
        assertEquals(2, works.size)
        assertEquals("a1", works[0].id)
        assertEquals("Track A", works[0].title)
        assertEquals("Artist", works[0].artist)
        assertEquals("https://cdn.example/a.mp3", works[0].stream)
        // 标题为空跳过；非 HTTPS 直链清空 stream（仍作为作品出现，点击时提示无地址）。
        assertEquals("a3", works[1].id)
        assertEquals("", works[1].stream)
    }

    @Test fun archiveDetailFiltersMp3AndRendersStreamTemplate() {
        val works = AudioPluginRules.parseWorks(
            "archive-music", archiveSpec,
            AudioPluginRules.parseJson("""{"response":{"docs":[{"identifier":"item1","title":"Live","creator":"Band"}]}}"""),
        )
        assertEquals(1, works.size)
        val detailUrl = AudioPluginRules.detailUrl(archiveSpec, works[0])
        assertEquals("https://archive.org/metadata/item1", detailUrl)
        val tracks = AudioPluginRules.parseTracks(
            "archive-music", archiveSpec, works[0],
            AudioPluginRules.parseJson(
                """{"files":[
                    {"name":"a.mp3","title":"One","format":"VBR MP3","length":"03:21"},
                    {"name":"cover.jpg","format":"JPEG"},
                    {"name":"b.ogg","title":"Two","format":"Ogg Vorbis"}
                ]}""",
            ),
        )
        assertEquals(1, tracks.size)
        assertEquals("a.mp3", tracks[0].id)
        assertEquals("https://archive.org/download/item1/a.mp3", tracks[0].stream)
        assertEquals(201, tracks[0].durationSeconds)
    }

    @Test fun manifestWithAudioCapabilityRequiresAudioSource() {
        val bad = PluginRules.parseBytes(
            """{"id":"bad-music","name":"坏音源","version":"1.0.0","capabilities":["network.fetch","audio.music"]}""".toByteArray(),
            0L,
        )
        assertTrue(bad is PluginRules.Result.Invalid)
        val good = PluginRules.parseBytes(
            """
            {
              "id":"good-music",
              "name":"好音源",
              "version":"1.0.0",
              "capabilities":["network.fetch","audio.music"],
              "audioSource":{
                "media":"music",
                "search":{
                  "url":"https://api.openverse.org/v1/audio/?q={query}",
                  "items":"results",
                  "map":{"id":"id","title":"title","stream":"url"}
                }
              }
            }
            """.trimIndent().toByteArray(),
            0L,
        )
        assertTrue(good is PluginRules.Result.Ok)
        val plugin = (good as PluginRules.Result.Ok).plugin
        assertNotNull(plugin.audioSource)
        assertEquals("music", plugin.audioSource!!.media)
    }

    @Test fun validateRejectsHttpAndBadPath() {
        val http = AudioPluginRules.parseSpec(
            JSONObject(
                """{"media":"music","search":{"url":"http://example.com/?q={query}","items":"items","map":{"id":"id","title":"title"}}}""",
            ),
        )
        val err1 = AudioPluginRules.validateSpec(http!!, listOf("audio.music"))
        assertNotNull(err1)
        val badPath = AudioPluginRules.parseSpec(
            JSONObject(
                """{"media":"music","search":{"url":"https://example.com/?q={query}","items":"bad path","map":{"id":"id","title":"title"}}}""",
            ),
        )
        assertNotNull(AudioPluginRules.validateSpec(badPath!!, listOf("audio.music")))
    }

    @Test fun renderTemplateEncodesWorkVariables() {
        val url = AudioPluginRules.renderTemplate(
            "https://archive.org/download/{workId}/{name}",
            mapOf("workId" to "item 1", "name" to "a&b.mp3"),
            encode = true,
        )
        assertEquals("https://archive.org/download/item%201/a%26b.mp3", url)
    }
}