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
}