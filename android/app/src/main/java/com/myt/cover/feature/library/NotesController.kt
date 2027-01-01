package com.myt.cover.feature.library

import com.myt.cover.model.Episode
import com.myt.cover.model.TranscriptLine
import com.myt.cover.reader.BookmarkItem
import com.myt.cover.reader.Bookmarks
import com.myt.cover.reader.Excerpt
import com.myt.cover.reader.Excerpts
import com.myt.cover.reader.InboxStore
import com.myt.cover.reader.Intensive
import com.myt.cover.reader.NoteItem
import com.myt.cover.reader.PlayQueue
import com.myt.cover.reader.VocabItem
import com.myt.cover.reader.VocabStatus
import com.myt.cover.reader.VocabStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 摘录本、精听四步、笔记/书签、播放队列、收件箱与生词本状态（全部本机 JSON 持久化）。 */
data class NotesState(
    val excerpts: List<Excerpt> = emptyList(),
    val notes: List<NoteItem> = emptyList(),
    val bookmarks: List<BookmarkItem> = emptyList(),
    val queueIds: List<String> = emptyList(),
    val inboxReadIds: Set<String> = emptySet(),
    val inboxRemovedIds: Set<String> = emptySet(),
    val vocab: List<VocabItem> = emptyList(),
    val intensiveSteps: Map<String, List<Boolean>> = emptyMap(),
    val intensiveCollapsed: Boolean = false,
    val intensiveBlind: Boolean = false,
    val intensiveNote: String = "",
    val intensiveScrollSignal: Int = 0,
)

interface NotesPrefs {
    var excerptsJson: String
    var notesJson: String
    var bookmarksJson: String
    var queueJson: String
    var inboxReadJson: String
    var inboxRemovedJson: String
    var vocabJson: String
    var intensiveProgressJson: String
    var intensiveCollapsed: Boolean
}

interface NotesGateway {
    fun writeTextUri(uri: String, text: String): Boolean
}

/**
 * 本机知识库控制器：摘录/精听/笔记/书签/队列/收件箱/生词本。
 * 播放跳转与逐句复读通过回调交回 VM，控制器不直接持有播放器。
 */
