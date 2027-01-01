// Android-first Notes: bookmarks, excerpts (note edit) and episode notes with search.

import { View, effect, signal } from "nsh";
import { Input } from "nsh/base";
import { openScreen, resolvedTheme, showToast } from "../../store";
import { commitExcerpts, excerptStore } from "../../ai/state";
import { excerptMarkdown } from "../../study/excerpts";
import { Chip, Txt } from "../../ui";
import { ActionPill, AndroidPage, EmptyState, SearchField } from "./ui";
import {
  bookmarks,
  copyToClipboard,
  episodeNotes,
  findEpisodeRef,
  formatDateTime,
  formatDuration,
  openEpisode,
  openTranscriptExcerpt,
  removeBookmark,
  removeEpisodeNote,
  updateEpisodeNote,
  type BookmarkRecord,
  type EpisodeNote,
} from "./state";
import {
  bookmarks as trBookmarks,
  bootstrapAndroidTranscript,
  localNotes,
  removeLocalNote,
  removeTranscriptBookmark,
  updateLocalNoteBody,
  type LocalBookmark,
  type LocalNote,
} from "../transcript/transcriptState";

const notesTab = signal<"bookmarks" | "excerpts" | "notes">("bookmarks");
const notesQuery = signal("");
const excerptDrafts = signal<Record<string, string>>({});
const confirmClearExcerpts = signal(false);
const noteDrafts = signal<Record<string, string>>({});

function match(q: string, ...parts: Array<string | undefined>): boolean {
  if (!q) return true;
  return parts.filter(Boolean).join(" ").toLowerCase().includes(q);
}

function jumpBookmark(b: BookmarkRecord): void {
  if (b.subId && b.guid) {
    const ref = findEpisodeRef(b.subId, b.guid);
    if (ref) {
      openEpisode(ref.sub.id, ref.item.guid);
      return;
    }
  }
  if (!openTranscriptExcerpt(b.episodeId, b.startSec)) showToast("来源内容已不在当前转写");
}

function jumpTranscriptSource(episodeId: string, startSec: number): void {
  if (!openTranscriptExcerpt(episodeId, startSec)) showToast("来源转写已不在当前内容");
}

function TranscriptBookmarkRow(props: { b: LocalBookmark }) {
  return () => {
    const b = props.b;
    const id = encodeURIComponent(b.id);
    return (
      <View testID={`note-transcript-bookmark-${id}`} style={{ flexDirection: "row", alignItems: "center", gap: 10, paddingVertical: 10 }}>
        <View role="button" accessibilityLabel="回到转写书签位置" onPress={() => jumpTranscriptSource(b.episodeId, b.startSec)} style={{ flex: 1, gap: 4 }}>
          <Txt size={12} tone="accent" font="mono">
            {formatDuration(b.startSec) || "0:00"}
          </Txt>
          <Txt size={14} leading={21} numberOfLines={3}>
            {b.quote || b.zh || "（无文字）"}
          </Txt>
          {b.zh && b.quote ? (
            <Txt size={12.5} tone="muted" leading={19} numberOfLines={2}>
              {b.zh}
            </Txt>
          ) : null}
          <Txt size={11.5} tone="dim" numberOfLines={1}>
            {[b.source, "转写书签"].filter(Boolean).join(" · ")}
          </Txt>
        </View>
        <ActionPill label="移除" small testID={`note-transcript-bookmark-remove-${id}`} onPress={() => removeTranscriptBookmark(b.id)} />
      </View>
    );
  };
}

