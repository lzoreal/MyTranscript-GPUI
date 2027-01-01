// Android transcript page: real line follower, seek, lookup, search, intensive listening and sheets.

import { Scroll, View, effect, safeArea, signal } from "nsh";
import { Input, Slider } from "nsh/base";
import { goBack, openScreen, playback, playDemo, podcastSubscriptions, resolvedTheme, showToast, track } from "../../store";
import { Icon, IconButton, Txt, pressMotion } from "../../ui";
import { alpha, luminance } from "../../theme/color";
import { clockLabel } from "../../transcript/document";
import { displayName } from "../../transcript/speaker";
import { Study, STATUS_KNOWN, STATUS_LEARNING } from "../../study/srs";
import { commitStudy, currentEpisodeId, speakerNames, studyStore, transcriptDoc, transcriptMeta } from "../../ai/state";
import { ActionChip, EmptyHint, Glyph, GlyphButton, InlineError } from "./AndroidUi";
import {
  TR_TABS,
  bookmarksFor,
  closeTrSheet,
  episodeChapters,
  intensiveOpen,
  intensiveRevealTick,
  isBookmarked,
  notesFor,
  openLineSheet,
  openTrSheet,
  pendingTranscriptJump,
  readerMetrics,
  readerPrefs,
  trLookup,
  trSearchOpen,
  trSearchQuery,
  trSheet,
  type TrTab,
} from "./transcriptState";
import { importSubtitleFromClipboard, pickAndImportSubtitle, reloadSavedTranscript, transferError, trLoadError, trLoading } from "./transcriptTransfer";
import { openAsrPanel } from "./TranscriptPanels";
import { activeCueIndex, pauseOrResume, repeatLoop, seekToTranscriptTime, stopRepeat, tickRepeatLoop, toggleRepeatAt } from "./transcriptPlayback";
import { effectiveLiveSession, liveStatusView, startLiveSession } from "../player/video/live";
import { TranscriptRow } from "./TranscriptRow";
import { WordSheet } from "./WordSheet";
import { BlindHint, IntensivePanel, RepeatStatusRow, blindActiveFor } from "./IntensivePanel";
import { ExportSheet, LineNoteSheet, LineSheet, MoreSheet, ReaderSettingsSheet, TranscriptPanelSheet } from "./TranscriptMoreSheet";

const trTab = signal<TrTab>("text");
const trFocus = signal(false);
const tabsOpen = signal(false);
const searchHitIdx = signal(0);
const searchQueryVersion = signal(0);
/** While dragging the time bar: preview time; null when not scrubbing. */
const trScrub = signal<number | null>(null);

let focusHeldIndex = -1;

function revealNode(node: any, attempts = 4): void {
  if (!node) return;
  if (typeof node.reveal === "function") {
    try {
      node.reveal({ vertical: "center", animated: true });
    } catch {
      /* layout not ready yet */
    }
    return;
  }
  if (attempts > 0) setTimeout(() => revealNode(node, attempts - 1), 80);
}