class NotesController(
    private val scope: CoroutineScope,
    private val gateway: NotesGateway,
    private val prefs: NotesPrefs,
    private val io: CoroutineDispatcher,
    private val episodeById: (String) -> Episode?,
    private val showNameOf: (String) -> String,
    private val transcriptLines: (String) -> List<TranscriptLine>,
    private val elapsedSec: (Episode) -> Double,
    private val onJump: (Episode, Long) -> Unit,
    private val onStartRepeatCurrent: (Episode, List<TranscriptLine>, Int) -> Unit,
    private val toast: (String) -> Unit,
    private val onChange: (NotesState) -> Unit,
    initial: NotesState = NotesState(intensiveCollapsed = prefs.intensiveCollapsed),
    private val now: () -> Long = System::currentTimeMillis,
    private val nanoTime: () -> Long = System::nanoTime,
) {
    var state: NotesState = initial
        private set

    private fun emit(next: NotesState) {
        state = next
        onChange(next)
    }

    /** 启动 IO 阶段解码各偏好 JSON 后一次性贴回状态。 */
    fun restore(
        excerpts: List<Excerpt>,
        notes: List<NoteItem>,
        bookmarks: List<BookmarkItem>,
        queueIds: List<String>,
        inboxReadIds: Set<String>,
        inboxRemovedIds: Set<String>,
        vocab: List<VocabItem>,
        intensiveSteps: Map<String, List<Boolean>>,
    ) {
        emit(
            state.copy(
                excerpts = excerpts,
                notes = notes,
                bookmarks = bookmarks,
                queueIds = queueIds,
                inboxReadIds = inboxReadIds,
                inboxRemovedIds = inboxRemovedIds,
                vocab = vocab,
                intensiveSteps = intensiveSteps,
            )
        )
    }

    /** 同步导入合并后按导入文件覆盖摘录/精听/笔记偏好。 */
    fun applyImportedSync(
        excerpts: List<Excerpt>,
        intensiveProgress: Map<String, List<Boolean>>,
        intensiveCollapsed: Boolean,
        notes: List<NoteItem>,
    ) {
        val cappedExcerpts = excerpts.take(Excerpts.EXCERPT_MAX)
        prefs.excerptsJson = Excerpts.encode(cappedExcerpts)
        prefs.intensiveProgressJson = Intensive.encodeProgress(intensiveProgress)
        prefs.intensiveCollapsed = intensiveCollapsed
        prefs.notesJson = Intensive.encodeNotes(notes)
        emit(
            state.copy(
                excerpts = cappedExcerpts,
                intensiveSteps = intensiveProgress,
                intensiveCollapsed = intensiveCollapsed,
                notes = notes,
            )
        )
    }

    // ---------- 摘录本 ----------
    fun captureExcerptHere(episodeId: String) {
        val ep = episodeById(episodeId)
        if (ep == null) {
            toast("先在播放器里打开一集。")
            return
        }
        val lines = transcriptLines(episodeId)
        if (lines.isEmpty()) {
            toast("这一集还没有文字稿，暂时只能记时间点（未保存）。")
            return
        }
        val t = elapsedSec(ep)
        val idx = Excerpts.cueIndexAt(lines, t)
        if (idx == null) {
            toast("还没播到有字幕的位置，再放几秒。")
            return
        }
        val window = Excerpts.window(lines, idx)
        if (window == null) {
            toast("还没播到有字幕的位置，再放几秒。")
            return
        }
        val wall = now()
        val item = Excerpt(
            id = Excerpts.newId(wall, wall xor (wall ushr 13) xor nanoTime()),
            episodeId = ep.id,
            title = ep.title,
            showName = showNameOf(ep.showId),
            start = window.start,
            end = Excerpts.cueEnd(lines, idx),
            text = window.text,
            at = wall,
            clip = "",
        )
        val next = Excerpts.append(state.excerpts, item)
        emit(state.copy(excerpts = next))
        prefs.excerptsJson = Excerpts.encode(next)
        toast("已收进摘录本 · 共 ${next.size} 条")
    }

    fun removeExcerpt(id: String) {
        val next = state.excerpts.filterNot { it.id == id }
        if (next.size == state.excerpts.size) return
        emit(state.copy(excerpts = next))
        prefs.excerptsJson = Excerpts.encode(next)
        toast("已删除摘录")
    }

    fun clearExcerpts() {
        val n = state.excerpts.size
        emit(state.copy(excerpts = emptyList()))
        prefs.excerptsJson = Excerpts.encode(emptyList())
        toast("已清空 $n 条摘录")
    }

    fun exportExcerptsJson(): String = Excerpts.exportJson(state.excerpts, now())

    fun exportExcerptsToUri(uri: String) {
        scope.launch {
            val payload = exportExcerptsJson()
            val ok = withContext(io) { runCatching { gateway.writeTextUri(uri, payload) }.getOrDefault(false) }
            toast(if (ok) "已导出 ${state.excerpts.size} 条摘录" else "导出失败：无法写入所选文件")
        }
    }

    fun excerptJump(episodeId: String, start: Double) {
        val ep = episodeById(episodeId)
        if (ep == null) {
            toast("找不到这一集")
            return
        }
        if (!ep.hasAudio) {
            toast("该集没有可播放的音频或视频地址")
            return
        }
        val ms = (start.coerceAtLeast(0.0) * 1000.0).toLong()
        onJump(ep, ms)
    }

    // ---------- 精听四步 / 逐句复读 ----------
    fun intensiveStepsFor(episodeId: String): List<Boolean> = Intensive.normalizeSteps(state.intensiveSteps[episodeId])

    fun toggleIntensive(episodeId: String) {
        if (transcriptLines(episodeId).isEmpty()) {
            toast("先播放一集，载入文字稿后再用精听四步。")
            return
        }
        val next = !state.intensiveCollapsed
        emit(state.copy(intensiveCollapsed = next))
        prefs.intensiveCollapsed = next
    }

    fun collapseIntensive() {
        emit(state.copy(intensiveCollapsed = true))
        prefs.intensiveCollapsed = true
    }

    private fun saveIntensiveSteps(episodeId: String, steps: List<Boolean>) {
        val next = if (steps.any { it }) state.intensiveSteps + (episodeId to steps) else state.intensiveSteps - episodeId
        emit(state.copy(intensiveSteps = next))
        prefs.intensiveProgressJson = Intensive.encodeProgress(next)
    }

    fun intensiveStep(episodeId: String, index: Int) {
        if (index !in 0..3) return
        val ep = episodeById(episodeId) ?: return
        val lines = transcriptLines(episodeId)
        if (lines.isEmpty()) {
            toast("先播放一集，载入文字稿后再用精听四步。")
            return
        }
        val steps = Intensive.markStep(intensiveStepsFor(episodeId), index)
        saveIntensiveSteps(episodeId, steps)
        when (index) {
            0 -> emit(state.copy(intensiveBlind = true))
            1 -> emit(state.copy(intensiveBlind = false, intensiveScrollSignal = state.intensiveScrollSignal + 1))
            2 -> {
                onStartRepeatCurrent(ep, lines, 3)
                toast("连播 3 遍当前句，跟着读。")
            }
            3 -> emit(state.copy(intensiveBlind = false))
        }
    }

    fun resetIntensive(episodeId: String) {
        saveIntensiveSteps(episodeId, Intensive.defaultSteps())
        emit(state.copy(intensiveBlind = false, intensiveNote = ""))
        toast("这集的精听进度已清空。")
    }

    fun updateIntensiveNote(text: String) {
        emit(state.copy(intensiveNote = text))
    }

    fun saveIntensiveNote(episodeId: String) {
        val body = state.intensiveNote.trim()
        if (body.isEmpty()) {
            toast("先写一句复述再保存。")
            return
        }
        val ep = episodeById(episodeId) ?: return
        val item = NoteItem(episodeId = ep.id, title = "精听复述", body = body, at = now())
        val next = state.notes + item
        emit(state.copy(notes = next, intensiveNote = ""))
        prefs.notesJson = Intensive.encodeNotes(next)
        toast("复述已存进本集笔记。")
    }

    // ---------- 句子长按卡：记一条笔记 / 书签 ----------
    fun addLineNote(episode: Episode, en: String, zh: String) {
        val body = buildString {
            append(en.trim())
            if (zh.isNotBlank()) {
                append("\n")
                append(zh.trim())
            }
        }
        if (body.isBlank()) return
        val item = NoteItem(
            episodeId = episode.id,
            title = episode.title,
            body = body,
            at = now(),
        )
        val next = state.notes + item
        emit(state.copy(notes = next))
        prefs.notesJson = Intensive.encodeNotes(next)
        toast("笔记已保存 · 本集共 ${next.count { it.episodeId == episode.id }} 条")
    }

    fun isLineBookmarked(episodeId: String, startSec: Double): Boolean =
        state.bookmarks.any { Bookmarks.keyOf(it.episodeId, it.startSec) == Bookmarks.keyOf(episodeId, startSec) }

    fun addLineBookmark(episode: Episode, en: String, zh: String, startSec: Double) {
        val key = Bookmarks.keyOf(episode.id, startSec)
        if (state.bookmarks.any { Bookmarks.keyOf(it.episodeId, it.startSec) == key }) {
            toast("这一句已在书签里")
            return
        }
        val wall = now()
        val item = BookmarkItem(
            id = "${episode.id}:$wall",
            episodeId = episode.id,
            episodeTitle = episode.title,
            showName = showNameOf(episode.showId),
            en = en.trim(),
            zh = zh.trim(),
            startSec = startSec,
            at = wall,
        )
        val next = (state.bookmarks + item).takeLast(Bookmarks.MAX)
        emit(state.copy(bookmarks = next))
        prefs.bookmarksJson = Bookmarks.encode(next)
        toast("已加为书签 · 共 ${next.size} 条")
    }

    fun removeLineBookmark(episodeId: String, startSec: Double) {
        val key = Bookmarks.keyOf(episodeId, startSec)
        val next = state.bookmarks.filterNot { Bookmarks.keyOf(it.episodeId, it.startSec) == key }
        if (next.size == state.bookmarks.size) return
        emit(state.copy(bookmarks = next))
        prefs.bookmarksJson = Bookmarks.encode(next)
        toast("已移除书签")
    }

    fun removeBookmarkById(id: String) {
        val next = state.bookmarks.filterNot { it.id == id }
        if (next.size == state.bookmarks.size) return
        emit(state.copy(bookmarks = next))
        prefs.bookmarksJson = Bookmarks.encode(next)
        toast("已删除书签")
    }

    fun renameBookmark(id: String, title: String) {
        val clean = title.trim().take(80)
        val next = state.bookmarks.map { if (it.id == id) it.copy(title = clean) else it }
        if (next == state.bookmarks) return
        emit(state.copy(bookmarks = next))
        prefs.bookmarksJson = Bookmarks.encode(next)
        toast(if (clean.isEmpty()) "已恢复书签原句标题" else "书签已改名")
    }

    // ---------- 笔记（单条删除 / 修改） ----------
    fun removeNote(episodeId: String, at: Long) {
        val idx = state.notes.indexOfFirst { it.episodeId == episodeId && it.at == at }
        if (idx < 0) return
        val next = state.notes.toMutableList().also { it.removeAt(idx) }
        emit(state.copy(notes = next))
        prefs.notesJson = Intensive.encodeNotes(next)
        toast("已删除笔记")
    }

    fun updateNote(episodeId: String, at: Long, body: String) {
        val clean = body.trim()
        if (clean.isEmpty()) {
            toast("笔记正文不能为空")
            return
        }
        val idx = state.notes.indexOfFirst { it.episodeId == episodeId && it.at == at }
        if (idx < 0) return
        val next = state.notes.toMutableList().also { it[idx] = it[idx].copy(body = clean) }
        if (next == state.notes) return
        emit(state.copy(notes = next))
        prefs.notesJson = Intensive.encodeNotes(next)
        toast("笔记已更新")
    }

    // ---------- 播放队列 ----------
    fun isInQueue(episodeId: String): Boolean = episodeId in state.queueIds

    fun addToQueue(episode: Episode, playNext: Boolean = false) {
        queueUndoSnapshot = emptyList()
        if (episode.id in state.queueIds) {
            if (!playNext || state.queueIds.firstOrNull() == episode.id) {
                toast("已经在队列里")
                return
            }
            val moved = listOf(episode.id) + state.queueIds.filterNot { it == episode.id }
            emit(state.copy(queueIds = moved))
            prefs.queueJson = PlayQueue.encode(moved)
            toast("已移到队列最前 · 接下来 ${moved.size} 集")
            return
        }
        val raw = if (playNext) listOf(episode.id) + state.queueIds else state.queueIds + episode.id
        val next = raw.take(PlayQueue.MAX)
        emit(state.copy(queueIds = next))
        prefs.queueJson = PlayQueue.encode(next)
        toast(if (playNext) "已加入稍后播放 · 接下来 ${next.size} 集" else "已加入队列 · 接下来 ${next.size} 集")
    }

    fun addToQueueNext(episode: Episode) = addToQueue(episode, playNext = true)

    fun removeFromQueue(episodeId: String, silent: Boolean = false) {
        val next = state.queueIds.filterNot { it == episodeId }
        if (next.size == state.queueIds.size) return
        queueUndoSnapshot = emptyList()
        emit(state.copy(queueIds = next))
        prefs.queueJson = PlayQueue.encode(next)
        if (!silent) toast("已移出队列")
    }

    fun moveQueue(from: Int, to: Int) {
        if (from !in state.queueIds.indices || to !in state.queueIds.indices || from == to) return
        queueUndoSnapshot = emptyList()
        val next = state.queueIds.toMutableList()
        val item = next.removeAt(from)
        next.add(to, item)
        emit(state.copy(queueIds = next))
        prefs.queueJson = PlayQueue.encode(next)
    }

    /** 最近一次清空队列前的快照；非空即界面可提供一步撤销（下一次队列变更会清掉）。 */
    var queueUndoSnapshot: List<String> = emptyList()
        private set

    fun clearQueue() {
        if (state.queueIds.isEmpty()) return
        queueUndoSnapshot = state.queueIds
        emit(state.copy(queueIds = emptyList()))
        prefs.queueJson = PlayQueue.encode(emptyList())
        toast("队列已清空")
    }

    fun undoClearQueue() {
        val snapshot = queueUndoSnapshot
        if (snapshot.isEmpty()) return
        queueUndoSnapshot = emptyList()
        emit(state.copy(queueIds = snapshot))
        prefs.queueJson = PlayQueue.encode(snapshot)
        toast("已恢复队列 · ${snapshot.size} 集")
    }

    fun consumeQueueUndo() {
        if (queueUndoSnapshot.isEmpty()) return
        queueUndoSnapshot = emptyList()
        onChange(state)
    }

    // ---------- 收件箱 ----------
    fun markInboxRead(episodeId: String) {
        if (episodeId in state.inboxReadIds) return
        val next = state.inboxReadIds + episodeId
        emit(state.copy(inboxReadIds = next))
        prefs.inboxReadJson = InboxStore.encode(next)
    }

    fun markInboxUnread(episodeId: String) {
        if (episodeId !in state.inboxReadIds) return
        val next = state.inboxReadIds - episodeId
        emit(state.copy(inboxReadIds = next))
        prefs.inboxReadJson = InboxStore.encode(next)
    }

    var inboxUndoSnapshot: Pair<String, Boolean>? = null
        private set

    fun removeFromInbox(episodeId: String) {
        val wasRead = episodeId in state.inboxReadIds
        inboxUndoSnapshot = episodeId to wasRead
        val next = state.inboxRemovedIds + episodeId
        emit(state.copy(inboxRemovedIds = next))
        prefs.inboxRemovedJson = InboxStore.encode(next)
        toast("已从收件箱移除")
    }

    fun undoRemoveFromInbox() {
        val snap = inboxUndoSnapshot ?: return
        inboxUndoSnapshot = null
        val nextRemoved = state.inboxRemovedIds - snap.first
        val nextRead = if (!snap.second) state.inboxReadIds - snap.first else state.inboxReadIds
        emit(state.copy(inboxRemovedIds = nextRemoved, inboxReadIds = nextRead))
        prefs.inboxRemovedJson = InboxStore.encode(nextRemoved)
        prefs.inboxReadJson = InboxStore.encode(nextRead)
        toast("已恢复到收件箱")
    }

    fun consumeInboxUndo() {
        if (inboxUndoSnapshot == null) return
        inboxUndoSnapshot = null
        onChange(state)
    }

    /** 批量标记收件箱已读 / 未读；undoable 返回 true 时由 UI 给撤销提示。 */
    fun markInboxReadBatch(episodeIds: Collection<String>, read: Boolean) {
        if (episodeIds.isEmpty()) return
        val next = if (read) state.inboxReadIds + episodeIds else state.inboxReadIds - episodeIds.toSet()
        if (next == state.inboxReadIds) return
        emit(state.copy(inboxReadIds = next))
        prefs.inboxReadJson = InboxStore.encode(next)
        toast(if (read) "已标记 ${episodeIds.size} 集为已读" else "已标记 ${episodeIds.size} 集为未读")
    }

    // ---------- 生词本 ----------
    fun findVocab(word: String): VocabItem? =
        state.vocab.firstOrNull { VocabStore.keyOf(it.word) == VocabStore.keyOf(word) }

    fun addOrUpdateVocab(
        word: String,
        meaning: String,
        episodeId: String,
        context: String,
        startSec: Double,
    ) {
        val clean = word.trim()
        if (clean.isEmpty()) return
        val key = VocabStore.keyOf(clean)
        val wall = now()
        val trimmedMeaning = meaning.trim()
        val existing = state.vocab.firstOrNull { VocabStore.keyOf(it.word) == key }
        val next = if (existing != null) {
            state.vocab.map {
                if (VocabStore.keyOf(it.word) == key) {
                    it.copy(
                        word = clean,
                        meaning = trimmedMeaning.ifBlank { it.meaning },
                        episodeId = episodeId.ifBlank { it.episodeId },
                        context = context.ifBlank { it.context },
                        startSec = if (startSec >= 0.0) startSec else it.startSec,
                    )
                } else it
            }
        } else {
            val item = VocabItem(
                word = clean,
                meaning = trimmedMeaning,
                episodeId = episodeId,
                context = context,
                startSec = startSec,
                known = false,
                at = wall,
            )
            listOf(item) + state.vocab
        }
        val capped = next.take(VocabStore.MAX)
        emit(state.copy(vocab = capped))
        prefs.vocabJson = VocabStore.encode(capped)
        toast(if (existing != null) "已更新「$clean」释义" else "已加入生词本 · 共 ${capped.size} 个")
    }

    /** 生词本缺释义时由词典兜底回填；只填空位，不覆盖用户自己写的释义。 */
    fun fillVocabMeaning(word: String, meaning: String) {
        val clean = meaning.trim()
        if (clean.isEmpty()) return
        val key = VocabStore.keyOf(word)
        var changed = false
        val next = state.vocab.map {
            if (VocabStore.keyOf(it.word) == key && it.meaning.isBlank()) {
                changed = true
                it.copy(meaning = clean)
            } else it
        }
        if (!changed) return
        emit(state.copy(vocab = next))
        prefs.vocabJson = VocabStore.encode(next)
    }

    fun toggleVocabKnown(word: String) {
        val key = VocabStore.keyOf(word)
        var changed: VocabItem? = null
        val next = state.vocab.map {
            if (VocabStore.keyOf(it.word) == key) {
                it.copy(known = !it.known, ignored = false).also { updated -> changed = updated }
            } else it
        }
        if (changed == null) return
        emit(state.copy(vocab = next))
        prefs.vocabJson = VocabStore.encode(next)
        toast(if (changed!!.known) "已标记为已掌握" else "改回学习中")
    }

    /** 生词三态切换（对齐 Windows 查词面板的 学习中 / 已掌握 / 已忽略）。 */
    fun setVocabStatus(word: String, status: VocabStatus) {
        val key = VocabStore.keyOf(word)
        var changed: VocabItem? = null
        val next = state.vocab.map {
            if (VocabStore.keyOf(it.word) == key) {
                it.copy(known = status == VocabStatus.Known, ignored = status == VocabStatus.Ignored)
                    .also { updated -> changed = updated }
            } else it
        }
        if (changed == null) return
        emit(state.copy(vocab = next))
        prefs.vocabJson = VocabStore.encode(next)
        toast(
            when (status) {
                VocabStatus.Learning -> "改回学习中"
                VocabStatus.Known -> "已标记为已掌握"
                VocabStatus.Ignored -> "已忽略该词"
            }
        )
    }

    fun removeVocab(word: String) {
        val key = VocabStore.keyOf(word)
        val next = state.vocab.filterNot { VocabStore.keyOf(it.word) == key }
        if (next.size == state.vocab.size) return
        emit(state.copy(vocab = next))
        prefs.vocabJson = VocabStore.encode(next)
        toast("已从生词本移除")
    }
}