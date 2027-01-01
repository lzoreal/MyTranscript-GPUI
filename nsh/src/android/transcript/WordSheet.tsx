// Android word lookup bottom sheet: AI / dictionary lookup, editable meaning, three-state vocab chips.

import { Input } from "nsh/base";
import { View, openUrl, signal } from "nsh";
import { Clipboard } from "nsh";
import { resolvedTheme, showToast } from "../../store";
import { Txt, pressMotion } from "../../ui";
import { alpha, luminance } from "../../theme/color";
import { Study, cleanWord, STATUS_IGNORED, STATUS_KNOWN, STATUS_LEARNING } from "../../study/srs";
import { addVocab } from "../../study/store";
import { createHttpChatClient, provider, type ChatClient } from "../../ai/llm";
import { aiLookup, meaningOf, smartLookup, splitWordTokens, type Entry } from "../../transcript/word";
import { commitStudy, currentEpisodeId, settings, studyStore, transcriptMeta } from "../../ai/state";
import { ActionChip, InlineError, SheetFrame, SheetScroll } from "./AndroidUi";
import { dictionaryUrl, wordFormHint } from "./transcriptState";
import { lookupSystemDictionary } from "../../platform/android";

export interface WordTarget {
  word: string;
  rawWord: string;
  contextEn: string;
  contextZh: string;
  episodeId: string;
  episodeTitle: string;
  show: string;
  startSec: number;
}

const target = signal<WordTarget | null>(null);
const draft = signal("");
const lookupBusy = signal(false);
const aiBusy = signal(false);
const lookupError = signal<string | null>(null);
const aiError = signal<string | null>(null);
const lookedUp = signal<Entry | null>(null);
let lookupSeq = 0;
let lookupAbort: AbortController | null = null;
let aiAbort: AbortController | null = null;

export function closeWordSheet(): void {
  lookupSeq++;
  lookupAbort?.abort();
  aiAbort?.abort();
  lookupAbort = null;
  aiAbort = null;
  target.set(null);
  draft.set("");
  lookupBusy.set(false);
  aiBusy.set(false);
  lookupError.set(null);
  aiError.set(null);
  lookedUp.set(null);
}

function chatClientOrError(): ChatClient | null {
  const cfg = settings().llm;
  if (!cfg.key.trim()) return null;
  if (cfg.provider === "custom" && !cfg.endpoint.trim()) return null;
  return createHttpChatClient(cfg);
}

function existingVocab(word: string) {
  const key = cleanWord(word);
  if (!key) return null;
  return studyStore().vocab.find((v) => cleanWord(v.word) === key) ?? null;
}

export function openWordSheet(
  rawWord: string,
  opts: { contextEn?: string; contextZh?: string; episodeId?: string; episodeTitle?: string; show?: string; startSec?: number } = {},
): void {
  const word = cleanWord(rawWord);
  if (!word) {
    showToast("不是英文单词");
    return;
  }
  const token = ++lookupSeq;
  lookupAbort?.abort();
  aiAbort?.abort();
  aiAbort = null;
  const meta = transcriptMeta();
  const nextTarget: WordTarget = {
    word,
    rawWord,
    contextEn: opts.contextEn ?? "",
    contextZh: opts.contextZh ?? "",
    episodeId: opts.episodeId ?? currentEpisodeId(),
    episodeTitle: opts.episodeTitle ?? meta.title,
    show: opts.show ?? meta.show,
    startSec: opts.startSec ?? 0,
  };
  target.set(nextTarget);
  const existing = existingVocab(word);
  draft.set(existing?.meaning ?? "");
  lookupBusy.set(false);
  aiBusy.set(false);
  lookupError.set(null);
  aiError.set(null);
  lookedUp.set(null);
  if (existing && existing.meaning.trim()) return;
  // Auto lookup: AI when configured, public dictionary otherwise.
  lookupBusy.set(true);
  const abort = new AbortController();
  lookupAbort = abort;
  void smartLookup(word, nextTarget.contextEn, chatClientOrError(), settings().studyTarget, undefined, abort.signal)
    .then((entry) => {
      if (token !== lookupSeq) return;
      lookedUp.set(entry);
      if (!draft().trim()) draft.set(meaningOf(entry));
    })
    .catch((e: any) => {
      if (token !== lookupSeq || abort.signal.aborted) return;
      lookupError.set(`查词失败：${e?.message ?? String(e)}`);
    })
    .finally(() => {
      if (lookupAbort === abort) lookupAbort = null;
      if (token === lookupSeq) lookupBusy.set(false);
    });
}

