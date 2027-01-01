// Local persistence helpers for study/AI state (ported in spirit from study_store.rs):
// cache keys, settings JSON, storage adapter, LRU cache, vocab CSV export.

import type { LlmConfig } from "../ai/llm";
import { DEFAULT_LLM_CONFIG } from "../ai/llm";
import type { TranslateConfig } from "../transcript/translate";
import { DEFAULT_TRANSLATE_CONFIG } from "../transcript/translate";
import { Study, newVocabItem, type VocabItem, csvDate } from "./srs";

export interface KeyValue {
  getItem(key: string): Promise<string | null>;
  setItem(key: string, value: string): Promise<void>;
  removeItem(key: string): Promise<void>;
}

/** In-memory KV used by tests and as a fallback. */
export function memoryKV(initial: Record<string, string> = {}): KeyValue {
  const map = new Map<string, string>(Object.entries(initial));
  return {
    async getItem(k) {
      return map.has(k) ? map.get(k)! : null;
    },
    async setItem(k, v) {
      map.set(k, v);
    },
    async removeItem(k) {
      map.delete(k);
    },
  };
}

export const KEYS = {
  llm: "mt.nsh.ai.llm",
  translate: "mt.nsh.ai.translate",
  study: "mt.nsh.study",
  excerpts: "mt.nsh.excerpts",
  cache: "mt.nsh.ai.cache",
  ask: "mt.nsh.ai.ask",
  history: "mt.nsh.ai.history",
  transcript: "mt.nsh.transcript",
  config: "mt.nsh.ai.config",
  yearReview: "mt.nsh.yearReview",
  listening: "mt.nsh.listening",
  library: "mt.nsh.library",
  rules: "mt.nsh.rules",
  speakers: "mt.nsh.speakers",
  adPlayer: "mt.nsh.adplayer",
};

export interface AiSettings {
  llm: LlmConfig;
  translate: TranslateConfig;
  lang: string;
  studyTarget: string;
}

export function defaultSettings(): AiSettings {
  return {
    llm: { ...DEFAULT_LLM_CONFIG },
    translate: { ...DEFAULT_TRANSLATE_CONFIG },
    lang: "简体中文",
    studyTarget: "简体中文",
  };
}

export function parseSettings(raw: string | null): AiSettings {
  const base = defaultSettings();
  if (!raw) return base;
  try {
    const v = JSON.parse(raw);
    if (v && typeof v === "object") {
      base.llm = { ...base.llm, ...(v.llm ?? {}) };
      base.translate = { ...base.translate, ...(v.translate ?? {}) };
      if (typeof v.lang === "string" && v.lang) base.lang = v.lang;
      if (typeof v.studyTarget === "string" && v.studyTarget) base.studyTarget = v.studyTarget;
      // legacy flat shape
      if (typeof v.provider === "string" && !v.llm) base.llm = { provider: v.provider, endpoint: v.endpoint ?? "", key: v.key ?? "", model: v.model ?? "" };
    }
  } catch {
    // ignore corrupt settings
  }
  return base;
}

export async function loadJSON<T>(kv: KeyValue, key: string, fallback: T): Promise<T> {
  try {
    const raw = await kv.getItem(key);
    if (!raw) return fallback;
    return JSON.parse(raw) as T;
  } catch {
    return fallback;
  }
}

export async function saveJSON(kv: KeyValue, key: string, value: unknown): Promise<void> {
  try {
    await kv.setItem(key, JSON.stringify(value));
  } catch {
    // storage quota errors are non-fatal; UI shows cached state for this session
  }
}

/** Ordered cache with entry/byte caps (LRU-ish: oldest inserted evicted first). */
export class AiCache {
  private map = new Map<string, string>();
  private maxEntries: number;
  private maxBytes: number;
  private bytes = 0;

  constructor(maxEntries = 2000, maxBytes = 2 * 1024 * 1024) {
    this.maxEntries = maxEntries;
    this.maxBytes = maxBytes;
  }

  static fromJSON(raw: any, maxEntries?: number, maxBytes?: number): AiCache {
    const c = new AiCache(maxEntries, maxBytes);
    if (raw && typeof raw === "object") for (const [k, v] of Object.entries(raw)) if (typeof v === "string") c.set(k, v);
    return c;
  }

  toJSON(): Record<string, string> {
    const out: Record<string, string> = {};
    for (const [k, v] of this.map) out[k] = v;
    return out;
  }

  get(key: string): string | undefined {
    return this.map.get(key);
  }

  set(key: string, value: string): void {
    if (this.map.has(key)) {
      this.bytes -= this.map.get(key)!.length + key.length;
      this.map.delete(key);
    }
    this.map.set(key, value);
    this.bytes += value.length + key.length;
    while (this.map.size > this.maxEntries || this.bytes > this.maxBytes) {
      const first = this.map.keys().next();
      if (first.done) break;
      const k = first.value;
      const v = this.map.get(k)!;
      this.map.delete(k);
      this.bytes -= v.length + k.length;
    }
  }

  remove(key: string): void {
    const v = this.map.get(key);
    if (v === undefined) return;
    this.map.delete(key);
    this.bytes -= v.length + key.length;
  }

  clear(): void {
    this.map.clear();
    this.bytes = 0;
  }

  get size(): number {
    return this.map.size;
  }
}

export function studyFromRaw(raw: any): Study {
  return Study.fromJSON(raw);
}

/** CSV export of the vocab book: word, phonetic, meaning, example, status, due, source. */
export function vocabCsv(study: Study, nowMs: number): string {
  const esc = (s: string) => `"${String(s ?? "").replace(/"/g, '""')}"`;
  const lines = ["word,phonetic,meaning,example,example_zh,status,ease,interval,reps,lapses,due,last_review,source,episode"];
  for (const v of study.vocab) {
    lines.push([
      esc(v.word), esc(v.phonetic), esc(v.meaning), esc(v.example), esc(v.example_zh), esc(v.status),
      String(v.ease), String(v.interval), String(v.reps), String(v.lapses), String(v.due), String(v.last_review), esc(v.source), esc(v.episode_title),
    ].join(","));
  }
  void nowMs;
  return "\ufeff" + lines.join("\r\n") + "\r\n";
}

export function vocabCsvFilename(nowMs: number): string {
  return `MyTranscript-vocab-${csvDate(nowMs)}.csv`;
}

export function addVocab(study: Study, input: Partial<VocabItem> & { word: string }, nowMs: number): boolean {
  const item = { ...newVocabItem(input.word, nowMs), ...input, at: nowMs, due: nowMs };
  return study.add(item);
}

export interface AskTurn {
  role: "user" | "assistant";
  text: string;
  cites?: Array<{ at: number; label?: string }>;
  ts: number;
}

export async function loadAskThreads(kv: KeyValue): Promise<Record<string, AskTurn[]>> {
  const raw = await loadJSON<any>(kv, KEYS.ask, {});
  const out: Record<string, AskTurn[]> = {};
  if (raw && typeof raw === "object") {
    for (const [k, v] of Object.entries(raw)) if (Array.isArray(v)) out[k] = v as AskTurn[];
  }
  return out;
}
