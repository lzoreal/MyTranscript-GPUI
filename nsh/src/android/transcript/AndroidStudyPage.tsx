// Android study page: real vocab review, sentence practice, excerpts, intensive/line notes and export.

import { Scroll, View, effect, safeArea, signal } from "nsh";
import { Clipboard } from "nsh";
import { Input } from "nsh/base";
import { goBack, openScreen, resolvedTheme, showToast } from "../../store";
import { IconButton, Txt, pressMotion } from "../../ui";
import { alpha, luminance } from "../../theme/color";
import { shareFile } from "../../platform/android";
import { bytesToBase64 } from "../../plugins/base64";
import { Study, STATUS_IGNORED, STATUS_KNOWN, STATUS_LEARNING, cleanWord } from "../../study/srs";
import { addVocab, vocabCsv, vocabCsvFilename } from "../../study/store";
import { checkCloze, cloze, dictationPct, targetWord } from "../../study/practice";
import { excerptMarkdown } from "../../study/excerpts";
import { buildKbInputFromLocal, kbMarkdownBundle, kbZip } from "../../ai/kbexport";
import { clockLabel } from "../../transcript/document";
import {
  commitExcerpts,
  commitStudy,
  currentEpisodeId,
  excerptStore,
  studyStore,
  transcriptDoc,
  transcriptMeta,
} from "../../ai/state";
import { ActionChip, EmptyHint, Glyph, InlineError, SheetFrame, SheetLabel, SheetRow, SheetScroll } from "./AndroidUi";
import { WordSheet, openWordSheet } from "./WordSheet";
import {
  bootstrapAndroidTranscript,
  intensiveOpen,
  localNotes,
  pendingStudyTab,
  pendingTranscriptJump,
  removeLocalNote,
  updateLocalNoteBody,
} from "./transcriptState";
import { seekToTranscriptTime } from "./transcriptPlayback";

type StudyTab = "vocab" | "practice" | "excerpts" | "notes";

const STUDY_TABS: Array<{ id: StudyTab; label: string; glyph: string }> = [
  { id: "vocab", label: "生词", glyph: "book" },
  { id: "practice", label: "练习", glyph: "captions" },
  { id: "excerpts", label: "摘录", glyph: "note" },
  { id: "notes", label: "笔记", glyph: "list" },
];

const studyTab = signal<StudyTab>("vocab");
const studyExportOpen = signal(false);
const studyBusy = signal<string | null>(null);
const studyExportError = signal<string | null>(null);
const wordInput = signal("");
const practiceIdx = signal(0);
const clozeInput = signal("");
const dictationInput = signal("");
const checked = signal<{ cloze: boolean | null; dictation: number | null }>({ cloze: null, dictation: null });
const noteDrafts = signal<Record<string, string>>({});

function cycleStatus(current: string): string {
  if (current === STATUS_LEARNING) return STATUS_KNOWN;
  if (current === STATUS_KNOWN) return STATUS_IGNORED;
  return STATUS_LEARNING;
}

async function shareOrCopy(name: string, text: string, base64?: string): Promise<boolean> {
  try {
    const ok = await shareFile(base64 ? { name, base64 } : { name, text });
    if (ok) {
      showToast(`已导出 ${name}`);
      return true;
    }
    if (!base64) {
      const res = await Clipboard.writeText(text);
      if (res !== "failed") {
        showToast("系统分享不可用，已复制到剪贴板");
        return true;
      }
    }
    return false;
  } catch {
    return false;
  }
}

function resetPracticeState(): void {
  practiceIdx.set(0);
  clozeInput.set("");
  dictationInput.set("");
  checked.set({ cloze: null, dictation: null });
}