function saveWord(): void {
  const t = target();
  if (!t) return;
  const meaning = draft().trim();
  if (!meaning) {
    showToast("先写一句释义");
    return;
  }
  const entry = lookedUp();
  const next = Study.fromJSON(JSON.parse(JSON.stringify(studyStore())));
  const key = cleanWord(t.word);
  const existing = next.vocab.find((v) => cleanWord(v.word) === key);
  if (existing) {
    existing.meaning = meaning;
    if (entry?.phonetic && !existing.phonetic) existing.phonetic = entry.phonetic;
    commitStudy(next);
    showToast("已更新释义");
  } else {
    const ok = addVocab(
      next,
      {
        word: t.word,
        phonetic: entry?.phonetic ?? "",
        meaning,
        example: entry?.example || t.contextEn,
        example_zh: entry?.example_zh || t.contextZh,
        source: entry?.ai ? "AI 查词" : entry ? "词典" : "手动释义",
        episode_id: t.episodeId,
        episode_title: t.episodeTitle,
        start: t.startSec,
      },
      Date.now(),
    );
    if (!ok) {
      showToast("已在生词本中");
      return;
    }
    commitStudy(next);
    showToast("已加入生词本");
  }
}

function setWordStatus(status: string): void {
  const t = target();
  if (!t) return;
  const next = Study.fromJSON(JSON.parse(JSON.stringify(studyStore())));
  next.mark(t.word, status);
  commitStudy(next);
  showToast(Study.statusLabel(status));
}

function removeWord(): void {
  const t = target();
  if (!t) return;
  const key = cleanWord(t.word);
  const next = Study.fromJSON(JSON.parse(JSON.stringify(studyStore())));
  next.vocab = next.vocab.filter((v) => cleanWord(v.word) !== key);
  next.mark(t.word, null);
  commitStudy(next);
  showToast("已移出生词本");
  closeWordSheet();
}

function lookupWithAi(): void {
  const t = target();
  if (!t) return;
  const client = chatClientOrError();
  const label = provider(settings().llm.provider)?.label ?? "在线模型";
  if (!client) {
    aiError.set(`未配置 ${label}`);
    return;
  }
  if (aiBusy()) return;
  aiBusy.set(true);
  aiError.set(null);
  const token = lookupSeq;
  aiAbort?.abort();
  const abort = new AbortController();
  aiAbort = abort;
  void aiLookup(t.word, t.contextEn, client, settings().studyTarget, abort.signal)
    .then((entry) => {
      if (token !== lookupSeq) return;
      lookedUp.set(entry);
      draft.set(meaningOf(entry));
    })
    .catch((e: any) => {
      if (token !== lookupSeq || abort.signal.aborted) return;
      aiError.set(`AI 释义失败：${e?.message ?? String(e)}`);
    })
    .finally(() => {
      if (aiAbort === abort) aiAbort = null;
      if (token === lookupSeq) aiBusy.set(false);
    });
}

