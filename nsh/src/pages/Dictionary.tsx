// Word dictionary lookup panel shared by transcript lines and the study vocab list.

import { View, signal } from "nsh";
import { resolvedTheme, showToast } from "../store";
import { Txt, pressMotion } from "../ui";
import { cleanWord } from "../study/srs";
import { addVocab } from "../study/store";
import { createHttpChatClient } from "../ai/llm";
import { fallbackMeaning, meaningOf, smartLookup, splitWordTokens, type Entry } from "../transcript/word";
import { commitStudy, currentEpisodeId, settings, studyStore, transcriptMeta } from "../ai/state";

const lookupWord = signal<string | null>(null);
const lookupContext = signal("");
const lookupEntry = signal<Entry | null>(null);
const lookupError = signal<string | null>(null);
const lookupBusy = signal(false);
let lookupSeq = 0;
let lookupAbort: AbortController | null = null;

function chatClientOrNull() {
  const s = settings().llm;
  if (!s.key.trim()) return null;
  if (s.provider === "custom" && !s.endpoint.trim()) return null;
  return createHttpChatClient(s);
}

/** Look up an English word with AI (when configured) or the public dictionary. */
export function openWordLookup(rawWord: string, context = ""): void {
  const word = cleanWord(rawWord);
  if (!word) {
    showToast("不是英文单词");
    return;
  }
  const token = ++lookupSeq;
  lookupAbort?.abort();
  const abort = new AbortController();
  lookupAbort = abort;
  lookupWord.set(word);
  lookupContext.set(context);
  lookupEntry.set(null);
  lookupError.set(null);
  lookupBusy.set(true);
  const cfg = settings();
  void smartLookup(word, context, chatClientOrNull(), cfg.studyTarget, undefined, abort.signal)
    .then((entry) => {
      if (token !== lookupSeq) return;
      lookupEntry.set(entry);
    })
    .catch((e: any) => {
      if (token !== lookupSeq || abort.signal.aborted) return;
      lookupError.set(e?.message ?? String(e));
    })
    .finally(() => {
      if (lookupAbort === abort) lookupAbort = null;
      if (token === lookupSeq) lookupBusy.set(false);
    });
}

export function closeWordLookup(): void {
  lookupSeq++;
  lookupAbort?.abort();
  lookupAbort = null;
  lookupWord.set(null);
  lookupContext.set("");
  lookupEntry.set(null);
  lookupError.set(null);
  lookupBusy.set(false);
}

export function isWordLookupOpen(): boolean {
  return lookupWord() !== null;
}

function addEntryToVocab(): void {
  const entry = lookupEntry();
  if (!entry) return;
  const word = cleanWord(entry.word);
  const meaning = meaningOf(entry);
  if (!word || !meaning) return;
  const next = studyStore();
  const meta = transcriptMeta();
  const ok = addVocab(
    next,
    {
      word,
      phonetic: entry.phonetic,
      meaning,
      example: entry.example,
      example_zh: entry.example_zh,
      source: entry.ai ? "AI 查词" : "词典",
      episode_id: currentEpisodeId(),
      episode_title: meta.title,
      start: 0,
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

export function WordLookupPanel() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const word = lookupWord();
    const entry = lookupEntry();
    const err = lookupError();
    if (!word) return <View />;
    return (
      <View testID="word-panel" style={{ gap: 8, paddingVertical: 10, paddingHorizontal: 14, borderRadius: 16, backgroundColor: p.panel2 }}>
        <View style={{ flexDirection: "row", alignItems: "center", gap: 10 }}>
          <Txt size={17} weight={700} testID="word-panel-title">{word}</Txt>
          {entry?.phonetic ? <Txt size={13} font="mono" tone="dim" testID="word-phonetic">{entry.phonetic}</Txt> : null}
          <View style={{ flex: 1 }} />
          <View
            role="button"
            accessibilityLabel="关闭词典"
            testID="word-panel-close"
            onPress={closeWordLookup}
            style={{ height: 28, paddingHorizontal: 10, borderRadius: 999, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
          >
            <Txt size={12} weight={600} tone="muted">关闭</Txt>
          </View>
        </View>
        {(() => {
          const hint = entry?.hint || fallbackMeaning(word);
          return hint ? <Txt size={12.5} tone="muted" testID="word-form-hint">{`词形提示：${hint}`}</Txt> : null;
        })()}
        {lookupBusy() ? <Txt size={13} tone="muted" testID="word-loading">查询中</Txt> : null}
        {err ? <Txt size={13} tone="danger" testID="word-error">{err}</Txt> : null}
        {entry ? (
          <View style={{ gap: 6 }}>
            <Txt size={11.5} tone="dim" testID="word-source">{entry.ai ? "AI 释义" : "词典释义"}</Txt>
            {entry.senses.map((s, i) => (
              <Txt size={14} leading={21} tone="soft" testID={`word-sense-${i}`}>{`${s.pos ? `${s.pos}. ` : ""}${s.defs.join("；")}`}</Txt>
            ))}
            {entry.example ? <Txt size={13} leading={20} tone="soft" testID="word-example">{entry.example}</Txt> : null}
            {entry.example_zh ? <Txt size={12.5} leading={19} tone="muted" testID="word-example-zh">{entry.example_zh}</Txt> : null}
            <View
              role="button"
              accessibilityLabel="加入生词本"
              testID="word-add-vocab"
              onPress={addEntryToVocab}
              style={{ alignSelf: "flex-start", height: 30, paddingHorizontal: 12, borderRadius: 999, backgroundColor: p.accent, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
            >
              <Txt size={12.5} weight={600} color={p.on_accent}>加入生词本</Txt>
            </View>
          </View>
        ) : null}
      </View>
    );
  };
}

/** Render a sentence as inline tokens; English words are pressable for lookup. */
export function WordTokens(props: { text: string; context?: string; testIDPrefix: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View style={{ flexDirection: "row", flexWrap: "wrap", alignItems: "center" }}>
        {splitWordTokens(props.text).map((tok, j) =>
          tok.word ? (
            <View
              role="button"
              accessibilityLabel={`查词 ${tok.word}`}
              testID={`${props.testIDPrefix}-${j}`}
              onPress={() => openWordLookup(tok.word!, props.context ?? props.text)}
              style={{ marginRight: 1 }}
            >
              <Txt size={14.5} leading={21} weight={600} tone="soft">{tok.text}</Txt>
            </View>
          ) : (
            <Txt size={14.5} leading={21} tone="soft">{tok.text}</Txt>
          ),
        )}
      </View>
    );
  };
}