export function AndroidStudyPage() {
  let lastPracticeEp = currentEpisodeId();
  let lastPracticeDoc = transcriptDoc();
  effect(() => {
    void bootstrapAndroidTranscript();
    const requested = pendingStudyTab();
    if (requested) {
      studyTab.set(requested as StudyTab);
      queueMicrotask(() => pendingStudyTab.set(null));
    }
    queueMicrotask(() => {
      studyExportOpen.set(false);
      studyExportError.set(null);
      studyBusy.set(null);
    });
  });

  effect(() => {
    queueMicrotask(() => {
      resetPracticeState();
      noteDrafts.set({});
    });
  });

  effect(() => {
    const ep = currentEpisodeId();
    const doc = transcriptDoc();
    if (ep === lastPracticeEp && doc === lastPracticeDoc) return;
    lastPracticeEp = ep;
    lastPracticeDoc = doc;
    queueMicrotask(() => resetPracticeState());
  });

  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const dark = luminance(p.bg) < 0.5;
    const insets = safeArea();
    const now = Date.now();
    const study = studyStore();
    const stats = study.stats(now);
    const excerpts = excerptStore();
    const doc = transcriptDoc();
    const meta = transcriptMeta();
    const epId = currentEpisodeId();
    const cues = doc.cues;
    const idx = Math.min(practiceIdx(), Math.max(0, cues.length - 1));
    const cue = cues[idx];
    const sentence = cue ? cue.en || cue.zh || "" : "";
    const target = sentence ? targetWord((cue?.words ?? []).map((w) => w.text), sentence) : "";
    const checkedNow = checked();
    const due = study.dueItems(now);
    const dueFirst = due[0];
    const drafts = noteDrafts();

    const back = () => goBack();

    const addWord = () => {
      const word = cleanWord(wordInput());
      if (!word) {
        showToast("输入英文单词");
        return;
      }
      const next = Study.fromJSON(JSON.parse(JSON.stringify(studyStore())));
      if (!addVocab(next, { word, source: "学习页", episode_id: epId, episode_title: meta.title }, now)) {
        showToast("已在生词本中");
        return;
      }
      commitStudy(next);
      wordInput.set("");
      showToast("已加入生词本");
    };

    const grade = (g: number) => {
      const next = Study.fromJSON(JSON.parse(JSON.stringify(studyStore())));
      const dueNow = next.dueItems(now);
      if (dueNow.length === 0) return;
      next.review(dueNow[0].word, g, now);
      commitStudy(next);
    };

    const exportVocabCsv = async () => {
      if (studyBusy()) return;
      studyBusy.set("vocab-csv");
      studyExportError.set(null);
      try {
        const csv = vocabCsv(studyStore(), now);
        const ok = await shareOrCopy(vocabCsvFilename(now), csv);
        if (!ok) studyExportError.set("导出 CSV 失败");
      } finally {
        studyBusy.set(null);
      }
    };

    const exportExcerptMd = async () => {
      if (studyBusy()) return;
      studyBusy.set("excerpts-md");
      studyExportError.set(null);
      try {
        const md = excerptMarkdown(excerptStore().items);
        if (!md.trim()) {
          showToast("还没有摘录");
          return;
        }
        const ok = await shareOrCopy("摘录.md", md);
        if (!ok) studyExportError.set("导出摘录失败");
      } finally {
        studyBusy.set(null);
      }
    };

    const exportKb = async () => {
      if (studyBusy()) return;
      studyBusy.set("kb");
      studyExportError.set(null);
      try {
        const input = buildKbInputFromLocal(transcriptMeta(), currentEpisodeId(), excerptStore().items, studyStore().vocab);
        const zip = kbZip(input);
        const ok = await shareOrCopy("MyTranscript-知识库.zip", "", bytesToBase64(zip));
        if (ok) return;
        const md = kbMarkdownBundle(input);
        const res = await Clipboard.writeText(md);
        if (res !== "failed") showToast("系统分享不可用，已复制知识库 Markdown");
        else studyExportError.set("导出知识库失败");
      } finally {
        studyBusy.set(null);
      }
    };

    const jumpExcerpt = (exEpisodeId: string, start: number) => {
      if (exEpisodeId && exEpisodeId !== currentEpisodeId()) {
        showToast("这条摘录属于其他单集");
        return;
      }
      pendingTranscriptJump.set({ episodeId: currentEpisodeId(), sec: start, at: Date.now() });
      openScreen("transcript");
    };

    const jumpNote = (noteEpId: string, startSec: number) => {
      if (noteEpId !== currentEpisodeId()) {
        showToast("这条笔记属于其他单集");
        return;
      }
      pendingTranscriptJump.set({ episodeId: currentEpisodeId(), sec: Math.max(0, startSec), at: Date.now() });
      openScreen("transcript");
    };

    const renderTabs = () => (
      <View style={{ paddingHorizontal: 14, paddingBottom: 8 }}>
        <View style={{ flexDirection: "row", alignItems: "center", borderRadius: 25, padding: 3, backgroundColor: alpha(p.ink, dark ? 0.07 : 0.045) }}>
          {STUDY_TABS.map((tab) => {
            const on = studyTab() === tab.id;
            return (
              <View
                role="tab"
                accessibilityLabel={tab.label}
                accessibilityState={{ selected: on }}
                testID={`study-tab-${tab.id}`}
                onPress={() => {
                  if (studyTab() === "practice" && tab.id !== "practice") resetPracticeState();
                  studyTab.set(tab.id);
                }}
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
                <Glyph name={tab.glyph as any} size={16} color={on ? p.accent : p.muted} />
                <Txt size={10} weight={on ? 700 : 500} color={on ? p.accent : p.muted} style={{ marginTop: 2 }}>
                  {tab.label}
                </Txt>
              </View>
            );
          })}
        </View>
      </View>
    );

    const renderVocab = () => (
      <Scroll testID="study-vocab-scroll" style={{ flex: 1 }} contentStyle={{ paddingHorizontal: 20, paddingTop: 6, paddingBottom: Math.max(insets.bottom, 16) + 96 }}>
        <Txt size={12.5} weight={500} color={p.muted} testID="study-stats">
          {`生词 ${stats.total} · 已掌握 ${stats.known} · 待复习 ${stats.due} · 今日已复习 ${stats.reviewed}`}
        </Txt>
        <View style={{ flexDirection: "row", alignItems: "center", gap: 8, marginTop: 12 }}>
          <View style={{ flex: 1, height: 44, borderRadius: 22, paddingHorizontal: 16, justifyContent: "center", backgroundColor: alpha(p.ink, dark ? 0.08 : 0.05) }}>
            <Input
              testID="study-word-input"
              value={wordInput()}
              placeholder="添加生词"
              onChange={(e: { value: string }) => wordInput.set(e.value)}
              onSubmit={addWord}
              style={{
                height: 42,
                color: p.ink,
                placeholderColor: p.dim,
                caretColor: p.accent,
                fontSize: 14.5,
                fontWeight: 500,
                fontFamily: r.typography.ui,
                backgroundColor: "transparent",
              } as any}
            />
          </View>
          <ActionChip testID="study-word-add" label="添加" tone="accent" height={44} onPress={addWord} />
        </View>

        {dueFirst ? (
          <View style={{ marginTop: 16, borderRadius: 20, paddingHorizontal: 16, paddingVertical: 14, backgroundColor: alpha(p.accent, dark ? 0.15 : 0.08) }}>
            <Txt size={11.5} weight={700} color={p.accent} tracking={0.8}>
              {`待复习 ${due.length}`}
            </Txt>
            <Txt size={21} weight={700} color={p.ink} style={{ marginTop: 6 }} testID="study-due-word">
              {dueFirst.word}
            </Txt>
            {dueFirst.phonetic ? (
              <Txt size={12.5} weight={500} color={p.muted} style={{ marginTop: 2 }}>
                {dueFirst.phonetic}
              </Txt>
            ) : null}
            <Txt size={14} weight={500} color={p.soft} leading={21} style={{ marginTop: 6 }}>
              {dueFirst.meaning || dueFirst.example || "—"}
            </Txt>
            {dueFirst.example ? (
              <Txt size={12.5} weight={400} color={p.muted} leading={19} style={{ marginTop: 4 }}>
                {dueFirst.example}
              </Txt>
            ) : null}
            <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap", marginTop: 12 }}>
              {["重来", "困难", "良好", "简单"].map((label, g) => (
                <ActionChip testID={`study-grade-${g}`} label={label} height={34} onPress={() => grade(g)} />
              ))}
            </View>
          </View>
        ) : (
          <Txt size={13} weight={500} color={p.dim} style={{ marginTop: 14 }} testID="study-no-due">
            今天没有到期生词
          </Txt>
        )}

        <View style={{ marginTop: 16 }}>
          {study.vocab.length === 0 ? (
            <EmptyHint text="生词本是空的" testID="study-empty" />
          ) : (
            study.vocab.map((v) => (
              <View testID={`study-vocab-${cleanWord(v.word) ?? v.word}`} style={{ flexDirection: "row", alignItems: "center", paddingVertical: 9 }}>
                <View
                  role="button"
                  accessibilityLabel={`查词 ${v.word}`}
                  testID={`study-vocab-open-${cleanWord(v.word) ?? v.word}`}
                  onPress={() =>
                    openWordSheet(v.word, {
                      contextEn: v.example,
                      contextZh: v.example_zh,
                      episodeId: v.episode_id || epId,
                      episodeTitle: v.episode_title || meta.title,
                      show: meta.show,
                      startSec: v.start || 0,
                    })
                  }
                  style={{ flex: 1, paddingVertical: 3, ...pressMotion(r) } as any}
                >
                  <Txt size={15.5} weight={600} color={p.ink} numberOfLines={1}>
                    {v.word}
                  </Txt>
                  <Txt size={13} weight={400} color={p.muted} leading={19} numberOfLines={2} style={{ marginTop: 3 }}>
                    {v.meaning || v.example || "—"}
                  </Txt>
                </View>
                <View style={{ flexDirection: "row", alignItems: "center", gap: 6 }}>
                  <ActionChip
                    testID={`study-status-${cleanWord(v.word) ?? v.word}`}
                    label={Study.statusLabel(v.status)}
                    height={30}
                    selected={v.status === STATUS_KNOWN}
                    onPress={() => {
                      const nextStatus = cycleStatus(v.status);
                      const next = Study.fromJSON(JSON.parse(JSON.stringify(studyStore())));
                      next.mark(v.word, nextStatus);
                      commitStudy(next);
                      showToast(Study.statusLabel(nextStatus));
                    }}
                  />
                  <View
                    role="button"
                    accessibilityLabel={`移除 ${v.word}`}
                    testID={`study-remove-${cleanWord(v.word) ?? v.word}`}
                    onPress={() => {
                      const next = Study.fromJSON(JSON.parse(JSON.stringify(studyStore())));
                      next.vocab = next.vocab.filter((x) => cleanWord(x.word) !== cleanWord(v.word));
                      next.mark(v.word, null);
                      commitStudy(next);
                      showToast("已移出生词");
                    }}
                    style={{ width: 34, height: 34, borderRadius: 17, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
                  >
                    <Txt size={16} weight={500} color={p.muted}>
                      ×
                    </Txt>
                  </View>
                </View>
              </View>
            ))
          )}
        </View>
      </Scroll>
    );

    const renderPractice = () => {
      if (cues.length === 0) {
        return (
          <View style={{ paddingHorizontal: 20, paddingTop: 8 }}>
            <Txt size={13.5} weight={500} color={p.muted}>
              打开一集转写后再练习
            </Txt>
            <View style={{ flexDirection: "row", marginTop: 10 }}>
              <ActionChip label="打开转写" onPress={() => openScreen("transcript")} />
            </View>
          </View>
        );
      }
      const playCue = () => {
        if (cue) seekToTranscriptTime(cue.t);
      };
      return (
        <Scroll testID="study-practice-scroll" style={{ flex: 1 }} contentStyle={{ paddingHorizontal: 20, paddingTop: 6, paddingBottom: Math.max(insets.bottom, 16) + 96 }}>
          <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
            <Txt size={12.5} weight={600} color={p.muted} style={{ flex: 1 }} testID="study-practice-pos">
              {`第 ${idx + 1} / ${cues.length} 句 · ${clockLabel(cue?.t ?? 0)}`}
            </Txt>
            <ActionChip testID="study-practice-play" label="听这一句" height={30} onPress={playCue} />
            <ActionChip
              testID="study-practice-open"
              label="去转写"
              height={30}
              onPress={() => {
                pendingTranscriptJump.set({ episodeId: epId, sec: cue?.t ?? 0, at: Date.now() });
                openScreen("transcript");
              }}
            />
          </View>
          <View style={{ flexDirection: "row", gap: 8, marginTop: 10 }}>
            <ActionChip
              label="上一句"
              height={32}
              disabled={idx <= 0}
              onPress={() => {
                practiceIdx.set(Math.max(0, idx - 1));
                clozeInput.set("");
                dictationInput.set("");
                checked.set({ cloze: null, dictation: null });
              }}
            />
            <ActionChip
              testID="study-practice-next"
              label="下一句"
              height={32}
              onPress={() => {
                practiceIdx.set((idx + 1) % cues.length);
                clozeInput.set("");
                dictationInput.set("");
                checked.set({ cloze: null, dictation: null });
              }}
            />
          </View>
          <View style={{ marginTop: 16, borderRadius: 20, paddingHorizontal: 16, paddingVertical: 14, backgroundColor: alpha(p.ink, dark ? 0.06 : 0.04) }}>
            <Txt size={11.5} weight={700} color={p.dim} tracking={0.8}>
              填空
            </Txt>
            <Txt size={18} weight={600} leading={27} color={p.ink} testID="study-practice-cloze" style={{ marginTop: 6 }}>
              {cloze(sentence, target)}
            </Txt>
            <View style={{ height: 40, borderRadius: 20, paddingHorizontal: 14, justifyContent: "center", backgroundColor: alpha(p.ink, dark ? 0.08 : 0.05), marginTop: 12 }}>
              <Input
                testID="study-practice-input"
                value={clozeInput()}
                placeholder="填入空缺的词"
                onChange={(e: { value: string }) => {
                  clozeInput.set(e.value);
                  checked.set({ ...checked(), cloze: null });
                }}
                style={{
                  height: 38,
                  color: p.ink,
                  placeholderColor: p.dim,
                  caretColor: p.accent,
                  fontSize: 14,
                  fontWeight: 500,
                  fontFamily: r.typography.ui,
                  backgroundColor: "transparent",
                } as any}
              />
            </View>
            <View style={{ flexDirection: "row", alignItems: "center", gap: 10, marginTop: 10, flexWrap: "wrap" }}>
              <ActionChip
                testID="study-practice-check"
                label="检查"
                tone="accent"
                height={32}
                onPress={() => checked.set({ ...checked(), cloze: checkCloze(clozeInput(), target) })}
              />
              {checkedNow.cloze === true ? (
                <Txt size={13.5} weight={600} color={p.accent} testID="study-practice-result">
                  正确
                </Txt>
              ) : null}
              {checkedNow.cloze === false ? (
                <Txt size={13.5} weight={600} color="#D0574B" testID="study-practice-result">
                  再试一次
                </Txt>
              ) : null}
            </View>
          </View>

          <View style={{ marginTop: 14, borderRadius: 20, paddingHorizontal: 16, paddingVertical: 14, backgroundColor: alpha(p.ink, dark ? 0.06 : 0.04) }}>
            <Txt size={11.5} weight={700} color={p.dim} tracking={0.8}>
              听写
            </Txt>
            <View style={{ height: 40, borderRadius: 20, paddingHorizontal: 14, justifyContent: "center", backgroundColor: alpha(p.ink, dark ? 0.08 : 0.05), marginTop: 8 }}>
              <Input
                testID="study-dictation-input"
                value={dictationInput()}
                placeholder="听写这一句"
                onChange={(e: { value: string }) => {
                  dictationInput.set(e.value);
                  checked.set({ ...checked(), dictation: null });
                }}
                style={{
                  height: 38,
                  color: p.ink,
                  placeholderColor: p.dim,
                  caretColor: p.accent,
                  fontSize: 14,
                  fontWeight: 500,
                  fontFamily: r.typography.ui,
                  backgroundColor: "transparent",
                } as any}
              />
            </View>
            <View style={{ flexDirection: "row", alignItems: "center", gap: 10, marginTop: 10, flexWrap: "wrap" }}>
              <ActionChip
                testID="study-dictation-check"
                label="批改"
                height={32}
                onPress={() => checked.set({ ...checked(), dictation: dictationPct(dictationInput(), sentence) })}
              />
              {checkedNow.dictation !== null ? (
                <Txt size={13.5} weight={600} color={p.accent} testID="study-dictation-result">
                  {`${checkedNow.dictation}%`}
                </Txt>
              ) : null}
            </View>
          </View>
        </Scroll>
      );
    };

    const renderExcerpts = () => (
      <Scroll testID="study-excerpts-scroll" style={{ flex: 1 }} contentStyle={{ paddingHorizontal: 20, paddingTop: 6, paddingBottom: Math.max(insets.bottom, 16) + 96 }}>
        <Txt size={12.5} weight={600} color={p.muted} testID="study-excerpt-count">
          {`摘录 ${excerpts.items.length} 条`}
        </Txt>
        {excerpts.items.length === 0 ? (
          <View style={{ marginTop: 10 }}>
            <Txt size={13.5} weight={500} color={p.dim} testID="study-excerpt-empty">
              还没有摘录
            </Txt>
            <View style={{ flexDirection: "row", marginTop: 10 }}>
              <ActionChip testID="study-open-transcript" label="打开转写" onPress={() => openScreen("transcript")} />
            </View>
          </View>
        ) : (
          <View style={{ marginTop: 4 }}>
            {excerpts.items.map((ex) => {
              const sameEp = !ex.episodeId || ex.episodeId === epId;
              return (
                <View testID={`study-excerpt-${ex.id}`} style={{ paddingVertical: 12 }}>
                  <View
                    role="button"
                    accessibilityLabel={ex.text}
                    onPress={() => jumpExcerpt(ex.episodeId, ex.start)}
                    style={{ ...pressMotion(r) } as any}
                  >
                    <Txt size={11.5} weight={600} color={p.dim} numberOfLines={1}>
                      {`${ex.show || "未分组"} · ${ex.episodeTitle || "未命名"} · ${clockLabel(ex.start)}`}
                    </Txt>
                    <Txt size={14.5} weight={500} color={p.ink} leading={22} numberOfLines={4} style={{ marginTop: 4 }}>
                      {ex.text}
                    </Txt>
                  </View>
                  <View style={{ height: 38, borderRadius: 14, paddingHorizontal: 12, justifyContent: "center", backgroundColor: alpha(p.ink, dark ? 0.07 : 0.045), marginTop: 8 }}>
                    <Input
                      testID={`study-excerpt-note-${ex.id}`}
                      value={drafts[ex.id] ?? ex.note}
                      placeholder="备注"
                      onChange={(e: { value: string }) => {
                        noteDrafts.set({ ...noteDrafts(), [ex.id]: e.value });
                        const next = excerptStore();
                        next.setNote(ex.id, e.value);
                        commitExcerpts(next);
                      }}
                      style={{
                        height: 36,
                        color: p.ink,
                        placeholderColor: p.dim,
                        caretColor: p.accent,
                        fontSize: 13,
                        fontWeight: 500,
                        fontFamily: r.typography.ui,
                        backgroundColor: "transparent",
                      } as any}
                    />
                  </View>
                  <View style={{ flexDirection: "row", alignItems: "center", gap: 8, marginTop: 8 }}>
                    {sameEp ? (
                      <ActionChip
                        testID={`study-excerpt-jump-${ex.id}`}
                        label="回到这句"
                        height={30}
                        onPress={() => jumpExcerpt(ex.episodeId, ex.start)}
                      />
                    ) : (
                      <Txt size={12} weight={500} color={p.dim} testID={`study-excerpt-other-${ex.id}`}>
                        其他单集
                      </Txt>
                    )}
                    <ActionChip
                      testID={`study-excerpt-delete-${ex.id}`}
                      label="删除"
                      height={30}
                      onPress={() => {
                        const next = excerptStore();
                        next.remove(ex.id);
                        commitExcerpts(next);
                        const copy = { ...noteDrafts() };
                        delete copy[ex.id];
                        noteDrafts.set(copy);
                        showToast("已删除摘录");
                      }}
                    />
                  </View>
                </View>
              );
            })}
            <View style={{ flexDirection: "row", marginTop: 4 }}>
              <ActionChip
                testID="study-excerpt-copy"
                label="复制 Markdown"
                onPress={async () => {
                  const md = excerptMarkdown(excerptStore().items);
                  const res = await Clipboard.writeText(md);
                  showToast(res === "failed" ? "复制失败" : "已复制摘录");
                }}
              />
            </View>
          </View>
        )}
      </Scroll>
    );

    const renderNotes = () => {
      const notes = [...localNotes()].sort((a, b) => b.at - a.at);
      const intensiveEntry = (
        <View style={{ flexDirection: "row", alignItems: "center", gap: 8, marginBottom: 4 }}>
          <Txt size={12.5} weight={600} color={p.muted} style={{ flex: 1 }} numberOfLines={1}>
            本集精听
          </Txt>
          <ActionChip
            testID="study-intensive-open"
            label="精听模式"
            height={32}
            onPress={() => {
              intensiveOpen.set(true);
              openScreen("transcript");
            }}
          />
        </View>
      );
      if (notes.length === 0) {
        return (
          <View style={{ paddingHorizontal: 20, paddingTop: 6 }}>
            {intensiveEntry}
            <Txt size={14} weight={500} color={p.dim} style={{ paddingTop: 16 }} testID="study-notes-empty">
              还没有笔记
            </Txt>
          </View>
        );
      }
      return (
        <Scroll testID="study-notes-scroll" style={{ flex: 1 }} contentStyle={{ paddingHorizontal: 20, paddingTop: 6, paddingBottom: Math.max(insets.bottom, 16) + 96 }}>
          {intensiveEntry}
          {notes.map((note) => {
            const sameEp = note.episodeId === epId;
            return (
              <View testID={`study-note-${note.id}`} style={{ paddingVertical: 12 }}>
                <View style={{ flexDirection: "row", alignItems: "center", gap: 6 }}>
                  <Txt size={11.5} weight={700} color={p.accent} numberOfLines={1} style={{ flex: 1 }}>
                    {`${note.kind === "intensive" ? "精听复述" : "句子笔记"} · ${note.episodeTitle || note.show || "未命名"}`}
                  </Txt>
                  {sameEp ? (
                    <ActionChip
                      testID={`study-note-jump-${note.id}`}
                      label="回到转写"
                      height={28}
                      onPress={() => jumpNote(note.episodeId, note.startSec)}
                    />
                  ) : (
                    <Txt size={12} weight={500} color={p.dim} testID={`study-note-other-${note.id}`}>
                      其他单集
                    </Txt>
                  )}
                  <ActionChip
                    testID={`study-note-delete-${note.id}`}
                    label="删除"
                    height={28}
                    onPress={() => {
                      removeLocalNote(note.id);
                      const copy = { ...noteDrafts() };
                      delete copy[note.id];
                      noteDrafts.set(copy);
                      showToast("已删除笔记");
                    }}
                  />
                </View>
                {note.kind === "line" && note.quote ? (
                  <View
                    role="button"
                    accessibilityLabel={`回到 ${note.quote}`}
                    testID={`study-note-quote-${note.id}`}
                    onPress={() => jumpNote(note.episodeId, note.startSec)}
                    style={{ marginTop: 6, ...pressMotion(r) } as any}
                  >
                    <Txt size={14} weight={600} color={p.ink} leading={21} numberOfLines={3}>
                      {note.quote}
                    </Txt>
                    <Txt size={11.5} weight={500} color={p.dim} style={{ marginTop: 4 }}>
                      {`${note.source} · ${clockLabel(note.startSec)}`}
                    </Txt>
                  </View>
                ) : (
                  <Txt size={11.5} weight={500} color={p.dim} style={{ marginTop: 4 }}>
                    {`${note.source || note.show} · ${clockLabel(note.startSec)}`}
                  </Txt>
                )}
                <View style={{ minHeight: 64, borderRadius: 16, paddingHorizontal: 12, paddingVertical: 8, backgroundColor: alpha(p.ink, dark ? 0.06 : 0.04), marginTop: 8 }}>
                  <Input
                    testID={`study-note-body-${note.id}`}
                    value={drafts[note.id] ?? note.body}
                    multiline
                    placeholder="写一条笔记"
                    onChange={(e: { value: string }) => {
                      noteDrafts.set({ ...noteDrafts(), [note.id]: e.value });
                      updateLocalNoteBody(note.id, e.value);
                    }}
                    style={{
                      minHeight: 52,
                      color: p.ink,
                      placeholderColor: p.dim,
                      caretColor: p.accent,
                      fontSize: 14,
                      fontWeight: 500,
                      fontFamily: r.typography.ui,
                      backgroundColor: "transparent",
                    } as any}
                  />
                </View>
              </View>
            );
          })}
        </Scroll>
      );
    };

    const renderPanel = () => {
      const tab = studyTab();
      if (tab === "vocab") return renderVocab();
      if (tab === "practice") return renderPractice();
      if (tab === "excerpts") return renderExcerpts();
      return renderNotes();
    };

    const renderExportSheet = () => (
      <SheetFrame title="导出学习资料" closeLabel="关闭导出" onClose={() => studyExportOpen.set(false)}>
        <SheetScroll testID="study-export-scroll">
          <SheetLabel text="选择内容" />
          <SheetRow
            testID="study-export-csv"
            label="生词 CSV"
            value={studyBusy() === "vocab-csv" ? "导出中…" : `${study.vocab.length} 条`}
            onPress={() => void exportVocabCsv()}
          />
          <SheetRow
            testID="study-export-excerpts"
            label="摘录 Markdown"
            value={studyBusy() === "excerpts-md" ? "导出中…" : `${excerpts.items.length} 条`}
            onPress={() => void exportExcerptMd()}
          />
          <SheetRow
            testID="study-export-kb"
            label="知识库 ZIP"
            value={studyBusy() === "kb" ? "导出中…" : "Markdown + 数据"}
            onPress={() => void exportKb()}
          />
          <InlineError text={studyExportError()} testID="study-export-error" />
        </SheetScroll>
      </SheetFrame>
    );

    return (
      <View style={{ flex: 1, backgroundColor: p.bg }}>
        <View style={{ paddingTop: Math.max(insets.top, 6) + 4 }}>
          <View style={{ flexDirection: "row", alignItems: "center", paddingLeft: 6, paddingRight: 10, height: 46 }}>
            <IconButton icon="back" label="返回" testID="study-back" onPress={back} size={40} iconSize={20} color={p.ink} />
            <Txt size={17} weight={800} color={p.ink} tracking={-0.1} style={{ flex: 1, paddingLeft: 2 }} testID="study-title">
              学习与摘录
            </Txt>
            <ActionChip testID="study-export" label="导出" height={34} onPress={() => studyExportOpen.set(true)} />
          </View>
          {renderTabs()}
        </View>
        <View style={{ flex: 1 }}>{renderPanel()}</View>
        {studyExportOpen() ? renderExportSheet() : null}
        <WordSheet />
      </View>
    );
  };
}
