package com.myt.cover

import com.myt.cover.data.ProgramTiming
import com.myt.cover.data.RadioSchedule
import com.myt.cover.data.RadioScheduleProvider
import com.myt.cover.data.RadioScheduleRules
import com.myt.cover.data.RadioStation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class RadioScheduleTest {

    private fun station(name: String, homepage: String = "", url: String = "", id: String = "t") =
        RadioStation(id = id, name = name, url = url, homepage = homepage)

    @Test fun providerMatchesOnlyAdaptedOfficialSources() {
        assertEquals(RadioScheduleProvider.NPO1, RadioScheduleRules.providerFor(station("NPO Radio 1", "https://www.nporadio1.nl/")))
        assertEquals(RadioScheduleProvider.NPO3FM, RadioScheduleRules.providerFor(station("NPO 3FM", "https://www.npo3fm.nl/")))
        assertEquals(RadioScheduleProvider.NPO_KLASSIEK, RadioScheduleRules.providerFor(station("NPO Radio 4", "https://www.nporadio4.nl/")))
        assertEquals(RadioScheduleProvider.NPO_KLASSIEK, RadioScheduleRules.providerFor(station("NPO Klassiek", "https://www.npoklassiek.nl/")))
        assertEquals(RadioScheduleProvider.DLF, RadioScheduleRules.providerFor(station("Deutschlandfunk", "https://www.deutschlandfunk.de/")))
        assertEquals(
            RadioScheduleProvider.DLF_KULTUR,
            RadioScheduleRules.providerFor(station("Deutschlandfunk Kultur", "https://www.deutschlandfunkkultur.de/")),
        )
        assertEquals(RadioScheduleProvider.SWR3, RadioScheduleRules.providerFor(station("SWR3", "https://swr3.de/")))
        assertEquals(
            RadioScheduleProvider.SOMAFM_SPECIALS,
            RadioScheduleRules.providerFor(station("SomaFM Specials", "https://somafm.com/specials/")),
        )
        assertEquals(RadioScheduleProvider.SR_P1, RadioScheduleRules.providerFor(station("Sveriges Radio P1", "https://www.sverigesradio.se/kanaler/p1")))
        assertEquals(RadioScheduleProvider.SR_P2, RadioScheduleRules.providerFor(station("Sveriges Radio P2", "https://www.sverigesradio.se/kanaler/p2")))
        assertEquals(RadioScheduleProvider.SR_P3, RadioScheduleRules.providerFor(station("Sveriges Radio P3", "https://www.sverigesradio.se/kanaler/p3")))
        assertEquals(
            RadioScheduleProvider.SR_P4_STOCKHOLM,
            RadioScheduleRules.providerFor(station("Sveriges Radio P4 Stockholm", "https://www.sverigesradio.se/nyheter/p4-stockholm")),
        )
        assertEquals(
            RadioScheduleProvider.SR_P4_STOCKHOLM,
            RadioScheduleRules.providerFor(station("Sveriges Radio P4 Stockholm", id = "builtin:sr_p4_stockholm")),
        )
        assertEquals(RadioScheduleProvider.NONE, RadioScheduleRules.providerFor(station("SomaFM Groove Salad (128k MP3)", "https://somafm.com/groovesalad/")))
        assertEquals(RadioScheduleProvider.NONE, RadioScheduleRules.providerFor(station("CNR-1 中国之声", "http://www.cnr.cn/")))
        assertEquals(RadioScheduleProvider.NONE, RadioScheduleRules.providerFor(station("Deutschlandfunk Nova", "https://www.deutschlandfunknova.de/")))
        assertEquals(RadioScheduleProvider.NONE, RadioScheduleRules.providerFor(station("KRAL FM", "https://www.kralmuzik.com.tr/")))
    }

    @Test fun parseNpoReadsProgrammesAndCrossMidnightEnd() {
        val html = """
            <html><body><script id="__NEXT_DATA__" type="application/json">
            {"props":{"pageProps":{"programmes":[
              {"active":false,"fromToTime":"00:00 - 02:00","name":"Wat blijft","presenters":"Lara Billie Rense"},
              {"active":true,"fromToTime":"02:00 - 05:00","name":"De Nacht van KRO-NCRV","presenters":null},
              {"active":false,"fromToTime":"23:00 - 00:00","name":"Late &amp; Live","presenters":"Jan Jansen"}
            ]}}}</script></body></html>
        """.trimIndent()
        val list = RadioScheduleRules.parseNpo(html)
        assertEquals(3, list.size)
        assertEquals(0, list[0].startMin)
        assertEquals(120, list[0].endMin)
        assertEquals("Lara Billie Rense", list[0].presenter)
        assertEquals("", list[1].presenter)
        assertEquals(1380, list[2].startMin)
        assertEquals(1440, list[2].endMin)
        assertEquals("Late & Live", list[2].title)
    }

    @Test fun parseDlfReadsEncodedBroadcastLinesAndIgnoresNestedLines() {
        fun script(json: String): String {
            val attr = json.replace("&", "&amp;").replace("\"", "&quot;")
            return "<script class=\"js-client-queries\" data-json=\"$attr\"></script>"
        }
        val morning = """{"key":"a","value":{"__typename":"BroadcastLines","title":"Informationen am Morgen","startTime":"06:10","startDateRaw":"2026-12-21T06:10:00.000+01:00","endDateRaw":"2026-12-21T09:00:00.000+01:00","shortText":"Am Mikrofon: Christiane Kaess","lines":[{"__typename":"BroadcastLines","title":"Interview","startTime":"06:20"}]}}"""
        val news = """{"key":"b","value":{"__typename":"BroadcastLines","title":"Die Nachrichten &amp; Wetter","startTime":"06:00","startDateRaw":"2026-12-21T06:00:00.000+01:00","endDateRaw":"2026-12-21T06:10:00.000+01:00","shortText":null}}"""
        val nestedOnly = """{"key":"c","value":{"__typename":"BroadcastLines","title":"Interview im Beitrag","startTime":"06:20"}}"""
        val otherDay = """{"key":"d","value":{"__typename":"BroadcastLines","title":"Morgenprogramm","startTime":"00:05","startDateRaw":"2026-12-22T00:05:00.000+01:00","endDateRaw":"2026-12-22T05:00:00.000+01:00"}}"""
        val html = script(otherDay) + script(nestedOnly) + script(morning) + script(news)
        val list = RadioScheduleRules.parseDlf(html)
        assertEquals(2, list.size)
        assertEquals("Die Nachrichten & Wetter", list[0].title)
        assertEquals(360, list[0].startMin)
        assertEquals(370, list[0].endMin)
        assertEquals("", list[0].presenter)
        assertEquals("Informationen am Morgen", list[1].title)
        assertEquals("Christiane Kaess", list[1].presenter)
        assertEquals(540, list[1].endMin)
    }

    @Test fun parseSwr3ReadsEpisodeCardsAndDerivesEndTimes() {
        fun card(date: String, time: String, title: String, presenter: String) =
            """
            <li class="episodes-list-item episode">
              <div class="episode-summary">
                <time class="episode-time" datetime="${date}T$time"><span class="date">x</span><span class="time">y</span></time>
                <div class="episode-data"><h2 class="episode-title"> $title </h2>
                <dl><dt class="episode-presenter">Moderation</dt><dd class="episode-presenter"><a href="#">$presenter</a></dd></dl></div>
              </div>
            </li>
            """.trimIndent()
        val html = card("2026-12-21", "00:00", "POPNACHT", "Ben Streubel") +
            card("2026-12-21", "05:00", "Die Morningshow", "Sabrina Kemmer") +
            card("2026-12-21", "20:00", "POP", "Michael Reufsteck") +
            card("2026-12-22", "00:00", "Next Day", "X")
        val list = RadioScheduleRules.parseSwr3(html)
        assertEquals(3, list.size)
        assertEquals(0, list[0].startMin)
        assertEquals(300, list[0].endMin)
        assertEquals("POPNACHT", list[0].title)
        assertEquals("Sabrina Kemmer", list[1].presenter)
        assertEquals(1440, list[2].endMin)
    }

    @Test fun parseSomaFmSpecialsHandlesNoonAndOvernightOrder() {
        val html = """
            <h1>Current Schedule, all times Pacific (GMT-8):</h1>
            <table><tr><td>5am-9am </td><td>Surf Report Morning Edition</td></tr>
            <tr><td>9am-Noon </td><td>Catalogued: KPM &amp; friends Library Music</td></tr>
            <tr><td>Noon-6pm</td><td>Afternoon Jazz: Classic Jazz</td></tr>
            <tr><td>6pm-10pm </td><td>Wavepool: Modern cross-genre waves</td></tr>
            <tr><td>10pm-3am </td><td>DubX: Dubby Electronica</td></tr>
            <tr><td>3am-5am </td><td>Wavepool: Modern cross-genre waves (Replay)</td></tr></table>
        """.trimIndent()
        val list = RadioScheduleRules.parseSomaFmSpecials(html)
        assertEquals(6, list.size)
        assertEquals(300, list[0].startMin)
        assertEquals(540, list[0].endMin)
        assertEquals(540, list[1].startMin)
        assertEquals(720, list[1].endMin)
        assertEquals("Catalogued: KPM & friends Library Music", list[1].title)
        assertEquals(1320, list[4].startMin)
        assertEquals(1620, list[4].endMin)
        assertEquals(1620, list[5].startMin)
        assertEquals(1740, list[5].endMin)

        val schedule = RadioSchedule("SOMAFM_SPECIALS", "SomaFM Specials", "America/Los_Angeles", "2026-12-21", list, 0L)
        val at2am = 2 * 60
        assertEquals("DubX: Dubby Electronica", RadioScheduleRules.currentProgram(schedule, at2am)?.title)
        assertEquals("Wavepool: Modern cross-genre waves (Replay)", RadioScheduleRules.nextProgram(schedule, at2am)?.title)
        assertNotNull(RadioScheduleRules.currentProgram(schedule, 20 * 60))
        assertEquals("DubX: Dubby Electronica", RadioScheduleRules.nextProgram(schedule, 20 * 60)?.title)
    }

    @Test fun currentNextTimingAndStatusFollowStationLocalMinutes() {
        val list = listOf(
            com.myt.cover.data.RadioProgram(0, 300, "POPNACHT", "Ben Streubel"),
            com.myt.cover.data.RadioProgram(300, 600, "Die Morningshow", "Sabrina Kemmer"),
            com.myt.cover.data.RadioProgram(600, 1440, "NOW", "Nicola Müntefering"),
        )
        val schedule = RadioSchedule("SWR3", "SWR3", "Europe/Berlin", "2026-12-21", list, 0L)
        val now = 6 * 60 + 30
        assertEquals("Die Morningshow", RadioScheduleRules.currentProgram(schedule, now)?.title)
        assertEquals("NOW", RadioScheduleRules.nextProgram(schedule, now)?.title)
        assertEquals(210, RadioScheduleRules.remainingMinutes(schedule, list[1], now))
        assertEquals(ProgramTiming.PAST, RadioScheduleRules.timing(schedule, list[0], now))
        assertEquals("已播出", RadioScheduleRules.statusText(schedule, list[0], now))
        assertEquals("正在播出", RadioScheduleRules.statusText(schedule, list[1], now))
        assertEquals("– 00:00", RadioScheduleRules.statusText(schedule, list[2], now))
        assertEquals(listOf(list[2]), RadioScheduleRules.upcomingPrograms(schedule, now, 3))
        assertEquals("07:30", RadioScheduleRules.formatClock(450))
        assertEquals("00:05", RadioScheduleRules.formatClock(1445))
        // 2026-12-21 10:30 UTC = 11:30 Europe/Berlin（CET, UTC+1）
        val nowMs = java.time.Instant.parse("2026-12-21T10:30:00Z").toEpochMilli()
        assertEquals("2026-12-21", RadioScheduleRules.dayKey(nowMs, ZoneId.of("Europe/Berlin")))
        assertEquals(11 * 60 + 30, RadioScheduleRules.minutesOfDay(nowMs, ZoneId.of("Europe/Berlin")))
    }

    @Test fun parseSrReadsOfficialScheduleApiJsonAndConvertsToStockholmMinutes() {
        val t1 = java.time.Instant.parse("2026-12-21T04:00:00Z").toEpochMilli()
        val t2 = java.time.Instant.parse("2026-12-21T05:30:00Z").toEpochMilli()
        val t3 = java.time.Instant.parse("2026-12-21T22:00:00Z").toEpochMilli()
        val t4 = java.time.Instant.parse("2026-12-21T23:30:00Z").toEpochMilli()
        val raw = """
            {"copyright":"Copyright Sveriges Radio 2026.","schedule":[
              {"episodeid":1,"title":"Ekot &amp; nyheter","description":"x","starttimeutc":"\/Date($t1)\/","endtimeutc":"\/Date($t2)\/","program":{"id":1,"name":"Ekot"}},
              {"episodeid":2,"title":"Nattradion","starttimeutc":"\/Date($t3)\/","endtimeutc":"\/Date($t4)\/"},
              {"episodeid":3,"title":"   ","starttimeutc":"\/Date($t1)\/","endtimeutc":"\/Date($t2)\/"}
            ]}
        """.trimIndent()
        val list = RadioScheduleRules.parseSr(raw)
        assertEquals(2, list.size)
        assertEquals(300, list[0].startMin)
        assertEquals(390, list[0].endMin)
        assertEquals("Ekot & nyheter", list[0].title)
        assertEquals(1380, list[1].startMin)
        assertEquals(1470, list[1].endMin)
        assertEquals("Nattradion", list[1].title)
        val nowMs = java.time.Instant.parse("2026-12-21T10:30:00Z").toEpochMilli()
        val schedule = RadioScheduleRules.parse(RadioScheduleProvider.SR_P1, raw, nowMs)
        assertEquals("SR_P1", schedule.providerId)
        assertEquals("Sveriges Radio P1", schedule.providerLabel)
        assertEquals("Europe/Stockholm", schedule.zoneId)
        assertEquals("2026-12-21", schedule.day)
        assertEquals("瑞典时间", RadioScheduleRules.zoneLabel(schedule.zoneId))
        assertEquals("Nattradion", RadioScheduleRules.currentProgram(schedule, 23 * 60 + 10)?.title)
    }

    @Test fun scheduleCacheRoundTripsAndRejectsBrokenJson() {
        val schedule = RadioSchedule(
            "DLF", "Deutschlandfunk", "Europe/Berlin", "2026-12-21",
            listOf(
                com.myt.cover.data.RadioProgram(5, 360, "Deutschlandfunk Radionacht", "Am Mikrofon: Leonard"),
                com.myt.cover.data.RadioProgram(360, 370, "Die Nachrichten"),
            ),
            fetchedAt = 123456789L,
        )
        val raw = RadioScheduleRules.encodeSchedule(schedule)
        val back = RadioScheduleRules.decodeSchedule(raw)
        assertNotNull(back)
        assertEquals(schedule.copy(programs = schedule.programs), back)
        assertEquals("Deutschlandfunk Radionacht", back!!.programs[0].title)
        assertEquals("", back.programs[1].presenter)
        assertEquals(null, RadioScheduleRules.decodeSchedule("{bad json"))
        assertEquals(null, RadioScheduleRules.decodeSchedule("{\"programs\":[]}"))
        assertFalse(raw.contains("provider\":\"NONE"))
        assertTrue(raw.contains("\"day\":\"2026-12-21\""))
    }

    private val wedNoonCst = java.time.Instant.parse("2026-12-23T07:00:00Z").toEpochMilli()

    @Test fun genericEpgRequestFillsDateWeekdayAndPostBodyPlaceholders() {
        val config = org.json.JSONObject(
            """{"url":"https://ytapi.radio.cn/ytsrv/srv/interactive/program/list","method":"POST","body":"startdate={date}&enddate={date}&appKey=&broadCastId=641&userId=","headers":{"Content-Type":"application/x-www-form-urlencoded","Referer":"https://ytweb.radio.cn/"},"list":"con.0.progamlist","title":"name","start":"startTime","stop":"endTime","date_path":"programDate","time_zone":"Asia/Shanghai"}"""
        )
        val req = com.myt.cover.data.RadioEpgRules.buildRequest(config, wedNoonCst)
        assertEquals("POST", req.method)
        assertEquals("https://ytapi.radio.cn/ytsrv/srv/interactive/program/list", req.url)
        assertEquals("startdate=2026-12-23&enddate=2026-12-23&appKey=&broadCastId=641&userId=", req.body)
        assertEquals("https://ytweb.radio.cn/", req.headers["Referer"])
        assertEquals("application/x-www-form-urlencoded", req.headers["Content-Type"])

        val week = org.json.JSONObject(
            """{"url":"https://a.ajmide.com/v32/get_program_list_by_week.php","method":"POST","body":"brandId=10607860&w={weekday_num}","time_zone":"Asia/Shanghai"}"""
        )
        assertEquals("brandId=10607860&w=3", com.myt.cover.data.RadioEpgRules.buildRequest(week, wedNoonCst).body)

        val qtfm = org.json.JSONObject(
            """{"url":"https://rapi.qtfm.cn/v3/channels/1/playbills?start={day_start_ms}&end={day_end_ms}","time_zone":"Asia/Shanghai"}"""
        )
        val qreq = com.myt.cover.data.RadioEpgRules.buildRequest(qtfm, wedNoonCst)
        assertEquals(
            "https://rapi.qtfm.cn/v3/channels/1/playbills?start=1797955200000&end=1798041600000",
            qreq.url,
        )
    }

    @Test fun genericEpgParsesRadioCnClockRangeAndFiltersDate() {
        val config = org.json.JSONObject(
            """{"url":"https://ytapi.radio.cn/list","method":"POST","list":"con.0.progamlist","title":"name","start":"startTime","stop":"endTime","date_path":"programDate","time_zone":"Asia/Shanghai"}"""
        )
        val raw = """{"con":[{"datetime":"2026-12-23","progamlist":[
            {"name":"结束曲","startTime":"00:00","endTime":"00:05","programDate":"2026-12-23"},
            {"name":"新闻和报纸摘要","startTime":"06:30","endTime":"07:00","programDate":"2026-12-23"},
            {"name":"昨天节目","startTime":"23:00","endTime":"23:30","programDate":"2026-12-22"}
        ]}]}"""
        val schedule = com.myt.cover.data.RadioEpgRules.parse(config, raw, wedNoonCst, "st1", "中国之声")
        assertEquals("epg:st1", schedule.providerId)
        assertEquals("中国之声", schedule.providerLabel)
        assertEquals("Asia/Shanghai", schedule.zoneId)
        assertEquals("2026-12-23", schedule.day)
        assertEquals(2, schedule.programs.size)
        assertEquals(0, schedule.programs[0].startMin)
        assertEquals(5, schedule.programs[0].endMin)
        assertEquals("新闻和报纸摘要", schedule.programs[1].title)
        assertEquals(390, schedule.programs[1].startMin)
        assertEquals(420, schedule.programs[1].endMin)
    }

    @Test fun genericEpgParsesEpochMillisAndBbcDottedPaths() {
        val dayStart = 1797955200000L
        val qtCfg = org.json.JSONObject(
            """{"url":"https://rapi.qtfm.cn/v3/channels/1/playbills","list":"data","title":"title","start":"start_time","stop":"end_time","time_zone":"Asia/Shanghai"}"""
        )
        val qtRaw = """{"errcode":0,"data":[{"title":"音乐唱片行","start_time":${dayStart + 90 * 60_000L},"end_time":${dayStart + 150 * 60_000L}}]}"""
        val qt = com.myt.cover.data.RadioEpgRules.parse(qtCfg, qtRaw, wedNoonCst, "q1", "QTFM")
        assertEquals(90, qt.programs[0].startMin)
        assertEquals(150, qt.programs[0].endMin)

        val bbcCfg = org.json.JSONObject(
            """{"url":"https://rms.api.bbc.co.uk/x","list":"data.0.data","title":"titles.primary","subtitle":"titles.secondary","start":"start","stop":"end","time_zone":"Europe/London"}"""
        )
        val bbcRaw = """{"data":[{"data":[
            {"titles":{"primary":"Today","secondary":"BBC Radio 4"},"start":"2026-12-23T06:00:00Z","end":"2026-12-23T09:00:00Z"},
            {"titles":{"primary":"Later"},"start":"2026-12-23T09:00:00Z","end":"2026-12-23T10:00:00Z"}
        ]}]}"""
        val bbc = com.myt.cover.data.RadioEpgRules.parse(bbcCfg, bbcRaw, wedNoonCst, "b1", "BBC Radio 4")
        assertEquals("Europe/London", bbc.zoneId)
        assertEquals(2, bbc.programs.size)
        assertEquals("Today", bbc.programs[0].title)
        assertEquals("BBC Radio 4", bbc.programs[0].presenter)
        assertEquals(360, bbc.programs[0].startMin)
        assertEquals(540, bbc.programs[0].endMin)
        assertEquals(600, bbc.programs[1].endMin)
    }

    @Test fun genericEpgParsesNestedParentDatesAndSlotRange() {
        val cfg = org.json.JSONObject(
            """{"url":"https://global.example/schedules/128","list":"schedule_dates","nested_list":"episodes","parent_date":"date","title":"title","time_slot":"time_slot","time_zone":"Europe/London"}"""
        )
        val raw = """{"schedule_dates":[
            {"date":"2026-12-22","episodes":[{"title":"昨天","time_slot":"6am - 9am"}]},
            {"date":"2026-12-23","episodes":[{"title":"Breakfast","time_slot":"6am - 10am"},{"title":"Evening","time_slot":"1pm - 4pm"}]}
        ]}"""
        val schedule = com.myt.cover.data.RadioEpgRules.parse(cfg, raw, wedNoonCst, "g1", "Capital UK")
        assertEquals(2, schedule.programs.size)
        assertEquals("Breakfast", schedule.programs[0].title)
        assertEquals(360, schedule.programs[0].startMin)
        assertEquals(600, schedule.programs[0].endMin)
        assertEquals("Evening", schedule.programs[1].title)
        assertEquals(780, schedule.programs[1].startMin)
        assertEquals(960, schedule.programs[1].endMin)
    }

    @Test fun genericEpgParsesScheduleSlotJsonpFilterAndWeekday() {
        val ajCfg = org.json.JSONObject(
            """{"url":"https://a.ajmide.com/x","list":"data","title":"name","subtitle":"presenter","time_slot":"schedule","time_zone":"Asia/Shanghai"}"""
        )
        val ajRaw = """{"data":[{"name":"音乐爱联播","presenter":"","schedule":"00:00-07:00"},{"name":"夜间节目","presenter":"A","schedule":"23:00-00:00"}]}"""
        val aj = com.myt.cover.data.RadioEpgRules.parse(ajCfg, ajRaw, wedNoonCst, "a1", "动感101")
        assertEquals(0, aj.programs[0].startMin)
        assertEquals(420, aj.programs[0].endMin)
        assertEquals(1380, aj.programs[1].startMin)
        assertEquals(1440, aj.programs[1].endMin)

        val imbcCfg = org.json.JSONObject(
            """{"url":"https://miniapi.imbc.com/Schedule/schedulelist?callback=__schedulelist","list":"","filter_key":"Channel","filter_value":"FM4U","weekday_key":"LiveDays","title":"ProgramTitle","start":"StartTime","stop":"EndTime","time_zone":"Asia/Seoul"}"""
        )
        val imbcRaw = """__schedulelist([
            {"Channel":"STFM","ProgramTitle":"其他频道","StartTime":"0000","EndTime":"0200","LiveDays":"수"},
            {"Channel":"FM4U","ProgramTitle":"Wednesday Show","StartTime":"0600","EndTime":"0800","LiveDays":"수"},
            {"Channel":"FM4U","ProgramTitle":"Monday Only","StartTime":"0900","EndTime":"1000","LiveDays":"월"}
        ])"""
        val imbc = com.myt.cover.data.RadioEpgRules.parse(imbcCfg, imbcRaw, wedNoonCst, "m1", "MBC FM4U")
        assertEquals(1, imbc.programs.size)
        assertEquals("Wednesday Show", imbc.programs[0].title)
        assertEquals(360, imbc.programs[0].startMin)
        assertEquals(480, imbc.programs[0].endMin)
    }

    @Test fun genericEpgParsesRootArrayIsoDatesAndFindKeyPayload() {
        val guangCfg = org.json.JSONObject(
            """{"url":"https://fm.guang.info/x","list":"","title":"name","start":"start","stop":"end","time_zone":"Asia/Shanghai"}"""
        )
        val guangRaw = """[
            {"name":"今天节目","start":"2026-12-23T12:45:00+08:00","end":"2026-12-23T15:10:00+08:00"},
            {"name":"明天节目","start":"2026-12-24T12:45:00+08:00","end":"2026-12-24T15:10:00+08:00"}
        ]"""
        val guang = com.myt.cover.data.RadioEpgRules.parse(guangCfg, guangRaw, wedNoonCst, "g1", "广州电台")
        assertEquals(1, guang.programs.size)
        assertEquals("今天节目", guang.programs[0].title)
        assertEquals(765, guang.programs[0].startMin)
        assertEquals(910, guang.programs[0].endMin)

        val novaCfg = org.json.JSONObject(
            """{"url":"https://api.nowplaying.novaent.io/v2/nowplaying/current","find_key":"start_time","filter_key":"station_id","filter_value":"s1","title":"title","start":"start_time","stop":"end_time","time_zone":"Australia/Sydney"}"""
        )
        val novaRaw = """{"body":[
            {"station_id":"s2","show":{"current":{"title":"Other","start_time":"2026-12-23T10:00:00Z","end_time":"2026-12-23T11:00:00Z"}}},
            {"station_id":"s1","show":{"current":{"title":"Mine","start_time":"2026-12-23T10:00:00Z","end_time":"2026-12-23T11:00:00Z"}}}
        ]}"""
        val nova = com.myt.cover.data.RadioEpgRules.parse(novaCfg, novaRaw, wedNoonCst, "n1", "Nova")
        assertEquals(1, nova.programs.size)
        assertEquals("Mine", nova.programs[0].title)
        assertEquals(1260, nova.programs[0].startMin)
        assertEquals(1320, nova.programs[0].endMin)
    }

    @Test fun genericEpgParsesXmlSlotDurationAndWeekdayPath() {
        val xmlCfg = org.json.JSONObject(
            """{"url":"https://apip01.rthk.hk/assets/schedule/rthk_radio1_schedule_24hr.xml","format":"xml","item_tag":"program","title":"title","subtitle":"presenter","time_slot":"showtime","time_zone":"Asia/Hong_Kong"}"""
        )
        val xml = """<schedule>
            <program><title><![CDATA[晨早新聞]]></title><presenter>主持</presenter><showtime>06:00:00 - 08:00:00</showtime></program>
            <program><title>晚間</title><showtime>23:00:00 - 00:00:00</showtime></program>
        </schedule>"""
        val rthk = com.myt.cover.data.RadioEpgRules.parse(xmlCfg, xml, wedNoonCst, "r1", "香港电台第一台")
        assertEquals(2, rthk.programs.size)
        assertEquals("晨早新聞", rthk.programs[0].title)
        assertEquals("主持", rthk.programs[0].presenter)
        assertEquals(360, rthk.programs[0].startMin)
        assertEquals(480, rthk.programs[0].endMin)
        assertEquals(1380, rthk.programs[1].startMin)
        assertEquals(1440, rthk.programs[1].endMin)

        val durationCfg = org.json.JSONObject(
            """{"url":"https://listenapi.planetradio.co.uk/x","title":"title","start":"start","duration":"duration","time_zone":"Europe/London"}"""
        )
        val durRaw = """[{"title":"Show","start":"2026-12-23T06:00:00Z","duration":7200},{"title":"Next","start":"2026-12-23T08:00:00Z"}]"""
        val kiss = com.myt.cover.data.RadioEpgRules.parse(durationCfg, durRaw, wedNoonCst, "k1", "KISS UK")
        assertEquals(360, kiss.programs[0].startMin)
        assertEquals(480, kiss.programs[0].endMin)
        assertEquals(480, kiss.programs[1].startMin)
        assertEquals(540, kiss.programs[1].endMin)

        val cgtnCfg = org.json.JSONObject(
            """{"url":"https://radio.cgtn.com/x","list":"data.programGuide.week_{weekday_num}","title":"title","start":"startTime","stop":"stopTime","time_zone":"Asia/Shanghai"}"""
        )
        val cgtnRaw = """{"data":{"programGuide":{"week_2":[{"title":"周二","startTime":"06:00","stopTime":"07:00"}],"week_3":[{"title":"周三","startTime":"08:00","stopTime":"09:00"}]}}}"""
        val cgtn = com.myt.cover.data.RadioEpgRules.parse(cgtnCfg, cgtnRaw, wedNoonCst, "c1", "CGTN Radio")
        assertEquals(1, cgtn.programs.size)
        assertEquals("周三", cgtn.programs[0].title)
        assertEquals(480, cgtn.programs[0].startMin)
        assertEquals(540, cgtn.programs[0].endMin)
    }

    @Test fun genericEpgConfigMarksStationSupportedAndUsesConfigZone() {
        val cool = RadioStation(
            id = "cooltv:x",
            name = "音乐之声",
            url = "https://example.com/live",
            epgConfig = """{"url":"https://ytapi.radio.cn/list","time_zone":"Asia/Shanghai"}""",
        )
        assertTrue(RadioScheduleRules.supports(cool))
        assertEquals(ZoneId.of("Asia/Shanghai"), RadioScheduleRules.zoneIdFor(cool))
        assertEquals("2026-12-23", RadioScheduleRules.dayKeyFor(cool, wedNoonCst))
        assertFalse(RadioScheduleRules.supports(station("CNR-1 中国之声", "http://www.cnr.cn/")))
        assertEquals("北京时间", RadioScheduleRules.zoneLabel("Asia/Shanghai"))
    }
}