function BookmarkList() {
  return () => {
    const q = notesQuery().trim().toLowerCase();
    const list = bookmarks().filter((b) => match(q, b.text, b.zh, b.episodeTitle, b.show));
    const trList = trBookmarks().filter((b) => match(q, b.quote, b.zh, b.source));
    const total = bookmarks().length + trBookmarks().length;
    if (list.length === 0 && trList.length === 0) {
      return total === 0 ? (
        <EmptyState testID="notes-bookmarks-empty" title="还没有书签" />
      ) : (
        <EmptyState testID="notes-bookmarks-no-match" title="没有匹配的书签" />
      );
    }
    return (
      <View style={{ gap: 4 }}>
        {list.map((b) => (
          <View testID={`note-bookmark-${b.id}`} style={{ flexDirection: "row", alignItems: "center", gap: 10, paddingVertical: 10 }}>
            <View role="button" accessibilityLabel="回到书签位置" onPress={() => jumpBookmark(b)} style={{ flex: 1, gap: 4 }}>
              <Txt size={12} tone="accent" font="mono">
                {formatDuration(b.startSec) || "0:00"}
              </Txt>
              <Txt size={14} leading={21} numberOfLines={3}>
                {b.text}
              </Txt>
              {b.zh ? (
                <Txt size={12.5} tone="muted" leading={19} numberOfLines={2}>
                  {b.zh}
                </Txt>
              ) : null}
              <Txt size={11.5} tone="dim" numberOfLines={1}>
                {[b.show, b.episodeTitle].filter(Boolean).join(" · ") || "未知单集"}
              </Txt>
            </View>
            <ActionPill label="移除" small testID={`note-bookmark-remove-${b.id}`} onPress={() => removeBookmark(b.id)} />
          </View>
        ))}
        {trList.map((b) => (
          <TranscriptBookmarkRow b={b} />
        ))}
      </View>
    );
  };
}

function ExcerptList() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const q = notesQuery().trim().toLowerCase();
    const store = excerptStore();
    const list = store.items.filter((ex) => match(q, ex.text, ex.note, ex.episodeTitle, ex.show));
    const confirming = confirmClearExcerpts();
    const drafts = excerptDrafts();
    if (store.items.length === 0) {
      return <EmptyState testID="notes-excerpts-empty" title="还没有摘录" />;
    }
    if (list.length === 0) return <EmptyState testID="notes-excerpts-no-match" title="没有匹配的摘录" />;
    return (
      <View style={{ gap: 4 }}>
        <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8, alignItems: "center", paddingBottom: 4 }}>
          <ActionPill
            label="复制 Markdown"
            small
            testID="notes-excerpts-copy"
            onPress={() => void copyToClipboard("摘录 Markdown", excerptMarkdown(list))}
          />
          {confirming ? (
            <>
              <ActionPill label="取消" small testID="notes-excerpts-clear-cancel" onPress={() => confirmClearExcerpts.set(false)} />
              <ActionPill
                label="确认清空全部"
                small
                primary
                testID="notes-excerpts-clear-confirm"
                onPress={() => {
                  const next = excerptStore();
                  for (const item of [...next.items]) next.remove(item.id);
                  commitExcerpts(next);
                  excerptDrafts.set({});
                  confirmClearExcerpts.set(false);
                  showToast("已清空摘录");
                }}
              />
            </>
          ) : (
            <ActionPill label="清空全部" small testID="notes-excerpts-clear" onPress={() => confirmClearExcerpts.set(true)} />
          )}
        </View>
        {list.map((ex) => {
          const val = drafts[ex.id] ?? ex.note;
          return (
            <View testID={`note-excerpt-${ex.id}`} style={{ gap: 8, paddingVertical: 10 }}>
              <View
                role="button"
                accessibilityLabel="打开摘录来源"
                onPress={() => {
                  if (!openTranscriptExcerpt(ex.episodeId, ex.start)) showToast("来源转写已不在当前内容");
                }}
                style={{ gap: 4 }}
              >
                <Txt size={12} tone="accent" font="mono">
                  {`${formatDuration(ex.start) || "0:00"} – ${formatDuration(ex.end) || "0:00"}`}
                </Txt>
                <Txt size={14} leading={21} numberOfLines={4}>
                  {ex.text}
                </Txt>
                <Txt size={11.5} tone="dim" numberOfLines={1}>
                  {[ex.show, ex.episodeTitle].filter(Boolean).join(" · ") || "未知单集"}
                </Txt>
              </View>
              <Input
                testID={`note-excerpt-input-${ex.id}`}
                value={val}
                placeholder="添加笔记"
                onChange={(e: { value: string }) => {
                  const text = e.value;
                  excerptDrafts.set({ ...drafts, [ex.id]: text });
                  const next = excerptStore();
                  next.setNote(ex.id, text);
                  commitExcerpts(next);
                }}
                style={{ minHeight: 38, paddingHorizontal: 12, paddingVertical: 8, borderRadius: 14, backgroundColor: p.panel2, color: p.ink, placeholderColor: p.dim, caretColor: p.accent, fontSize: 13.5, fontFamily: r.typography.ui }}
              />
              <View style={{ flexDirection: "row", gap: 8 }}>
                <ActionPill
                  label="删除"
                  small
                  testID={`note-excerpt-remove-${ex.id}`}
                  onPress={() => {
                    const next = excerptStore();
                    next.remove(ex.id);
                    commitExcerpts(next);
                    const d = { ...drafts };
                    delete d[ex.id];
                    excerptDrafts.set(d);
                  }}
                />
              </View>
            </View>
          );
        })}
      </View>
    );
  };
}

