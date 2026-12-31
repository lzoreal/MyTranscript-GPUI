import { Scroll, View, signal } from "nsh";
import { Input } from "nsh/base";
import { goBack, openScreen, resolvedTheme, showToast } from "../store";
import { Chip, ScreenHeader, Txt, pressMotion } from "../ui";
import { STATUS_KNOWN, cleanWord, dueLabel, Study } from "../study/srs";
import { addVocab, vocabCsv, vocabCsvFilename } from "../study/store";
import { checkCloze, cloze, dictationPct, targetWord } from "../study/practice";
import { commitExcerpts, commitStudy, copyText, currentEpisodeId, excerptStore, studyStore, transcriptDoc, transcriptMeta } from "../ai/state";
import { saveBytesFile } from "../ai/files";
import { buildKbInputFromLocal, kbMarkdownBundle, kbZip } from "../ai/kbexport";
import { WordLookupPanel, isWordLookupOpen, openWordLookup } from "./Dictionary";

const tab = signal<"words" | "practice" | "excerpts">("words");
const wordInput = signal("");
const practiceIdx = signal(0);
const clozeInput = signal("");
const dictationInput = signal("");
const checked = signal<{ cloze?: boolean | null; dictation?: number | null }>({});
const noteDrafts = signal<Record<string, string>>({});

function sanitize(s: string): string | null {
  return cleanWord(s);
}

