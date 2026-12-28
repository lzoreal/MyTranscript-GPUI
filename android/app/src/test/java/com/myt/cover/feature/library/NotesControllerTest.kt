package com.myt.cover.feature.library

import com.myt.cover.model.Episode
import com.myt.cover.model.TranscriptLine
import com.myt.cover.reader.Bookmarks
import com.myt.cover.reader.Excerpts
import com.myt.cover.reader.Intensive
import com.myt.cover.reader.PlayQueue
import com.myt.cover.reader.VocabStatus
import com.myt.cover.reader.VocabStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext

private fun makeEpisode() = Episode(
    id = "ep1",
    showId = "show1",
    title = "第一集",
    dateLabel = "12-21",
    durationSec = 600,
    audioUrl = "https://example.com/ep1.mp3",
)
class NotesControllerTest {
    private val lines = listOf(
        TranscriptLine(0, 0.0, 4.0, "Hello world.", "你好世界。", emptyList()),
        TranscriptLine(1, 4.0, 8.0, "Second line.", "第二句。", emptyList()),
    )

    private class FakeGateway : NotesGateway {
        var result = true
        var writtenUri: String? = null
        var writtenText: String? = null
        override fun writeTextUri(uri: String, text: String): Boolean {
            writtenUri = uri
            writtenText = text
            return result
        }
    }

    private class FakePrefs : NotesPrefs {
        override var excerptsJson: String = ""
        override var notesJson: String = ""
        override var bookmarksJson: String = ""
        override var queueJson: String = ""
        override var inboxReadJson: String = ""
        override var inboxRemovedJson: String = ""
        override var vocabJson: String = ""
        override var intensiveProgressJson: String = ""
        override var intensiveCollapsed: Boolean = false
    }