function LocalNoteRow(props: { n: LocalNote }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const drafts = noteDrafts();
    const n = props.n;
    const id = encodeURIComponent(n.id);
    const val = drafts[n.id] ?? n.body;
    return (
      <View testID={`note-local-${id}`} style={{ gap: 8, paddingVertical: 10 }}>
        <View
          role="button"
          accessibilityLabel={`打开转写笔记 ${n.episodeTitle || n.show || "未命名单集"}`}
          onPress={() => jumpTranscriptSource(n.episodeId, n.startSec)}
          style={{ gap: 2 }}
        >
          <Txt size={13} weight={600} tone="soft" numberOfLines={1}>
            {n.episodeTitle || n.show || "未命名单集"}
          </Txt>
          <Txt size={11.5} tone="dim" numberOfLines={1}>
            {`${n.kind === "intensive" ? "精听复述" : "句子笔记"} · ${n.source || n.show || "转写"}${n.at ? ` · ${formatDateTime(n.at)}` : ""}`}
          </Txt>
        </View>
        {n.quote ? (
          <Txt size={13} leading={19} tone="muted" numberOfLines={2}>
            {n.quote}
          </Txt>
        ) : null}
        <Input
          testID={`note-local-input-${id}`}
          value={val}
          placeholder="笔记内容"
          onChange={(e: { value: string }) => {
            const text = e.value;
            noteDrafts.set({ ...noteDrafts(), [n.id]: text });
            updateLocalNoteBody(n.id, text);
          }}
          style={{ minHeight: 48, paddingHorizontal: 12, paddingVertical: 8, borderRadius: 14, backgroundColor: p.panel2, color: p.ink, placeholderColor: p.dim, caretColor: p.accent, fontSize: 13.5, fontFamily: r.typography.ui }}
        />
        <View style={{ flexDirection: "row", gap: 8 }}>
          <ActionPill
            label="删除"
            small
            testID={`note-local-remove-${id}`}
            onPress={() => {
              removeLocalNote(n.id);
              const d = { ...noteDrafts() };
              delete d[n.id];
              noteDrafts.set(d);
            }}
          />
        </View>
      </View>
    );
  };
}

