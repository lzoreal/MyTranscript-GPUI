package com.myt.cover.theme.expressive

import android.content.Context
import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.myt.cover.data.AiAnswerState
import com.myt.cover.data.AiKeyRules
import com.myt.cover.data.AiProviders
import com.myt.cover.data.HomeLayoutRules
import com.myt.cover.data.DockLayoutRules
import com.myt.cover.data.LibraryRules
import com.myt.cover.data.RadioProgram
import com.myt.cover.data.RadioSchedule
import com.myt.cover.data.RadioScheduleRules
import com.myt.cover.data.SEED_SHOWS
import com.myt.cover.data.TintPair
import com.myt.cover.feature.library.CoverLoader
import com.myt.cover.model.Alternate
import com.myt.cover.model.Chapter
import com.myt.cover.model.Episode
import com.myt.cover.model.Person
import com.myt.cover.model.Show
import com.myt.cover.model.TranscriptLine
import com.myt.cover.playback.LiveAsrRules
import com.myt.cover.reader.AdRange
import com.myt.cover.reader.AskCue
import com.myt.cover.reader.AskHit
import com.myt.cover.reader.EpisodeAsk
import com.myt.cover.reader.Intensive
import com.myt.cover.reader.SearchField
import com.myt.cover.reader.SearchHit
import com.myt.cover.reader.SkipLevel
import com.myt.cover.reader.TranscriptSearch
import com.myt.cover.reader.TAG_AD
import com.myt.cover.reader.TAG_PROMO
import com.myt.cover.reader.VocabStatus
import com.myt.cover.reader.VocabStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.Locale

/** 预览里「立即同步」成功后写入的固定同步时间（2026-12-26 09:30 +08:00），保证截图与测试稳定。 */
private const val DEMO_SYNC_AT_MS = 1_798_248_600_000L

/**
 * 预览用数据：节目元数据取 [SEED_SHOWS]（与正式产品同一份种子），封面用 `assets/covers/<id>.jpg`，
 * 单集 / 章节 / 双语文字稿与手机样张同源。正式产品里由 `AppViewModel` + `TranscriptRepository` 提供。
 */
object ExpressiveDemoData {
    val starts: Map<String, Long> = mapOf(
        "ep-0" to 1692_000L,
        "ep-1" to 2150_000L,
        "ep-2" to 643_000L,
        "ep-3" to 881_000L,
        "ep-4" to 1227_000L,
        "ep-5" to 1016_000L,
    )

    private val seeds = SEED_SHOWS.associateBy { it.id }

    private fun show(id: String): Show {
        val s = seeds.getValue(id)
        return Show(
            id = s.id, slug = s.slug, name = s.name, host = s.host, freq = s.freq,
            cat = s.cat, c1 = s.c1, c2 = s.c2, mono = s.mono, unread = 0,
        )
    }

    private fun t(start: String, en: String, zh: String, ro: String): ExTranscriptLine {
        val parts = start.split(":")
        val sec = parts[0].toInt() * 60 + parts[1].toInt()
        return ExTranscriptLine(startSec = sec.toDouble(), endSec = sec + 8.0, en = en, zh = zh, ro = ro)
    }

    private fun finish(list: List<ExTranscriptLine>): List<ExTranscriptLine> =
        list.mapIndexed { i, l ->
            val end = if (i + 1 < list.size) list[i + 1].startSec - 0.3 else l.startSec + 8.0
            l.copy(endSec = end)
        }

    fun episodes(): List<ExEpisode> {
        val aspiring = show("aspiring")
        val rest = show("rest")
        val daily = show("daily")
        val p99 = show("99pi")
        val algo = show("algo")

        val chapters0 = listOf(
            Chapter("开场", 0), Chapter("两位临床心理学家", 390),
            Chapter("受伤之后", 1125), Chapter("盘子与洗碗机", 1690),
        )
        val ep0 = ExEpisode(
            show = aspiring,
            episode = Episode(
                id = "ep-0", showId = aspiring.id,
                title = "Injury Took My Identity: Two Clinical Psychologists on the Hidden…",
                dateLabel = "2026/11/13", durationSec = 2393, audioUrl = null, isSample = true,
                videoUrl = "https://example.invalid/demo/ep-0.mp4",
                chapters = chapters0,
            ),
            numberLabel = "#269", isNew = true, isFavorite = true, isDownloaded = true, chapters = chapters0,
            transcript = finish(listOf(
                t("27:31", "I think that's the part that people don't see from the outside.", "我觉得，这正是外人看不到的那部分。", "wo jue de, zhe zheng shi wai ren kan bu dao de na bu fen."),
                t("27:41", "It's a strange thing to grieve, isn't it?", "为这种事哀伤，感觉挺奇怪的，不是吗？", "wei zhe zhong shi ai shang, gan jue ting qi guai de, bu shi ma"),
                t("27:52", "Yeah. And I think that's what makes it so hard to explain.", "是啊。我觉得这就是它这么难解释的原因。", "shi a. wo jue de zhe jiu shi ta zhe me nan jie shi de yuan yin."),
                t("27:59", "But just trying to think about what feels like safe resistance, pain and stretching.", "只是试着去分辨，什么算安全的阻力、疼痛和拉伸。", "zhi shi shi zhe qu fen bian, shen me suan an quan de zu li, teng tong he la shen."),
                t("28:04", "And what feels like, oh, no, no.", "还有那种“哦，不行，不行”的感觉。", "hai you na zhong o, bu xing, bu xing de gan jue."),
                t("28:07", "The amount of dinner plates that I have to suddenly put down because it was just too heavy.", "我突然得放下多少餐盘，因为实在是太沉了。", "wo tu ran dei fang xia duo shao can pan, yin wei shi zai shi tai chen le."),
                t("28:10", "Whereas, like you said, I'm used to emptying the dishwasher.", "而就像你说的，我习惯了一次清空洗碗机。", "er jiu xiang ni shuo de, wo xi guan le yi ci qing kong xi wan ji."),
                t("28:13", "I'm used to carrying a few plates at a time.", "我习惯了每次端好几个盘子。", "wo xi guan le mei ci duan hao ji ge pan zi."),
                t("28:15", "I'm used to emptying the bins.", "我习惯了倒垃圾。", "wo xi guan le dao la ji."),
                t("28:16", "Like, I couldn't do those things because it's really strange.", "就是，这些事我都做不了，真的很奇怪。", "jiu shi, zhe xie shi wo dou zuo bu liao, zhen de hen qi guai."),
            )),
        )

        val chapters1 = listOf(
            Chapter("开场", 0), Chapter("骑兵冲锋", 480),
            Chapter("指挥与误解", 1620), Chapter("历史的代价", 2100),
        )
        val ep1 = ExEpisode(
            show = rest,
            episode = Episode(
                id = "ep-1", showId = rest.id,
                title = "723. The Charge of the Light Brigade: Crushing the Russian Empire",
                dateLabel = "2026/11/16", durationSec = 4159, audioUrl = null, isSample = true,
                chapters = chapters1,
                persons = listOf(
                    Person(name = "Tom Holland", role = "主持", group = "The Rest Is History"),
                    Person(name = "Dominic Sandbrook", role = "主持", group = "The Rest Is History"),
                ),
                alternates = listOf(
                    Alternate(video = true, title = "Video edition", kind = "video/mp4", bytes = 812_000_000L, uri = "https://example.invalid/demo/ep-1-video.mp4"),
                    Alternate(title = "Audio MP3", kind = "audio/mpeg", bytes = 121_000_000L, uri = "https://example.invalid/demo/ep-1.mp3"),
                ),
            ),
            numberLabel = "#723", isNew = true, isFavorite = true, isDownloaded = false, chapters = chapters1,
            transcript = finish(listOf(
                t("35:30", "The order was given, and the brigade began to move.", "命令下达，骑兵旅开始前进。", "ming ling xia da, qi bing lv kai shi qian jin."),
                t("35:38", "Six hundred and seventy-three men rode into the valley.", "六百七十三人骑马冲进山谷。", "liu bai qi shi san ren qi ma chong jin shan gu."),
                t("35:46", "From the heights on both sides, the Russian guns opened fire.", "两侧高地上，俄军火炮一齐开火。", "liang ce gao di shang, e jun huo pao yi qi kai huo."),
                t("35:55", "It was, as one observer wrote, magnificent, but it was not war.", "正如一位观察者所写：场面壮丽，但那不是战争。", "zheng ru yi wei guan cha zhe suo xie: chang mian zhuang li, dan na bu shi zhan zheng."),
                t("36:04", "Within twenty minutes, more than half of them were dead or wounded.", "二十分钟内，他们中过半的人非死即伤。", "er shi fen zhong nei, ta men zhong guo ban de ren fei si ji shang."),
                t("36:14", "And yet the charge became the most famous in British military history.", "然而这次冲锋成了英国军事史上最著名的一次。", "ran er zhe ci chong feng cheng le ying guo jun shi shi shang zui zhu ming de yi ci."),
            )),
        )

        val chapters2 = listOf(
            Chapter("开场", 0), Chapter("纽约的雨夜", 180),
            Chapter("一个时代的暴力", 600), Chapter("代价与回响", 1500),
        )
        val ep2 = ExEpisode(
            show = daily,
            episode = Episode(
                id = "ep-2", showId = daily.id,
                title = "The Ultra-Violent, Wildly Successful, Uniquely American…",
                dateLabel = "2026/11/15", durationSec = 2548, audioUrl = null, isSample = true,
                chapters = chapters2,
            ),
            numberLabel = "", isNew = true, isFavorite = false, isDownloaded = false, chapters = chapters2,
            transcript = finish(listOf(
                t("10:12", "Nobody in that room expected what happened next.", "房间里没有人料到接下来发生的事。", "fang jian li mei you ren liao dao jie xia lai fa sheng de shi."),
                t("10:21", "The cameras kept rolling as the crowd pushed forward.", "人群向前涌，摄像机一直在拍。", "ren qun xiang qian yong, she xiang ji yi zhi zai pai."),
                t("10:30", "What started as a celebration became something else entirely.", "起初的庆祝，彻底变了味。", "qi chu de qing zhu, che di bian le wei."),
                t("10:40", "And the country watched it all unfold, live, on television.", "全国通过电视直播看着这一切上演。", "quan guo tong guo dian shi zhi bo kan zhe zhe yi qie shang yan."),
                t("10:52", "Later, historians would point to that night as a turning point.", "后来，历史学家把那一夜视为转折点。", "hou lai, li shi xue jia ba na yi ye shi wei zhuan zhe dian."),
                t("11:05", "But in the moment, it just felt like America.", "但在那一刻，它感觉就是美国本身。", "dan zai na yi ke, ta gan jue jiu shi mei guo ben shen."),
            )),
        )

        val chapters3 = listOf(
            Chapter("开场", 0), Chapter("屋顶上的历史", 300),
            Chapter("卡特的白宫", 780), Chapter("拆下来之后", 1560),
        )
        val ep3 = ExEpisode(
            show = p99,
            episode = Episode(
                id = "ep-3", showId = p99.id,
                title = "100 Objects #24: White House Solar Panels",
                dateLabel = "2026/11/13", durationSec = 2367, audioUrl = null, isSample = true,
                chapters = chapters3,
            ),
            numberLabel = "#24", isNew = true, isFavorite = true, isDownloaded = true, chapters = chapters3,
            transcript = finish(listOf(
                t("14:10", "In 1979, thirty-two solar panels were installed on the White House roof.", "1979 年，白宫屋顶装上了三十二块太阳能板。", "yi jiu qi jiu nian, bai gong wu ding zhuang shang le san shi er kuai tai yang neng ban."),
                t("14:24", "They were meant to signal a new era of energy in America.", "它们本意是宣告美国能源新时代的到来。", "ta men ben yi shi xuan gao mei guo neng yuan xin shi dai de dao lai."),
                t("14:37", "But three years later, the panels were taken down.", "但三年后，这些板子被拆了下来。", "dan san nian hou, zhe xie ban zi bei chai le xia lai."),
                t("14:46", "Most of them ended up in a warehouse in Virginia.", "大多数最后进了弗吉尼亚州的一间仓库。", "da duo shu zui hou jin le fu ji ni ya zhou de yi jian cang ku."),
                t("14:56", "Decades later, one of them was still producing electricity.", "几十年后，其中一块仍在发电。", "ji shi nian hou, qi zhong yi kuai reng zai fa dian."),
                t("15:08", "That's the part almost nobody remembers.", "而这部分，几乎没人记得。", "er zhe bu fen, ji hu mei ren ji de."),
            )),
        )

        val chapters4 = listOf(
            Chapter("开场", 0), Chapter("低谷", 240),
            Chapter("一封信", 900), Chapter("回到镜头前", 1500),
        )
        val ep4 = ExEpisode(
            show = daily,
            episode = Episode(
                id = "ep-4", showId = daily.id,
                title = "Olivia Wilde Hit Bottom. Here's How She Bounced Back.",
                dateLabel = "2026/11/14", durationSec = 3050, audioUrl = null, isSample = true,
                chapters = chapters4,
            ),
            numberLabel = "", isNew = false, isFavorite = true, isDownloaded = true, chapters = chapters4,
            transcript = finish(listOf(
                t("19:58", "She had never been what Hollywood calls a safe investment.", "她从来不是好莱坞眼中的稳妥投资。", "ta cong lai bu shi hao lai wu yan zhong de wen tuo tou zi."),
                t("20:10", "After the studio stopped calling, she moved back home.", "片厂不再找她之后，她搬回了家。", "pian chang bu zai zhao ta zhi hou, ta ban hui le jia."),
                t("20:22", "Then a friend sent her a script that nobody else wanted.", "后来朋友寄给她一个别人都不要的剧本。", "hou lai peng you ji gei ta yi ge bie ren dou bu yao de ju ben."),
                t("20:34", "She said yes before she even finished reading it.", "她还没读完就答应了。", "ta hai mei du wan jiu da ying le."),
                t("20:46", "The rest, as they say, is the comeback.", "剩下的，正如人们所说，就是王者归来的故事。", "sheng xia de, zheng ru ren men suo shuo, jiu shi wang zhe gui lai de gu shi."),
            )),
        )

        val chapters5 = listOf(
            Chapter("开场", 0), Chapter("Contracts 提案", 300),
            Chapter("争议焦点", 900), Chapter("委员会表决", 2400),
        )
        val ep5 = ExEpisode(
            show = algo,
            episode = Episode(
                id = "ep-5", showId = algo.id,
                title = "Episode 312: The C++26 Contracts Fiasco",
                dateLabel = "2026/11/12", durationSec = 3490, audioUrl = null, isSample = true,
                chapters = chapters5,
            ),
            numberLabel = "#312", isNew = true, isFavorite = true, isDownloaded = false, chapters = chapters5,
            transcript = finish(listOf(
                t("16:30", "The proposal was supposed to be a simple cleanup.", "这份提案本该只是一次简单的清理。", "zhe fen ti an ben gai zhi shi yi ci jian dan de qing li."),
                t("16:42", "But by the third revision, twenty-two national bodies had opinions.", "但到第三版时，二十二个国家机构都有了意见。", "dan dao di san ban shi, er shi er ge guo jia ji gou dou you le yi jian."),
                t("16:55", "Some called it necessary; others called it a threat to portability.", "有人说它必要，也有人称它威胁可移植性。", "you ren shuo ta bi yao, ye you ren cheng ta wei xie ke yi zhi xing."),
                t("17:08", "In the end, the committee split almost down the middle.", "最终，委员会几乎一半对一半地分裂了。", "zui zhong, wei yuan hui ji hu yi ban dui yi ban de fen lie le."),
                t("17:22", "Wherever you stand, the wording is going to matter for years.", "无论立场如何，具体措辞都会影响很多年。", "wu lun li chang ru he, ju ti cuo ci dou hui ying xiang hen duo nian."),
            )),
        )
        return listOf(ep0, ep1, ep2, ep3, ep4, ep5)
    }

    /** 预览用本地文件（正式产品里来自 vm.localFiles + 批量转写状态）。 */
    fun localFiles(): List<ExLocalFile> = listOf(
        ExLocalFile("local-1", "TE", "TED Radio Hour 访谈.mp3", "42 分钟 · 已转写", active = false, done = true),
        ExLocalFile("local-2", "AI", "ai 访谈 第 3 期.m4a", "18 分钟 · 待转写", active = false, done = false),
    )

    /** 预览用摘录本 / 书签 / 笔记（正式产品里来自 vm.excerpts / vm.bookmarks / vm.notes）。 */
    fun excerpts(): List<ExExcerptItem> {
        val eps = episodes()
        return listOf(
            ExExcerptItem(
                id = "ex-1", episodeId = eps[0].id, range = "0:12–0:28",
                text = "我们把注意力交给算法的那一刻，就已经把好奇心外包出去了。",
                source = "${eps[0].episode.title} · ${eps[0].show.name}", startSec = 12.0,
            ),
            ExExcerptItem(
                id = "ex-2", episodeId = eps[1].id, range = "4:05–4:19",
                text = "噪声不是敌人，它是信号还没被读懂的另一种排列。",
                source = "${eps[1].episode.title} · ${eps[1].show.name}", startSec = 245.0,
            ),
        )
    }

    fun bookmarks(): List<ExBookmarkItem> {
        val eps = episodes()
        return listOf(
            ExBookmarkItem(
                id = "${eps[0].id}@12.00", episodeId = eps[0].id,
                quote = "“Curiosity is not a luxury; it is a practice.”",
                line = "好奇心不是奢侈品，而是一种练习。",
                source = "${eps[0].show.name} · 第 12 秒", startSec = 12.0,
            ),
            ExBookmarkItem(
                id = "${eps[1].id}@245.00", episodeId = eps[1].id,
                quote = "“Noise is signal that has not been read yet.”",
                line = "",
                source = "${eps[1].show.name} · 第 245 秒", startSec = 245.0,
            ),
        )
    }

    fun notes(): List<ExNoteItem> {
        val eps = episodes()
        return listOf(
            ExNoteItem(
                key = "${eps[0].id}:1798200000000", episodeId = eps[0].id, at = 1798200000000L,
                quote = "“先问是什么，再问为什么。”",
                body = "听到这里暂停了一下：先描述现象，不急着解释；解释得越早，看到的越少。",
                source = "${eps[0].show.name} · 12月25日 14:40",
            ),
            ExNoteItem(
                key = "${eps[1].id}:1798286400000", episodeId = eps[1].id, at = 1798286400000L,
                quote = "“把注意力当作一种可以训练的肌肉。”",
                body = "",
                source = "${eps[1].show.name} · 12月26日 14:40",
            ),
        )
    }