    private class InlineDispatcher : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
    }

    private class QueueDispatcher : CoroutineDispatcher() {
        private val queue = ArrayDeque<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { queue.addLast(block) }
        fun runAll() { while (queue.isNotEmpty()) queue.removeFirst().run() }
    }

    private class Harness(
        prefs: FakePrefs = FakePrefs(),
        gateway: FakeGateway = FakeGateway(),
        dispatcher: CoroutineDispatcher = InlineDispatcher(),
    ) {
        val prefs = prefs
        val gateway = gateway
        val toasts = mutableListOf<String>()
        var jump: Pair<Episode, Long>? = null
        var repeat: Triple<Episode, List<TranscriptLine>, Int>? = null
        var elapsed = 5.0
        var lines: List<TranscriptLine> = emptyList()
        var ep: Episode? = makeEpisode()
        val controller = NotesController(
            scope = CoroutineScope(SupervisorJob() + dispatcher),
            gateway = gateway,
            prefs = prefs,
            io = dispatcher,
            episodeById = { id -> ep?.takeIf { it.id == id } },
            showNameOf = { "节目" },
            transcriptLines = { lines },
            elapsedSec = { elapsed },
            onJump = { e, ms -> jump = e to ms },
            onStartRepeatCurrent = { e, l, n -> repeat = Triple(e, l, n) },
            toast = { toasts += it },
            onChange = {},
            now = { 1_700_000_000_000L },
            nanoTime = { 42L },
        )

        fun withEpisode(episode: Episode?, transcript: List<TranscriptLine>) {
            ep = episode
            lines = transcript
            controller.restore(
                excerpts = emptyList(),
                notes = emptyList(),
                bookmarks = emptyList(),
                queueIds = emptyList(),
                inboxReadIds = emptySet(),
                inboxRemovedIds = emptySet(),
                vocab = emptyList(),
                intensiveSteps = emptyMap(),
            )
        }
    }

    @Test fun captureExcerptHereAppendsAndPersists() {
        val h = Harness()
        h.withEpisode(makeEpisode(), lines)
        h.controller.captureExcerptHere("ep1")
        assertEquals(1, h.controller.state.excerpts.size)
        assertEquals("ep1", h.controller.state.excerpts[0].episodeId)
        assertEquals("节目", h.controller.state.excerpts[0].showName)
        assertEquals(1, Excerpts.decode(h.prefs.excerptsJson).size)
        assertTrue(h.toasts.last().contains("摘录本"))
    }

    @Test fun captureExcerptRequiresEpisodeAndTranscript() {
        val h = Harness()
        h.withEpisode(null, emptyList())
        h.controller.captureExcerptHere("missing")
        assertTrue(h.controller.state.excerpts.isEmpty())
        assertEquals("先在播放器里打开一集。", h.toasts.last())
        h.withEpisode(makeEpisode(), emptyList())
        h.controller.captureExcerptHere("ep1")
        assertTrue(h.toasts.last().contains("还没有文字稿"))
    }

    @Test fun removeAndClearExcerpts() {
        val h = Harness()
        h.withEpisode(makeEpisode(), lines)
        h.controller.captureExcerptHere("ep1")
        val id = h.controller.state.excerpts.single().id
        h.controller.removeExcerpt("no-such")
        assertEquals(1, h.controller.state.excerpts.size)
        h.controller.removeExcerpt(id)
        assertTrue(h.controller.state.excerpts.isEmpty())
        assertTrue(Excerpts.decode(h.prefs.excerptsJson).isEmpty())

        h.controller.captureExcerptHere("ep1")
        h.controller.clearExcerpts()
        assertTrue(h.controller.state.excerpts.isEmpty())
        assertEquals(0, Excerpts.decode(h.prefs.excerptsJson).size)
    }

    @Test fun exportExcerptsJsonAndUri() = runBlocking {
        val queue = QueueDispatcher()
        val h = Harness(dispatcher = queue)
        h.withEpisode(makeEpisode(), lines)
        h.controller.captureExcerptHere("ep1")
        val json = h.controller.exportExcerptsJson()
        assertTrue(json.contains("ep1"))
        h.gateway.result = false
        h.controller.exportExcerptsToUri("content://test/out")
        queue.runAll()
        assertEquals("content://test/out", h.gateway.writtenUri)
        assertTrue(h.toasts.last().contains("导出失败"))

        h.gateway.result = true
        h.controller.exportExcerptsToUri("content://test/out2")
        queue.runAll()
        assertEquals("content://test/out2", h.gateway.writtenUri)
        assertTrue(h.toasts.last().contains("已导出 1 条摘录"))
    }

    @Test fun excerptJumpCallsBackAndGuards() {
        val h = Harness()
        h.withEpisode(makeEpisode(), lines)
        h.controller.excerptJump("ep1", 12.5)
        assertEquals(12_500L, h.jump?.second)
        h.controller.excerptJump("missing", 1.0)
        assertEquals("找不到这一集", h.toasts.last())
        h.withEpisode(makeEpisode().copy(audioUrl = "", videoUrl = null), lines)
        h.controller.excerptJump("ep1", 1.0)
        assertTrue(h.toasts.last().contains("没有可播放"))
    }

    @Test fun intensiveToggleCollapseAndStep() {
        val h = Harness()
        h.withEpisode(makeEpisode(), lines)
        h.controller.toggleIntensive("ep1")
        assertTrue(h.controller.state.intensiveCollapsed)
        assertTrue(h.prefs.intensiveCollapsed)
        h.controller.collapseIntensive()
        assertTrue(h.controller.state.intensiveCollapsed)
        h.controller.toggleIntensive("ep1")
        assertEquals(false, h.controller.state.intensiveCollapsed)

        h.controller.intensiveStep("ep1", 0)
        assertTrue(h.controller.state.intensiveBlind)
        assertTrue(h.controller.intensiveStepsFor("ep1")[0])
        assertTrue(h.prefs.intensiveProgressJson.isNotBlank())

        h.controller.intensiveStep("ep1", 1)
        assertFalse(h.controller.state.intensiveBlind)
        assertEquals(1, h.controller.state.intensiveScrollSignal)

        h.controller.intensiveStep("ep1", 2)
        assertEquals(3, h.repeat?.third)
        assertTrue(h.toasts.last().contains("连播 3 遍"))

        h.controller.intensiveStep("ep1", 3)
        assertFalse(h.controller.state.intensiveBlind)
    }

    @Test fun intensiveRequiresTranscriptAndResetClears() {
        val h = Harness()
        h.withEpisode(makeEpisode(), emptyList())
        h.controller.intensiveStep("ep1", 0)
        assertTrue(h.toasts.last().contains("载入文字稿"))
        h.withEpisode(makeEpisode(), lines)
        h.controller.intensiveStep("ep1", 0)
        h.controller.updateIntensiveNote("hello")
        h.controller.resetIntensive("ep1")
        assertEquals("", h.controller.state.intensiveNote)
        assertFalse(h.controller.intensiveStepsFor("ep1").any { it })
    }

    @Test fun saveIntensiveNoteAddsNote() {
        val h = Harness()
        h.withEpisode(makeEpisode(), lines)
        h.controller.updateIntensiveNote("  ")
        h.controller.saveIntensiveNote("ep1")
        assertTrue(h.toasts.last().contains("先写一句复述"))
        h.controller.updateIntensiveNote("我听懂了大意")
        h.controller.saveIntensiveNote("ep1")
        assertEquals(1, h.controller.state.notes.size)
        assertEquals("精听复述", h.controller.state.notes.single().title)
        assertEquals("", h.controller.state.intensiveNote)
        assertEquals(1, Intensive.decodeNotes(h.prefs.notesJson).size)
    }

    @Test fun lineNotesAndBookmarks() {
        val h = Harness()
        h.withEpisode(makeEpisode(), lines)
        h.controller.addLineNote(makeEpisode(), "Hello world.", "你好。")
        assertEquals(1, h.controller.state.notes.size)
        assertTrue(h.controller.state.notes.single().body.contains("你好"))
        assertEquals(1, Intensive.decodeNotes(h.prefs.notesJson).size)

        h.controller.addLineBookmark(makeEpisode(), "Hello world.", "你好。", 0.0)
        assertTrue(h.controller.isLineBookmarked("ep1", 0.0))
        assertEquals(1, Bookmarks.decode(h.prefs.bookmarksJson).size)
        h.controller.addLineBookmark(makeEpisode(), "Hello world.", "你好。", 0.0)
        assertEquals(1, h.controller.state.bookmarks.size)
        assertTrue(h.toasts.last().contains("已在书签里"))
        h.controller.removeLineBookmark("ep1", 0.0)
        assertFalse(h.controller.isLineBookmarked("ep1", 0.0))
    }

    @Test fun queueAddRemoveMoveClear() {
        val h = Harness()
        h.withEpisode(makeEpisode(), lines)
        h.controller.addToQueue(makeEpisode())
        h.controller.addToQueue(makeEpisode())
        assertEquals(listOf("ep1"), h.controller.state.queueIds)
        assertTrue(h.toasts.last().contains("已经在队列里"))
        val ep2 = makeEpisode().copy(id = "ep2", title = "第二集")
        h.controller.addToQueue(ep2)
        h.controller.moveQueue(0, 1)
        assertEquals(listOf("ep2", "ep1"), h.controller.state.queueIds)
        assertEquals(listOf("ep2", "ep1"), PlayQueue.decode(h.prefs.queueJson))
        h.controller.moveQueue(-1, 1)
        assertEquals(listOf("ep2", "ep1"), h.controller.state.queueIds)
        h.controller.removeFromQueue("ep1")
        assertFalse(h.controller.isInQueue("ep1"))
        h.controller.clearQueue()
        assertTrue(h.controller.state.queueIds.isEmpty())
    }

    @Test fun inboxReadUnreadRemove() {
        val h = Harness()
        h.withEpisode(makeEpisode(), lines)
        h.controller.markInboxRead("ep1")
        assertTrue("ep1" in h.controller.state.inboxReadIds)
        h.controller.markInboxRead("ep1")
        assertEquals(setOf("ep1"), h.controller.state.inboxReadIds)
        h.controller.markInboxUnread("ep1")
        assertTrue(h.controller.state.inboxReadIds.isEmpty())
        h.controller.removeFromInbox("ep1")
        assertEquals(setOf("ep1"), h.controller.state.inboxRemovedIds)
    }

    @Test fun vocabAddUpdateToggleRemove() {
        val h = Harness()
        h.withEpisode(makeEpisode(), lines)
        h.controller.addOrUpdateVocab("  ", "释义", "ep1", "ctx", 1.0)
        assertTrue(h.controller.state.vocab.isEmpty())
        h.controller.addOrUpdateVocab("Resilient", "有韧性的", "ep1", "ctx", 1.0)
        assertEquals(1, h.controller.state.vocab.size)
        assertEquals("resilient", VocabStore.keyOf(h.controller.findVocab("RESILIENT")!!.word))
        h.controller.addOrUpdateVocab("Resilient", "能恢复的", "ep1", "", -1.0)
        val updated = h.controller.state.vocab.single()
        assertEquals("能恢复的", updated.meaning)
        assertEquals("ctx", updated.context)
        assertEquals(1, VocabStore.decode(h.prefs.vocabJson).size)
        h.controller.toggleVocabKnown("resilient")
        assertTrue(h.controller.state.vocab.single().known)
        h.controller.toggleVocabKnown("resilient")
        assertFalse(h.controller.state.vocab.single().known)
        // 三态：已忽略（保留词条与释义，known=false）并落盘，老数据无 ignored 字段默认为 false
        h.controller.setVocabStatus("resilient", VocabStatus.Ignored)
        val ignored = h.controller.state.vocab.single()
        assertFalse(ignored.known)
        assertTrue(ignored.ignored)
        assertEquals(VocabStatus.Ignored, ignored.status)
        assertEquals(VocabStatus.Ignored, VocabStore.decode(h.prefs.vocabJson).single().status)
        h.controller.setVocabStatus("resilient", VocabStatus.Known)
        assertEquals(VocabStatus.Known, h.controller.state.vocab.single().status)
        h.controller.setVocabStatus("resilient", VocabStatus.Learning)
        assertEquals(VocabStatus.Learning, h.controller.state.vocab.single().status)
        assertFalse(VocabItemLegacy.decode().ignored)
        h.controller.removeVocab("RESILIENT")
        assertTrue(h.controller.state.vocab.isEmpty())
    }

    private object VocabItemLegacy {
        /** 老版本只写 known / at / context 等字段，解码时 ignored 默认 false。 */
        fun decode() = VocabStore.decode("""[{"word":"resilient","meaning":"有韧性的","episodeId":"ep1","context":"ctx","startSec":1.0,"known":true,"at":1}]""").single()
    }

    @Test fun restoreAndApplyImportedSyncPersist() {
        val h = Harness()
        h.withEpisode(makeEpisode(), lines)
        h.controller.captureExcerptHere("ep1")
        val imported = h.controller.state.excerpts
        h.controller.restore(
            excerpts = emptyList(),
            notes = emptyList(),
            bookmarks = emptyList(),
            queueIds = listOf("ep2"),
            inboxReadIds = setOf("ep2"),
            inboxRemovedIds = emptySet(),
            vocab = emptyList(),
            intensiveSteps = mapOf("ep2" to listOf(true, false, false, false)),
        )
        assertEquals(listOf("ep2"), h.controller.state.queueIds)
        assertTrue(h.controller.state.excerpts.isEmpty())

        h.controller.applyImportedSync(
            excerpts = imported,
            intensiveProgress = mapOf("ep1" to listOf(true, true, false, false)),
            intensiveCollapsed = true,
            notes = emptyList(),
        )
        assertEquals(1, h.controller.state.excerpts.size)
        assertTrue(h.controller.state.intensiveCollapsed)
        assertTrue(h.controller.state.intensiveSteps["ep1"]!![1])
        assertEquals(1, Excerpts.decode(h.prefs.excerptsJson).size)
        assertTrue(h.prefs.intensiveCollapsed)
        assertTrue(Intensive.decodeProgress(h.prefs.intensiveProgressJson)["ep1"]!![0])
    }
}