export function WordSheet() {
  return () => {
    const t = target();
    if (!t) return <View />;
    const r = resolvedTheme();
    const p = r.palette;
    const dark = luminance(p.bg) < 0.5;
    const entry = lookedUp();
    const existing = existingVocab(t.word);
    const aiLabel = provider(settings().llm.provider)?.label ?? "在线模型";
    const aiConfigured = !!settings().llm.key.trim();
    return (
      <SheetFrame title="查词" closeLabel="关闭查词" onClose={closeWordSheet}>
        <SheetScroll testID="word-sheet-scroll">
          <View style={{ paddingHorizontal: 20, paddingBottom: 12 }}>
            <Txt size={25} weight={700} color={p.ink} tracking={-0.2} testID="word-sheet-word">
              {t.word}
            </Txt>
            {entry?.phonetic ? (
              <Txt size={13} weight={500} color={p.muted} testID="word-sheet-phonetic" style={{ marginTop: 4 }}>
                {entry.phonetic}
              </Txt>
            ) : null}
            {(() => {
              const hint = entry?.hint || wordFormHint(t.word);
              return hint ? (
                <Txt size={12} weight={500} color={p.muted} style={{ marginTop: 4 }} testID="word-form-hint">
                  {`词形提示：${hint}`}
                </Txt>
              ) : null;
            })()}
            {t.contextEn ? (
              <View style={{ marginTop: 12, borderRadius: 18, paddingHorizontal: 14, paddingVertical: 11, backgroundColor: alpha(p.ink, dark ? 0.06 : 0.04), gap: 4 }}>
                <Txt size={15} weight={600} color={p.ink} leading={21} numberOfLines={4}>
                  {t.contextEn}
                </Txt>
                {t.contextZh ? (
                  <Txt size={12.5} weight={500} color={p.muted} leading={18} numberOfLines={3}>
                    {t.contextZh}
                  </Txt>
                ) : null}
              </View>
            ) : null}
            <View style={{ flexDirection: "row", alignItems: "center", gap: 8, marginTop: 10, flexWrap: "wrap" }}>
              <ActionChip
                testID="word-ai"
                label={aiBusy() ? "AI 释义中…" : `用 ${aiLabel} 释义`}
                onPress={lookupWithAi}
              />
              <ActionChip
                testID="word-copy"
                label="复制单词"
                onPress={() => {
                  void Clipboard.writeText(t.word);
                  showToast("已复制");
                }}
              />
              <ActionChip
                testID="word-web-dict"
                label="网页词典"
                onPress={() => {
                  void (async () => {
                    const native = await lookupSystemDictionary(t.word);
                    if (native?.opened) return;
                    try {
                      const res = await openUrl(dictionaryUrl(t.word));
                      if (!res?.opened) showToast("无法打开浏览器");
                    } catch {
                      showToast("无法打开浏览器");
                    }
                  })();
                }}
              />
            </View>
            {!aiConfigured ? (
              <Txt size={12} weight={500} color={p.muted} style={{ marginTop: 6 }}>
                {`未配置 ${aiLabel}，已使用词典释义`}
              </Txt>
            ) : null}
            {lookupBusy() ? (
              <Txt size={12.5} weight={500} color={p.muted} style={{ marginTop: 8 }}>
                正在查词
              </Txt>
            ) : null}
            <InlineError text={lookupError()} testID="word-lookup-error" />
            {aiBusy() ? (
              <Txt size={12.5} weight={500} color={p.muted} style={{ marginTop: 8 }}>
                {`正在用 ${aiLabel} 释义`}
              </Txt>
            ) : null}
            <InlineError text={aiError()} testID="word-ai-error" />
            {entry && entry.senses.length > 0 ? (
              <View style={{ marginTop: 10, gap: 4 }}>
                <Txt size={11.5} weight={700} color={p.dim} tracking={1.2}>
                  {entry.ai ? "AI 释义" : "词典释义"}
                </Txt>
                {entry.senses.map((s, i) => (
                  <Txt size={13.5} leading={20} weight={500} color={p.soft} testID={`word-sense-${i}`}>
                    {`${s.pos ? `${s.pos}. ` : ""}${s.defs.join("；")}`}
                  </Txt>
                ))}
                {entry.example ? (
                  <Txt size={12.5} leading={19} color={p.muted} style={{ marginTop: 2 }}>
                    {entry.example}
                  </Txt>
                ) : null}
                {entry.example_zh ? (
                  <Txt size={12} leading={18} color={p.dim}>
                    {entry.example_zh}
                  </Txt>
                ) : null}
              </View>
            ) : null}
            <Txt size={11.5} weight={700} color={p.muted} tracking={1.3} style={{ marginTop: 14, marginBottom: 6 }}>
              释义 / 笔记
            </Txt>
            <View
              style={{
                minHeight: 76,
                borderRadius: 18,
                paddingHorizontal: 14,
                paddingVertical: 10,
                backgroundColor: alpha(p.ink, dark ? 0.06 : 0.04),
              }}
            >
              <Input
                testID="word-meaning-input"
                value={draft()}
                multiline
                placeholder="写一句自己的释义"
                onChange={(e: { value: string }) => draft.set(e.value)}
                style={{
                  minHeight: 58,
                  color: p.ink,
                  placeholderColor: p.dim,
                  caretColor: p.accent,
                  fontSize: 15,
                  fontWeight: 500,
                  fontFamily: r.typography.ui,
                  backgroundColor: "transparent",
                } as any}
              />
            </View>
            <View
              role="button"
              accessibilityLabel={existing ? "更新释义" : "加入生词本"}
              testID="word-save"
              onPress={saveWord}
              style={{
                height: 48,
                borderRadius: 24,
                marginTop: 12,
                alignItems: "center",
                justifyContent: "center",
                backgroundColor: p.accent,
                ...pressMotion(r),
              } as any}
              activeStyle={{ opacity: 0.82, transform: [{ scale: 0.98 }] } as any}
            >
              <Txt size={15} weight={700} color={p.on_accent}>
                {existing ? "更新释义" : "加入生词本"}
              </Txt>
            </View>
            {existing ? (
              <View style={{ flexDirection: "row", gap: 8, marginTop: 10, flexWrap: "wrap" }}>
                {[
                  [STATUS_LEARNING, "学习中"],
                  [STATUS_KNOWN, "已掌握"],
                  [STATUS_IGNORED, "已忽略"],
                ].map(([status, label]) => (
                  <ActionChip
                    testID={`word-status-${status}`}
                    label={label}
                    selected={existing.status === status}
                    onPress={() => setWordStatus(status)}
                  />
                ))}
              </View>
            ) : null}
            {existing ? (
              <View
                role="button"
                accessibilityLabel="移出生词本"
                testID="word-remove"
                onPress={removeWord}
                style={{
                  height: 42,
                  borderRadius: 21,
                  marginTop: 8,
                  alignItems: "center",
                  justifyContent: "center",
                  backgroundColor: alpha(p.ink, 0.09),
                  ...pressMotion(r),
                } as any}
                activeStyle={{ opacity: 0.7 } as any}
              >
                <Txt size={13.5} weight={600} color={p.soft}>
                  移出生词本
                </Txt>
              </View>
            ) : null}
          </View>
        </SheetScroll>
      </SheetFrame>
    );
  };
}

/** Render an English sentence as lookup-pressable tokens (shared splitWordTokens). */
export function LookupTokens(props: { text: string; contextEn: string; contextZh: string; episodeId: string; episodeTitle: string; show: string; startSec: number }) {
  return () => {
    const p = resolvedTheme().palette;
    return (
      <View style={{ flexDirection: "row", flexWrap: "wrap", alignItems: "center" }}>
        {splitWordTokens(props.text).map((tok, j) =>
          tok.word ? (
            <View
              role="button"
              accessibilityLabel={`查词 ${tok.word}`}
              onPress={() =>
                openWordSheet(tok.word!, {
                  contextEn: props.contextEn,
                  contextZh: props.contextZh,
                  episodeId: props.episodeId,
                  episodeTitle: props.episodeTitle,
                  show: props.show,
                  startSec: props.startSec,
                })
              }
              style={{ marginRight: 1 }}
            >
              <Txt size={14.5} leading={21} weight={600} color={p.soft}>
                {tok.text}
              </Txt>
            </View>
          ) : (
            <Txt size={14.5} leading={21} color={p.soft}>
              {tok.text}
            </Txt>
          ),
        )}
      </View>
    );
  };
}
