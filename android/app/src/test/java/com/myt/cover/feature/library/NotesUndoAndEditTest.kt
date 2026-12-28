package com.myt.cover.feature.library

import com.myt.cover.model.Episode
import com.myt.cover.reader.Bookmarks
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext

class NotesUndoAndEditTest {
    private val ep = Episode(
        id = "ep1", showId = "show1", title = "第一集", dateLabel = "12-21",
        durationSec = 600, audioUrl = "https://example.com/ep1.mp3",
    )

    private class FakeGateway : NotesGateway {
        override fun writeTextUri(uri: String, text: String): Boolean = true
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

    private val prefs = FakePrefs()
    private val controller = NotesController(
        scope = CoroutineScope(SupervisorJob() + InlineDispatcher()),
        gateway = FakeGateway(),
        prefs = prefs,
        io = InlineDispatcher(),
        episodeById = { id -> if (id == "ep1") ep else null },
        showNameOf = { "节目" },
        transcriptLines = { emptyList() },
        elapsedSec = { 12.0 },
        onJump = { _, _ -> },
        onStartRepeatCurrent = { _, _, _ -> },
        toast = {},
        onChange = {},
        now = { 1000L },
    )

    private fun restore(queue: List<String> = emptyList(), read: Set<String> = emptySet(), removed: Set<String> = emptySet()) {
        controller.restore(
            excerpts = emptyList(), notes = emptyList(), bookmarks = emptyList(),
            queueIds = queue, inboxReadIds = read, inboxRemovedIds = removed,
            vocab = emptyList(), intensiveSteps = emptyMap(),
        )
    }

    @Test fun clearQueueCanBeUndoneOnceAndChangesInvalidateSnapshot() {
        restore(queue = listOf("ep1", "ep2"))
        controller.clearQueue()
        assertEquals(emptyList<String>(), controller.state.queueIds)
        assertEquals(listOf("ep1", "ep2"), controller.queueUndoSnapshot)
        controller.undoClearQueue()
        assertEquals(listOf("ep1", "ep2"), controller.state.queueIds)
        assertTrue(controller.queueUndoSnapshot.isEmpty())
        // 再次清空后若有其它队列变更，撤销快照失效
        controller.clearQueue()
        controller.addToQueue(ep)
        assertTrue(controller.queueUndoSnapshot.isEmpty())
        controller.undoClearQueue()
        assertEquals(listOf("ep1"), controller.state.queueIds)
        // 超时消费
        controller.clearQueue()
        controller.consumeQueueUndo()
        assertTrue(controller.queueUndoSnapshot.isEmpty())
    }

    @Test fun removingInboxItemRestoresReadStateOnUndo() {
        restore(read = setOf("ep1"))
        controller.removeFromInbox("ep1")
        assertTrue("ep1" in controller.state.inboxRemovedIds)
        assertTrue("ep1" in controller.state.inboxReadIds)
        controller.undoRemoveFromInbox()
        assertFalse("ep1" in controller.state.inboxRemovedIds)
        assertTrue("ep1" in controller.state.inboxReadIds)
        assertNull(controller.inboxUndoSnapshot)
    }

    @Test fun batchInboxReadMarksAndUnmarksMultiple() {
        restore()
        controller.markInboxReadBatch(listOf("ep1", "ep2"), true)
        assertEquals(setOf("ep1", "ep2"), controller.state.inboxReadIds)
        controller.markInboxReadBatch(listOf("ep1"), false)
        assertEquals(setOf("ep2"), controller.state.inboxReadIds)
    }

    @Test fun bookmarkRenameAndNoteEditDeletePersist() {
        restore()
        controller.addLineBookmark(ep, "Hello world.", "你好世界。", 1.0)
        val bm = controller.state.bookmarks.first()
        controller.renameBookmark(bm.id, "重点句")
        assertEquals("重点句", controller.state.bookmarks.first().title)
        assertTrue(Bookmarks.decode(prefs.bookmarksJson).first().title == "重点句")

        controller.addLineNote(ep, "Hello world.", "你好世界。")
        val note = controller.state.notes.first()
        controller.updateNote("ep1", note.at, "更新后的笔记")
        assertEquals("更新后的笔记", controller.state.notes.first().body)
        controller.removeNote("ep1", note.at)
        assertTrue(controller.state.notes.isEmpty())
        // 空正文拒绝更新
        controller.addLineNote(ep, "Keep me", "")
        val kept = controller.state.notes.first()
        controller.updateNote("ep1", kept.at, "   ")
        assertEquals("Keep me", controller.state.notes.first().body)
    }
}