    /** 预览用收听统计（正式产品里来自 vm.listenOverview() + vm.listeningSummary()）。 */
    fun stats(): ExStats {
        val eps = episodes()
        val week = listOf(
            ExStatBar("2026-12-20", "日", 20, 0L, today = false),
            ExStatBar("2026-12-21", "一", 21, 600_000L, today = false),
            ExStatBar("2026-12-22", "二", 22, 1_800_000L, today = false),
            ExStatBar("2026-12-23", "三", 23, 3_600_000L, today = false),
            ExStatBar("2026-12-24", "四", 24, 1_200_000L, today = false),
            ExStatBar("2026-12-25", "五", 25, 0L, today = false),
            ExStatBar("2026-12-26", "六", 26, 5_400_000L, today = true),
        )
        fun row(e: ExEpisode, ms: Long, count: Int) =
            ExStatShow(e.show, e.show.id, e.show.name, e.show.cat, ms, count)
        val monthTotal = 32_400_000L // 9 小时
        return ExStats(
            monthTotalMs = monthTotal,
            monthFinished = 12,
            monthRead = 4,
            streakDays = 5,
            weekBars = week,
            monthTop = listOf(row(eps[0], 5_400_000L, 3), row(eps[1], 3_600_000L, 2)),
            totalMs = 41_400_000L, // 11 小时 30 分钟
            listenedCount = 42,
            finishedCount = 18,
            progressCount = 7,
            topShows = listOf(row(eps[0], 12_600_000L, 6), row(eps[1], 9_000_000L, 4), row(eps[3], 3_600_000L, 2)),
            year = 2026,
            yearMonths = (1..12).map { m ->
                val total = if (m == 12) monthTotal else if (m == 11) 18_000_000L else 0L
                ExStatMonth(
                    month = m,
                    totalMs = total,
                    episodes = if (total > 0L) (if (m == 12) 12 else 6) else 0,
                    activeDays = if (total > 0L) 6 else 0,
                    averageDailyMs = if (total > 0L) total / 6 else 0L,
                    current = m == 12,
                )
            },
            heatDays = run {
                val today = LocalDate.now()
                (125 downTo 0).map { back ->
                    val date = today.minusDays(back.toLong())
                    val ms = when {
                        back == 0 -> 2_400_000L
                        back % 7 == 3 -> 0L
                        back % 5 == 0 -> 5_400_000L
                        back % 3 == 0 -> 3_600_000L
                        else -> 1_200_000L
                    }
                    ExStatHeat(date.toString(), ms, today = back == 0)
                }
            },
        )
    }

    /** 预览用「更新日历」摘要：今天 / 明天 / 已超期各一条，与首页「更新日历」和日历页同一份 ExCalendar 结构。 */
    fun calendar(): ExCalendar {
        val eps = episodes()
        val shows = eps.map { it.show }.distinctBy { it.id }
        val zone = ZoneId.systemDefault()
        val now = LocalDate.now()
        fun dayStart(offset: Long): Long =
            now.plusDays(offset).atStartOfDay(zone).toInstant().toEpochMilli()
        val predictions = listOf(
            ExShowPrediction(
                show = shows[0],
                dueDayMs = dayStart(1),
                lastDayMs = dayStart(-3),
                overdueDays = 0,
                scheduleLabel = "每周一、三更新",
                gapCount = 8,
            ),
            ExShowPrediction(
                show = shows[1],
                dueDayMs = dayStart(2),
                lastDayMs = dayStart(-4),
                overdueDays = 0,
                scheduleLabel = "每天更新",
                gapCount = 8,
            ),
            ExShowPrediction(
                show = shows[2],
                dueDayMs = dayStart(-2),
                lastDayMs = dayStart(-9),
                overdueDays = 2,
                scheduleLabel = "平均 7 天一更",
                gapCount = 5,
            ),
        )
        return ExCalendar(
            todayMs = dayStart(0),
            predictions = predictions,
            subscribed = shows.size,
            shown = shows.size,
            unpredicted = (shows.size - predictions.size).coerceAtLeast(0),
        )
    }

    fun statsDayDetail(): List<ExStatDayEpisode> {
        val eps = episodes()
        return listOf(
            ExStatDayEpisode(eps[0].episode.title, 2_400_000L),
            ExStatDayEpisode(eps[1].episode.title, 1_200_000L),
        )
    }

    /** 预览用电台目录（正式产品里来自 RadioController 的在线目录 + 本机收藏）。 */
    fun stations(): List<ExStation> = listOf(
        ExStation(
            id = "demo-news", name = "NPR News Now", meta = "美国 · 新闻", isFavorite = true,
            country = "美国", city = "Washington, D.C.", tags = "新闻 · 谈话",
            codec = "MP3", bitrate = 128, streamCount = 2, hq = true,
        ),
        ExStation(
            id = "demo-bbc", name = "BBC World Service", meta = "英国 · 新闻 · 谈话",
            country = "英国", city = "London", tags = "新闻 · 谈话 · 国际",
            codec = "MP3", bitrate = 96, streamCount = 3,
        ),
        ExStation(
            id = "demo-kexp", name = "KEXP 90.3 FM", meta = "美国 · 独立音乐",
            country = "美国", city = "Seattle", tags = "独立音乐 · 另类摇滚",
            codec = "AAC", bitrate = 160, streamCount = 2, hq = true,
        ),
        ExStation(
            id = "demo-fip", name = "FIP", meta = "法国 · 音乐 · 爵士",
            country = "法国", city = "Paris", tags = "爵士 · 电子 · 世界音乐",
            codec = "AAC", bitrate = 192, streamCount = 2, hq = true,
        ),
        ExStation(
            id = "demo-r4", name = "BBC Radio 4", meta = "英国 · 谈话 · 文化",
            country = "英国", city = "London", tags = "谈话 · 文化 · 戏剧",
            codec = "MP3", bitrate = 128, streamCount = 2,
        ),
        ExStation(
            id = "demo-test", name = "Test Radio", meta = "测试 · 320k",
            country = "测试", tags = "320k", codec = "MP3", bitrate = 320, streamCount = 1,
        ),
    )

    /** 预览直播电台的实时识别行（正式产品来自音频抽头识别结果，跟随直播播放逐行追加）。 */
    fun radioLiveLines(stationName: String): List<ExLiveLine> = listOf(
        0.0 to "$stationName，正在直播。",
        4.0 to "接下来这首曲子来自今年的新专辑。",
        9.0 to "整点新闻稍后回来。",
    ).map { (sec, text) -> ExLiveLine(sec, LiveAsrRules.formatClock(sec), text) }
}

/** 预览页封面加载：直接读 `assets/covers/<show.id>.jpg`（与 App 的 AndroidCoverLoader 接口一致）。 */
class AssetCoverLoader(private val context: Context) : CoverLoader {
    private val cache = object : LinkedHashMap<String, ImageBitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean = size > 16
    }

    override fun peek(show: Show): ImageBitmap? = synchronized(cache) { cache[show.id] }

    override fun peekTint(show: Show): TintPair? = null

    override suspend fun load(show: Show): ImageBitmap? = withContext(Dispatchers.IO) {
        synchronized(cache) { cache[show.id] }?.let { return@withContext it }
        val bmp = runCatching {
            context.assets.open("covers/${show.id}.jpg").use { BitmapFactory.decodeStream(it) }
        }.getOrNull() ?: return@withContext null
        val image = bmp.asImageBitmap()
        synchronized(cache) { cache[show.id] = image }
        image
    }

    override suspend fun tint(show: Show): TintPair? = null
}

/**
 * 预览控制器：与正式产品适配器同形（持有 [ExUiState]、吃掉 [ExIntent]），
 * 只是数据来自 [ExpressiveDemoData]，播放进度用本地时钟推进。
 */
/** 预览生词本条目（内存态）：原词 + 释义 + 三态（已掌握 / 已忽略）+ 加入时间 + 语境句。 */
private data class DemoVocab(
    var word: String,
    var meaning: String,
    var known: Boolean,
    var at: Long = 0L,
    var context: String = "",
    var ignored: Boolean = false,
)

