package com.myt.cover

import com.myt.cover.data.RadioNowPlayingConfigRules
import com.myt.cover.data.RadioNowPlayingRepository
import com.myt.cover.data.RadioNowPlayingRules
import com.myt.cover.data.RadioStation
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioNowPlayingConfigTest {

    private fun cfg(raw: String): JSONObject = RadioNowPlayingConfigRules.parseConfig(raw)!!

    @Test fun ajmidePrepareExtractsPhidAndBaseTsThenPicksCurrentOffset() {
        val prepare = JSONObject(
            """
            {"url":"https://a.ajmide.com/get_frequency_program_list.php","method":"POST",
             "body":"frequencyId=1144","headers":{"Content-Type":"application/x-www-form-urlencoded"},
             "list":"data.list","pick":{"path":"live","equals":1},
             "extract":{"phid":"phid","base_ts":"startTime"},"expire_at":"endTime","ttl":1800}
            """.trimIndent()
        )
        val prepRaw = """
            {"data":{"list":[
              {"phid":111,"startTime":1798030800,"endTime":1798041540,"live":0},
              {"phid":97863331,"startTime":1798030800,"endTime":1798041540,"live":1}
            ]}}
        """.trimIndent()
        val now = 1798038895_000L
        val prepared = RadioNowPlayingConfigRules.parsePrepared(prepare, prepRaw, now)
        assertEquals("97863331", prepared.vars["phid"])
        assertEquals("1798030800", prepared.vars["base_ts"])
        assertEquals(1798041540_000L, prepared.expiresAtMs)

        val config = cfg(
            """
            {"prepare":{"url":"https://a.ajmide.com/get_frequency_program_list.php","ttl":1800},
             "url":"https://a.ajmide.com/v10/get_program_music.php?phId={phid}&_t={ts}",
             "interval":25,"list":"data","sort_desc":"musicOnTime","title":"title","artist":"artist",
             "base_time_var":"base_ts","start_offset":"musicOnTime","max_age":240,"duration":"300"}
            """.trimIndent()
        )
        val req = RadioNowPlayingConfigRules.buildRequest(config, prepared.vars, now)
        assertTrue(req.url.contains("phId=97863331"))
        assertTrue(req.url.contains("_t=$now"))
        val raw = """
            {"data":[
              {"musicOnTime":"7314","title":"旧歌","artist":"A","duration":"300"},
              {"musicOnTime":"7885","title":"当前歌","artist":"B","duration":"300"},
              {"musicOnTime":"9100","title":"下一首","artist":"C","duration":"300"}
            ]}
        """.trimIndent()
        val np = RadioNowPlayingConfigRules.parseResponse(config, raw, "s", now, "阿基米德", prepared.vars, req.url)
        assertNotNull(np)
        assertEquals("当前歌", np!!.title)
        assertEquals("B", np.artist)
        assertEquals(25_000L, RadioNowPlayingConfigRules.pollIntervalMs(config.toString()))
    }

    @Test fun bbcWhenGuardAndArtworkReplaceRecipe() {
        val config = cfg(
            """
            {"url":"https://rms.api.bbc.co.uk/v2/services/bbc_radio_one/segments/latest",
             "when":{"path":"data.0.offset.now_playing","equals":true},
             "artist":"data.0.titles.primary","title":"data.0.titles.secondary",
             "artwork":{"path":"data.0.image_url","replace":{"{recipe}":"800x800"},"ignore":["p0bqcdzf"]},
             "start_offset":"data.0.offset.start","end_offset":"data.0.offset.end"}
            """.trimIndent()
        )
        val falseRaw = """{"data":[{"offset":{"now_playing":false},"titles":{"primary":"P","secondary":"T"}}]}"""
        assertNull(RadioNowPlayingConfigRules.parseResponse(config, falseRaw, "s", 1L, "BBC", emptyMap(), "https://x"))
        val trueRaw = """{"data":[{"offset":{"now_playing":true,"start":1,"end":2},
            "titles":{"primary":"Artist","secondary":"Show"},
            "image_url":"https://ichef.bbci.co.uk/images/ic/{recipe}/p0123.jpg"}]}"""
        val np = RadioNowPlayingConfigRules.parseResponse(config, trueRaw, "s", 1L, "BBC", emptyMap(), "https://x")
        assertNotNull(np)
        assertEquals("Show", np!!.title)
        assertEquals("Artist", np.artist)
        assertEquals("https://ichef.bbci.co.uk/images/ic/800x800/p0123.jpg", np.coverUrl)
        val ignored = trueRaw.replace("p0123.jpg", "p0bqcdzf.jpg")
        assertNull(RadioNowPlayingConfigRules.parseResponse(config, ignored, "s", 1L, "BBC", emptyMap(), "https://x")?.coverUrl?.takeIf { it.isNotBlank() })
    }

    @Test fun kbsFindKeyPrepareWindowAndArtworkRegex() {
        val prepare = JSONObject(
            """{"url":"https://static.api.kbs.co.kr/mediafactory/v1/schedule/onair_now",
                "find_key":"program_code","extract":{"program_code":"program_code"},"ttl":300}"""
        )
        val prepRaw = """{"programs":[{"program_code":"ABC","name":"x"},{"program_code":"LIVE1"}]}"""
        val prepared = RadioNowPlayingConfigRules.parsePrepared(prepare, prepRaw, 0L)
        assertEquals("ABC", prepared.vars["program_code"])

        val config = cfg(
            """
            {"prepare":{"url":"https://static.api.kbs.co.kr/mediafactory/v1/schedule/onair_now","find_key":"program_code","ttl":300},
             "url":"https://kong2017.kbs.co.kr/api/mobile/select_song_list?program_code={program_code}&request_date={date_kst}",
             "list":"items","pick_window":true,"title":"song_title","artist":"artist",
             "artwork":{"path":"album_image","regex_replace":{"pattern":"(img\\.kbs\\.co\\.kr/kbs/)\\d+(/)","replacement":"$1500$2"}},
             "started_at":"timestamp","time_zone":"Asia/Seoul","duration":"duration","expire_after_end":25}
            """.trimIndent()
        )
        val now = 1798035000_000L
        val req = RadioNowPlayingConfigRules.buildRequest(config, prepared.vars, now)
        assertTrue(req.url.contains("program_code=ABC"))
        assertTrue(req.url.contains("request_date=20261223"))
        val raw = """
            {"items":[
              {"song_title":"上一首","artist":"X","album_image":"https://img.kbs.co.kr/kbs/620/old.jpg","timestamp":1798034400,"duration":60},
              {"song_title":"现在","artist":"Y","album_image":"https://img.kbs.co.kr/kbs/620/new.jpg","timestamp":1798034700,"duration":300},
              {"song_title":"下一首","artist":"Z","album_image":"https://img.kbs.co.kr/kbs/620/next.jpg","timestamp":1798035100,"duration":300}
            ]}
        """.trimIndent()
        val np = RadioNowPlayingConfigRules.parseResponse(config, raw, "s", now, "KBS", prepared.vars, req.url)
        assertNotNull(np)
        assertEquals("现在", np!!.title)
        assertEquals("https://img.kbs.co.kr/kbs/500/new.jpg", np.coverUrl)
    }

    @Test fun tritonXmlParsesCueFields() {
        val config = cfg(
            """
            {"url":"https://np.tritondigital.com/public/nowplaying?mountName=ARN_KIIS1065&numberToFetch=1&eventType=track",
             "format":"xml","interval":20,"title":"cue_title","artist":"track_artist_name",
             "started_at":"cue_time_start","duration":"cue_time_duration","expire_after_end":5}
            """.trimIndent()
        )
        val now = 1798027200_000L
        val xml = """
            <nowplaying-info-list><nowplaying-info>
              <cue_title>Texas Hold 'Em</cue_title>
              <track_artist_name>Beyonce</track_artist_name>
              <cue_time_start>2026-12-23T12:00:00Z</cue_time_start>
              <cue_time_duration>180</cue_time_duration>
            </nowplaying-info></nowplaying-info-list>
        """.trimIndent()
        val np = RadioNowPlayingConfigRules.parseResponse(config, xml, "s", now, "Triton", emptyMap(), "https://x")
        assertNotNull(np)
        assertEquals("Texas Hold 'Em", np!!.title)
        assertEquals("Beyonce", np.artist)
        assertTrue(np.coverUrl.isEmpty())
    }

    @Test fun rtePickAndHttpsArtworkAndExpiry() {
        val config = cfg(
            """
            {"url":"https://aimonair.b-cdn.net/rte/rte2fm/onair.json",
             "list":"nowplaying","pick":{"path":"status","equals":"playing"},
             "title":"title","artist":"artist",
             "artwork":{"path":"imageUrl","upgrade_https":true},
             "started_at":"time","duration":"duration","expire_after_end":120}
            """.trimIndent()
        )
        val start = 1798030800L
        val raw = """
            {"nowplaying":[
              {"status":"stopped","title":"停了","artist":"A","imageUrl":"http://img/a.jpg","time":$start,"duration":200},
              {"status":"playing","title":"在播","artist":"B","imageUrl":"http://img/b.jpg","time":$start,"duration":200}
            ]}
        """.trimIndent()
        val np = RadioNowPlayingConfigRules.parseResponse(config, raw, "s", (start + 30) * 1000L, "RTÉ", emptyMap(), "https://x")
        assertNotNull(np)
        assertEquals("在播", np!!.title)
        assertEquals("https://img/b.jpg", np.coverUrl)
        assertNull(RadioNowPlayingConfigRules.parseResponse(config, raw, "s", (start + 400) * 1000L, "RTÉ", emptyMap(), "https://x"))
    }

    @Test fun europaRootPickAndWhenGuard() {
        val config = cfg(
            """
            {"url":"https://europaplus.ru/api/nowplaying","list":"",
             "pick":{"path":"currentTrack","equals":true},
             "when":{"path":"artist","not_equals":"Online"},
             "title":"song","artist":"artist","artwork":"image","started_at":"start","duration":"duration"}
            """.trimIndent()
        )
        val raw = """{"currentTrack":true,"song":"Song","artist":"Band","image":"https://img/e.jpg","start":1798030800,"duration":240}"""
        val np = RadioNowPlayingConfigRules.parseResponse(config, raw, "s", 1798030900_000L, "Europa Plus", emptyMap(), "https://x")
        assertNotNull(np)
        assertEquals("Song", np!!.title)
        assertEquals("Band", np.artist)
        assertEquals("https://img/e.jpg", np.coverUrl)
        val online = raw.replace("\"Band\"", "\"Online\"")
        assertNull(RadioNowPlayingConfigRules.parseResponse(config, online, "s", 1798030900_000L, "Europa Plus", emptyMap(), "https://x"))
    }

    @Test fun iheartSizeAndAzuracastUpgradeHttps() {
        val iheart = cfg(
            """
            {"url":"https://us.api.iheart.com/api/v3/live-meta/stream/4422/currentTrackMeta",
             "title":"title","artist":"artist","artwork":{"path":"imagePath","iheart_size":1000},
             "started_at":"startTime","ends_at":"endTime","duration":"trackDuration","expire_after_end":5}
            """.trimIndent()
        )
        val iheartRaw = """{"title":"T","artist":"A","imagePath":"https://i.iheart.com/v3/re/new_assets/1?width=60&height=60","startTime":1798030800000,"endTime":1798031040000}"""
        val np = RadioNowPlayingConfigRules.parseResponse(iheart, iheartRaw, "s", 1798030900_000L, "iHeart", emptyMap(), "https://x")
        assertNotNull(np)
        assertEquals("https://i.iheart.com/v3/re/new_assets/1?width=1000&height=60", np!!.coverUrl)

        val az = cfg(
            """
            {"url":"https://radio.example/api/nowplaying","when":{"path":"now_playing.song.artist","not_equals":""},
             "artist":"now_playing.song.artist","title":"now_playing.song.title",
             "artwork":{"path":"now_playing.song.art","upgrade_https":true},
             "started_at":"now_playing.played_at","duration":"now_playing.duration","expire_after_end":15}
            """.trimIndent()
        )
        val azRaw = """{"now_playing":{"played_at":1798030800,"duration":200,"song":{"artist":"Az","title":"Song","art":"http://cdn.example/a.jpg"}}}"""
        val azNp = RadioNowPlayingConfigRules.parseResponse(az, azRaw, "s", 1798030900_000L, "AzuraCast", emptyMap(), "https://x")
        assertNotNull(azNp)
        assertEquals("Song", azNp!!.title)
        assertEquals("https://cdn.example/a.jpg", azNp.coverUrl)
    }

    @Test fun supportsAndPollIntervalUseConfig() {
        val station = RadioStation(
            id = "cool-1",
            name = "KBS",
            url = "https://example.com/live",
            metaType = "kbs",
            nowPlayingConfig = """{"url":"https://example.com/np","interval":20}""",
        )
        assertTrue(RadioNowPlayingRules.supports(station))
        assertEquals(20_000L, RadioNowPlayingRules.pollIntervalMs(station))
        val plain = RadioStation(id = "plain", name = "Plain", url = "https://example.com/live")
        assertFalse(RadioNowPlayingRules.supports(plain))
        assertNull(RadioNowPlayingRules.pollIntervalMs(plain))
        // 非法/空白配置不崩溃且不触发网络。
        assertNull(RadioNowPlayingRepository().fetch(plain))
    }
}