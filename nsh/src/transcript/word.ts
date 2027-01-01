// Word lookup: dictionary parse + AI context lookup with injectable transport (ported from src/word.rs + ai_extra.rs).

import { fetchTransport, requestWithAbort, type HttpTransport } from "../ai/http";
import { extractJson, type ChatClient } from "../ai/llm";
import { cleanWord } from "../study/srs";

export interface Sense { pos: string; defs: string[] }
export interface Entry {
  word: string;
  phonetic: string;
  senses: Sense[];
  ai: boolean;
  example: string;
  example_zh: string;
  /** Form hint shown even before/without a dictionary definition (aligns legacy VocabStore.fallbackMeaning). */
  hint?: string;
}

/** Legacy VocabStore.fallbackMeaning: suffix-based form hint, never a fabricated definition. */
export function fallbackMeaning(word: string): string {
  const w = word.trim().toLowerCase();
  if (!w) return "";
  if (w.endsWith("ing") && w.length > 4) return "疑似 -ing 形式，可结合原句判断词义";
  if (w.endsWith("ed") && w.length > 3) return "疑似 -ed 过去式/过去分词形式";
  if (w.endsWith("s") && !w.endsWith("ss") && w.length > 4) return "疑似复数或第三人称单数形式";
  if (w.endsWith("ly") && w.length > 4) return "疑似 -ly 副词形式";
  return "";
}

export function meaningOf(entry: Entry): string {
  for (const s of entry.senses) for (const d of s.defs) return d;
  return "";
}

export function wordCacheKey(word: string): string {
  return `word:${word}`;
}

/** Parse dictionaryapi.dev response (max 4 senses × 2 defs). */
export function parseDictionary(word: string, body: string): Entry {
  let v: any;
  try {
    v = JSON.parse(body);
  } catch {
    throw new Error("词典响应不是 JSON");
  }
  if (!Array.isArray(v) || v.length === 0 || !v[0] || typeof v[0] !== "object") throw new Error("词典没有返回词条");
  const first = v[0];
  let phonetic = typeof first.phonetic === "string" ? first.phonetic.trim() : "";
  if (!phonetic && Array.isArray(first.phonetics)) {
    for (const p of first.phonetics) if (typeof p?.text === "string" && p.text.trim()) { phonetic = p.text.trim(); break; }
  }
  const senses: Sense[] = [];
  for (const m of Array.isArray(first.meanings) ? first.meanings : []) {
    if (senses.length >= 4) break;
    const pos = typeof m?.partOfSpeech === "string" ? m.partOfSpeech.trim() : "";
    const defs: string[] = [];
    for (const d of Array.isArray(m?.definitions) ? m.definitions : []) {
      const text = typeof d?.definition === "string" ? d.definition.trim() : "";
      if (text) defs.push(text);
      if (defs.length >= 2) break;
    }
    if (defs.length) senses.push({ pos, defs });
  }
  return { word, phonetic, senses, ai: false, example: "", example_zh: "", hint: fallbackMeaning(word) };
}

export async function lookupDictionary(word: string, transport: HttpTransport = fetchTransport(), signal?: AbortSignal): Promise<Entry> {
  const w = cleanWord(word);
  if (!w) throw new Error("不是英文单词");
  const res = await requestWithAbort(
    transport,
    { method: "GET", url: `https://api.dictionaryapi.dev/api/v2/entries/en/${encodeURIComponent(w)}` },
    signal,
  );
  if (res.status === 404) throw new Error("查不到这个词（离线词典源不可用）。");
  if (res.status >= 400) throw new Error(`查词请求失败（${res.status}）`);
  return parseDictionary(w, res.body);
}