export function StudyPage() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const active = tab();
    const study = studyStore();
    const excerpts = excerptStore();
    const now = Date.now();
    const stats = study.stats(now);
    const doc = transcriptDoc();
    const cues = doc.cues;
    const idx = Math.min(practiceIdx(), Math.max(0, cues.length - 1));
    const cue = cues[idx];
    const sentence = cue ? cue.en || cue.zh || "" : "";
    const target = sentence ? targetWord((cue?.words ?? []).map((w) => w.text), sentence) : "";
    const checkedNow = checked();
    const looking = isWordLookupOpen();

    const addWord = () => {
      const raw = wordInput();
      const next = studyStore();
      const word = cleanWord(raw);
      if (!word) {
        showToast("输入英文单词");
        return;
      }
      const meta = transcriptMeta();
      if (!addVocab(next, { word, source: "本集", episode_id: currentEpisodeId(), episode_title: meta.title }, now)) {
        showToast("已在生词本中");
        return;
      }
      commitStudy(next);
      wordInput.set("");
      showToast("已加入生词本");
    };

    const grade = (g: number) => {
      const next = studyStore();
      const due = next.dueItems(now);
      if (due.length === 0) return;
      next.review(due[0].word, g, now);
      commitStudy(next);
    };

    const markWord = (word: string, status: string | null) => {
      const next = studyStore();
      next.mark(word, status);
      commitStudy(next);
    };

    const exportCsv = async () => {
      const csv = vocabCsv(study, now);
      const ok = await saveBytesFile(vocabCsvFilename(now), csv);
      if (!ok) await copyText("生词 CSV", csv);
    };

    const exportKb = async () => {
      const input = buildKbInputFromLocal(transcriptMeta(), currentEpisodeId(), excerptStore().items, studyStore().vocab);
      const ok = await saveBytesFile("MyTranscript-知识库.zip", kbZip(input));
      if (!ok) await copyText("知识库", kbMarkdownBundle(input));
    };

    const saveNote = (id: string, value: string) => {
      noteDrafts.set({ ...noteDrafts(), [id]: value });
      const next = excerptStore();
      next.setNote(id, value);
      commitExcerpts(next);
    };

    return (
      <View style={{ flex: 1, backgroundColor: p.bg }}>
        <ScreenHeader title="学习与摘录" onBack={goBack} />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", maxWidth: 820, alignSelf: "center", paddingHorizontal: 20, paddingTop: 8, paddingBottom: 150, gap: 16 }}>
            <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
              <Chip label="生词" selected={active === "words"} testID="study-tab-words" onPress={() => tab.set("words")} />
              <Chip label="练习" selected={active === "practice"} testID="study-tab-practice" onPress={() => tab.set("practice")} />
              <Chip label="摘录" selected={active === "excerpts"} testID="study-tab-excerpts" onPress={() => tab.set("excerpts")} />
            </View>

            {looking ? <WordLookupPanel /> : null}

            {active === "words" ? (
              <View style={{ gap: 16 }}>
                <Txt size={13} tone="dim" testID="study-stats">{`生词 ${stats.total} · 已掌握 ${stats.known} · 待复习 ${stats.due} · 今日已复习 ${stats.reviewed}`}</Txt>
                <View style={{ flexDirection: "row", gap: 8 }}>
                  <Input
                    testID="study-word-input"
                    value={wordInput()}
                    placeholder="添加生词"
                    onChange={(e: { value: string }) => wordInput.set(e.value)}
                    style={{ flex: 1, height: 42, paddingHorizontal: 16, borderRadius: 999, backgroundColor: p.panel2, color: p.ink, placeholderColor: p.dim, caretColor: p.accent, fontSize: 15, fontFamily: r.typography.ui }}
                  />
                  <View role="button" accessibilityLabel="添加生词" testID="study-word-add" onPress={addWord} style={{ height: 42, paddingHorizontal: 18, borderRadius: 999, backgroundColor: p.accent, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}>
                    <Txt size={13.5} weight={600} color={p.on_accent}>添加</Txt>
                  </View>
                </View>
                {stats.due > 0 ? (
                  <View style={{ gap: 8 }}>
                    <Txt size={12.5} tone="muted">待复习</Txt>
                    <Txt size={20} weight={700} testID="study-due-word">{study.dueItems(now)[0].word}</Txt>
                    <Txt size={14} tone="soft">{study.dueItems(now)[0].meaning || study.dueItems(now)[0].example}</Txt>
                    <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
                      {["重来", "困难", "良好", "简单"].map((label, g) => (
                        <Chip label={label} testID={`study-grade-${g}`} onPress={() => grade(g)} />
                      ))}
                    </View>
                  </View>
                ) : (
                  <Txt size={13} tone="muted" testID="study-no-due">今天已清空</Txt>
                )}
                <View style={{ gap: 10 }}>
                  {study.vocab.length === 0 ? <Txt size={13.5} tone="muted" testID="study-empty">还没有生词</Txt> : null}
                  {study.vocab.map((v) => (
                    <View style={{ flexDirection: "row", alignItems: "center", gap: 10, paddingVertical: 6 }} testID={`study-vocab-${cleanWord(v.word)}`}>
                      <View style={{ flex: 1, gap: 2 }}>
                        <View role="button" accessibilityLabel={`查词 ${v.word}`} testID={`study-vocab-open-${cleanWord(v.word)}`} onPress={() => openWordLookup(v.word, v.example)} style={{ alignSelf: "flex-start" }}>
                          <Txt size={15} weight={600}>{v.word}</Txt>
                        </View>
                        <Txt size={12.5} tone="muted">{v.meaning || v.example || "—"}</Txt>
                      </View>
                      <Txt size={12} tone="dim">{Study.statusLabel(v.status)} · {dueLabel(v.due, now)}</Txt>
                      <View role="button" accessibilityLabel="标记已掌握" testID={`study-known-${cleanWord(v.word)}`} onPress={() => markWord(v.word, STATUS_KNOWN)} style={{ paddingHorizontal: 8, height: 26, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }} >
                        <Txt size={11.5} weight={600} tone="muted">掌握</Txt>
                      </View>
                    </View>
                  ))}
                </View>
                <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
                  <View role="button" accessibilityLabel="导出 CSV" testID="study-export-csv" onPress={() => void exportCsv()} style={{ height: 32, paddingHorizontal: 12, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}>
                    <Txt size={12.5} weight={600} tone="soft">导出 CSV</Txt>
                  </View>
                  <View role="button" accessibilityLabel="导出知识库" testID="study-export-kb" onPress={() => void exportKb()} style={{ height: 32, paddingHorizontal: 12, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}>
                    <Txt size={12.5} weight={600} tone="soft">导出知识库</Txt>
                  </View>
                </View>
              </View>
            ) : null}

            {active === "practice" ? (
              <View style={{ gap: 14 }}>
                <Txt size={12.5} tone="dim" testID="study-practice-pos">{`第 ${idx + 1} / ${cues.length} 句`}</Txt>
                <Txt size={18} weight={700} leading={27} testID="study-practice-cloze">{cloze(sentence, target)}</Txt>
                <Input
                  testID="study-practice-input"
                  value={clozeInput()}
                  placeholder="填入空缺的词"
                  onChange={(e: { value: string }) => { clozeInput.set(e.value); checked.set({ ...checked(), cloze: null }); }}
                  style={{ height: 42, paddingHorizontal: 16, borderRadius: 999, backgroundColor: p.panel2, color: p.ink, placeholderColor: p.dim, caretColor: p.accent, fontSize: 15, fontFamily: r.typography.ui }}
                />
                <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
                  <View role="button" accessibilityLabel="检查填空" testID="study-practice-check" onPress={() => checked.set({ ...checked(), cloze: checkCloze(clozeInput(), target) })} style={{ height: 32, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.accent, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}>
                    <Txt size={12.5} weight={600} color={p.on_accent}>检查</Txt>
                  </View>
                  <View role="button" accessibilityLabel="下一句" testID="study-practice-next" onPress={() => { practiceIdx.set((idx + 1) % Math.max(1, cues.length)); clozeInput.set(""); dictationInput.set(""); checked.set({}); }} style={{ height: 32, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}>
                    <Txt size={12.5} weight={600} tone="soft">下一句</Txt>
                  </View>
                </View>
                {checkedNow.cloze === true ? <Txt size={13.5} tone="accent" testID="study-practice-result">正确</Txt> : null}
                {checkedNow.cloze === false ? <Txt size={13.5} tone="danger" testID="study-practice-result">再试一次</Txt> : null}

                <View style={{ gap: 8, marginTop: 8 }}>
                  <Txt size={12.5} tone="muted">听写</Txt>
                  <Input
                    testID="study-dictation-input"
                    value={dictationInput()}
                    placeholder="听写这一句"
                    onChange={(e: { value: string }) => dictationInput.set(e.value)}
                    style={{ height: 42, paddingHorizontal: 16, borderRadius: 999, backgroundColor: p.panel2, color: p.ink, placeholderColor: p.dim, caretColor: p.accent, fontSize: 15, fontFamily: r.typography.ui }}
                  />
                  <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
                    <View role="button" accessibilityLabel="批改听写" testID="study-dictation-check" onPress={() => checked.set({ ...checked(), dictation: dictationPct(dictationInput(), sentence) })} style={{ height: 32, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}>
                      <Txt size={12.5} weight={600} tone="soft">批改</Txt>
                    </View>
                    {checkedNow.dictation !== null && checkedNow.dictation !== undefined ? (
                      <Txt size={13.5} tone="accent" testID="study-dictation-result">{`${checkedNow.dictation}%`}</Txt>
                    ) : null}
                  </View>
                </View>
              </View>
            ) : null}

            {active === "excerpts" ? (
              <View style={{ gap: 12 }}>
                <Txt size={13} tone="dim" testID="study-excerpt-count">{`摘录 ${excerpts.items.length} 条`}</Txt>
                {excerpts.items.length === 0 ? (
                  <View style={{ gap: 10 }}>
                    <Txt size={13.5} tone="muted" testID="study-excerpt-empty">还没有摘录</Txt>
                    <View role="button" accessibilityLabel="打开转写" testID="study-open-transcript" onPress={() => openScreen("transcript")} style={{ alignSelf: "flex-start", height: 32, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}>
                      <Txt size={12.5} weight={600} tone="soft">打开转写</Txt>
                    </View>
                  </View>
                ) : null}
                {excerpts.items.map((ex) => (
                  <View style={{ gap: 6, paddingVertical: 8 }} testID={`study-excerpt-${ex.id}`}>
                    <Txt size={12} tone="dim">{`${ex.show || "未分组"} · ${ex.episodeTitle}`}</Txt>
                    <Txt size={14.5} leading={22} tone="soft">{ex.text}</Txt>
                    <Input
                      testID={`study-excerpt-note-${ex.id}`}
                      value={noteDrafts()[ex.id] ?? ex.note}
                      placeholder="备注"
                      onChange={(e: { value: string }) => saveNote(ex.id, e.value)}
                      style={{ height: 36, paddingHorizontal: 14, borderRadius: 12, backgroundColor: p.panel2, color: p.ink, placeholderColor: p.dim, caretColor: p.accent, fontSize: 13, fontFamily: r.typography.ui }}
                    />
                    <View style={{ flexDirection: "row", gap: 8 }}>
                      <View role="button" accessibilityLabel="删除摘录" testID={`study-excerpt-delete-${ex.id}`} onPress={() => { const next = excerptStore(); next.remove(ex.id); commitExcerpts(next); }} style={{ height: 28, paddingHorizontal: 10, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}>
                        <Txt size={11.5} weight={600} tone="muted">删除</Txt>
                      </View>
                    </View>
                  </View>
                ))}
                {excerpts.items.length > 0 ? (
                  <View role="button" accessibilityLabel="复制摘录" testID="study-excerpt-copy" onPress={() => void copyText("摘录", excerpts.markdown())} style={{ alignSelf: "flex-start", height: 32, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}>
                    <Txt size={12.5} weight={600} tone="soft">复制 Markdown</Txt>
                  </View>
                ) : null}
              </View>
            ) : null}
          </View>
        </Scroll>
      </View>
    );
  };
}