class ExpressiveDemoController(
    systemDark: () -> Boolean,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
) {
    private val episodes = ExpressiveDemoData.episodes()
    private val first = episodes.first()
    /** 预览电台总表：分类切换与收藏切换都在这份上派生，避免切分类后收藏态丢失。 */
    private var catalog: List<ExStation> = ExpressiveDemoData.stations()

    /** 预览下载进度：示例里留一集下载中的（35%），便于看到进度条与「取消下载」；正式产品来自 vm.downloadProgress。 */
    private var dlProgress: Map<String, Float> = mapOf("ep-2" to 0.35f)

    /** 预览搜索记录（对齐 VM recentSearches 默认三条）：最近在前，最多 8 条。 */
    private var recentSearches: List<String> = listOf("剧本", "排练", "地铁图")
    /** 预览在线目录检索：已发出关键词（对齐 vm.onlineQuery）与已订阅命中的 feedUrl。 */
    private var onlineQuery = ""
    private val onlineSubs: MutableSet<String> = mutableSetOf()

    /** 预览正文面板：广告区间（自动跳过 / 级别与设置页共用 state.skipAds / state.skipLevelKey）、本集问答（查询 / 命中 / AI 回答）、离线转写（模型就绪 / 产物句数）。 */
    private var adAiScanned = false
    private val adRemoved: MutableSet<String> = mutableSetOf()
    private val adManual: MutableMap<String, MutableList<AdRange>> = mutableMapOf()
    private var adMark: Pair<String, Int>? = null
    private var askEpisodeId: String? = null
    private var askQuery = ""
    private var askSearched = false
    private var askHits: List<AskHit> = emptyList()
    private var askAi: AiAnswerState? = null
    private var asrModelReady = false
    private val asrResults: MutableMap<String, Int> = mutableMapOf()
    /** 预览生词本：词（小写）→ 原词 + 释义 + 是否已掌握；查词卡与生词本操作都在这份上走。 */
    private val vocab: MutableMap<String, DemoVocab> = mutableMapOf<String, DemoVocab>().apply {
        put(VocabStore.keyOf("resonance"), DemoVocab("resonance", "共鸣；回声", known = false, at = 1_798_287_000_000L, context = "Noise is signal that has not been read yet."))
        put(VocabStore.keyOf("curiosity"), DemoVocab("curiosity", "好奇心", known = true, at = 1_798_200_000_000L, context = "Curiosity is not a luxury; it is a practice."))
    }

    /** 查词卡派生：把查词目标补上生词本已有条目（状态 / 释义）、词形提示与 AI 可用性（预览里视为可用）。 */
    private fun withWord(s: ExUiState): ExUiState {
        val t = s.word ?: return s.copy(word = null)
        val existing = vocab[VocabStore.keyOf(t.word)]
        return s.copy(
            word = ExpressiveMapping.wordCard(
                word = t.word,
                episodeId = t.episodeId,
                sentenceEn = t.sentenceEn,
                sentenceZh = t.sentenceZh,
                startSec = t.startSec,
                existingKnown = existing?.known,
                existingMeaning = existing?.meaning.orEmpty(),
                hint = VocabStore.fallbackMeaning(t.word),
                aiConfigured = true,
                existingIgnored = existing?.ignored ?: false,
            ),
        )
    }

    /** 实时识别静默停止：保留模块开关与提前量，清掉会话内容（换集 / 换台 / 模块关闭 / 停止时用）。 */
    private fun stoppedLive(prev: ExLiveAsr, moduleOn: Boolean = prev.moduleOn): ExLiveAsr =
        ExLiveAsr(moduleOn = moduleOn, leadSecs = prev.leadSecs)

    /** 媒体切换时的实时识别收尾：会话属于新媒体则保留，否则静默停止（对齐 VM 换集 / 换台行为）。 */
    private fun liveAfterMediaChange(live: ExLiveAsr, nextMediaId: String?): ExLiveAsr =
        if (!live.on || live.episodeId == nextMediaId) live else stoppedLive(live)

    /** 切回单集时清掉活动台与「在播」标记（对齐 RadioController.stopSession：切回单集 / 视频即退出电台会话）。 */
    private fun ExUiState.clearRadio(): ExUiState =
        if (radioOnAir == null && radioLiveId == null) {
            this
        } else {
            copy(
                radioOnAir = null,
                radioLiveId = null,
                radioNowLine = "",
                radioStations = radioStations.map { if (it.isLive) it.copy(isLive = false) else it },
            )
        }

    private fun demoBytes(e: ExEpisode): Long = (e.durationMs / 1000L) * 16_000L

    /** 由当前单集的 isDownloaded + 演示进度重算下载页的全部展示位（正式产品由桥接从 VM 实时读取）。 */
    private fun withDownloads(s: ExUiState): ExUiState {
        val done = s.episodes.filter { it.isDownloaded }
        val ids = (done.map { it.id } + dlProgress.keys).distinct().sorted()
        val list = ids.mapNotNull { id ->
            val e = s.episodes.firstOrNull { it.id == id } ?: return@mapNotNull null
            val frac = dlProgress[id]
            val downloading = frac != null
            val fraction = (frac ?: 0f).coerceIn(0f, 1f)
            val label = when {
                downloading -> "下载中 ${(fraction * 100).toInt()}%"
                e.isDownloaded -> ExFormat.bytes(demoBytes(e))
                else -> "未完成"
            }
            ExDownloadItem(
                id = id, show = e.show, title = e.episode.title, sub = "$label · ${e.show.name}",
                downloading = downloading, fraction = fraction, done = e.isDownloaded,
            )
        }
        return s.copy(
            downloads = list,
            downloadTotalBytes = done.sumOf { demoBytes(it) },
            downloadCount = done.size,
            downloadCurrentEnabled = s.nowPlaying != null,
        )
    }

    var state by mutableStateOf(
        ExUiState(
            appearance = ExAppearance.Dark,
            systemDark = systemDark(),
            episodes = episodes,
            favorites = episodes.filter { it.isFavorite },
            radioStations = catalog,
            searchRecent = recentSearches,
            inbox = episodes.take(4).mapIndexed { i, e -> ExInboxItem(e, unread = i < 2) },
            inboxUnread = 2,
            excerpts = ExpressiveDemoData.excerpts(),
            bookmarks = ExpressiveDemoData.bookmarks(),
            notes = ExpressiveDemoData.notes(),
            history = listOf(
                ExHistoryItem(
                    id = "ep-0", episode = episodes[0], title = episodes[0].episode.title,
                    showName = episodes[0].show.name, positionMs = 1_692_000L, finished = false,
                ),
                ExHistoryItem(
                    id = "ep-1", episode = episodes[1], title = episodes[1].episode.title,
                    showName = episodes[1].show.name, positionMs = 4_159_000L, finished = true,
                ),
                ExHistoryItem(
                    id = "ep-gone", episode = null, title = "已下架的一集",
                    showName = "旧节目", positionMs = 120_000L, finished = false,
                ),
            ),
            heroId = first.id,
            nowPlayingId = first.id,
            queue = episodes,
            isPlaying = true,
            positionMs = ExpressiveDemoData.starts[first.id] ?: 0L,
            liked = first.isFavorite,
            inQueue = true, // 预览初始队列 = 全部示例单集
            dateLabel = SimpleDateFormat("M月d日 EEEE", Locale.CHINESE).format(Date()),
            // 首页模块化新增的「更新日历 / 收听小结 / 复习生词」在预览里也有数据，开启即可看到卡片。
            calendar = ExpressiveDemoData.calendar(),
            stats = ExpressiveDemoData.stats(),
            // 预览里的缓存占用是示例数字（不读真实磁盘）；「清空缓存」在预览里归零，不删真文件。
            transcriptCacheFiles = 12,
            transcriptCacheBytes = 3_481_600L,
            coverCacheFiles = 48,
            coverCacheBytes = 9_437_184L,
            // 数据卡片读数：预览用示例数字对齐经典「数据管理」的三行导出摘要。
            exportProgressCount = ExpressiveDemoData.starts.size,
            exportListenDays = 14,
            exportNotesCount = ExpressiveDemoData.notes().size,
            exportBookmarksCount = ExpressiveDemoData.bookmarks().size,
            // 订阅与 RSS：预览默认第一个节目已订阅（与 subs 初值一致）；网络路由默认直连。
            subscriptionsCount = 1,
            builtInShows = episodes.map { it.show }.distinctBy { it.id }.map {
                ExpressiveMapping.settingsShow(it, it.id == first.show.id)
            },
            proxyMode = "direct",
            proxyLabel = "直连",
            // 插件：预置一个已安装外部插件示例（能力摘要与 PluginRules.capabilitySummary 同文案）。
            installedPlugins = listOf(
                ExInstalledPlugin(
                    id = "md-export",
                    name = "文字稿 Markdown 导出",
                    version = "1.2.0",
                    enabled = true,
                    capabilities = "读取当前单集文字稿 / 读取笔记与书签",
                ),
            ),
            extras = ExUiExtras(),
        )
    )
        private set

    fun send(intent: ExIntent) {
        state = reduce(state, intent)
    }

    fun setSystemDark(value: Boolean) {
        if (state.systemDark != value) state = state.copy(systemDark = value)
    }

    /** 本地时钟：每 120ms 推进一次播放进度（正式产品由播放引擎回传 position）。 */
    suspend fun run() {
        var last = clock()
        while (true) {
            delay(120)
            val now = clock()
            val dt = now - last
            last = now
            val s = state
            if (!s.isPlaying) continue
            val dur = s.durationMs
            if (dur <= 0L) continue
            val next = s.positionMs + (dt * s.speed).toLong()
            if (next >= dur) {
                state = switchEpisode(s, 1)
            } else {
                state = s.copy(positionMs = next)
            }
        }
    }

    /** 预览分类过滤：收藏只显示收藏台，其余分类在预览里共用同一份示例目录。 */
    private fun demoRadioList(category: String, liveId: String?): List<ExStation> =
        when (category) {
            ExRadioCat.Favorites.key -> catalog.filter { it.isFavorite }
            ExRadioCat.Mine.key -> demoCustomStations
            else -> catalog
        }.map { it.copy(isLive = it.id == liveId) }

    /** 预览里的自建电台（「我的电台」分类 + 添加 / 移除都作用在这份上；正式产品由 vm.radioCustomStations 提供）。 */
    private val demoCustomStations: MutableList<ExStation> = mutableListOf()

    /** 预览节目单：按当前时间造三档节目，落到正在播出那一档，便于看到 EPG 的全部状态。 */
    private fun demoRadioSchedule(): RadioSchedule {
        val zone = java.time.ZoneId.of("Asia/Shanghai")
        val nowMin = RadioScheduleRules.minutesOfDay(System.currentTimeMillis(), zone)
        val start = (nowMin - 30).coerceAtLeast(0)
        val day = RadioScheduleRules.dayKey(System.currentTimeMillis(), zone)
        return RadioSchedule(
            providerId = "demo",
            providerLabel = "节目单",
            zoneId = zone.id,
            day = day,
            programs = listOf(
                RadioProgram(start, start + 60, "早间新闻", "新闻编辑部"),
                RadioProgram(start + 60, start + 120, "文化访谈", "主持人"),
                RadioProgram(start + 120, start + 180, "音乐现场", ""),
            ),
            fetchedAt = System.currentTimeMillis(),
        )
    }

    /** 预览里的电台详情（与桥接同口径：真实台字段可得的都映射，其余取预览站点的 meta）。 */
    private fun demoStationDetail(s: ExUiState, id: String): ExStationDetail? {
        val st = (catalog + demoCustomStations).firstOrNull { it.id == id } ?: return null
        val isLive = s.radioOnAir?.id == id
        return ExStationDetail(
            station = st.copy(isLive = isLive),
            place = st.meta.ifBlank { "网络电台" },
            meta = "",
            isCustom = st.id.startsWith("custom:"),
            isLive = isLive,
            isPlaying = isLive && s.isPlaying,
            homepage = null,
            nowTitle = if (isLive) s.radioNowLine else "",
            nowSource = "",
            schedule = ExpressiveMapping.radioScheduleView(
                schedule = demoRadioSchedule(),
                loading = false,
                error = null,
                unsupported = false,
                fromCache = false,
                nowMs = System.currentTimeMillis(),
            ),
        )
    }

    private fun ExUiState.patch(id: String?, transform: (ExEpisode) -> ExEpisode): ExUiState {
        if (id == null) return this
        return copy(
            episodes = episodes.map { if (it.id == id) transform(it) else it },
            queue = queue.map { if (it.id == id) transform(it) else it },
        )
    }

    private fun switchEpisode(s: ExUiState, delta: Int): ExUiState {
        val q = s.queue
        if (q.isEmpty()) return s
        val idx = q.indexOfFirst { it.id == s.nowPlayingId }.let { if (it < 0) 0 else it }
        val target = q[(idx + delta + q.size) % q.size]
        return s.copy(
            nowPlayingId = target.id,
            heroId = target.id,
            positionMs = ExpressiveDemoData.starts[target.id] ?: 0L,
            liked = target.isFavorite,
            inQueue = target.id in q.map { it.id },
            isPlaying = true,
            // 换集自动静默停止实时识别（对齐经典 LiveAsrController 的换集行为），并退出查词模式
            live = liveAfterMediaChange(s.live, target.id),
            trLookup = if (target.id != s.nowPlayingId) false else s.trLookup,
        ).clearRadio()
    }

    /** 设置 · 内置节目订阅行：按当前预览订阅态（subs）重算。 */
    private fun demoBuiltInShows(s: ExUiState): List<ExSettingsShow> =
        demoShows(s).map { ExpressiveMapping.settingsShow(it, it.id in subs) }

/** 预览订阅态：默认把示例里第一个节目设为已订阅，方便同时看到「已订阅 / 订阅」两种态。 */
    private val subs: MutableSet<String> = mutableSetOf(ExpressiveDemoData.episodes().first().show.id)

    /** 预览收听进度（分数）：ep-1 听完、ep-4 进行中，其余未听；当前播放集由 nowPlayingId 单独标出。 */
    private val demoProgress: Map<String, Float> = mapOf("ep-1" to 1f, "ep-4" to 0.42f)

    private fun demoShows(s: ExUiState): List<com.myt.cover.model.Show> = s.episodes.map { it.show }.distinctBy { it.id }

    /** 由当前目录 + 预览订阅态重算发现页三块（正式产品由桥接从 VM 实时派生）。 */
    private fun withDiscover(s: ExUiState, chip: String?): ExUiState {
        val discover = ExpressiveMapping.discover(
            shows = demoShows(s),
            episodesCount = { id -> s.episodes.count { it.show.id == id } },
            subscribed = { it in subs },
            chip = chip,
        )
        return s.copy(
            discover = discover,
            discoverChip = chip,
            chartRegion = s.chartRegion.ifBlank { "中国大陆" },
            chartTab = s.chartTab.ifBlank { "总榜" },
        )
    }

    /** 由目录 + 预览订阅态 + 收件箱未读重算「全部节目」页（正式产品由桥接按 VM 的 unreadByShow 口径派生）。 */
    private fun withAllShows(s: ExUiState): ExUiState {
        val unread = s.inbox.filter { it.unread }.groupingBy { it.episode.show.id }.eachCount()
        val rows = demoShows(s).map { show ->
            ExpressiveMapping.showRow(show, unread[show.id] ?: 0, show.id in subs)
        }
        return s.copy(allShows = rows)
    }

    /**
     * 我的播客（订阅节目库）：与正式产品同一份 LibraryRules 过滤 / 排序（只看已订阅），
     * 再拼成「N 集 · 频率」+ 未读计数的行。
     */
    private fun withLibrary(s: ExUiState): ExUiState {
        val unread = s.inbox.filter { it.unread }.groupingBy { it.episode.show.id }.eachCount()
        val ordered = LibraryRules.apply(
            shows = demoShows(s),
            subscribedIds = subs,
            chip = s.libraryChip.key,
            query = s.libraryQuery,
            unreadIds = unread.keys,
            episodeCount = { id -> s.episodes.count { it.show.id == id } },
        )
        val rows = ordered.map { show ->
            ExpressiveMapping.libraryRow(show, s.episodes.count { it.show.id == show.id }, unread[show.id] ?: 0, true)
        }
        return s.copy(library = rows)
    }

    /** 添加订阅浮层里的「推荐订阅」：对齐经典 AddFeedSheet 的两档目录节目（daily / hidden）。 */
    private fun demoRecommended(s: ExUiState): List<ExShowCard> {
        val unread = s.inbox.filter { it.unread }.groupingBy { it.episode.show.id }.eachCount()
        return listOf("daily", "hidden").mapNotNull { id -> demoShows(s).firstOrNull { it.id == id } }.map { show ->
            ExpressiveMapping.showRow(show, unread[show.id] ?: 0, show.id in subs)
        }
    }

/** 预览榜单：三行按「地区 · 分类」命名，第一行已订阅、第二行查询中（真实数据来自 VM.chartEntries）。 */
    private fun demoChart(region: String, tab: String): List<ExChartEntry> =
        demoChartEntries(listOf("$region · $tab 第 1 名", "$region · $tab 第 2 名", "$region · $tab 第 3 名"))

    /** 由目录单集 + 预览进度重算节目详情（hero / 筛选后的单集行）。 */
    private fun withShow(s: ExUiState): ExUiState {
        val id = s.showId ?: return s.copy(showDetail = null)
        val show = s.episodes.firstOrNull { it.show.id == id }?.show ?: return s.copy(showDetail = null)
        val all = s.episodes.filter { it.show.id == id }.map { it.episode }
        val detail = ExpressiveMapping.showDetail(
            show = show,
            all = all,
            tab = s.showTab,
            subscribed = id in subs,
            latestId = all.firstOrNull()?.id,
            flags = { ep ->
                val frac = demoProgress[ep.id] ?: 0f
                val isCurrent = s.nowPlayingId == ep.id
                ExEpisodeFlags(
                    isCurrent = isCurrent,
                    playing = isCurrent && s.isPlaying,
                    finished = frac >= 0.999f,
                    partial = frac > 0.001f && frac < 0.999f,
                    fraction = frac,
                    downloaded = s.episodes.firstOrNull { it.id == ep.id }?.isDownloaded == true,
                )
            },
        )
        return s.copy(showDetail = detail)
    }

    /** 预览广告区间底表：ep-0 有一段「广告」+ 一段「自我推广」；AI 扫描再补一段 AI 命中；再叠加手动标记与已忽略。 */
    private fun demoAdRanges(s: ExUiState, id: String): List<AdRange> {
        val base = when (id) {
            "ep-0" -> listOf(
                AdRange(start = 55f, end = 92f, why = "口播提及赞助商与优惠码", tag = TAG_AD),
                AdRange(start = 1620f, end = 1650f, why = "订阅与周边推广", tag = TAG_PROMO),
            )
            else -> emptyList()
        }
        val ai = if (adAiScanned && id == "ep-0") {
            listOf(AdRange(start = 2365f, end = 2390f, why = "结尾致谢与会员推广", strong = true, ai = true, tag = TAG_AD))
        } else {
            emptyList()
        }
        return (base + (adManual[id] ?: emptyList()) + ai).filterNot { "${id}:${it.start.toInt()}" in adRemoved }
    }

    /** 预览本集问答的本地检索：与正式产品同一份 [EpisodeAsk.search]，取前 [EpisodeAsk.HIT_ROWS] 条。 */
    private fun demoAskSearch(ex: ExEpisode, query: String): List<AskHit> {
        if (query.isBlank()) return emptyList()
        val cues = ex.transcript.map { AskCue(start = it.startSec, end = it.endSec, text = it.en, zh = it.zh) }
        return EpisodeAsk.search(cues, query).take(EpisodeAsk.HIT_ROWS)
    }

    /** 由当前在播单集与插件开关重算学习卡片页（停用 / 无在播 / 就绪挑 4 句；预览文字稿恒就绪）。 */
    private fun withCards(s: ExUiState): ExUiState {
        val cur = s.episodes.firstOrNull { it.id == s.nowPlayingId }
        val rawLines = cur?.transcript.orEmpty().mapIndexed { i, l -> TranscriptLine(i, l.startSec, l.endSec, l.en, l.zh, emptyList()) }
        return s.copy(
            cards = ExpressiveMapping.cards(
                enabled = s.cardsEnabled,
                ep = cur?.episode,
                show = cur?.show,
                transcriptReady = cur != null,
                transcriptError = null,
                transcriptLines = rawLines,
            )
        )
    }

    /** 由当前单集、字幕与面板状态重算单集详情正文四面板（正式产品由桥接从 VM 实时派生）。 */
    private fun withPanels(s: ExUiState): ExUiState {
        val id = s.episodeId ?: return s.copy(episodePanels = null)
        val ex = s.episodes.firstOrNull { it.id == id } ?: return s.copy(episodePanels = null)
        return s.copy(episodePanels = panelsFor(s, id, ex))
    }

    /** 字幕页本集分段的数据派生（预览替身）：生词本列表（倒序）+ 当前集章节是否在加载（预览一直已就绪）。 */
    private fun syncVocab(s: ExUiState): ExUiState {
        val keep = s.view == ExView.Transcript || s.view == ExView.Home || s.sheet == ExSheet.VocabReview
        if (!keep) {
            return if (s.vocab.isNotEmpty() || s.trChaptersLoading) s.copy(vocab = emptyList(), trChaptersLoading = false) else s
        }
        val list = vocab.values
            .map { ExVocabItem(word = it.word, meaning = it.meaning, known = it.known, context = it.context, at = it.at, ignored = it.ignored) }
            .sortedByDescending { it.at }
        return s.copy(vocab = list, trChaptersLoading = false)
    }

    /**
     * 字幕页「更多」的本集子浮层（本集问答 / 广告区间 / 离线转写）：与单集详情同一份面板映射，
     * 跟随当前在播单集实时重算（正式产品由桥接在打开这三个浮层时派生 readerPanels）。
     */
    private fun syncTranscriptPanels(s: ExUiState): ExUiState {
        val need = s.view == ExView.Transcript &&
            (s.sheet == ExSheet.ReaderAsk || s.sheet == ExSheet.ReaderAd || s.sheet == ExSheet.ReaderAsr)
        if (!need) return if (s.readerPanels != null) s.copy(readerPanels = null) else s
        val id = s.nowPlayingId ?: return s.copy(readerPanels = null)
        val ex = s.episodes.firstOrNull { it.id == id } ?: return s.copy(readerPanels = null)
        return s.copy(readerPanels = panelsFor(s, id, ex))
    }

    /** 单集面板映射（预览替身）：广告区间 / 本集问答 / Podcasting 2.0 / 离线语音转写。 */
    private fun panelsFor(s: ExUiState, id: String, ex: ExEpisode): ExEpisodePanels {
        val lines = ex.transcript
        val ad = if (lines.isEmpty()) {
            null
        } else {
            ExpressiveMapping.adPanel(
                ranges = demoAdRanges(s, id),
                autoSkip = s.skipAds,
                levelLabel = SkipLevel.fromKey(s.skipLevelKey).label,
                aiBusy = false,
                aiError = null,
                aiHasResult = adAiScanned && id == "ep-0",
                aiConfigured = true,
                markStartSec = adMark?.takeIf { it.first == id }?.second,
                enabled = true,
            )
        }
        val ask = ExpressiveMapping.askPanel(
            query = if (askEpisodeId == id) askQuery else "",
            searched = askEpisodeId == id && askSearched,
            hits = if (askEpisodeId == id) askHits else emptyList(),
            hasLines = lines.isNotEmpty(),
            aiConfigured = true,
            ai = askAi?.takeIf { it.episodeId == id },
        )
        val extras = ExpressiveMapping.extras(ex.episode.persons, ex.episode.alternates)
        val asr = ExpressiveMapping.asrPanel(
            modelReady = asrModelReady,
            modelError = null,
            modelStage = "正在下载模型",
            modelFraction = null,
            modelSizeLabel = "42.0 MB",
            local = ex.isDownloaded,
            transcribing = false,
            stage = "离线转写中",
            fraction = null,
            resultCount = asrResults[id],
            hasCache = asrResults.containsKey(id),
            error = null,
            downloadFraction = dlProgress[id],
            downloadedLabel = ExFormat.bytes(demoBytes(ex)),
            hasAudio = true,
        )
        return ExpressiveMapping.episodePanels(ad = ad, ask = ask, extras = extras, asr = asr)
    }

    /** 由目录单集 + 预览进度重算单集详情（hero / 主胶囊 / 次动作 / 章节高亮 / 文字稿预览）。 */
    private fun withEpisode(s: ExUiState): ExUiState {
        val id = s.episodeId ?: return s.copy(episodeDetail = null)
        val ex = s.episodes.firstOrNull { it.id == id } ?: return s.copy(episodeDetail = null)
        val ep = ex.episode
        val frac = demoProgress[id] ?: 0f
        val durMs = ep.durationSec * 1000L
        val isCurrent = s.nowPlayingId == id
        // 当前集用实时播放位（暂停后主胶囊才能正确变「继续播放」）；其它集用预览进度分数
        val progressMs = if (isCurrent) s.positionMs.coerceIn(0L, durMs) else (durMs * frac).toLong()
        val activeChapter = if (!isCurrent || ep.chapters.isEmpty()) {
            -1
        } else {
            ep.chapters.indexOfLast { progressMs >= it.startSec * 1000L }.coerceAtLeast(0)
        }
        val detail = ExpressiveMapping.episodeDetail(
            show = ex.show,
            ep = ep,
            favorite = ex.isFavorite,
            downloaded = ex.isDownloaded,
            downloading = dlProgress.containsKey(id),
            isCurrent = isCurrent,
            playing = isCurrent && s.isPlaying,
            progressMs = progressMs,
            chaptersLoading = false,
            chaptersChecked = true,
            chapterError = null,
            aiBusy = false,
            aiError = null,
            lines = ex.transcript,
            bilingual = true,
            activeChapter = activeChapter,
        )
        return withPanels(s.copy(episodeDetail = detail))
    }

    /** 由当前目录与预览计数重算「我的」页（正式产品由桥接从 VM 实时派生）。 */
    private fun withMe(s: ExUiState): ExUiState = s.copy(
        me = ExpressiveMapping.me(
            stats = ExpressiveDemoData.stats(),
            inboxUnread = s.inboxUnread,
            queueCount = s.queue.size,
            historyCount = s.history.size,
            downloadCount = (s.episodes.filter { it.isDownloaded }.map { it.id } + dlProgress.keys).distinct().size,
            favoriteCount = s.episodes.count { it.isFavorite },
            excerptCount = s.excerpts.size,
            bookmarkCount = s.bookmarks.size,
            noteCount = s.notes.size,
            statsEnabled = s.statsEnabled,
        )
    )

    /** 由当前单集、字幕与下载 / 双语设置实时重算视频页（舞台态、进度、当前句前后 4 行字幕窗）。 */
    private fun withVideo(s: ExUiState): ExUiState {
        val id = s.videoId ?: return s.copy(video = null)
        val ep = s.episodes.firstOrNull { it.id == id } ?: return s.copy(video = null)
        val isCurrent = s.nowPlayingId == id
        val durMs = ep.durationMs.coerceAtLeast(1L)
        val posMs = (if (isCurrent) s.positionMs else 0L).coerceIn(0L, durMs)
        val downloaded = ep.isDownloaded
        return s.copy(
            video = ExpressiveMapping.video(
                id = ep.id,
                show = ep.show,
                title = ep.episode.title,
                showName = ep.show.name,
                dateLabel = ep.episode.dateLabel,
                durationSec = ep.episode.durationSec,
                hasVideo = ep.episode.hasVideo,
                hasAudio = ep.episode.hasAudio,
                downloaded = downloaded,
                downloadFraction = if (downloaded) null else dlProgress[id],
                videoActive = isCurrent,
                isPlaying = isCurrent && s.isPlaying,
                buffering = false,
                error = null,
                positionMs = posMs,
                durationMs = durMs,
                transcriptLoading = false,
                transcriptError = null,
                transcriptReady = true,
                lines = ep.transcript,
                bilingual = s.bilingual,
                isCurrent = isCurrent,
            )
        )
    }

    /** 预览里的电台歌词状态（对应桥接的 radioLyrics：按在播歌曲键匹配，搜歌词 / 换一版都在这份上走）。 */
    private var demoLyrics = ExRadioLyrics()

    /** 预览歌词版本：两版（逐行时间轴 + 纯文本），便于看到「换一版」与时间轴高亮。 */
    private fun demoLyricVersions(key: String): List<ExRadioLyricVersion> {
        val title = key.substringAfter("|").ifBlank { "电台在播歌曲" }
        return listOf(
            ExRadioLyricVersion(
                title = "演示歌词 · $title",
                synced = true,
                lines = listOf(
                    ExRadioLyricLine(0L, "第一行歌词在直播里慢慢浮现"),
                    ExRadioLyricLine(4000L, "第二行跟着节奏往前走"),
                    ExRadioLyricLine(8000L, "第三行是高亮的那一句"),
                    ExRadioLyricLine(12000L, "第四行落在下一段旋律"),
                ),
            ),
            ExRadioLyricVersion(
                title = "纯文本版 · $title",
                synced = false,
                lines = listOf(
                    ExRadioLyricLine(0L, "纯文本歌词第一行"),
                    ExRadioLyricLine(0L, "纯文本歌词第二行"),
                    ExRadioLyricLine(0L, "纯文本歌词第三行"),
                ),
            ),
        )
    }

    /** 由当前预览状态重算电台播放上下文（Player / Radio 在播卡 / 电台歌词整页且活动台非空才非空；在播歌曲取节目单外的演示元数据）。 */
    private fun syncRadio(s: ExUiState): ExUiState {
        val air = s.radioOnAir
        val rp: ExRadioPlayer? = if ((s.view == ExView.Player || s.view == ExView.Radio || (s.view == ExView.Transcript && s.trRadioLyrics)) && air != null) {
            val now = if (air.id == "demo-fip") Triple("So What", "Miles Davis", "Kind of Blue") else null
            val nowMs = System.currentTimeMillis()
            val (cur, line, next) = ExpressiveMapping.radioScheduleSummary(demoRadioSchedule(), nowMs)
            ExRadioPlayer(
                station = air.copy(isLive = true),
                subtitle = air.meta.ifBlank { "网络电台" },
                playing = s.isPlaying,
                buffering = false,
                error = null,
                nowTitle = now?.first.orEmpty(),
                nowArtist = now?.second.orEmpty(),
                nowSecondary = listOfNotNull(now?.second, now?.third).filter { it.isNotBlank() }.joinToString(" · "),
                nowSource = if (now != null) "SomaFM" else "",
                nowFetchedAt = 0L,
                scheduleCurrent = cur,
                scheduleLine = line,
                scheduleNext = next,
                scheduleLoading = false,
                routeCount = 2,
                mediaId = "radio:${air.id}",
                lyricsOffsetMs = 0L,
            )
        } else {
            null
        }
        return s.copy(radioPlayer = rp)
    }

    /** 歌词状态随在播歌曲键同步：键变才重置（保留 inner 意图里对 demoLyrics 的修改）。 */
    private fun syncLyrics(s: ExUiState): ExUiState {
        val key = ExpressiveMapping.radioLyricKey(s.radioPlayer?.nowArtist, s.radioPlayer?.nowTitle)
        if (key != demoLyrics.key) {
            demoLyrics = if (key.isEmpty()) ExRadioLyrics() else ExRadioLyrics(
                key = key,
                fetched = true,
                versions = demoLyricVersions(key),
                index = 0,
            )
        }
        return s.copy(radioLyrics = demoLyrics)
    }

    private fun reduce(s: ExUiState, intent: ExIntent): ExUiState =
        syncSearch(syncTranscriptPanels(syncVocab(syncLyrics(syncRadio(reduceInner(s, intent))))))

    /**
     * 搜索页派生（预览替身，与正式桥接同口径）：
     * - 最近搜索取自控制器字段；「试试搜索」由状态层过滤掉已在最近搜索里的词；
     * - 本地命中：节目（名称/主播/分类）、单集（标题）、电台（名称/副信息）三类；
     * - 在线命中：仅当已发出关键词（onlineQuery）与当前关键词对齐时填充，模拟经典「停顿 420ms 后发起」。
     */
    private fun syncSearch(s: ExUiState): ExUiState {
        if (s.view != ExView.Search) {
            val stale = s.searchShows.isNotEmpty() || s.searchStations.isNotEmpty() || s.searchEpisodeHits != null ||
                s.searchOnline.hits.isNotEmpty() || s.searchOnline.query.isNotEmpty() || s.searchRecent != recentSearches
            return if (stale) {
                s.copy(
                    searchShows = emptyList(), searchEpisodeHits = null, searchStations = emptyList(),
                    searchOnline = ExSearchOnlineState(), searchMusic = ExSearchMusicState(), searchRecent = recentSearches,
                )
            } else {
                s
            }
        }
        val q = s.searchQuery.trim()
        val showHits = if (q.isEmpty()) {
            emptyList()
        } else {
            demoShows(s)
                .filter { it.name.contains(q, true) || it.host.contains(q, true) || it.cat.contains(q, true) }
                .map { ExpressiveMapping.searchShowRow(it, subscribed = it.id in subs) }
        }
        val episodeHits = if (q.isEmpty()) {
            emptyList()
        } else {
            s.episodes.filter { it.episode.title.contains(q, true) }.take(40)
        }
        val liveId = s.radioOnAir?.id
        val stationHits = if (q.isEmpty()) {
            emptyList()
        } else {
            (catalog + demoCustomStations)
                .filter { "${it.name} ${it.meta}".contains(q, true) }
                .take(40)
                .map { it.copy(isLive = it.id == liveId) }
        }
        val matched = q.isNotEmpty() && onlineQuery.equals(q, ignoreCase = true)
        return s.copy(
            searchRecent = recentSearches,
            searchShows = showHits,
            searchEpisodeHits = episodeHits,
            searchStations = stationHits,
            searchOnline = ExSearchOnlineState(
                query = onlineQuery,
                hits = if (matched) demoOnlineHits(q) else emptyList(),
            ),
        )
    }

    /** 预览在线目录：按关键词生成两条示例播客；订阅态记在 [onlineSubs]（只订不退，同经典订阅语义）。 */
    private fun demoOnlineHits(q: String): List<ExOnlineHit> = listOf(
        ExOnlineHit(feedUrl = "demo-online:slow", name = "$q · 慢速电台", artist = "Slow Radio"),
        ExOnlineHit(feedUrl = "demo-online:daily", name = "关于「$q」的一切", artist = "Daily Show"),
    ).map { it.copy(subscribed = it.feedUrl in onlineSubs) }

    /** 电台相关意图（目录 / 播放 / 详情 / 我的电台 / 播放页 / 歌词）；非电台意图返回 null 交回 reduceInner。 */
    private fun reduceRadio(s: ExUiState, intent: ExIntent): ExUiState? {
        return when (intent) {
        ExIntent.OpenRadio -> if (s.view == ExView.Radio) {
            s.copy(sheet = ExSheet.None, radioScrollTopTick = s.radioScrollTopTick + 1)
        } else {
            s.copy(view = ExView.Radio, sheet = ExSheet.None)
        }
        is ExIntent.SetRadioCategory -> s.copy(
            radioCategory = intent.key,
            radioStations = demoRadioList(intent.key, s.radioOnAir?.id),
        )
        is ExIntent.PlayStation -> {
            val st = (catalog + demoCustomStations).firstOrNull { it.id == intent.id } ?: return s
            val mediaId = "radio:${st.id}"
            if (s.radioOnAir?.id == st.id) {
                s.copy(isPlaying = !s.isPlaying)
            } else {
                s.copy(
                    // 起播新台即打开电台直播播放页（对齐经典 playStation 的 isPlayerOpen = true）
                    view = ExView.Player,
                    sheet = ExSheet.None,
                    playerReturn = if (s.view == ExView.Player) s.playerReturn else s.view,
                    radioOnAir = st.copy(isLive = true),
                    radioLiveId = mediaId,
                    radioStations = demoRadioList(s.radioCategory, st.id),
                    radioCustomStations = demoCustomStations.map { it.copy(isLive = it.id == st.id) },
                    radioNowLine = if (st.id == "demo-fip") "So What · Miles Davis · Kind of Blue" else "",
                    isPlaying = true,
                    live = liveAfterMediaChange(s.live, mediaId),
                )
            }
        }
        is ExIntent.ToggleRadioFavorite -> {
            val inCatalog = catalog.any { it.id == intent.id }
            val inCustom = demoCustomStations.any { it.id == intent.id }
            if (!inCatalog && !inCustom) return s
            fun ExStation.flip() = if (id == intent.id) copy(isFavorite = !isFavorite) else this
            val nextCatalog = catalog.map { it.flip() }
            val nextCustom = demoCustomStations.map { it.flip() }
            catalog = nextCatalog
            demoCustomStations.clear()
            demoCustomStations.addAll(nextCustom)
            val favNow = (nextCatalog + nextCustom).first { it.id == intent.id }.isFavorite
            val air = s.radioOnAir
            s.copy(
                radioOnAir = if (air != null && air.id == intent.id) air.copy(isFavorite = favNow) else air,
                radioStations = demoRadioList(s.radioCategory, air?.id),
                radioCustomStations = nextCustom,
                radioDetail = s.radioDetail?.let {
                    if (it.station.id == intent.id) it.copy(station = it.station.copy(isFavorite = favNow)) else it
                },
            )
        }
        // 电台详情浮层 / 添加电台浮层（预览：节目单即时生成；自建电台落在 demoCustomStations）
        is ExIntent.OpenStation -> {
            val d = demoStationDetail(s, intent.id) ?: return s
            s.copy(sheet = ExSheet.Station, radioDetailId = intent.id, radioDetail = d)
        }
        ExIntent.RetryRadioSchedule -> s
        is ExIntent.OpenStationHomepage -> s
        ExIntent.OpenAddStation -> s.copy(sheet = ExSheet.AddStation, stationAddName = "", stationAddUrl = "")
        is ExIntent.SetStationAddName -> s.copy(stationAddName = intent.text)
        is ExIntent.SetStationAddUrl -> s.copy(stationAddUrl = intent.text)
        ExIntent.SubmitAddStation -> {
            val name = s.stationAddName.trim()
            val url = s.stationAddUrl.trim()
            val lower = url.lowercase()
            if (name.isEmpty() || !(lower.startsWith("http://") || lower.startsWith("https://")) ||
                (catalog + demoCustomStations).any { it.id.startsWith("custom:") && it.meta == url }
            ) {
                s
            } else {
                val id = "custom:demo-${demoCustomStations.size + 1}"
                demoCustomStations.add(ExStation(id = id, name = name, meta = url))
                s.copy(
                    sheet = ExSheet.None,
                    stationAddName = "",
                    stationAddUrl = "",
                    radioCustomStations = demoCustomStations.toList(),
                    radioStations = if (s.radioCategory == ExRadioCat.Mine.key) {
                        demoRadioList(ExRadioCat.Mine.key, s.radioOnAir?.id)
                    } else {
                        s.radioStations
                    },
                )
            }
        }
        is ExIntent.RemoveCustomStation -> {
            val target = demoCustomStations.firstOrNull { it.id == intent.id } ?: return s
            demoCustomStations.remove(target)
            val air = s.radioOnAir
            val wasLive = air?.id == intent.id
            s.copy(
                view = if (wasLive && s.view == ExView.Player) s.playerReturn else s.view,
                radioOnAir = if (wasLive) null else air,
                radioLiveId = if (wasLive) null else s.radioLiveId,
                radioNowLine = if (wasLive) "" else s.radioNowLine,
                isPlaying = if (wasLive) false else s.isPlaying,
                radioStations = demoRadioList(s.radioCategory, if (wasLive) null else air?.id),
                radioCustomStations = demoCustomStations.toList(),
                sheet = if (s.radioDetailId == intent.id) ExSheet.None else s.sheet,
                radioDetailId = if (s.radioDetailId == intent.id) null else s.radioDetailId,
                radioDetail = if (s.radioDetailId == intent.id) null else s.radioDetail,
            )
        }
        ExIntent.ToggleRadioPlay -> s.copy(isPlaying = !s.isPlaying)
        ExIntent.RetryRadio -> s
        // 电台直播播放页：打开 / 收起 / 重试 / 换线路 / 分享（预览不联网，重试与换线路是 no-op）/ 回电台库 / 三个浮层
        ExIntent.OpenRadioPlayer -> if (s.radioOnAir == null) {
            s
        } else {
            s.copy(
                view = ExView.Player,
                sheet = ExSheet.None,
                playerReturn = if (s.view == ExView.Player) s.playerReturn else s.view,
            )
        }
        ExIntent.CloseRadioPlayer -> if (s.view == ExView.Player) s.copy(view = s.playerReturn, sheet = ExSheet.None) else s
        ExIntent.RetryRadioPlayback, ExIntent.SwitchRadioRoute, ExIntent.ShareStation -> s
        ExIntent.OpenRadioLibraryFromPlayer -> s.copy(
            view = ExView.Radio,
            sheet = ExSheet.None,
            radioStations = demoRadioList(s.radioCategory, s.radioOnAir?.id),
        )
        ExIntent.OpenRadioSleep -> s.copy(sheet = ExSheet.RadioSleep)
        ExIntent.OpenRadioLyrics -> s.copy(
            view = ExView.Transcript,
            trRadioLyrics = true,
            trFocus = false,
            trLookup = false,
            trJumpSec = null,
            trReturn = ExView.Player,
            sheet = ExSheet.None,
            trTab = ExTrTab.Text,
            trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList(),
        )
        ExIntent.OpenRadioMore -> s.copy(sheet = ExSheet.RadioMore)
        ExIntent.NextRadioLyricVersion -> {
            val n = demoLyrics.versions.size
            if (n > 1) demoLyrics = demoLyrics.copy(index = (demoLyrics.index + 1) % n, miss = false)
            s
        }
        ExIntent.ToggleRadioLyricSearch -> {
            demoLyrics = demoLyrics.copy(searchOpen = !demoLyrics.searchOpen, miss = false)
            s
        }
        is ExIntent.SetRadioLyricQuery -> {
            demoLyrics = demoLyrics.copy(query = intent.text, miss = false)
            s
        }
        ExIntent.SubmitRadioLyricSearch -> {
            val q = demoLyrics.query.trim()
            if (q.isEmpty() || demoLyrics.searching) {
                s
            } else {
                // 预览不联网：任何非空关键词都直接给两版演示歌词并收起输入行（真实搜索命中 / miss 由桥接调 VM 决定）。
                demoLyrics = demoLyrics.copy(
                    searching = false,
                    miss = false,
                    versions = demoLyricVersions(demoLyrics.key.ifEmpty { "|$q" }),
                    index = 0,
                    fetched = true,
                    searchOpen = false,
                )
                s
            }
        }
        else -> null
    }
        }

    /**
     * 字幕 / 文字稿页分支（进入/离开字幕页、语言与专注、查词模式、本集内查找、长按句子、时间条定位）。
     * 单独拆出，避免预览 reducer 的单方法字节码超过 JVM 上限（Method too large）。
     */
    private fun reduceTranscript(s: ExUiState, intent: ExIntent): ExUiState? = when (intent) {
        // 返回页：正在播放 / 视频页固定回播放页；其它页（底栏长按菜单「看文字稿」等）回原页；已在文字稿里则保持原 trReturn。
        ExIntent.OpenTranscript -> if (!s.moduleTranscript) s else s.copy(
            view = ExView.Transcript, trRadioLyrics = false, trFocus = false, trLookup = false, trJumpSec = null,
            trReturn = when (s.view) {
                ExView.Player, ExView.Video -> ExView.Player
                ExView.Transcript -> s.trReturn
                else -> s.view
            },
            sheet = ExSheet.None, trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList(),
        )
        ExIntent.CloseTranscript -> s.copy(view = s.trReturn, trRadioLyrics = false, trFocus = false, trLookup = false, trJumpSec = null, sheet = ExSheet.None, word = null, trTab = ExTrTab.Text, trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList())
        is ExIntent.SetTrLang -> s.copy(trLang = intent.lang)
        // 本集分段（笔记 / 书签 / 生词 / 章节）：非文字稿分段收起查词与查找（与桥接同一规则）。
        is ExIntent.SetTrTab -> if (intent.tab == ExTrTab.Text) {
            s.copy(trTab = ExTrTab.Text)
        } else if (intent.tab.needsNotesModule && !s.moduleNotes) {
            s
        } else {
            s.copy(trTab = intent.tab, trLookup = false, trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList())
        }
        is ExIntent.SetTrFocus -> if (intent.on) s.copy(trFocus = true, trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList()) else s.copy(trFocus = false)
        // 查词模式：开查词自动收起查找栏（与桥接/正式产品同一互斥规则）。
        is ExIntent.SetTrLookup -> if (intent.on) s.copy(trLookup = true, trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList()) else s.copy(trLookup = false)
        // 本集内查找：预览用与 TranscriptSearch 同口径的本地扫描（英文原文 + 中文译文，大小写不敏感），步进委托 TranscriptSearch.step。
        ExIntent.OpenTrSearch -> s.copy(trSearchOpen = true, trLookup = false)
        ExIntent.CloseTrSearch -> s.copy(trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList())
        is ExIntent.SetTrSearchQuery -> s.copy(
            trSearchQuery = intent.text,
            trSearchActive = 0,
            trSearchHits = demoTranscriptHits(s.transcript, intent.text),
        )
        is ExIntent.TrSearchStep -> {
            val n = s.trSearchHits.size
            if (n <= 0) s else s.copy(trSearchActive = TranscriptSearch.step(s.trSearchActive, n, intent.delta))
        }
        is ExIntent.TrLineLongPress -> {
            val line = s.transcript.getOrNull(intent.index) ?: return null
            val epId = s.nowPlayingId.orEmpty()
            s.copy(
                sheet = ExSheet.Line,
                lineTarget = ExLineTarget(
                    episodeId = epId,
                    index = intent.index,
                    en = line.en,
                    zh = line.zh,
                    startSec = line.startSec,
                    bookmarked = s.bookmarks.any { it.episodeId == epId && it.line == line.en },
                ),
            )
        }
        is ExIntent.SeekReader -> {
            val ep = s.nowPlaying ?: return null
            if (!ep.episode.hasAudio) s else s.copy(positionMs = intent.positionMs.coerceIn(0L, s.durationMs.coerceAtLeast(1L)))
        }
        // ---- 字幕页「更多」浮层：导出 / 精听四步 / 逐句复读 / 摘录 / 本集三面板 ----
        ExIntent.OpenTrMore -> s.copy(sheet = ExSheet.ReaderMore)
        ExIntent.OpenTrExport -> s.copy(sheet = ExSheet.ReaderExport)
        ExIntent.CopyTranscript -> s.copy(sheet = ExSheet.None)
        is ExIntent.ExportTranscript -> s.copy(sheet = ExSheet.None)
        ExIntent.ReloadTranscript -> s.copy(sheet = ExSheet.None)
        ExIntent.ToggleIntensive -> {
            if (s.transcript.isEmpty()) {
                s.copy(sheet = ExSheet.None)
            } else if (s.intensive == null) {
                s.copy(
                    sheet = ExSheet.None,
                    intensive = ExIntensive(
                        steps = List(4) { false },
                        note = "",
                        episodeNotes = s.notes.count { it.episodeId == s.nowPlayingId },
                        blind = false,
                    ),
                )
            } else {
                s.copy(sheet = ExSheet.None, intensive = null)
            }
        }
        is ExIntent.IntensiveStep -> s.intensive?.let { cur ->
            if (intent.index !in 0..3 || s.transcript.isEmpty()) {
                s
            } else {
                val steps = Intensive.markStep(cur.steps, intent.index)
                val blind = when (intent.index) {
                    0 -> true
                    1, 3 -> false
                    else -> cur.blind
                }
                s.copy(intensive = cur.copy(steps = steps, blind = blind))
            }
        } ?: s
        ExIntent.ResetIntensive -> s.intensive?.let {
            s.copy(intensive = it.copy(steps = Intensive.defaultSteps(), note = "", blind = false))
        } ?: s
        ExIntent.CollapseIntensive -> s.copy(intensive = null)
        is ExIntent.SetIntensiveNote -> s.intensive?.let {
            s.copy(intensive = it.copy(note = intent.text))
        } ?: s
        ExIntent.SaveIntensiveNote -> s.intensive?.let { cur ->
            val body = cur.note.trim()
            if (body.isEmpty()) {
                s
            } else {
                val id = s.nowPlayingId.orEmpty()
                val item = ExNoteItem(
                    key = "intensive-${System.currentTimeMillis()}",
                    episodeId = id,
                    at = System.currentTimeMillis(),
                    quote = "",
                    body = body,
                    source = "精听复述",
                )
                s.copy(intensive = cur.copy(note = "", episodeNotes = cur.episodeNotes + 1), notes = listOf(item) + s.notes)
            }
        } ?: s
        ExIntent.ToggleRepeat -> {
            if (s.repeat != null) {
                s.copy(sheet = ExSheet.None, repeat = null)
            } else {
                val line = s.transcript.getOrNull(s.currentLine)
                if (line == null) s.copy(sheet = ExSheet.None)
                else s.copy(sheet = ExSheet.None, repeat = ExRepeat(line.startSec, line.endSec, 3))
            }
        }
        ExIntent.StopRepeat -> s.copy(repeat = null)
        ExIntent.CaptureExcerpt -> if (s.moduleNotes) s.copy(sheet = ExSheet.None) else s
        ExIntent.OpenTrAsk -> s.copy(sheet = ExSheet.ReaderAsk)
        ExIntent.OpenTrAd -> s.copy(sheet = ExSheet.ReaderAd)
        ExIntent.OpenTrAsr -> s.copy(sheet = ExSheet.ReaderAsr)
        else -> null
    }

    /** 搜索页意图（打开 / 范围 / 提交 / 删记录 / 停顿后在线检索 / 订阅在线命中）；非搜索意图返回 null 交回 reduceInner。 */
    private fun reduceSearch(s: ExUiState, intent: ExIntent): ExUiState? = when (intent) {
        is ExIntent.SetSearchQuery -> s.copy(searchQuery = intent.query)
        // 底栏长按上下文菜单：打开 / 收起 / 清空最近搜索（非搜索视图只改菜单与最近记录，syncSearch 会同步 searchRecent）。
        is ExIntent.OpenDockMenu -> s.copy(dockMenu = intent.menu)
        ExIntent.CloseDockMenu -> s.copy(dockMenu = null)
        ExIntent.ClearRecentSearch -> {
            recentSearches = emptyList()
            s
        }
        ExIntent.OpenSearch -> if (s.view == ExView.Search) {
            s.copy(searchFocusTick = s.searchFocusTick + 1)
        } else {
            s.copy(
                view = ExView.Search, sheet = ExSheet.None, searchQuery = "", searchScope = ExSearchScope.All,
                searchFocusTick = s.searchFocusTick + 1,
            )
        }
        is ExIntent.SearchScope -> s.copy(searchScope = intent.scope)
        // 提交搜索（点「搜索」/ 键盘 / 点最近搜索词）：记录最近搜索（去重、最近在前、最多 8 条）+ 立即在线检索 + 回到「全部」。
        is ExIntent.SubmitSearch -> {
            val q = intent.query.trim()
            if (q.isEmpty()) s else {
                recentSearches = (listOf(q) + recentSearches.filter { it != q }).take(8)
                onlineQuery = q
                s.copy(searchQuery = q, searchScope = ExSearchScope.All, searchMusic = s.searchMusic.copy(query = q, detail = null))
            }
        }
        is ExIntent.DeleteRecentSearch -> {
            recentSearches = recentSearches.filter { it != intent.term }
            s
        }
        // 输入停顿后的在线目录检索（防抖在界面层）；预览同步生效。
        is ExIntent.SearchOnline -> {
            val q = intent.query.trim()
            if (q.isEmpty()) s else {
                onlineQuery = q
                s
            }
        }
        is ExIntent.SearchMusic -> {
            val q = intent.query.trim()
            if (q.isEmpty()) s else s.copy(searchMusic = s.searchMusic.copy(query = q, detail = null))
        }
        is ExIntent.PlayMusicSearchHit -> s
        is ExIntent.OpenMusicArtist -> s.copy(
            searchMusic = s.searchMusic.copy(
                detail = ExMusicCollectionDetail(
                    kind = "artist",
                    provider = intent.provider,
                    id = intent.id,
                    name = intent.name,
                    coverUrl = intent.coverUrl,
                    subtitle = intent.subtitle,
                    loading = false,
                ),
            ),
        )
        is ExIntent.OpenMusicAlbum -> s.copy(
            searchMusic = s.searchMusic.copy(
                detail = ExMusicCollectionDetail(
                    kind = "album",
                    provider = intent.provider,
                    id = intent.id,
                    name = intent.name,
                    coverUrl = intent.coverUrl,
                    subtitle = intent.subtitle,
                    loading = false,
                ),
            ),
        )
        ExIntent.CloseMusicDetail -> s.copy(searchMusic = s.searchMusic.copy(detail = null))
        is ExIntent.PlayMusicDetailTrack -> s
        is ExIntent.SubscribeOnline -> {
            val q = s.searchQuery.trim()
            if (q.isNotEmpty() && onlineQuery.equals(q, ignoreCase = true) && demoOnlineHits(q).any { it.feedUrl == intent.feedUrl }) {
                onlineSubs += intent.feedUrl
            }
            s
        }
        else -> null
    }

    /** 榜单浮层（从发现页或底栏长按菜单打开 / 切地区 / 切榜 / 刷新 / 订阅 / 外链）。 */
    private fun reduceChart(s: ExUiState, intent: ExIntent): ExUiState? = when (intent) {
            // 对齐经典 openDiscover(chart = true)：从任何页（发现页 / 底栏长按菜单）都切到发现页再开榜单浮层。
            ExIntent.OpenChart -> if (!s.moduleDiscover) s else {
                val region = s.chartRegion.ifBlank { "中国大陆" }
                val tab = s.chartTab.ifBlank { "总榜" }
                withDiscover(
                    s.copy(
                        view = ExView.Discover, sheet = ExSheet.None, dockMenu = null,
                        chartOpen = true, chartRegion = region, chartTab = tab,
                        chartLoading = false, chartError = null,
                        chartEntries = if (s.chartEntries.isEmpty()) demoChart(region, tab) else s.chartEntries,
                    ),
                    s.discoverChip,
                )
            }
            ExIntent.CloseChart -> s.copy(chartOpen = false)
            is ExIntent.SelectChartRegion -> if (intent.region == s.chartRegion) s else s.copy(chartRegion = intent.region, chartTab = "总榜", chartEntries = demoChart(intent.region, "总榜"))
            is ExIntent.SelectChartTab -> if (intent.tab == s.chartTab) s else s.copy(chartTab = intent.tab, chartEntries = demoChart(s.chartRegion, intent.tab))
            ExIntent.RefreshChart -> s.copy(chartEntries = demoChart(s.chartRegion, s.chartTab), chartError = null, chartLoading = false)
            is ExIntent.SubscribeChart -> s.copy(chartEntries = s.chartEntries.map { if (it.appleId == intent.appleId) it.copy(busy = false, subscribed = true) else it })
            is ExIntent.OpenChartLink -> s
        else -> null
    }

    private fun reduceShell(s: ExUiState, intent: ExIntent): ExUiState? = when (intent) {
        ExIntent.OpenSettings -> s.copy(
            view = ExView.Settings,
            sheet = ExSheet.None,
            builtInShows = demoBuiltInShows(s),
            subscriptionsCount = subs.size,
            mirrorInput = s.mirrorBase,
            settingsFocus = null,
        )
        is ExIntent.OpenSettingsAt -> s.copy(
            view = ExView.Settings,
            sheet = ExSheet.None,
            builtInShows = demoBuiltInShows(s),
            subscriptionsCount = subs.size,
            mirrorInput = s.mirrorBase,
            settingsFocus = intent.card,
        )
        ExIntent.ClearSettingsFocus -> s.copy(settingsFocus = null)
        ExIntent.OpenPlayer -> if (s.nowPlaying == null) {
            s
        } else {
            s.copy(view = ExView.Player, sheet = ExSheet.None, videoId = null)
        }
        ExIntent.OpenHome -> {
            val already = s.view == ExView.Home
            s.copy(
                view = ExView.Home,
                sheet = ExSheet.None,
                dockMenu = null,
                homeFilter = if (already) ExHomeFilter.All else s.homeFilter,
                homeScrollTopTick = s.homeScrollTopTick + 1,
            )
        }
        ExIntent.OpenQueue -> s.copy(sheet = ExSheet.Queue)
        ExIntent.OpenFeatures -> s.copy(sheet = ExSheet.Features)
        else -> null
    }

    private fun reduceInner(s: ExUiState, intent: ExIntent): ExUiState {
        reduceRadio(s, intent)?.let { return it }
        reduceTranscript(s, intent)?.let { return it }
        reduceSearch(s, intent)?.let { return it }
        reduceChart(s, intent)?.let { return it }
        reduceShell(s, intent)?.let { return it }
        reducePlayback(s, intent)?.let { return it }
        reduceDiscoverAndShow(s, intent)?.let { return it }
        reducePanels(s, intent)?.let { return it }
        reduceVideo(s, intent)?.let { return it }
        reduceMe(s, intent)?.let { return it }
        reduceSettingsA(s, intent)?.let { return it }
        reduceSettingsB(s, intent)?.let { return it }
        reduceSettingsC(s, intent)?.let { return it }
        return s
    }

    /** 播放控制与队列、下载、收藏夹（预览替身） */
    private fun reducePlayback(s: ExUiState, intent: ExIntent): ExUiState? {
        return when (intent) {
        ExIntent.TogglePlay -> {
            s.copy(isPlaying = !s.isPlaying)
        }
        ExIntent.ToggleShuffle -> s.copy(extras = s.extras.copy(shuffle = !s.extras.shuffle))
        is ExIntent.Seek -> {
            s.copy(positionMs = intent.positionMs.coerceIn(0L, s.durationMs))
        }
        is ExIntent.SkipBy -> s.copy(positionMs = (s.positionMs + intent.seconds * 1000L).coerceIn(0L, s.durationMs))
        ExIntent.PrevEpisode -> switchEpisode(s, -1)
        ExIntent.NextEpisode -> switchEpisode(s, 1)
        is ExIntent.PlayEpisode -> {
            val target = s.episode(intent.id) ?: return s
            val next = if (s.nowPlayingId == intent.id) {
                s.copy(
                    heroId = target.id,
                    sheet = ExSheet.None,
                    view = if (intent.openPlayer) ExView.Player else s.view,
                    live = liveAfterMediaChange(s.live, target.id),
                )
            } else {
                s.copy(
                    nowPlayingId = target.id,
                    heroId = target.id,
                    positionMs = ExpressiveDemoData.starts[target.id] ?: 0L,
                    isPlaying = true,
                    liked = target.isFavorite,
                    inQueue = s.queue.any { it.id == target.id },
                    sheet = ExSheet.None,
                    view = if (intent.openPlayer) ExView.Player else s.view,
                    live = stoppedLive(s.live),
                    trLookup = false,
                    word = null,
                )
            }.clearRadio()
            // 停在单集详情上起播时同步刷新详情里的播放态 / 当前章
            if (next.view == ExView.EpisodeDetail) withEpisode(next) else next
        }
        ExIntent.ToggleLiked -> {
            val next = !s.liked
            val patched = s.copy(liked = next).patch(s.nowPlayingId) { it.copy(isFavorite = next) }
            val curId = s.nowPlayingId
            val nextFavs = when {
                curId == null -> patched.favorites
                next -> if (patched.favorites.any { it.id == curId }) {
                    patched.favorites.map { if (it.id == curId) patched.episode(curId) ?: it else it }
                } else {
                    patched.favorites + listOfNotNull(patched.episode(curId))
                }
                else -> patched.favorites.filterNot { it.id == curId }
            }
            patched.copy(favorites = nextFavs)
        }
        ExIntent.CycleSpeed -> s.copy(speed = ExFormat.nextSpeed(s.speed))
        ExIntent.ToggleSleepTimer -> s.copy(sleepLabel = ExFormat.nextSleep(s.sleepLabel))
        ExIntent.ToggleDownload -> {
            val ep = s.nowPlaying ?: return s
            s.patch(ep.id) { it.copy(isDownloaded = !ep.isDownloaded) }
        }
        ExIntent.ToggleQueue -> {
            val cur = s.nowPlayingId ?: return s
            val ep = s.episode(cur) ?: return s
            val next = if (ep.id in s.queue.map { it.id }) s.queue.filterNot { it.id == ep.id } else s.queue + ep
            s.copy(queue = next, inQueue = next.any { it.id == cur })
        }
        is ExIntent.RemoveFromQueue -> {
            val next = s.queue.filterNot { it.id == intent.id }
            if (next.size == s.queue.size) return s
            s.copy(queue = next, inQueue = s.nowPlayingId != null && next.any { it.id == s.nowPlayingId })
        }
        is ExIntent.MoveQueue -> {
            val from = intent.from
            val to = intent.to
            if (from !in s.queue.indices || to !in s.queue.indices || from == to) return s
            val next = s.queue.toMutableList().apply { add(to, removeAt(from)) }
            s.copy(queue = next)
        }
        ExIntent.ClearQueue -> s.copy(queue = emptyList(), inQueue = false)
        is ExIntent.SetFilter -> s.copy(homeFilter = intent.filter)
        ExIntent.OpenInbox -> s.copy(view = ExView.Inbox, sheet = ExSheet.None)
        ExIntent.OpenHistory -> s.copy(view = ExView.History, sheet = ExSheet.None)
        ExIntent.OpenStats -> s.copy(
            view = ExView.Stats,
            sheet = ExSheet.None,
            stats = ExpressiveDemoData.stats(),
            statsDay = -1,
            statsDate = "",
            statsDayDetail = emptyList(),
        )
        is ExIntent.SelectStatDay -> if (s.statsDay == intent.index) {
            s.copy(statsDay = -1, statsDate = "", statsDayDetail = emptyList())
        } else {
            s.copy(statsDay = intent.index, statsDate = intent.date, statsDayDetail = ExpressiveDemoData.statsDayDetail())
        }
        is ExIntent.OpenInboxItem -> {
            val entry = s.inbox.firstOrNull { it.episode.id == intent.id } ?: return s
            val target = s.episode(intent.id) ?: return s
            val next = s.inbox.map { if (it.episode.id == intent.id) it.copy(unread = false) else it }
            s.copy(
                inbox = next,
                inboxUnread = next.count { it.unread },
                nowPlayingId = target.id,
                heroId = target.id,
                positionMs = ExpressiveDemoData.starts[target.id] ?: 0L,
                isPlaying = true,
                liked = target.isFavorite,
                inQueue = s.queue.any { it.id == target.id },
                sheet = ExSheet.None,
                view = ExView.Player,
            )
        }
        is ExIntent.ToggleInboxRead -> {
            if (s.inbox.none { it.episode.id == intent.id }) return s
            val next = s.inbox.map { if (it.episode.id == intent.id) it.copy(unread = !it.unread) else it }
            s.copy(inbox = next, inboxUnread = next.count { it.unread })
        }
        is ExIntent.RemoveInboxItem -> {
            val next = s.inbox.filterNot { it.episode.id == intent.id }
            if (next.size == s.inbox.size) return s
            s.copy(inbox = next, inboxUnread = next.count { it.unread })
        }
        ExIntent.OpenFavorites -> s.copy(
            view = ExView.Favorites,
            sheet = ExSheet.None,
            favorites = s.episodes.filter { it.isFavorite },
        )
        is ExIntent.Unfavorite -> {
            if (s.favorites.none { it.id == intent.id }) return s
            val patched = s.patch(intent.id) { it.copy(isFavorite = false) }
            patched.copy(
                favorites = patched.favorites.filterNot { it.id == intent.id },
                liked = if (s.nowPlayingId == intent.id) false else s.liked,
            )
        }
        ExIntent.OpenDownloads -> withDownloads(s.copy(view = ExView.Downloads, sheet = ExSheet.None))
        ExIntent.DownloadCurrent -> {
            val cur = s.nowPlaying ?: return s
            if (cur.isDownloaded || dlProgress.containsKey(cur.id)) return s
            dlProgress = dlProgress + (cur.id to 0f)
            withDownloads(s)
        }
        is ExIntent.SetDownloadTranscript -> s.copy(downloadTranscript = intent.on)
        is ExIntent.SetWifiOnlyDownload -> s.copy(wifiOnlyDownload = intent.on)
        is ExIntent.OpenDownload -> {
            val row = s.downloads.firstOrNull { it.id == intent.id } ?: return s
            if (!row.done) return s // 下载中：正式产品由桥接给 toast「正在下载中，完成后可打开单集」
            s.copy(view = ExView.Player, sheet = ExSheet.None, nowPlayingId = row.id, heroId = row.id, isPlaying = true)
        }
        is ExIntent.RemoveDownload -> {
            if (dlProgress.containsKey(intent.id)) {
                dlProgress = dlProgress - intent.id
                withDownloads(s)
            } else {
                if (s.downloads.none { it.id == intent.id }) return s
                withDownloads(s.patch(intent.id) { it.copy(isDownloaded = false) })
            }
        }
        ExIntent.ClearDownloads -> {
            dlProgress = emptyMap()
            withDownloads(
                s.copy(
                    episodes = s.episodes.map { it.copy(isDownloaded = false) },
                    queue = s.queue.map { it.copy(isDownloaded = false) },
                )
            )
        }
        else -> null
        }
    }

    /** 发现、全部节目、我的播客、添加订阅与节目详情（预览替身） */
    private fun reduceDiscoverAndShow(s: ExUiState, intent: ExIntent): ExUiState? {
        return when (intent) {
        // ---- 发现 ----
        ExIntent.OpenDiscover -> if (!s.moduleDiscover) s else withDiscover(s.copy(view = ExView.Discover, sheet = ExSheet.None, chartOpen = false), s.discoverChip)
        is ExIntent.SetDiscoverChip -> if (s.view == ExView.Discover) withDiscover(s, intent.chip) else s
        ExIntent.OpenAllShows -> withAllShows(s.copy(view = ExView.AllShows, sheet = ExSheet.None, chartOpen = false, allShows = emptyList()))
        // ---- 我的播客（订阅节目库）+ 添加订阅 ----
        ExIntent.OpenLibrary -> withLibrary(
            s.copy(
                view = ExView.Library, sheet = ExSheet.None, chartOpen = false,
                libraryChip = ExLibChip.All, libraryQuery = "", library = emptyList(),
            )
        )
        is ExIntent.SetLibraryChip -> if (s.view == ExView.Library) withLibrary(s.copy(libraryChip = intent.chip)) else s
        is ExIntent.SetLibraryQuery -> if (s.view == ExView.Library) withLibrary(s.copy(libraryQuery = intent.query)) else s
        ExIntent.ToggleLibraryView -> if (s.view == ExView.Library) s.copy(libraryGrid = !s.libraryGrid) else s
        ExIntent.OpenAddFeed -> s.copy(sheet = ExSheet.AddFeed, feedInput = "", feedRecommended = demoRecommended(s))
        is ExIntent.SetFeedInput -> s.copy(feedInput = intent.query)
        is ExIntent.AddFeed -> {
            // 预览没有网络与 toast：只按 http(s) 前缀模拟成败——成功收起浮层，失败保留输入。
            val url = intent.url.trim()
            if (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) {
                s.copy(sheet = ExSheet.None, feedInput = "", feedRecommended = emptyList())
            } else {
                s
            }
        }
        // 预览不拉系统文件框：与正式产品一致只收起浮层并清空输入。
        ExIntent.ImportOpml -> s.copy(sheet = ExSheet.None, feedInput = "", feedRecommended = emptyList())
        // ---- 节目详情 ----
        is ExIntent.OpenShow -> {
            val from = s.view
            withShow(
                s.copy(
                    view = ExView.ShowDetail, sheet = ExSheet.None, chartOpen = false, showId = intent.id,
                    showReturn = if (from == ExView.ShowDetail) s.showReturn else from, showTab = ExShowTab.New,
                    showLimit = EX_SHOW_PAGE_SIZE,
                )
            )
        }
        is ExIntent.SetShowTab -> if (s.view == ExView.ShowDetail) withShow(s.copy(showTab = intent.tab, showLimit = EX_SHOW_PAGE_SIZE)) else s
        ExIntent.LoadMoreShowEpisodes -> if (s.view == ExView.ShowDetail) withShow(s.copy(showLimit = s.showLimit + EX_SHOW_PAGE_SIZE)) else s
        ExIntent.ReloadShowFeed -> s
        is ExIntent.ToggleSubscribe -> {
            if (intent.id in subs) subs.remove(intent.id) else subs.add(intent.id)
            val synced = s.copy(subscriptionsCount = subs.size)
            when (s.view) {
                ExView.Discover -> withDiscover(s, s.discoverChip)
                ExView.AllShows -> withAllShows(s)
                ExView.Library -> withLibrary(s)
                ExView.ShowDetail -> withShow(s)
                ExView.Settings -> synced.copy(builtInShows = demoBuiltInShows(synced))
                else -> s
            }
        }
        is ExIntent.PlayShowLatest -> {
            val latest = s.episodes.firstOrNull { it.show.id == intent.id }?.id ?: return s
            reduce(s, ExIntent.PlayEpisode(latest, openPlayer = true))
        }
        is ExIntent.ShareShow -> s
        // ---- 单集详情 ----
        is ExIntent.OpenEpisodeDetail -> {
            val from = s.view
            withEpisode(
                s.copy(
                    view = ExView.EpisodeDetail,
                    sheet = ExSheet.None,
                    episodeId = intent.id,
                    episodeReturn = if (from == ExView.EpisodeDetail) s.episodeReturn else from,
                )
            )
        }
        is ExIntent.ToggleEpisodeFavorite -> {
            val patched = s.patch(intent.id) { it.copy(isFavorite = !it.isFavorite) }
            val fav = patched.episode(intent.id)?.isFavorite == true
            val favs = if (fav) {
                if (patched.favorites.any { it.id == intent.id }) {
                    patched.favorites.map { if (it.id == intent.id) patched.episode(intent.id) ?: it else it }
                } else {
                    patched.favorites + listOfNotNull(patched.episode(intent.id))
                }
            } else {
                patched.favorites.filterNot { it.id == intent.id }
            }
            withEpisode(patched.copy(favorites = favs, liked = if (s.nowPlayingId == intent.id) fav else s.liked))
        }
        is ExIntent.AddEpisodeToQueue -> {
            val ep = s.episode(intent.id) ?: return s
            if (s.queue.any { it.id == ep.id }) return s
            s.copy(queue = s.queue + ep, inQueue = s.nowPlayingId == ep.id)
        }
        is ExIntent.DownloadEpisode -> {
            val ep = s.episode(intent.id) ?: return s
            if (ep.isDownloaded || dlProgress.containsKey(ep.id)) return s
            dlProgress = dlProgress + (ep.id to 0f)
            withEpisode(withDownloads(s))
        }
        // 单集分享面板：按目标单集与当前位置派生四行数据（标题 / 时钟 / 链接 / 时间戳链接）
        is ExIntent.ShareEpisode -> {
            val ep = s.episode(intent.id) ?: return s
            val sec = if (s.nowPlayingId == ep.id) (s.positionMs / 1000L).toInt() else 0
            s.copy(
                sheet = ExSheet.Share,
                shareId = ep.id,
                share = ExpressiveMapping.share(ep.id, ep.show, ep.episode, sec),
            )
        }
        ExIntent.ShareCopyLink, ExIntent.ShareCopyAt, ExIntent.ShareSystem ->
            s.copy(sheet = ExSheet.None, shareId = null, share = null)
        ExIntent.ShareCard -> s
        is ExIntent.RefreshEpisodeChapters -> s
        is ExIntent.GenerateEpisodeChapters -> s
        is ExIntent.PlayChapter -> {
            val startMs = intent.startSec * 1000L
            if (s.episode(intent.id) == null) return s
            if (s.nowPlayingId == intent.id) {
                s.copy(view = ExView.Player, sheet = ExSheet.None, episodeId = null, episodeDetail = null, episodePanels = null, positionMs = startMs, isPlaying = true)
            } else {
                reduce(s, ExIntent.PlayEpisode(intent.id, openPlayer = true)).copy(positionMs = startMs)
            }
        }
        is ExIntent.PlayEpisodeAction -> if (s.episode(intent.id) == null) {
            s
        } else if (s.nowPlayingId == intent.id) {
            withEpisode(s.copy(isPlaying = !s.isPlaying))
        } else {
            reduce(s, ExIntent.PlayEpisode(intent.id, openPlayer = false))
        }
        is ExIntent.ReadEpisode -> if (!s.moduleTranscript || s.episode(intent.id) == null) {
            s
        } else {
            s.copy(
                view = ExView.Transcript, trRadioLyrics = false,
                trFocus = false,
                trLookup = false,
                trJumpSec = intent.startSec,
                trReturn = ExView.EpisodeDetail,
                sheet = ExSheet.None,
                nowPlayingId = intent.id,
                positionMs = intent.startSec?.let { (it * 1000.0).toLong() } ?: s.positionMs,
            )
        }
        else -> null
        }
    }

    /** 单集正文四面板与悬浮字幕/广告区间设置（预览替身） */
    private fun reducePanels(s: ExUiState, intent: ExIntent): ExUiState? {
        return when (intent) {
        // ---- 单集正文四面板：广告区间 / 本集问答 / Podcasting 2.0 / 离线语音转写 ----
        // 广告区间跳过：设置页与单集正文面板共用同一份 skipAds / skipLevelKey。
        ExIntent.ToggleAdAutoSkip -> if (s.view == ExView.EpisodeDetail) withPanels(s.copy(skipAds = !s.skipAds)) else s
        ExIntent.CycleAdSkipLevel -> if (s.view == ExView.EpisodeDetail) {
            val next = when (SkipLevel.fromKey(s.skipLevelKey)) {
                SkipLevel.Ads -> SkipLevel.AdsPromo
                SkipLevel.AdsPromo -> SkipLevel.All
                SkipLevel.All -> SkipLevel.Ads
            }
            withPanels(s.copy(skipLevelKey = next.key))
        } else s
        // ---- 设置：悬浮字幕 / 广告区间跳过 ----
        is ExIntent.SetModuleFloat -> s.copy(moduleFloat = intent.on)
        is ExIntent.SetModuleAodLyrics -> s.copy(extras = s.extras.copy(moduleAodLyrics = intent.on))
        is ExIntent.SetSkipAds -> if (s.view == ExView.EpisodeDetail) withPanels(s.copy(skipAds = intent.on)) else s.copy(skipAds = intent.on)
        is ExIntent.SetSkipLevel -> {
            val next = s.copy(skipLevelKey = intent.level.key)
            if (s.view == ExView.EpisodeDetail) withPanels(next) else next
        }
        is ExIntent.AdScanWithAi -> if (s.view == ExView.EpisodeDetail && intent.id == "ep-0") {
            adAiScanned = true
            withPanels(s)
        } else s
        is ExIntent.AdSkipRange -> {
            val r = s.episodePanels?.ad?.ranges?.getOrNull(intent.index) ?: return s
            val ep = s.episode(intent.id) ?: return s
            val ms = ((r.endSec + 0.2) * 1000.0).toLong().coerceIn(0L, ep.durationMs)
            withPanels(
                if (s.nowPlayingId == ep.id) s.copy(positionMs = ms, isPlaying = true)
                else s.copy(nowPlayingId = ep.id, positionMs = ms, isPlaying = true)
            )
        }
        is ExIntent.AdJumpRange -> {
            val r = s.episodePanels?.ad?.ranges?.getOrNull(intent.index) ?: return s
            val ep = s.episode(intent.id) ?: return s
            val ms = ((r.startSec - 1).coerceAtLeast(0) * 1000L)
            withPanels(
                if (s.nowPlayingId == ep.id) s.copy(positionMs = ms, isPlaying = true)
                else s.copy(nowPlayingId = ep.id, positionMs = ms, isPlaying = true)
            )
        }
        is ExIntent.AdRemoveRange -> {
            val r = s.episodePanels?.ad?.ranges?.getOrNull(intent.index) ?: return s
            adRemoved.add("${intent.id}:${r.startSec}")
            withPanels(s)
        }
        ExIntent.AdMarkBegin -> {
            val cur = s.nowPlayingId ?: return s
            adMark = cur to (s.positionMs / 1000L).toInt()
            withPanels(s)
        }
        ExIntent.AdMarkFinish -> {
            val mark = adMark ?: return s
            adMark = null
            if (mark.first != s.nowPlayingId) return withPanels(s)
            val start = mark.second
            val end = (s.positionMs / 1000L).toInt().coerceIn(start + 1, maxOf(start + 1, (s.durationMs / 1000L).toInt()))
            adManual.getOrPut(mark.first) { mutableListOf() }.add(
                AdRange(start = start.toFloat(), end = end.toFloat(), why = "手动标记", tag = TAG_AD)
            )
            withPanels(s)
        }
        ExIntent.AdMarkCancel -> {
            adMark = null
            if (s.view == ExView.EpisodeDetail) withPanels(s) else s
        }
        is ExIntent.AskQueryChange -> {
            val ex = s.episodes.firstOrNull { it.id == intent.id } ?: return s
            askEpisodeId = intent.id
            askQuery = intent.query
            if (intent.query.isBlank()) {
                askSearched = false
                askHits = emptyList()
            } else {
                askSearched = true
                askHits = demoAskSearch(ex, intent.query)
            }
            if (s.view == ExView.EpisodeDetail) withPanels(s) else s
        }
        is ExIntent.AskSearchNow -> {
            val ex = s.episodes.firstOrNull { it.id == intent.id } ?: return s
            askEpisodeId = intent.id
            askSearched = true
            askHits = demoAskSearch(ex, askQuery)
            if (s.view == ExView.EpisodeDetail) withPanels(s) else s
        }
        is ExIntent.AskAiNow -> {
            val ex = s.episodes.firstOrNull { it.id == intent.id } ?: return s
            val q = askQuery.trim()
            if (q.isEmpty()) return s
            askEpisodeId = intent.id
            val hits = askHits.ifEmpty { demoAskSearch(ex, q) }
            val first = ex.transcript.firstOrNull()
            val answer = when {
                hits.isNotEmpty() -> {
                    val h = hits.first()
                    val c = EpisodeAsk.clockLabel(h.start)
                    "节目里原话是：「${h.text.take(80)}」[$c]"
                }
                first != null -> "这集里没提到 [${EpisodeAsk.clockLabel(first.startSec)}]"
                else -> "这集里没提到"
            }
            askAi = AiAnswerState(episodeId = intent.id, question = q, loading = false, answer = answer, error = "")
            if (s.view == ExView.EpisodeDetail) withPanels(s) else s
        }
        is ExIntent.AskJump -> {
            val ep = s.episode(intent.id) ?: return s
            val ms = (intent.atSec.coerceAtLeast(0.0) * 1000.0).toLong().coerceIn(0L, ep.durationMs)
            withPanels(
                if (s.nowPlayingId == ep.id) s.copy(positionMs = ms, isPlaying = true)
                else s.copy(nowPlayingId = ep.id, positionMs = ms, isPlaying = true)
            )
        }
        is ExIntent.CopyAlternateLink -> s
        ExIntent.DownloadAsrModel -> {
            asrModelReady = true
            val next = s.copy(
                asrModelReady = true,
                asrModelDownloading = false,
                asrModelFraction = 0f,
                asrModelSizeLabel = "42.0 MB",
                asrModelError = null,
            )
            if (next.view == ExView.EpisodeDetail) withPanels(next) else next
        }
        ExIntent.CancelAsrModelDownload -> s.copy(asrModelDownloading = false, asrModelFraction = 0f)
        ExIntent.DeleteAsrModel -> {
            asrModelReady = false
            s.copy(
                asrModelReady = false,
                asrModelDownloading = false,
                asrModelFraction = 0f,
                asrModelSizeLabel = "",
                asrModelError = null,
                asrModelDeleting = false,
            )
        }
        is ExIntent.TranscribeOffline -> {
            val ex = s.episodes.firstOrNull { it.id == intent.id } ?: return s
            if (!ex.isDownloaded) return s
            asrResults[ex.id] = ex.transcript.size
            if (s.view == ExView.EpisodeDetail) withPanels(s) else s
        }
        is ExIntent.CancelTranscribe -> s
        ExIntent.OpenLocalFiles -> if (!s.moduleLocal) s else s.copy(
            view = ExView.LocalFiles,
            sheet = ExSheet.None,
            localSheet = ExLocalSheet.None,
            localFiles = ExpressiveDemoData.localFiles(),
            localLinkInput = "",
            localLinkError = null,
        )
        ExIntent.OpenLocalImportSheet -> s.copy(localSheet = ExLocalSheet.Import)
        ExIntent.OpenLocalLinkSheet -> s.copy(localSheet = ExLocalSheet.Link, localLinkInput = "", localLinkError = null)
        ExIntent.CloseLocalSheet -> s.copy(localSheet = ExLocalSheet.None)
        is ExIntent.SetLocalLinkInput -> s.copy(localLinkInput = intent.text, localLinkError = null)
        ExIntent.ImportLocalLink -> {
            val raw = s.localLinkInput.trim()
            if (raw.startsWith("http://") || raw.startsWith("https://")) {
                val added = ExLocalFile(
                    id = "local-link-${s.localFiles.size}", initials = "导", name = "直链导入的音频",
                    sub = "0 分钟 · 待转写", active = false, done = false,
                )
                s.copy(localSheet = ExLocalSheet.None, localLinkInput = "", localLinkError = null, localFiles = s.localFiles + added)
            } else {
                s.copy(localLinkError = "请输入有效的 http/https 音频直链")
            }
        }
        ExIntent.PickLocalAudio -> s.copy(localSheet = ExLocalSheet.None)
        ExIntent.StartRecording -> s.copy(
            localSheet = ExLocalSheet.None,
            localRecording = true,
            localRecordElapsedMs = 0L,
            localRecordLiveActive = true,
            localRecordLiveText = "",
        )
        ExIntent.CancelRecording -> s.copy(
            localRecording = false,
            localRecordElapsedMs = 0L,
            localRecordLiveText = "",
        )
        ExIntent.StopRecording -> if (!s.localRecording || s.localRecordSaving) {
            s
        } else {
            val added = ExLocalFile(
                id = "local-rec-${s.localFiles.size}", initials = "录音", name = "新录音",
                sub = "0 分钟 · 待转写", active = false, done = false,
            )
            s.copy(
                localRecording = false,
                localRecordSaving = false,
                localRecordElapsedMs = 0L,
                localRecordLiveText = "",
                localFiles = s.localFiles + added,
            )
        }
        is ExIntent.RemoveLocalFile -> s.copy(localFiles = s.localFiles.filterNot { it.id == intent.id })
        ExIntent.ToggleBatchTranscribe -> when {
            s.localBatchRunning -> s.copy(localBatchRunning = false, localBatchFraction = null, localBatchStage = "")
            s.localFiles.isEmpty() -> s
            else -> s.copy(
                localBatchRunning = true,
                localBatchFraction = 0.4f,
                localBatchStage = "正在转写「${s.localFiles.first().name}」",
            )
        }
        ExIntent.OpenNotes -> if (s.moduleNotes) s.copy(
            view = ExView.Notes,
            sheet = ExSheet.None,
            excerpts = ExpressiveDemoData.excerpts(),
            bookmarks = ExpressiveDemoData.bookmarks(),
            notes = ExpressiveDemoData.notes(),
        ) else s
        else -> null
        }
    }

    /** 视频播放与字幕浮层（预览替身） */
    private fun reduceVideo(s: ExUiState, intent: ExIntent): ExUiState? {
        return when (intent) {
        // ---- 视频播放 ----
        is ExIntent.OpenVideo -> {
            if (!s.moduleVideo) return s
            val id = intent.id ?: s.nowPlayingId
            if (id == null || s.episode(id) == null) s else {
                val from = if (s.view == ExView.Video) s.videoReturn else s.view
                withVideo(
                    s.copy(
                        view = ExView.Video, videoId = id, videoReturn = from,
                        sheet = ExSheet.None, lineTarget = null,
                    )
                )
            }
        }
        ExIntent.VideoToggle -> {
            val id = s.videoId ?: return s
            val next = if (s.nowPlayingId == id) {
                s.copy(isPlaying = !s.isPlaying)
            } else {
                s.copy(nowPlayingId = id, positionMs = 0L, isPlaying = true)
            }
            withVideo(next)
        }
        ExIntent.VideoRetry -> withVideo(s.copy(isPlaying = true))
        is ExIntent.VideoPlayFromStart -> withVideo(s.copy(nowPlayingId = intent.id, positionMs = 0L, isPlaying = true))
        is ExIntent.OpenPlayerFromVideo -> s.copy(view = ExView.Player, sheet = ExSheet.None, videoId = null, video = null, lineTarget = null)
        ExIntent.OpenReaderStyle -> s.copy(sheet = ExSheet.Reader)
        is ExIntent.SetReaderFont -> s.copy(readerFontSp = intent.sp)
        is ExIntent.SetReaderLead -> s.copy(readerLead = intent.multiplier)
        is ExIntent.SetReaderPara -> s.copy(readerParaDp = intent.dp)
        is ExIntent.SetBilingual -> withVideo(s.copy(bilingual = intent.value))
        ExIntent.ToggleReaderAutoScroll -> s.copy(readerAutoScroll = !s.readerAutoScroll)
        is ExIntent.ReloadVideoTranscript -> s
        is ExIntent.VideoLineClick -> {
            val ep = s.episode(intent.id) ?: return s
            if (!ep.episode.hasAudio) s else {
                val ms = (intent.startSec.coerceAtLeast(0.0) * 1000.0).toLong().coerceIn(0L, ep.durationMs)
                withVideo(s.copy(nowPlayingId = ep.id, positionMs = ms, isPlaying = true))
            }
        }
        is ExIntent.VideoLineLongPress -> {
            val v = s.video ?: return s
            val ep = s.episode(v.id) ?: return s
            val line = v.lines.firstOrNull { it.index == intent.index } ?: return s
            val raw = ep.transcript.getOrNull(line.index)
            val bookmarked = s.bookmarks.any { it.episodeId == v.id && kotlin.math.abs(it.startSec - line.startSec) < 0.01 }
            s.copy(
                sheet = ExSheet.Line,
                lineTarget = ExLineTarget(
                    episodeId = v.id, index = line.index, en = line.en,
                    zh = raw?.zh.orEmpty(), startSec = line.startSec, bookmarked = bookmarked,
                ),
            )
        }
        ExIntent.LineCopy -> s.copy(sheet = ExSheet.None, lineTarget = null)
        ExIntent.LineNote -> {
            val t = s.lineTarget
            if (t == null) {
                s.copy(sheet = ExSheet.None, lineTarget = null)
            } else {
                val showName = s.episode(t.episodeId)?.show?.name ?: ""
                val item = ExNoteItem(
                    key = "${t.episodeId}:${t.startSec}",
                    episodeId = t.episodeId,
                    at = System.currentTimeMillis(),
                    quote = "“${t.en}”",
                    body = "",
                    source = "${showName} · 第 ${t.startSec.toInt()} 秒",
                )
                s.copy(sheet = ExSheet.None, lineTarget = null, notes = listOf(item) + s.notes)
            }
        }
        ExIntent.LineBookmarkToggle -> {
            val t = s.lineTarget
            if (t == null) {
                s.copy(sheet = ExSheet.None, lineTarget = null)
            } else {
                val exists = s.bookmarks.any { it.episodeId == t.episodeId && kotlin.math.abs(it.startSec - t.startSec) < 0.01 }
                val showName = s.episode(t.episodeId)?.show?.name ?: ""
                val next = if (exists) {
                    s.bookmarks.filterNot { it.episodeId == t.episodeId && kotlin.math.abs(it.startSec - t.startSec) < 0.01 }
                } else {
                    listOf(
                        ExBookmarkItem(
                            id = "${t.episodeId}@${t.startSec}",
                            episodeId = t.episodeId,
                            quote = "“${t.en}”",
                            line = t.zh,
                            source = "${showName} · 第 ${t.startSec.toInt()} 秒",
                            startSec = t.startSec,
                        )
                    ) + s.bookmarks
                }
                s.copy(sheet = ExSheet.None, lineTarget = null, bookmarks = next)
            }
        }
        is ExIntent.LineJump -> {
            val t = s.lineTarget
            val ep = t?.let { s.episode(it.episodeId) }
            if (t == null || ep == null) {
                s.copy(sheet = ExSheet.None, lineTarget = null)
            } else if (!ep.episode.hasAudio) {
                s.copy(sheet = ExSheet.None, lineTarget = null)
            } else {
                val ms = (t.startSec.coerceAtLeast(0.0) * 1000.0).toLong().coerceIn(0L, ep.durationMs)
                val sameEp = s.nowPlayingId == ep.id
                withVideo(
                    s.copy(
                        sheet = ExSheet.None, lineTarget = null,
                        nowPlayingId = ep.id, positionMs = ms,
                        isPlaying = if (sameEp) (if (intent.play) true else s.isPlaying) else true,
                    )
                )
            }
        }
        else -> null
        }
    }

    /** 我的、实时识别、外观与播放偏好（预览替身） */
    private fun reduceMe(s: ExUiState, intent: ExIntent): ExUiState? {
        return when (intent) {
        // ---- 我的 ----
        ExIntent.OpenMe -> withMe(s.copy(view = ExView.Me, sheet = ExSheet.None))
        is ExIntent.OpenNotesAt -> if (s.moduleNotes) s.copy(
            view = ExView.Notes,
            sheet = ExSheet.None,
            noteTab = intent.tab,
            excerpts = s.excerpts.ifEmpty { ExpressiveDemoData.excerpts() },
            bookmarks = s.bookmarks.ifEmpty { ExpressiveDemoData.bookmarks() },
            notes = s.notes.ifEmpty { ExpressiveDemoData.notes() },
        ) else s
        is ExIntent.SetNoteTab -> s.copy(noteTab = intent.tab)
        is ExIntent.OpenExcerpt -> {
            val item = s.excerpts.firstOrNull { it.id == intent.id } ?: return s
            if (!s.moduleTranscript || !s.moduleNotes) return s
            s.copy(
                view = ExView.Transcript, trRadioLyrics = false,
                trFocus = false,
                trLookup = false,
                trJumpSec = item.startSec,
                trReturn = ExView.Notes,
                sheet = ExSheet.None,
                nowPlayingId = item.episodeId,
                positionMs = (item.startSec * 1000.0).toLong(),
            )
        }
        is ExIntent.RemoveExcerpt -> s.copy(excerpts = s.excerpts.filterNot { it.id == intent.id })
        ExIntent.ClearExcerpts -> s.copy(excerpts = emptyList())
        ExIntent.ExportExcerpts -> s
        is ExIntent.OpenBookmark -> {
            val item = s.bookmarks.firstOrNull { it.id == intent.id } ?: return s
            if (!s.moduleTranscript || !s.moduleNotes) return s
            s.copy(
                view = ExView.Transcript, trRadioLyrics = false,
                trFocus = false,
                trLookup = false,
                trJumpSec = item.startSec,
                trReturn = ExView.Notes,
                sheet = ExSheet.None,
                nowPlayingId = item.episodeId,
                positionMs = (item.startSec * 1000.0).toLong(),
            )
        }
        is ExIntent.OpenNote -> {
            if (!s.moduleTranscript || !s.moduleNotes) return s
            if (s.notes.none { it.episodeId == intent.episodeId && it.at == intent.at }) return s
            s.copy(
                view = ExView.Transcript, trRadioLyrics = false,
                trFocus = false,
                trLookup = false,
                trJumpSec = null,
                trReturn = ExView.Notes,
                sheet = ExSheet.None,
                nowPlayingId = intent.episodeId,
            )
        }
        ExIntent.OpenCards -> withCards(
            s.copy(
                view = ExView.Cards, sheet = ExSheet.None,
                cardsReturn = if (s.view == ExView.Cards) s.cardsReturn else s.view,
            )
        )
        is ExIntent.ReloadCardsTranscript -> s
        ExIntent.EnablePluginCards -> reduce(s, ExIntent.SetPluginCards(true))
        is ExIntent.SetAdvanceSecs -> {
            val secs = intent.secs.coerceIn(0, 600)
            val live = s.live
            // 运行中的识别每轮动态读取提前量，改完立即生效（提前量标签同步刷新）。
            s.copy(live = live.copy(leadSecs = secs, aheadSec = if (live.on && !live.stream) secs.toDouble() else live.aheadSec))
        }
        // ---- 实时识别 ----
        ExIntent.LiveToggle -> {
            val air = s.radioOnAir
            val radioId = s.radioLiveId
            val curId = s.nowPlayingId
            when {
                !s.live.moduleOn -> s
                s.live.on -> s.copy(live = stoppedLive(s.live))
                // 有活动直播台：识别目标就是电台直播流（跟随直播、无提前量），不在播时先起播
                air != null && radioId != null -> {
                    val lines = ExpressiveDemoData.radioLiveLines(air.name)
                    s.copy(
                        isPlaying = true,
                        live = s.live.copy(
                            on = true,
                            episodeId = radioId,
                            stream = true,
                            err = false,
                            paused = false,
                            text = lines.lastOrNull()?.text ?: "",
                            lines = lines,
                            aheadSec = 0.0,
                            progress = 0.34f,
                            moduleOn = true,
                        ),
                    )
                }
                curId == null -> s
                else -> {
                    val raw = s.episode(curId)?.transcript.orEmpty().take(3)
                    val lines = raw.map { ExLiveLine(it.startSec, LiveAsrRules.formatClock(it.startSec), it.en) }
                    val lead = s.live.leadSecs
                    s.copy(
                        live = s.live.copy(
                            on = true,
                            episodeId = curId,
                            stream = false,
                            err = false,
                            paused = false,
                            text = lines.lastOrNull()?.text ?: "",
                            lines = lines,
                            aheadSec = lead.toDouble(),
                            progress = 0.42f,
                            moduleOn = true,
                        )
                    )
                }
            }
        }
        ExIntent.LiveStop -> s.copy(live = stoppedLive(s.live))
        ExIntent.LiveCopy -> s
        is ExIntent.SetModuleLiveAsr -> {
            val next = if (!intent.on) stoppedLive(s.live, moduleOn = false) else s.live.copy(moduleOn = true)
            s.copy(live = next)
        }
        is ExIntent.SetPluginCards -> {
            val next = s.copy(cardsEnabled = intent.enabled)
            if (next.view == ExView.Cards) withCards(next) else next
        }
        is ExIntent.PlayCard -> {
            val ep = s.episode(intent.id) ?: return s
            val ms = (intent.startSec.coerceAtLeast(0.0) * 1000.0).toLong().coerceIn(0L, ep.durationMs)
            if (s.nowPlayingId == ep.id) {
                s.copy(view = ExView.Player, sheet = ExSheet.None, cards = null, positionMs = ms, isPlaying = true)
            } else {
                reduce(s, ExIntent.PlayEpisode(ep.id, openPlayer = true)).copy(positionMs = ms, cards = null)
            }
        }
        ExIntent.CloseSheet -> s.copy(sheet = ExSheet.None, lineTarget = null, word = null, shareId = null, share = null, feedInput = "", feedRecommended = emptyList(), radioDetailId = null)
        is ExIntent.WordTap -> withWord(
            s.copy(
                sheet = ExSheet.Word,
                word = ExWord(
                    word = intent.word,
                    episodeId = intent.episodeId,
                    sentenceEn = intent.sentenceEn,
                    sentenceZh = intent.sentenceZh,
                    startSec = intent.startSec,
                ),
            ),
        )
        ExIntent.CloseWord -> s.copy(sheet = ExSheet.None, word = null)
        is ExIntent.SaveWord -> {
            val key = VocabStore.keyOf(intent.word)
            val prev = vocab[key]
            val at = maxOf(System.currentTimeMillis(), (vocab.values.maxOfOrNull { it.at } ?: 0L) + 1L)
            vocab[key] = DemoVocab(
                word = intent.word.trim(),
                meaning = intent.meaning.trim().ifBlank { prev?.meaning.orEmpty() },
                known = prev?.known ?: false,
                at = prev?.at ?: at,
                context = intent.context.trim().ifBlank { prev?.context.orEmpty() },
                ignored = prev?.ignored ?: false,
            )
            s.copy(sheet = ExSheet.None, word = null)
        }
        is ExIntent.ToggleWordKnown -> {
            vocab[VocabStore.keyOf(intent.word)]?.let {
                it.known = !it.known
                it.ignored = false
            }
            s.copy(sheet = ExSheet.None, word = null)
        }
        is ExIntent.SetWordStatus -> {
            vocab[VocabStore.keyOf(intent.word)]?.let {
                it.known = intent.status == VocabStatus.Known
                it.ignored = intent.status == VocabStatus.Ignored
            }
            withWord(s)
        }
        is ExIntent.RemoveWord -> {
            vocab.remove(VocabStore.keyOf(intent.word))
            s.copy(sheet = ExSheet.None, word = null)
        }
        is ExIntent.SetAppearance -> s.copy(appearance = intent.mode)
        is ExIntent.SetPlayerStyle -> s.copy(playerStyle = intent.style)
        is ExIntent.SetLyricStyle -> s.copy(extras = s.extras.copy(lyricStyle = intent.style))
        is ExIntent.SetGlass -> s.copy(glass = intent.on)
        is ExIntent.SetGlassStrength -> s.copy(glassStrength = ExpressiveMapping.snapGlassStrength(intent.value))
        is ExIntent.SetMotion -> s.copy(motion = intent.on)
        is ExIntent.SetMatter -> s.copy(matter = intent.on)
        is ExIntent.SetDynamicColor -> s.copy(dynamicColor = intent.on)
        else -> null
        }
    }

    /** 设置：播放偏好、在线模型、缓存、导入导出与备份同步（预览替身） */
    private fun reduceSettingsA(s: ExUiState, intent: ExIntent): ExUiState? {
        return when (intent) {
        // ---- 设置：播放偏好 / 模块开关 / 自动刷新与收件箱（与正式产品同一批 VM 开关）----
        is ExIntent.SetAutoNext -> s.copy(autoNext = intent.on)
        is ExIntent.SetGapless -> s.copy(gapless = intent.on)
        is ExIntent.SetSkipIntro -> s.copy(skipIntro = intent.on)
        is ExIntent.SetSpeed -> s.copy(speed = intent.value)
        is ExIntent.SetSleepKey -> s.copy(sleepKey = intent.key, sleepLabel = ExpressiveMapping.sleepLabelFromKey(intent.key))
        is ExIntent.SetSeekBack -> s.copy(seekBackSec = intent.seconds)
        is ExIntent.SetSeekForward -> s.copy(seekForwardSec = intent.seconds)
        is ExIntent.SetModuleTranscript -> s.copy(moduleTranscript = intent.on)
        is ExIntent.SetModuleNotes -> if (intent.on) s.copy(moduleNotes = true) else s.copy(
            moduleNotes = false,
            trTab = if (s.trTab.needsNotesModule) ExTrTab.Text else s.trTab,
        )
        is ExIntent.SetModuleStats -> s.copy(moduleStats = intent.on)
        is ExIntent.SetModuleDiscover -> s.copy(moduleDiscover = intent.on)
        is ExIntent.SetModuleVideo -> s.copy(moduleVideo = intent.on)
        is ExIntent.SetModuleLocal -> s.copy(moduleLocal = intent.on)
        ExIntent.OpenHomeModules -> s.copy(sheet = ExSheet.HomeModules)
        is ExIntent.ToggleHomeModule -> s.copy(
            extras = s.extras.copy(
                homeHidden = if (intent.module in s.homeHidden) s.homeHidden - intent.module else s.homeHidden + intent.module,
            ),
        )
        is ExIntent.MoveHomeModule -> s.copy(
            extras = s.extras.copy(homeModules = HomeLayoutRules.move(s.homeModules, intent.module, intent.delta)),
        )
        is ExIntent.SetHomeModuleStyle -> s.copy(
            extras = s.extras.copy(homeStyles = HomeLayoutRules.setStyle(s.homeStyles, intent.module, intent.style)),
        )
        ExIntent.ResetHomeModules -> s.copy(
            extras = s.extras.copy(
                homeModules = HomeLayoutRules.DEFAULT_ORDER,
                homeHidden = HomeLayoutRules.DEFAULT_HIDDEN,
                homeStyles = emptyMap(),
            ),
        )
        ExIntent.OpenDockSettings -> s.copy(sheet = ExSheet.Dock)
        is ExIntent.ToggleDockItem -> s.copy(
            extras = s.extras.copy(
                dockHidden = DockLayoutRules.toggleHidden(
                    s.dockHidden,
                    DockLayoutRules.available(s.moduleDiscover, s.extras.musicHomeAvailable),
                    intent.item,
                ),
            ),
        )
        is ExIntent.MoveDockItem -> s.copy(
            extras = s.extras.copy(dockOrder = DockLayoutRules.move(s.dockOrder, intent.item, intent.delta)),
        )
        is ExIntent.SetDockSearchVisible -> s.copy(
            extras = s.extras.copy(dockSearchVisible = intent.on),
        )
        ExIntent.ResetDock -> s.copy(
            extras = s.extras.copy(
                dockOrder = DockLayoutRules.DEFAULT_ORDER,
                dockHidden = DockLayoutRules.DEFAULT_HIDDEN,
                dockSearchVisible = DockLayoutRules.DEFAULT_SEARCH_VISIBLE,
            ),
        )
        ExIntent.OpenVocabReview -> if (!s.moduleTranscript) s else s.copy(
            sheet = ExSheet.VocabReview,
            extras = s.extras.copy(vocabReviewWord = null),
        )
        is ExIntent.ReviewVocabWord -> if (!s.moduleTranscript) s else s.copy(
            sheet = ExSheet.VocabReview,
            extras = s.extras.copy(vocabReviewWord = intent.word),
        )
        is ExIntent.SetRefreshHours -> s.copy(refreshHours = intent.hours)
        // 预览不联网：立即刷新只回一个空的刷新动作，不改状态。
        ExIntent.RefreshFeedsNow -> s
        is ExIntent.SetAutoInbox -> s.copy(autoInbox = intent.on)
        is ExIntent.SetInboxSubsOnly -> s.copy(inboxSubsOnly = intent.on)
        is ExIntent.SetAutoDownloadLatest -> s.copy(autoDownloadLatest = intent.on)
        // ---- 设置：在线模型（Gemini）——预览不联网：保存复用正式产品同一套 AiKeyRules 校验与掩码 ----
        is ExIntent.SetAiKeyInput -> s.copy(aiKeyInput = intent.text)
        ExIntent.SaveAiKey -> {
            val key = AiKeyRules.normalize(s.aiKeyInput) ?: return s
            s.copy(aiKeyInput = "", aiConfigured = true, aiKeyMask = AiKeyRules.mask(key), aiTestMessage = null)
        }
        ExIntent.ClearAiKey -> s.copy(
            aiKeyInput = "",
            aiConfigured = false,
            aiKeyMask = AiKeyRules.mask(null),
            aiTestMessage = null,
        )
        is ExIntent.SetAiModel -> s.copy(aiModel = intent.model, aiTestMessage = null)
        is ExIntent.SetAiModelInput -> s.copy(aiModel = intent.model.take(96), aiTestMessage = null)
        is ExIntent.SetAiProvider -> {
            val p = AiProviders.byId(intent.provider)
            s.copy(
                aiModel = p.defaultModel,
                aiConfigured = p.keyOptional,
                aiKeyMask = if (p.keyOptional) "无需密钥" else AiKeyRules.mask(null),
                aiKeyInput = "",
                aiTestMessage = null,
                extras = s.extras.copy(
                    aiProvider = p.id,
                    aiProviderLabel = p.label,
                    aiBaseUrl = p.defaultBaseUrl,
                    aiModels = p.models,
                    aiKeyOptional = p.keyOptional,
                    aiEditableBaseUrl = p.editableBaseUrl,
                    aiCustomModel = p.customModel,
                ),
            )
        }
        is ExIntent.SetAiBaseUrl -> s.copy(extras = s.extras.copy(aiBaseUrl = intent.url), aiTestMessage = null)
        ExIntent.TestAiConnection -> if (s.aiConfigured) {
            s.copy(aiTesting = false, aiTestMessage = "连接成功 · ${s.aiModel}")
        } else {
            // 与正式产品（AIController.testAiConnection）未配置时的提示同文案。
            s.copy(aiTestMessage = "先保存 Gemini API Key")
        }
        // ---- 设置：缓存——预览不碰真实磁盘：清空即归零占用 ----
        ExIntent.ClearAllCaches -> s.copy(
            transcriptCacheFiles = 0,
            transcriptCacheBytes = 0L,
            coverCacheFiles = 0,
            coverCacheBytes = 0L,
        )
        // ---- 设置：数据导出 / 导入（预览不读写文件）；清除需二次确认，确认后清预览里的本机数据 ----
        ExIntent.ExportAllData, ExIntent.ExportListenCsv, ExIntent.ExportNotesMd, ExIntent.ImportData -> s
        is ExIntent.RequestWipe -> s.copy(wipeConfirm = intent.kind)
        ExIntent.CancelWipe -> s.copy(wipeConfirm = null)
        ExIntent.ConfirmWipe -> {
            val kind = s.wipeConfirm
            val cleared = s.copy(wipeConfirm = null, history = emptyList())
            if (kind == "all") {
                cleared.copy(
                    favorites = emptyList(),
                    excerpts = emptyList(),
                    notes = emptyList(),
                    bookmarks = emptyList(),
                    inboxUnread = 0,
                )
            } else {
                cleared
            }
        }
        // ---- 设置：自动备份 / 跨设备同步（WebDAV）——校验规则与 VM 同源（WebDavRules），预览不联网 ----
        is ExIntent.SetAutoBackup -> s.copy(autoBackup = intent.on)
        is ExIntent.SetSyncEnabled -> when {
            intent.on && !s.webDavConfigured -> s.copy(
                webDavExpanded = true,
                syncMessage = "请先配置 WebDAV 地址与账号",
            )
            else -> s.copy(syncEnabled = intent.on)
        }
        ExIntent.ToggleWebDavConfig -> if (s.webDavExpanded) {
            s.copy(webDavExpanded = false, webDavPassInput = "")
        } else {
            s.copy(
                webDavExpanded = true,
                webDavUrlInput = s.webDavUrl,
                webDavUserInput = s.webDavUser,
                webDavPassInput = "",
            )
        }
        is ExIntent.SetWebDavUrl -> s.copy(webDavUrlInput = intent.text)
        is ExIntent.SetWebDavUser -> s.copy(webDavUserInput = intent.text)
        is ExIntent.SetWebDavPass -> s.copy(webDavPassInput = intent.text)
        ExIntent.SaveWebDavConfig -> {
            val base = com.myt.cover.data.WebDavRules.normalizeBase(s.webDavUrlInput)
            val newUser = s.webDavUserInput.trim()
            when {
                base == null -> s.copy(syncMessage = "WebDAV 地址无效：需要 https 目录，不能内嵌账号密码或带查询参数")
                s.webDavPassInput.isEmpty() && (base != s.webDavUrl || newUser != s.webDavUser) && s.webDavHasPassword ->
                    s.copy(
                        webDavHasPassword = false,
                        webDavPassInput = "",
                        syncMessage = "WebDAV 地址或用户名已变更，请重新输入应用密码后保存",
                    )
                else -> s.copy(
                    webDavUrl = base,
                    webDavUser = newUser,
                    webDavHasPassword = s.webDavHasPassword || s.webDavPassInput.isNotEmpty(),
                    webDavConfigured = true,
                    webDavLabel = com.myt.cover.data.WebDavRules.hostLabel(base),
                    webDavExpanded = false,
                    webDavPassInput = "",
                    syncMessage = null,
                )
            }
        }
        ExIntent.SyncNow -> when {
            !s.webDavConfigured || s.syncBusy -> s
            else -> s.copy(
                syncMessage = if (s.lastSyncAt > 0L) "已合并远端与本机数据并上传" else "远端为空，已上传本机数据",
                lastSyncAt = DEMO_SYNC_AT_MS,
                backupCount = maxOf(s.backupCount, 1),
            )
        }
        else -> null
        }
    }

    /** 设置：订阅与 RSS、插件（预览替身） */
    private fun reduceSettingsB(s: ExUiState, intent: ExIntent): ExUiState? {
        return when (intent) {
        // ---- 设置：订阅与 RSS（OPML / 外部源 / 代理与镜像 / 内置节目订阅）----
        ExIntent.ExportOpml -> s // 导出 OPML 在预览里不写文件
        is ExIntent.SetSettingsFeedInput -> s.copy(settingsFeedInput = intent.text)
        ExIntent.AddSettingsFeed -> {
            val url = s.settingsFeedInput.trim()
            if (url.isEmpty()) {
                s
            } else if (s.externalFeeds.any { it.url == url }) {
                s.copy(settingsFeedInput = "")
            } else {
                // 预览没有网络：新源按「已解析」示例态入列，真实解析由 VM / ExternalFeedsController 完成。
                s.copy(
                    settingsFeedInput = "",
                    externalFeeds = s.externalFeeds + ExpressiveMapping.feedRow(url, "", false, null, 3),
                    externalFeedCount = s.externalFeedCount + 1,
                )
            }
        }
        is ExIntent.RefreshFeed -> s.copy(
            externalFeeds = s.externalFeeds.map {
                if (it.url == intent.url) it.copy(status = "已解析", error = null) else it
            },
        )
        is ExIntent.RemoveFeed -> s.copy(
            externalFeeds = s.externalFeeds.filterNot { it.url == intent.url },
            externalFeedCount = maxOf(0, s.externalFeedCount - 1),
        )
        is ExIntent.SetNetMode -> {
            // 与 SettingsController.applyNetMode 同规则：未配置镜像时不能启用自建镜像。
            val target = com.myt.cover.data.NetMode.entries.firstOrNull { it.key == intent.key }
                ?: com.myt.cover.data.NetMode.DIRECT
            if (target == com.myt.cover.data.NetMode.MIRROR &&
                com.myt.cover.data.NetRouteRules.normalizeMirrorBase(s.mirrorBase) == null
            ) {
                s
            } else {
                s.copy(
                    proxyMode = target.key,
                    proxyLabel = com.myt.cover.data.NetRouteRules.describe(target.key, s.mirrorBase),
                )
            }
        }
        is ExIntent.SetMirrorInput -> s.copy(mirrorInput = intent.text)
        ExIntent.SaveMirrorBase -> {
            val normalized = com.myt.cover.data.NetRouteRules.normalizeMirrorBase(s.mirrorInput)
            if (normalized == null) {
                s
            } else {
                s.copy(
                    mirrorBase = normalized,
                    mirrorInput = normalized,
                    proxyMode = "mirror",
                    proxyLabel = com.myt.cover.data.NetRouteRules.describe("mirror", normalized),
                )
            }
        }
        ExIntent.ToggleBuiltInShows -> s.copy(builtInShowsExpanded = !s.builtInShowsExpanded)
        // ---- 设置：插件（内置音源开关 / 插件仓库 / 已安装插件）----
        ExIntent.OpenPluginCards -> if (s.cardsEnabled) reduce(s, ExIntent.OpenCards) else s
        ExIntent.OpenBuiltInReader -> if (!s.moduleTranscript) {
            s
        } else {
            s.copy(
                view = ExView.Transcript, trRadioLyrics = false,
                sheet = ExSheet.None,
                trFocus = false,
                trLookup = false,
                trJumpSec = null,
                trReturn = ExView.Settings,
            )
        }
        is ExIntent.ToggleInstalledPlugin -> s.copy(
            installedPlugins = s.installedPlugins.map {
                if (it.id == intent.id) it.copy(enabled = !it.enabled) else it
            },
        )
        is ExIntent.RemoveInstalledPlugin -> s.copy(
            installedPlugins = s.installedPlugins.filterNot { it.id == intent.id },
        )
        ExIntent.RefreshAudioSources -> s
        else -> null
        }
    }

    /** 设置：关于与返回键（预览替身） */
    private fun reduceSettingsC(s: ExUiState, intent: ExIntent): ExUiState? {
        return when (intent) {
        // ---- 设置：关于（预览不开外部浏览器；开源许可原地展开 / 收起）----
        ExIntent.OpenProjectHomepage -> s
        ExIntent.ToggleLicenses -> s.copy(licensesExpanded = !s.licensesExpanded)
        // 应用更新（预览替身）：检查即最新；下载即待安装；取消回到可下载；安装不改状态。
        ExIntent.CheckAppUpdate -> s.copy(
            extras = s.extras.copy(
                appUpdate = s.extras.appUpdate.copy(
                    phase = ExUpdatePhase.UpToDate,
                    version = "",
                    notes = "",
                    sizeLabel = "",
                    progressLabel = "",
                    progress = 0f,
                    error = "",
                ),
            ),
        )
        ExIntent.DownloadAppUpdate -> {
            val cur = s.extras.appUpdate
            if (cur.phase == ExUpdatePhase.Available || cur.phase == ExUpdatePhase.Failed) {
                s.copy(
                    extras = s.extras.copy(
                        appUpdate = cur.copy(
                            phase = ExUpdatePhase.ReadyToInstall,
                            version = cur.version.ifBlank { "0.1.2" },
                            sizeLabel = cur.sizeLabel.ifBlank { "24.0 MB" },
                            progressLabel = "",
                            progress = 1f,
                            error = "",
                        ),
                    ),
                )
            } else {
                s
            }
        }
        ExIntent.CancelAppUpdateDownload -> {
            val cur = s.extras.appUpdate
            if (cur.phase == ExUpdatePhase.Downloading) {
                s.copy(
                    extras = s.extras.copy(
                        appUpdate = cur.copy(phase = ExUpdatePhase.Available, progressLabel = "", progress = 0f, error = ""),
                    ),
                )
            } else {
                s
            }
        }
        ExIntent.InstallAppUpdate -> s
        is ExIntent.SetAppUpdateAutoCheck -> s.copy(
            extras = s.extras.copy(appUpdate = s.extras.appUpdate.copy(autoCheck = intent.on)),
        )
        ExIntent.Back -> when {
            // 底栏长按菜单开着：返回键先收起菜单（与经典一致）
            s.dockMenu != null -> s.copy(dockMenu = null)
            s.sheet != ExSheet.None -> s.copy(sheet = ExSheet.None, lineTarget = null, word = null, shareId = null, share = null, feedInput = "", feedRecommended = emptyList())
            // 电台直播播放页：收起并回到进来之前那一页（对齐经典关闭 RadioPlayerScreen）
            s.view == ExView.Player && s.radioOnAir != null -> s.copy(view = s.playerReturn, sheet = ExSheet.None)
            s.view == ExView.LocalFiles && s.localSheet != ExLocalSheet.None -> s.copy(localSheet = ExLocalSheet.None)
            // 视频页：回到进来之前那一页（单集详情 / 播放页 / 首页），清掉舞台与字幕浮层持有
            s.view == ExView.Video -> s.copy(
                view = s.videoReturn,
                videoId = null,
                video = null,
                lineTarget = null,
                sheet = ExSheet.None,
            )
            // 节目详情：回到进来之前那一页，清掉详情持有（落回我的播客时按最新订阅态重算）
            s.view == ExView.ShowDetail -> {
                val back = s.copy(view = s.showReturn, showId = null, showDetail = null)
                if (back.view == ExView.Library) withLibrary(back) else back
            }
            // 学习卡片页：回到进来之前那一页，清掉卡片持有
            s.view == ExView.Cards -> s.copy(view = s.cardsReturn, cards = null)
            // 单集详情：回到进来之前那一页，清掉详情持有
            s.view == ExView.EpisodeDetail -> s.copy(view = s.episodeReturn, episodeId = null, episodeDetail = null, episodePanels = null)
            // 发现页：榜单浮层开着时先收浮层
            s.view == ExView.Discover && s.chartOpen -> s.copy(chartOpen = false)
            // 全部节目页：从发现进来，返回回发现页
            s.view == ExView.AllShows -> withDiscover(s.copy(view = ExView.Discover, sheet = ExSheet.None, allShows = emptyList()), s.discoverChip)
            // 我的播客：返回首页并清空持有；再进来从「全部」重新开始
            s.view == ExView.Library -> s.copy(
                view = ExView.Home, sheet = ExSheet.None,
                libraryChip = ExLibChip.All, libraryQuery = "", library = emptyList(), feedInput = "",
            )
            s.view == ExView.Transcript && s.trFocus -> s.copy(trFocus = false)
            // 字幕页查找到半：返回键先收查找栏（保留页面），再退页面。
            s.view == ExView.Transcript && s.trSearchOpen -> s.copy(trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList())
            s.view == ExView.Transcript -> s.copy(view = s.trReturn, trRadioLyrics = false, trFocus = false, trLookup = false, trJumpSec = null, trTab = ExTrTab.Text, trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList())
            s.view != ExView.Home -> s.copy(
                view = ExView.Home,
                statsDay = -1,
                statsDate = "",
                statsDayDetail = emptyList(),
                trJumpSec = null,
                episodeId = null,
                episodeDetail = null,
                episodePanels = null,
                videoId = null,
                video = null,
                cards = null,
                lineTarget = null,
                sheet = ExSheet.None,
            )
            else -> s
        }
        else -> null
        }
    }

}

/** 预览版本集查找：对 [ExTranscriptLine] 做与正式 `TranscriptSearch.find` 同口径的扫描（英文原文 + 中文译文，大小写不敏感，按出现顺序）。 */
private fun demoTranscriptHits(lines: List<ExTranscriptLine>, query: String): List<SearchHit> {
    val needle = query.trim()
    if (needle.isEmpty()) return emptyList()
    val out = ArrayList<SearchHit>()
    lines.forEachIndexed { i, line ->
        listOf(SearchField.EN to line.en, SearchField.ZH to line.zh).forEach { (field, text) ->
            if (text.isEmpty()) return@forEach
            var from = 0
            while (from <= text.length - needle.length) {
                val at = text.indexOf(needle, from, ignoreCase = true)
                if (at < 0) break
                out += SearchHit(i, field, at until (at + needle.length))
                from = at + needle.length
            }
        }
    }
    return out
}