export function AndroidTranscriptPage() {
  const rowRefs = new Map<number, any>();
  let lastAutoIndex = -100;
  let lastAutoEp = "";
  let lastIntensiveReveal = intensiveRevealTick();

  effect(() => {
    let cancelled = false;
    queueMicrotask(() => {
      closeTrSheet();
      trFocus.set(false);
      trSearchOpen.set(false);
      trSearchQuery.set("");
      trLookup.set(false);
      trTab.set("text");
      trScrub.set(null);
      // Empty page: restore the saved transcript pack once, showing loading / error / retry.
      if (!cancelled && transcriptDoc().cues.length === 0) void reloadSavedTranscript({ silent: true });
    });
    return () => {
      cancelled = true;
    };
  });

  effect(() => {
    const pending = pendingTranscriptJump();
    if (!pending) return;
    queueMicrotask(() => {
      const doc = transcriptDoc();
      pendingTranscriptJump.set(null);
      if (doc.cues.length === 0) return;
      trFocus.set(false);
      trTab.set("text");
      closeTrSheet();
      seekToTranscriptTime(pending.sec);
      const idx = Math.max(0, activeCueIndex(doc, pending.sec));
      setTimeout(() => revealNode(rowRefs.get(idx)), 60);
    });
  });

  effect(() => {
    const cur = playback().current;
    if (repeatLoop() !== null) {
      queueMicrotask(() => tickRepeatLoop(cur));
    }
  });

  effect(() => {
    const tick = intensiveRevealTick();
    if (tick === lastIntensiveReveal) return;
    lastIntensiveReveal = tick;
    if (tick <= 0) return;
    queueMicrotask(() => {
      const doc = transcriptDoc();
      if (doc.cues.length === 0) return;
      trTab.set("text");
      const t = track();
      const idx = t && !t.isLive ? Math.min(doc.cues.length - 1, Math.max(0, activeCueIndex(doc, playback().current))) : 0;
      setTimeout(() => revealNode(rowRefs.get(idx)), 60);
      setTimeout(() => revealNode(rowRefs.get(idx)), 160);
    });
  });

  effect(() => {
    const doc = transcriptDoc();
    const epId = currentEpisodeId();
    if (epId !== lastAutoEp) {
      lastAutoEp = epId;
      lastAutoIndex = -1;
      rowRefs.clear();
      focusHeldIndex = -1;
    }
    const pref = readerPrefs();
    if (!pref.autoScroll || trTab() !== "text" || trSearchOpen() || trFocus()) return;
    const t = track();
    if (!t || t.isLive) return;
    const cur = playback().current;
    const idx = activeCueIndex(doc, cur);
    if (idx < 0 || idx === lastAutoIndex) return;
    lastAutoIndex = idx;
    const node = rowRefs.get(idx);
    if (node) revealNode(node);
    else setTimeout(() => revealNode(rowRefs.get(idx)), 90);
  });

  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const dark = luminance(p.bg) < 0.5;
    const insets = safeArea();
    const doc = transcriptDoc();
    const meta = transcriptMeta();
    const epId = currentEpisodeId();
    const pref = readerPrefs();
    const metrics = readerMetrics(pref);
    const t = track();
    const live = !!t && t.isLive;
    const active = t && !t.isLive ? activeCueIndex(doc, playback().current) : -1;
    const customNames = speakerNames();
    const study = studyStore();
    const rawQuery = trSearchQuery().trim();
    const query = rawQuery.toLowerCase();
    void searchQueryVersion();
    const hitsFor = (raw: string): number[] => {
      const q = raw.trim().toLowerCase();
      if (!q) return [];
      return doc.cues
        .map((c, i) => (c.en.toLowerCase().includes(q) || (c.zh ?? "").toLowerCase().includes(q) ? i : -1))
        .filter((i) => i >= 0);
    };
    const hits: number[] = hitsFor(rawQuery);
    const hitPos = hits.length > 0 ? Math.min(Math.max(0, searchHitIdx()), hits.length - 1) : -1;
    const activeHitCue = hitPos >= 0 ? hits[hitPos] : -1;
    const blind = blindActiveFor(epId);
    const curSec = t ? playback().current : 0;
    const duration = t
      ? Number.isFinite(playback().duration) && playback().duration > 0
        ? playback().duration
        : t.durationSec || doc.audio_secs || doc.cues[doc.cues.length - 1]?.end || 0
      : doc.audio_secs || doc.cues[doc.cues.length - 1]?.end || 0;
    const playing = playback().status === "playing" || playback().status === "loading";
    const title = meta.title || "字幕与文字稿";
    const subtitle = meta.show ? `${meta.show}${meta.date ? ` · ${meta.date}` : ""}` : "";
    const liveSess = effectiveLiveSession(t);
    const liveActive = liveSess.phase !== "off";
    const liveStatus = liveStatusView(t);
    const liveToneColor = liveStatus.tone === "danger" ? "#D0574B" : liveStatus.tone === "accent" ? p.accent : p.muted;
    const shownSec = trScrub() ?? curSec;
    const sliderMax = Math.max(1, duration);

    const back = () => {
      if (track()) openScreen("player");
      else goBack();
    };
    const goSearchHit = (delta: number) => {
      if (hits.length === 0) return;
      const next = (hitPos + delta + hits.length) % hits.length;
      searchHitIdx.set(next);
      const cueIdx = hits[next];
      revealNode(rowRefs.get(cueIdx));
      setTimeout(() => revealNode(rowRefs.get(cueIdx)), 90);
    };
    const toggleRowTab = (id: TrTab) => {
      trTab.set(id);
      if (id !== "text") trFocus.set(false);
    };

    const renderTabs = () => (
      <View style={{ paddingHorizontal: 14, paddingBottom: 8 }}>
        <View style={{ flexDirection: "row", alignItems: "center", borderRadius: 25, padding: 3, backgroundColor: alpha(p.ink, dark ? 0.07 : 0.045) }}>
          {TR_TABS.map((tab) => {
            const on = trTab() === tab.id;
            const glyph =
              tab.id === "text" ? "captions" : tab.id === "notes" ? "note" : tab.id === "marks" ? "bookmark" : tab.id === "vocab" ? "book" : "list";
            return (
              <View
                role="tab"
                accessibilityLabel={tab.label}
                accessibilityState={{ selected: on }}
                testID={`tr-tab-${tab.id}`}
                onPress={() => toggleRowTab(tab.id)}
                style={{
                  flex: 1,
                  height: 46,
                  borderRadius: 20,
                  alignItems: "center",
                  justifyContent: "center",
                  backgroundColor: on ? alpha(p.accent, dark ? 0.18 : 0.12) : "transparent",
                  ...pressMotion(r),
                } as any}
              >
                <Glyph name={glyph as any} size={16} color={on ? p.accent : p.muted} />
                <Txt size={10} weight={on ? 700 : 500} color={on ? p.accent : p.muted} style={{ marginTop: 2 }}>
                  {tab.label}
                </Txt>
              </View>
            );
          })}
        </View>
      </View>
    );

    const renderTimeBar = () => (
      <View
        testID="tr-timebar"
        style={{
          flexDirection: "row",
          alignItems: "center",
          gap: 8,
          paddingHorizontal: 16,
          paddingTop: 4,
          paddingBottom: Math.max(insets.bottom, 10) + 2,
        }}
      >
        <Txt size={11.5} font="mono" weight={600} color={p.muted} style={{ width: 42 }} testID="tr-time-current">
          {clockLabel(shownSec)}
        </Txt>
        <View style={{ flex: 1, height: 30, justifyContent: "center" }}>
          <Slider
            testID="tr-timebar-slider"
            accessibilityLabel="播放进度"
            value={Math.min(sliderMax, Math.max(0, shownSec))}
            min={0}
            max={sliderMax}
            step={0.5}
            disabled={duration <= 0 || live}
            onChange={(e: any) => trScrub.set(Number(e.value))}
            onChangeEnd={(e: any) => {
              const v = Number(e.value);
              trScrub.set(null);
              if (Number.isFinite(v)) seekToTranscriptTime(v);
            }}
            trackClass="h-6 justify-center"
            trackStyle={{ height: 30, justifyContent: "center" }}
            indicatorStyle={{ height: 5, borderRadius: 3, backgroundColor: alpha(p.ink, dark ? 0.16 : 0.1) }}
            rangeStyle={{ height: 5, borderRadius: 3, backgroundColor: p.accent }}
            thumbStyle={{ width: 14, height: 14, borderRadius: 7, backgroundColor: p.accent }}
          />
        </View>
        <Txt size={11.5} font="mono" weight={600} color={p.muted} style={{ width: 42, textAlign: "right" }}>
          {clockLabel(duration)}
        </Txt>
        <IconButton
          icon={playing ? "pause" : "play"}
          label={playing ? "暂停" : "播放"}
          testID="tr-play-toggle"
          onPress={() => {
            if (!track()) {
              playDemo({ openPlayer: false });
              return;
            }
            pauseOrResume();
          }}
          color={p.accent}
          size={36}
          iconSize={18}
        />
      </View>
    );

    const renderSearchBar = () => (
      <View style={{ paddingHorizontal: 16, paddingBottom: 8 }}>
        <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
          <View
            style={{
              flex: 1,
              height: 44,
              borderRadius: 22,
              paddingHorizontal: 16,
              flexDirection: "row",
              alignItems: "center",
              backgroundColor: alpha(p.ink, dark ? 0.08 : 0.05),
            }}
          >
            <Input
              testID="tr-search-input"
              value={trSearchQuery()}
              placeholder="本集内查找"
              onChange={(e: { value: string }) => {
                const next = e.value;
                trSearchQuery.set(next);
                searchHitIdx.set(0);
                searchQueryVersion.set(searchQueryVersion() + 1);
                const nextHits = hitsFor(next);
                if (nextHits.length > 0) {
                  const cueIdx = nextHits[0];
                  setTimeout(() => revealNode(rowRefs.get(cueIdx)), 90);
                  setTimeout(() => revealNode(rowRefs.get(cueIdx)), 180);
                }
              }}
              onSubmit={() => {
                if (hits.length > 0) {
                  searchHitIdx.set(0);
                  revealNode(rowRefs.get(hits[0]));
                }
              }}
              style={{
                flex: 1,
                height: 42,
                color: p.ink,
                placeholderColor: p.dim,
                caretColor: p.accent,
                fontSize: 14,
                fontWeight: 500,
                fontFamily: r.typography.ui,
                backgroundColor: "transparent",
              } as any}
            />
            {trSearchQuery().length > 0 ? (
              <View
                role="button"
                accessibilityLabel="清空查找"
                testID="tr-search-clear"
                onPress={() => {
                  trSearchQuery.set("");
                  searchHitIdx.set(0);
                  searchQueryVersion.set(searchQueryVersion() + 1);
                }}
                style={{ width: 28, height: 28, borderRadius: 14, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
              >
                <Icon name="close" size={13} color={p.muted} />
              </View>
            ) : null}
          </View>
          <GlyphButton
            name="chevron-left"
            label="关闭查找"
            testID="tr-search-close"
            onPress={() => {
              trSearchOpen.set(false);
              trSearchQuery.set("");
              searchHitIdx.set(0);
            }}
            color={p.muted}
          />
        </View>
        <View style={{ flexDirection: "row", alignItems: "center", gap: 8, marginTop: 8 }}>
          <Txt
            size={12.5}
            weight={600}
            color={!query ? p.dim : hits.length > 0 ? p.accent : p.dim}
            style={{ flex: 1 }}
            testID="tr-search-status"
          >
            {!query ? "输入英文或中文关键词" : hits.length > 0 ? `共 ${hits.length} 句匹配 · 第 ${hitPos + 1} 句` : `没有匹配「${rawQuery}」`}
          </Txt>
          {hits.length > 0 ? (
            <>
              <ActionChip testID="tr-search-prev" label="上一处" height={30} onPress={() => goSearchHit(-1)} />
              <ActionChip testID="tr-search-next" label="下一处" height={30} onPress={() => goSearchHit(1)} />
            </>
          ) : null}
        </View>
      </View>
    );

    const renderEmptyText = () => {
      if (liveActive) {
        const label =
          liveSess.phase === "error"
            ? "实时识别不可用"
            : liveStatus.text === "已暂停"
              ? "已暂停"
              : "实时识别中…";
        return (
          <View testID="tr-empty" style={{ alignItems: "center", paddingHorizontal: 24, paddingTop: 48, gap: 14 }}>
            <Txt size={16} weight={600} color={liveToneColor} align="center" testID="tr-live-empty">
              {label}
            </Txt>
            {liveSess.phase === "error" && liveSess.error ? (
              <Txt size={13} weight={500} color={p.muted} align="center" leading={20} style={{ maxWidth: 320 }}>
                {liveSess.error}
              </Txt>
            ) : null}
            {liveSess.phase === "error" ? (
              <ActionChip testID="tr-live-retry" label="重试实时识别" tone="accent" onPress={() => void startLiveSession()} />
            ) : null}
          </View>
        );
      }
      if (trLoading()) {
        return (
          <View testID="tr-loading" style={{ alignItems: "center", paddingHorizontal: 24, paddingTop: 48, gap: 12 }}>
            <Txt size={15} weight={600} color={p.muted} align="center">
              正在加载文字稿…
            </Txt>
          </View>
        );
      }
      if (trLoadError()) {
        return (
          <View testID="tr-load-error" style={{ alignItems: "center", paddingHorizontal: 24, paddingTop: 48, gap: 14 }}>
            <Txt size={15} weight={600} color="#D0574B" align="center">
              {`文字稿加载失败：${trLoadError()}`}
            </Txt>
            <ActionChip
              testID="tr-empty-retry"
              label="重试加载文字稿"
              tone="accent"
              onPress={() => void reloadSavedTranscript()}
            />
          </View>
        );
      }
      return (
        <View testID="tr-empty" style={{ alignItems: "center", paddingHorizontal: 24, paddingTop: 48, gap: 16 }}>
          <Txt size={16} weight={600} tone="soft" align="center">
            还没有文字稿
          </Txt>
          <View style={{ flexDirection: "row", flexWrap: "wrap", justifyContent: "center", gap: 8 }}>
            <ActionChip
              testID="tr-empty-import-file"
              label="导入字幕文件"
              tone="accent"
              onPress={() => void pickAndImportSubtitle()}
            />
            <ActionChip
              testID="tr-empty-import-clipboard"
              label="从剪贴板导入"
              onPress={() => void importSubtitleFromClipboard()}
            />
            <ActionChip testID="tr-empty-asr" label="离线转写" onPress={openAsrPanel} />
          </View>
          <InlineError text={transferError()} testID="tr-empty-error" />
        </View>
      );
    };

    const renderTextTab = () => (
      <>
        {liveActive ? (
          <View testID="tr-live-row" style={{ paddingHorizontal: 20, paddingBottom: 8, gap: 3 }}>
            <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
              <View style={{ width: 8, height: 8, borderRadius: 4, backgroundColor: liveToneColor }} />
              <Txt size={13.5} weight={700} color={liveToneColor} testID="tr-live-status">
                {liveStatus.text}
              </Txt>
            </View>
            {liveSess.notice ? (
              <Txt size={11.5} weight={500} color={p.muted} leading={17} testID="tr-live-notice">
                {liveSess.notice}
              </Txt>
            ) : null}
          </View>
        ) : null}
        {!liveActive && trSearchOpen() ? renderSearchBar() : null}
        {!liveActive && !trSearchOpen() && trLookup() ? (
          <View style={{ paddingHorizontal: 20, paddingBottom: 8, flexDirection: "row" }}>
            <ActionChip testID="tr-exit-lookup" label="退出查词" selected onPress={() => trLookup.set(false)} height={32} />
          </View>
        ) : null}
        {!liveActive && intensiveOpen() ? <IntensivePanel /> : null}
        {!liveActive && blind ? <BlindHint /> : null}
        <RepeatStatusRow />
        <Scroll testID="tr-lines-scroll" style={{ flex: 1 }} contentStyle={{ paddingTop: 4, paddingBottom: 22 }}>
          {doc.cues.length === 0 ? (
            renderEmptyText()
          ) : (
            <View style={{ opacity: blind ? 0.16 : 1 }}>
              {doc.cues.map((cue, i) => {
                const sp = cue.speaker != null ? doc.speakers[cue.speaker] : null;
                const speakerLabel = sp ? displayName(customNames, epId, sp) : "";
                return (
                  <TranscriptRow
                    cue={cue}
                    index={i}
                    current={i === active}
                    bookmarked={isBookmarked(epId, cue.t)}
                    searchHit={i === activeHitCue ? "active" : hits.includes(i) ? "hit" : "none"}
                    searchQuery={query}
                    meta={{ episodeId: epId, episodeTitle: meta.title, show: meta.show }}
                    speakerLabel={speakerLabel}
                    lookupEnabled={!liveActive && trLookup()}
                    metrics={metrics}
                    onPress={() => seekToTranscriptTime(cue.t)}
                    onLongPress={() => openLineSheet(i)}
                    onRef={(node: any) => {
                      if (node) rowRefs.set(i, node);
                      else rowRefs.delete(i);
                    }}
                  />
                );
              })}
            </View>
          )}
        </Scroll>
        {renderTimeBar()}
      </>
    );

    const renderNotesTab = () => {
      const list = notesFor(epId);
      if (list.length === 0) return <EmptyHint text="还没有笔记" testID="tr-notes-empty" />;
      return (
        <Scroll style={{ flex: 1 }} contentStyle={{ paddingHorizontal: 20, paddingTop: 6, paddingBottom: 40 }}>
          <View style={{ gap: 18 }}>
            {list.map((note) => (
              <View
                role="button"
                accessibilityLabel={note.quote || note.title}
                testID={`tr-note-${note.id}`}
                onPress={() => {
                  if (note.startSec > 0) seekToTranscriptTime(note.startSec);
                  trTab.set("text");
                }}
                style={{ ...pressMotion(r) } as any}
              >
                <Txt size={15.5} weight={600} color={p.ink} leading={23} numberOfLines={3}>
                  {note.kind === "line" ? note.quote || note.title : note.title}
                </Txt>
                {note.body ? (
                  <Txt size={13} weight={400} color={p.muted} leading={21} numberOfLines={5} style={{ marginTop: 6 }}>
                    {note.body}
                  </Txt>
                ) : null}
                {note.source ? (
                  <Txt size={11.5} weight={500} color={p.dim} numberOfLines={1} style={{ marginTop: 8 }}>
                    {note.source}
                  </Txt>
                ) : null}
              </View>
            ))}
          </View>
        </Scroll>
      );
    };

    const renderMarksTab = () => {
      const list = bookmarksFor(epId);
      if (list.length === 0) return <EmptyHint text="还没有书签" testID="tr-marks-empty" />;
      return (
        <Scroll style={{ flex: 1 }} contentStyle={{ paddingHorizontal: 20, paddingTop: 6, paddingBottom: 40 }}>
          <View style={{ gap: 18 }}>
            {list.map((mark) => (
              <View
                role="button"
                accessibilityLabel={mark.quote}
                testID={`tr-mark-${mark.id}`}
                onPress={() => {
                  seekToTranscriptTime(mark.startSec);
                  trTab.set("text");
                }}
                style={{ ...pressMotion(r) } as any}
              >
                <Txt size={15.5} weight={600} color={p.ink} leading={23} numberOfLines={3}>
                  {mark.quote}
                </Txt>
                {mark.zh ? (
                  <Txt size={13} weight={400} color={p.muted} leading={20} numberOfLines={3} style={{ marginTop: 6 }}>
                    {mark.zh}
                  </Txt>
                ) : null}
                <View style={{ flexDirection: "row", alignItems: "center", gap: 10, marginTop: 9 }}>
                  <Txt size={11.5} weight={500} color={p.dim} numberOfLines={1} style={{ flex: 1 }}>
                    {mark.source}
                  </Txt>
                  <Txt size={12.5} weight={700} color={p.accent}>
                    {clockLabel(mark.startSec)}
                  </Txt>
                </View>
              </View>
            ))}
          </View>
        </Scroll>
      );
    };

    const renderVocabTab = () => {
      const list = study.vocab;
      if (list.length === 0) return <EmptyHint text="生词本是空的" testID="tr-vocab-empty" />;
      const toggle = (word: string, status: string) => {
        const next = Study.fromJSON(JSON.parse(JSON.stringify(studyStore())));
        const target = status === STATUS_KNOWN ? STATUS_LEARNING : STATUS_KNOWN;
        next.mark(word, target);
        commitStudy(next);
        showToast(Study.statusLabel(target));
      };
      const remove = (word: string) => {
        const next = Study.fromJSON(JSON.parse(JSON.stringify(studyStore())));
        next.vocab = next.vocab.filter((v) => v.word !== word);
        next.mark(word, null);
        commitStudy(next);
        showToast("已移出生词");
      };
      return (
        <Scroll style={{ flex: 1 }} contentStyle={{ paddingLeft: 20, paddingRight: 10, paddingTop: 4, paddingBottom: 40 }}>
          {list.map((item) => (
            <View testID={`tr-vocab-${item.word}`} style={{ flexDirection: "row", alignItems: "center", paddingVertical: 8 }}>
              <View
                role="button"
                accessibilityLabel={`${item.word} ${Study.statusLabel(item.status)}`}
                onPress={() => toggle(item.word, item.status)}
                style={{ flex: 1, paddingVertical: 4, ...pressMotion(r) } as any}
              >
                <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
                  <Txt size={15.5} weight={600} color={p.ink} numberOfLines={1}>
                    {item.word}
                  </Txt>
                  <Txt
                    size={11}
                    weight={700}
                    tracking={0.4}
                    color={item.status === STATUS_KNOWN ? p.accent : item.status === STATUS_LEARNING ? p.muted : p.dim}
                    numberOfLines={1}
                  >
                    {Study.statusLabel(item.status)}
                  </Txt>
                </View>
                <Txt size={13} weight={400} color={p.muted} leading={20} numberOfLines={2} style={{ marginTop: 4 }}>
                  {item.meaning || "—"}
                </Txt>
                {item.example ? (
                  <Txt size={12} weight={500} color={p.muted} leading={18} numberOfLines={2} style={{ marginTop: 4 }}>
                    {item.example}
                  </Txt>
                ) : null}
              </View>
              <IconButton
                icon="x"
                label={`移除 ${item.word}`}
                testID={`tr-vocab-remove-${item.word}`}
                size={34}
                iconSize={14}
                tone="muted"
                onPress={() => remove(item.word)}
              />
            </View>
          ))}
        </Scroll>
      );
    };

    const renderSeriesTab = () => {
      const chapters = episodeChapters(t, podcastSubscriptions());
      if (chapters.length === 0) return <EmptyHint text="还没有章节" testID="tr-series-empty" />;
      let curChapter = 0;
      for (let i = 0; i < chapters.length; i++) {
        if (chapters[i].startSec <= curSec + 0.05) curChapter = i;
      }
      return (
        <Scroll testID="tr-series-scroll" style={{ flex: 1 }} contentStyle={{ paddingHorizontal: 20, paddingTop: 6, paddingBottom: 40 }}>
          <View style={{ gap: 4 }}>
            {chapters.map((ch, i) => (
              <View
                role="button"
                accessibilityLabel={`跳到章节 ${ch.title}`}
                testID={`tr-chapter-${i}`}
                onPress={() => {
                  seekToTranscriptTime(ch.startSec);
                  trTab.set("text");
                }}
                style={{ flexDirection: "row", alignItems: "center", paddingVertical: 10, ...pressMotion(r) } as any}
              >
                <Txt
                  size={15}
                  weight={i === curChapter ? 700 : 500}
                  color={i === curChapter ? p.accent : p.ink}
                  numberOfLines={2}
                  style={{ flex: 1, paddingRight: 10 }}
                >
                  {ch.title}
                </Txt>
                <Txt size={12} font="mono" weight={600} color={i === curChapter ? p.accent : p.dim}>
                  {clockLabel(ch.startSec)}
                </Txt>
              </View>
            ))}
          </View>
        </Scroll>
      );
    };

    const renderPanel = () => {
      const tab = trTab();
      if (tab === "text") return renderTextTab();
      if (tab === "notes") return renderNotesTab();
      if (tab === "marks") return renderMarksTab();
      if (tab === "vocab") return renderVocabTab();
      return renderSeriesTab();
    };

    // Focus mode: whole-screen current sentence follower.
    if (trFocus()) {
      if (active >= 0) focusHeldIndex = active;
      const idx = doc.cues.length === 0 ? -1 : active >= 0 ? active : focusHeldIndex >= 0 && focusHeldIndex < doc.cues.length ? focusHeldIndex : 0;
      const cue = idx >= 0 ? doc.cues[idx] : undefined;
      return (
        <View style={{ flex: 1, backgroundColor: p.bg, paddingTop: Math.max(insets.top, 8) }}>
          <View style={{ flexDirection: "row", alignItems: "center", paddingHorizontal: 8, height: 46 }}>
            <IconButton icon="close" label="退出专注" testID="tr-focus-exit" onPress={() => trFocus.set(false)} color={p.ink} />
            <Txt size={13.5} weight={600} color={p.muted} numberOfLines={1} style={{ flex: 1, paddingHorizontal: 6 }}>
              {title}
            </Txt>
            <Txt size={11.5} weight={500} color={p.dim} numberOfLines={1}>
              {subtitle}
            </Txt>
          </View>
          <View style={{ flex: 1, justifyContent: "center", paddingHorizontal: 26 }}>
            {cue ? (
              <View
                role="button"
                accessibilityLabel="跳到这句"
                testID="tr-focus-cue"
                onPress={() => seekToTranscriptTime(cue.t)}
                onLongPress={() => openLineSheet(idx)}
                style={{ gap: 10, ...pressMotion(r) } as any}
              >
                <Txt size={12} font="mono" weight={700} color={p.accent}>
                  {clockLabel(cue.t)}
                </Txt>
                {cue.en ? (
                  <Txt size={metrics.focusEnSp} leading={metrics.focusEnLineSp} weight={700} color={p.ink} tracking={-0.2}>
                    {cue.en}
                  </Txt>
                ) : null}
                {pref.bilingual && cue.zh && (!cue.en || cue.zh.trim() !== cue.en.trim()) ? (
                  <Txt size={Math.max(14, metrics.currentZhSp)} leading={metrics.currentZhLineSp} weight={500} color={p.muted}>
                    {cue.zh}
                  </Txt>
                ) : null}
              </View>
            ) : (
              <EmptyHint text="还没有文字稿" />
            )}
          </View>
          <View style={{ flexDirection: "row", alignItems: "center", justifyContent: "center", gap: 12, paddingBottom: Math.max(insets.bottom, 16) + 8 }}>
            <ActionChip
              testID="tr-focus-prev"
              label="上一句"
              disabled={idx <= 0}
              onPress={() => {
                const prev = doc.cues[Math.max(0, idx - 1)];
                if (prev) seekToTranscriptTime(prev.t);
              }}
            />
            <ActionChip
              testID="tr-focus-repeat"
              label={repeatLoop() ? "停止复读" : "复读 3 遍"}
              disabled={!cue}
              onPress={() => {
                if (!cue) return;
                if (repeatLoop()) stopRepeat();
                else toggleRepeatAt(cue.t, cue.end > cue.t ? cue.end : cue.t + 2);
              }}
            />
            <ActionChip
              testID="tr-focus-next"
              label="下一句"
              disabled={idx < 0 || idx >= doc.cues.length - 1}
              onPress={() => {
                const next = doc.cues[Math.min(doc.cues.length - 1, idx + 1)];
                if (next) seekToTranscriptTime(next.t);
              }}
            />
          </View>
          {trSheet() === "line" ? <LineSheet /> : null}
          {trSheet() === "note" ? <LineNoteSheet /> : null}
          <WordSheet />
        </View>
      );
    }

    return (
      <View style={{ flex: 1, backgroundColor: p.bg }}>
        <View style={{ paddingTop: Math.max(insets.top, 6) + 4 }}>
          <View style={{ flexDirection: "row", alignItems: "center", paddingLeft: 6, paddingRight: 4, height: 46 }}>
            <IconButton
              icon="back"
              label={track() ? "返回播放" : "返回"}
              testID="tr-back"
              onPress={back}
              size={40}
              iconSize={20}
              color={p.ink}
            />
            <View style={{ flex: 1, paddingLeft: 2, paddingRight: 4 }}>
              <Txt size={16} weight={800} color={p.ink} tracking={-0.1} numberOfLines={1} testID="tr-title">
                字幕与文字稿
              </Txt>
              {liveActive ? (
                <Txt size={11.5} weight={600} color={liveToneColor} numberOfLines={1} testID="tr-subtitle">
                  {liveStatus.text}
                </Txt>
              ) : subtitle || live ? (
                <Txt size={11.5} weight={500} color={live ? p.accent : p.muted} numberOfLines={1} testID="tr-subtitle">
                  {live ? "直播 · 实时" : subtitle}
                </Txt>
              ) : null}
            </View>
            <GlyphButton
              name={tabsOpen() ? "fold" : "unfold"}
              label={tabsOpen() ? "收起分段栏" : "展开分段栏"}
              testID="tr-tabs-toggle"
              onPress={() => tabsOpen.set(!tabsOpen())}
              color={p.ink}
            />
            <GlyphButton name="more" label="更多" testID="tr-more" onPress={() => openTrSheet("more")} color={p.ink} />
            <GlyphButton name="focus" label="全屏专注" testID="tr-focus" onPress={() => trFocus.set(true)} color={p.ink} />
          </View>
          {tabsOpen() ? renderTabs() : null}
        </View>

        <View style={{ flex: 1 }}>{renderPanel()}</View>

        {trSheet() === "more" ? <MoreSheet /> : null}
        {trSheet() === "export" ? <ExportSheet /> : null}
        {trSheet() === "reader" ? <ReaderSettingsSheet /> : null}
        {trSheet() === "line" ? <LineSheet /> : null}
        {trSheet() === "note" ? <LineNoteSheet /> : null}
        {trSheet() === "ask" || trSheet() === "ad" || trSheet() === "asr" ? <TranscriptPanelSheet /> : null}
        <WordSheet />
      </View>
    );
  };
}