function cleanPos(s: string): string {
  const t = s.trim().replace(/\.+$/, "").toLowerCase();
  const head = t.split(/[(\/ ]/)[0].trim();
  return Array.from(head).length <= 16 ? head : "";
}

export function wordSystem(lang: string): string {
  return `You are a concise bilingual learner dictionary for an English podcast learner. Explain ONE English word in ${lang}. Return ONLY a JSON object, no markdown fences: {"phonetic": string (IPA without slashes, may be empty), "senses": [{"pos": short lowercase part of speech such as noun/verb/adj, "defs": [string in ${lang}, max 2 short definitions per sense]}], "example": one short natural English example sentence (may reuse the given context), "example_zh": that example translated into ${lang}}. Give 1-3 senses ordered by how the word is used in the provided context; merge near duplicates. Definitions must be accurate and tailored to the context, not copied from a full dictionary.`;
}

export function wordUser(word: string, context: string): string {
  return context.trim() ? `Word: ${word}\nContext sentence: ${context.trim()}` : `Word: ${word}`;
}

/** Parse AI word JSON; accepts `senses` or `meanings`. Returns null on unusable output. */
export function parseAiWord(text: string): { phonetic: string; senses: Sense[]; example: string; example_zh: string } | null {
  const raw = extractJson(text);
  if (!raw) return null;
  let v: any;
  try {
    v = JSON.parse(raw);
  } catch {
    return null;
  }
  if (v?.ai === false) return null;
  const phonetic = typeof v?.phonetic === "string" ? v.phonetic.trim().replace(/^\/+|\/+$/g, "") : "";
  const arr = Array.isArray(v?.senses) ? v.senses : Array.isArray(v?.meanings) ? v.meanings : [];
  const senses: Sense[] = [];
  for (const item of arr) {
    if (senses.length >= 4) break;
    const pos = cleanPos(typeof item?.pos === "string" ? item.pos : typeof item?.partOfSpeech === "string" ? item.partOfSpeech : "");
    const defs: string[] = [];
    const rawDefs = item?.defs ?? item?.definitions;
    if (Array.isArray(rawDefs)) {
      for (const d of rawDefs) {
        if (defs.length >= 2) break;
        const s = typeof d === "string" ? d.trim() : typeof d?.definition === "string" ? d.definition.trim() : "";
        if (s) defs.push(s);
      }
    }
    if (defs.length) senses.push({ pos, defs });
  }
  if (senses.length === 0) return null;
  return {
    phonetic,
    senses,
    example: typeof v?.example === "string" ? v.example.trim() : "",
    example_zh: typeof v?.example_zh === "string" ? v.example_zh.trim() : typeof v?.exampleZh === "string" ? v.exampleZh.trim() : "",
  };
}

export async function aiLookup(word: string, context: string, client: ChatClient, lang: string, signal?: AbortSignal): Promise<Entry> {
  const raw = await client.chat(wordSystem(lang), wordUser(word, context), signal ? { signal } : undefined);
  const w = parseAiWord(raw);
  if (!w) throw new Error("AI 查词没有返回可用的释义。");
  return {
    word,
    phonetic: w.phonetic ? `/${w.phonetic}/` : "",
    senses: w.senses,
    ai: true,
    example: w.example,
    example_zh: w.example_zh,
    hint: fallbackMeaning(word),
  };
}

/** AI first when configured, fall back to the public dictionary. */
export async function smartLookup(
  word: string,
  context: string,
  client: ChatClient | null,
  lang: string,
  transport: HttpTransport = fetchTransport(),
  signal?: AbortSignal,
): Promise<Entry> {
  if (client) {
    try {
      return await aiLookup(word, context, client, lang, signal);
    } catch (aiErr: any) {
      if (signal?.aborted) throw aiErr;
      try {
        return await lookupDictionary(word, transport, signal);
      } catch (dictErr: any) {
        throw new Error(`AI：${aiErr?.message ?? aiErr}；词典：${dictErr?.message ?? dictErr}`);
      }
    }
  }
  return lookupDictionary(word, transport, signal);
}

export interface WordToken {
  text: string;
  /** cleaned lookup word when this token is clickable, else null */
  word: string | null;
}

/** Split a sentence into plain runs and clickable English word tokens. */
export function splitWordTokens(text: string): WordToken[] {
  const out: WordToken[] = [];
  const re = /[A-Za-z][A-Za-z'\u2019-]*/g;
  let last = 0;
  let m: RegExpExecArray | null;
  while ((m = re.exec(text)) !== null) {
    if (m.index > last) out.push({ text: text.slice(last, m.index), word: null });
    const w = cleanWord(m[0]);
    out.push({ text: m[0], word: w || null });
    last = m.index + m[0].length;
  }
  if (last < text.length) out.push({ text: text.slice(last), word: null });
  if (out.length === 0 && text) out.push({ text, word: null });
  return out;
}