function NoteList() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const q = notesQuery().trim().toLowerCase();
    const drafts = noteDrafts();
    const epNotes = episodeNotes().filter((n) => match(q, n.body, n.episodeTitle, n.show));
    const exNotes = excerptStore()
      .items.filter((ex) => Boolean((ex.note || "").trim()) && match(q, ex.note, ex.text, ex.episodeTitle, ex.show));
    const localList = localNotes()
      .filter((n) => match(q, n.body, n.quote, n.episodeTitle, n.show, n.source))
      .sort((a, b) => (b.at || 0) - (a.at || 0));
    const hasAny =
      episodeNotes().length > 0 || localNotes().length > 0 || excerptStore().items.some((ex) => Boolean((ex.note || "").trim()));
    if (epNotes.length === 0 && exNotes.length === 0 && localList.length === 0) {
      return !hasAny ? (
        <EmptyState testID="notes-notes-empty" title="还没有笔记" />
      ) : (
        <EmptyState testID="notes-notes-no-match" title="没有匹配的笔记" />
      );
    }
    const removeExcerptNote = (id: string) => {
      const next = excerptStore();
      next.setNote(id, "");
      commitExcerpts(next);
      excerptDrafts.set({ ...excerptDrafts(), [id]: "" });
    };
    return (
      <View style={{ gap: 4 }}>
        {epNotes.map((n: EpisodeNote) => {
          const val = drafts[n.id] ?? n.body;
          const ref = findEpisodeRef(n.subId, n.guid);
          return (
            <View testID={`note-episode-${n.id}`} style={{ gap: 8, paddingVertical: 10 }}>
              <View
                role="button"
                accessibilityLabel={`打开笔记来源 ${n.episodeTitle}`}
                onPress={() => {
                  if (ref) openEpisode(ref.sub.id, ref.item.guid);
                  else showToast("该单集已不在当前订阅");
                }}
                style={{ gap: 2 }}
              >
                <Txt size={13} weight={600} tone="soft" numberOfLines={1}>
                  {n.episodeTitle}
                </Txt>
                <Txt size={11.5} tone="dim" numberOfLines={1}>
                  {`${n.show} · ${formatDateTime(n.createdAt)}`}
                </Txt>
              </View>
              <Input
                testID={`note-episode-input-${n.id}`}
                value={val}
                placeholder="笔记内容"
                onChange={(e: { value: string }) => {
                  const text = e.value;
                  noteDrafts.set({ ...drafts, [n.id]: text });
                  updateEpisodeNote(n.id, text);
                }}
                style={{ minHeight: 48, paddingHorizontal: 12, paddingVertical: 8, borderRadius: 14, backgroundColor: p.panel2, color: p.ink, placeholderColor: p.dim, caretColor: p.accent, fontSize: 13.5, fontFamily: r.typography.ui }}
              />
              <View style={{ flexDirection: "row", gap: 8 }}>
                <ActionPill
                  label="删除"
                  small
                  testID={`note-episode-remove-${n.id}`}
                  onPress={() => {
                    removeEpisodeNote(n.id);
                    const d = { ...drafts };
                    delete d[n.id];
                    noteDrafts.set(d);
                  }}
                />
              </View>
            </View>
          );
        })}
        {exNotes.map((ex) => (
          <View testID={`note-excerpt-note-${ex.id}`} style={{ gap: 6, paddingVertical: 10 }}>
            <View
              role="button"
              accessibilityLabel="打开摘录来源"
              onPress={() => {
                if (!openTranscriptExcerpt(ex.episodeId, ex.start)) showToast("来源转写已不在当前内容");
              }}
              style={{ gap: 4 }}
            >
              <Txt size={12} tone="accent" font="mono">
                {`${formatDuration(ex.start) || "0:00"} · ${[ex.show, ex.episodeTitle].filter(Boolean).join(" · ") || "未知单集"}`}
              </Txt>
              <Txt size={13.5} leading={20} numberOfLines={2} tone="muted">
                {ex.text}
              </Txt>
              <Txt size={14} leading={21}>
                {ex.note}
              </Txt>
            </View>
            <View style={{ flexDirection: "row", gap: 8 }}>
              <ActionPill label="删除笔记" small testID={`note-excerpt-note-remove-${ex.id}`} onPress={() => removeExcerptNote(ex.id)} />
            </View>
          </View>
        ))}
        {localList.map((n) => (
          <LocalNoteRow n={n} />
        ))}
      </View>
    );
  };
}

export function AndroidNotesPage() {
  void bootstrapAndroidTranscript();
  effect(() => {
    queueMicrotask(() => {
      notesTab.set("bookmarks");
      notesQuery.set("");
      confirmClearExcerpts.set(false);
      excerptDrafts.set({});
      noteDrafts.set({});
    });
  });
  return () => {
    const tab = notesTab();
    const q = notesQuery();
    const bookmarkCount = bookmarks().length + trBookmarks().length;
    const excerptCount = excerptStore().items.length;
    const noteCount =
      episodeNotes().length + excerptStore().items.filter((ex) => Boolean(ex.note.trim())).length + localNotes().length;
    return (
      <AndroidPage title="笔记" testID="android-notes-page">
        <SearchField value={q} placeholder="搜索书签、摘录与笔记" onChange={(v) => notesQuery.set(v)} testID="notes-search" />
        <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
          <Chip label={`书签 ${bookmarkCount}`} selected={tab === "bookmarks"} testID="notes-tab-bookmarks" onPress={() => notesTab.set("bookmarks")} />
          <Chip label={`摘录 ${excerptCount}`} selected={tab === "excerpts"} testID="notes-tab-excerpts" onPress={() => notesTab.set("excerpts")} />
          <Chip label={`笔记 ${noteCount}`} selected={tab === "notes"} testID="notes-tab-notes" onPress={() => notesTab.set("notes")} />
        </View>
        {tab === "bookmarks" ? <BookmarkList /> : null}
        {tab === "excerpts" ? <ExcerptList /> : null}
        {tab === "notes" ? <NoteList /> : null}
      </AndroidPage>
    );
  };
}

