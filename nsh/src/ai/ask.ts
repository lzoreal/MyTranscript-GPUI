// Episode Q&A and cross-episode Q&A pure logic (ported from mt-core ask.rs + crossask.rs).

import { throwIfAborted } from "./http";
import type { ChatClient } from "./llm";

export const ASK_TOP = 8;
export const LIB_TOP = ASK_TOP;
/** Old Android AskPanel local retrieval preview: 6 rows, 350ms input debounce. */
export const ASK_HIT_ROWS = 6;
export const ASK_DEBOUNCE_MS = 350;
/** Old Android AIController.askAiNow: shown locally when retrieval finds no matching lines. */
export const ASK_EMPTY_HITS = "文字稿里没有检索到相关原话，换个关键词再试";

export const ASK_SYSTEM =
  "你是播客文字稿的问答助手。\n规则：\n1. 只使用用户给出的 <片段> 作答，不要用片段之外的知识补全。\n2. 每个结论后面标出来源时间点，格式必须是 [m:ss] 或 [h:mm:ss]。\n3. 片段里没有相关信息时，直接回答「这集里没提到」，不要猜。\n4. 中文作答，简洁，最多 5 句；不要复述问题。";

export const LIB_SYSTEM =
  "你是跨节目播客文字稿的问答助手。\n规则：\n1. 只使用用户给出的 <片段> 作答，不要用片段之外的知识补全。\n2. 每个结论后面必须标出来源，格式必须是 [节目名 m:ss] 或 [节目名 h:mm:ss]，节目名照抄片段标签，例如 [硬地骇客 12:30]。\n3. 片段里没有相关信息时，直接回答「这些节目里没提到」，不要猜。\n4. 中文作答，简洁，最多 5 句；不要复述问题。";

export type AskCue = [start: number, end: number, text: string, zh: string];

export interface Hit {
  index: number;
  start: number;
  end: number;
  text: string;
  zh: string;
  score: number;
}

export function hasCjk(text: string): boolean {
  for (const ch of text) {
    const c = ch.codePointAt(0) ?? 0;
    if (c >= 0x4e00 && c <= 0x9fff) return true;
  }
  return false;
}

function isAsciiPunct(c: string): boolean {
  return " \t\n,.;:!?、，。；：！？".includes(c);
}

const ZH_DROP = [
  "这集", "这期", "本期", "节目里", "节目", "里面", "文中", "播客里", "播客中",
  "提过", "提到", "说过", "讲到", "聊过", "谈到", "讲过", "问一下", "想问",
  "是谁", "是什么", "为什么", "怎么样", "怎么", "哪些", "哪个", "多少", "是否", "有没有", "吗", "呢",
];

function stripZhNoise(s: string): string {
  let out = s;
  for (const d of ZH_DROP) out = out.split(d).join("");
  for (const d of ["啊", "呀", "吧", "了"]) out = out.split(d).join("");
  return out;
}

export function queryTerms(query: string): { phrase: string; terms: string[] } {
  const base = query.trim().toLowerCase();
  if (!hasCjk(base)) {
    const phrase = base.split(/\s+/).filter(Boolean).join(" ");
    const terms: string[] = [];
    let cur = "";
    for (const c of Array.from(base)) {
      if (isAsciiPunct(c)) {
        if (Array.from(cur).length > 1) terms.push(cur);
        cur = "";
      } else {
        cur += c;
      }
    }
    if (Array.from(cur).length > 1) terms.push(cur);
    return { phrase, terms };
  }
  let cleaned = "";
  const strip = new Set([" ", "\t", "\n", ",", ".", "、", "，", "。", ";", "；", ":", "：", "!", "?", "！", "？", '"', "'", "“", "”", "‘", "’", "(", ")", "（", "）", "《", "》"]);
  for (const c of Array.from(base)) if (!strip.has(c)) cleaned += c;
  cleaned = stripZhNoise(cleaned);
  const chunks: string[] = [];
  let cur = "";
  const seps = new Set(["的", "是", "在", "有", "和", "与", "及", "跟", "、"]);
  for (const c of Array.from(cleaned)) {
    if (seps.has(c)) {
      if (cur) {
        chunks.push(cur);
        cur = "";
      }
    } else cur += c;
  }
  if (cur) chunks.push(cur);
  const terms: string[] = [...chunks];
  for (const chunk of chunks) {
    const chars = Array.from(chunk);
    if (chars.length >= 4) {
      for (let n = 2; n <= Math.min(4, chars.length); n++) {
        for (let i = 0; i <= chars.length - n; i++) terms.push(chars.slice(i, i + n).join(""));
      }
    }
  }
  const seen: string[] = [];
  for (const t of terms) if (t && !seen.includes(t)) seen.push(t);
  return { phrase: cleaned, terms: seen };
}

export function searchCues(cues: AskCue[], query: string): Hit[] {
  const { phrase, terms } = queryTerms(query);
  const out: Hit[] = [];
  cues.forEach(([start, end, text, zh], index) => {
    const low = text.toLowerCase();
    const lowZh = zh.toLowerCase();
    let score = 0;
    if (phrase && (low.includes(phrase) || lowZh.includes(phrase))) score += 100;
    let matched = 0;
    for (const t of terms) if (low.includes(t) || lowZh.includes(t)) matched += 1;
    if (terms.length) {
      score += matched * 12;
      if (matched === terms.length) score += 12;
      score += Math.floor(Math.min(6, (matched / Math.max(1, terms.length)) * 6));
    }
    if (score > 0) out.push({ index, start, end, text, zh, score });
  });
  out.sort((a, b) => b.score - a.score || a.start - b.start);
  return out;
}

export function pickContext(cues: AskCue[], query: string, limit: number): Hit[] {
  const hits = searchCues(cues, query).slice(0, limit);
  return hits.map((h) => {
    const next = h.index + 1 < cues.length ? cues[h.index + 1][2] : "";
    const joined = [h.text, next].filter(Boolean).join(" ");
    return { ...h, text: joined.split(/\s+/).filter(Boolean).join(" ") };
  });
}

export function buildPrompt(question: string, hits: Hit[]): string {
  const body = hits.map((h) => `[${clockLabel(h.start)}] ${h.text}`).join("\n");
  return `<片段>\n${body}\n</片段>\n\n问题：${question}`;
}

export function clockLabel(sec: number): string {
  const total = Math.max(0, Math.floor(sec));
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  return h > 0 ? `${h}:${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}` : `${m}:${String(s).padStart(2, "0")}`;
}

export function parseClock(text: string): number | null {
  const parts = text.split(":").map((p) => p.trim());
  if (parts.length !== 2 && parts.length !== 3) return null;
  const nums = parts.map((p) => Number(p));
  if (nums.some((n) => !Number.isFinite(n))) return null;
  if (nums.length === 3) return nums[0] * 3600 + nums[1] * 60 + nums[2];
  return nums[0] * 60 + nums[1];
}

export type CitePart = [text: string, at: number | null];

/** Split answer text into plain segments and [m:ss]/[h:mm:ss] citations. */
export function splitCitations(answer: string): CitePart[] {
  const out: CitePart[] = [];
  const re = /\[(\d{1,2}:\d{2}(?::\d{2})?)\]/g;
  let last = 0;
  let m: RegExpExecArray | null;
  while ((m = re.exec(answer))) {
    const at = parseClock(m[1]);
    if (at === null) continue;
    if (m.index > last) out.push([answer.slice(last, m.index), null]);
    out.push([m[1], at]);
    last = m.index + m[0].length;
  }
  if (last < answer.length) out.push([answer.slice(last), null]);
  return out;
}

// ---------- Cross-episode ----------

export interface CorpusEp {
  id: string;
  show: string;
  title: string;
  cues: AskCue[];
}

export interface LibHit {
  ep: string;
  show: string;
  title: string;
  index: number;
  start: number;
  end: number;
  text: string;
  zh: string;
  score: number;
}

export function searchLibrary(eps: CorpusEp[], query: string, top: number): LibHit[] {
  const out: LibHit[] = [];
  for (const ep of eps) {
    for (const h of searchCues(ep.cues, query).slice(0, 3)) {
      out.push({ ep: ep.id, show: ep.show, title: ep.title, index: h.index, start: h.start, end: h.end, text: h.text, zh: h.zh, score: h.score });
    }
  }
  out.sort((a, b) => b.score - a.score || a.start - b.start);
  return top > 0 ? out.slice(0, top) : out;
}

export function pickLibraryContext(eps: CorpusEp[], query: string, limit: number): LibHit[] {
  return searchLibrary(eps, query, limit).map((h) => {
    const ep = eps.find((e) => e.id === h.ep);
    const next = ep && h.index + 1 < ep.cues.length ? ep.cues[h.index + 1][2] : "";
    const joined = [h.text, next].filter(Boolean).join(" ");
    return { ...h, text: joined.split(/\s+/).filter(Boolean).join(" ") };
  });
}

export function citationName(show: string, title: string): string {
  return show.trim() || title.trim();
}

export function buildLibraryPrompt(question: string, hits: LibHit[]): string {
  const body = hits.map((h) => `[${citationName(h.show, h.title)} ${clockLabel(h.start)}] ${h.text}`).join("\n");
  return `<片段>\n${body}\n</片段>\n\n问题：${question}`;
}

export type LibCitePart = [text: string, cite: [name: string, at: number] | null];

/** Split `[节目名 m:ss]` / `[m:ss]` citations; non-citation brackets stay plain text. */
export function splitLibraryCitations(answer: string): LibCitePart[] {
  const chars = Array.from(answer);
  const out: LibCitePart[] = [];
  let buf = "";
  let i = 0;
  while (i < chars.length) {
    if (chars[i] === "[") {
      let j = i + 1;
      let inner = "";
      while (j < chars.length && chars[j] !== "]" && chars[j] !== "\n") {
        inner += chars[j];
        j++;
      }
      if (j < chars.length && chars[j] === "]") {
        const trimmed = inner.trim();
        const sp = trimmed.lastIndexOf(" ");
        let name = "";
        let clock = trimmed;
        if (sp >= 0) {
          name = trimmed.slice(0, sp).trim();
          clock = trimmed.slice(sp + 1).trim();
        }
        const at = parseClock(clock);
        if (at !== null) {
          if (buf) {
            out.push([buf, null]);
            buf = "";
          }
          out.push([inner, [name, at]]);
          i = j + 1;
          continue;
        }
      }
    }
    buf += chars[i];
    i++;
  }
  if (buf) out.push([buf, null]);
  return out;
}

/** System prompt + user prompt for single-episode Q&A (real retrieval). */
export function askEpisode(cues: AskCue[], question: string, system = ASK_SYSTEM): { system: string; user: string; hits: Hit[] } {
  const hits = pickContext(cues, question, ASK_TOP);
  return { system, user: buildPrompt(question, hits), hits };
}

export function askLibrary(eps: CorpusEp[], question: string, system = LIB_SYSTEM): { system: string; user: string; hits: LibHit[] } {
  const hits = pickLibraryContext(eps, question, LIB_TOP);
  return { system, user: buildLibraryPrompt(question, hits), hits };
}

/** Local retrieval preview rows shown under the episode ask input (old Android HIT_ROWS = 6). */
export function askHitsPreview(cues: AskCue[], question: string, limit = ASK_HIT_ROWS): Hit[] {
  return searchCues(cues, question).slice(0, Math.max(0, limit));
}

export type EpisodeAskPlan =
  | { ok: false; message: string; hits: [] }
  | { ok: true; system: string; user: string; hits: Hit[] };

/**
 * Old Android AIController.askAiNow precondition: retrieve transcript lines first; when nothing
 * matches, return the local notice instead of sending an empty `<片段>` block to the model.
 */
export function planEpisodeAsk(cues: AskCue[], question: string, system = ASK_SYSTEM): EpisodeAskPlan {
  const hits = pickContext(cues, question, ASK_TOP);
  if (hits.length === 0) return { ok: false, message: ASK_EMPTY_HITS, hits: [] };
  return { ok: true, system, user: buildPrompt(question, hits), hits };
}

/** Send a ready episode ask prompt through a ChatClient with end-to-end AbortSignal support. */
export async function requestEpisodeAnswer(
  client: ChatClient,
  plan: Extract<EpisodeAskPlan, { ok: true }>,
  signal?: AbortSignal,
): Promise<string> {
  throwIfAborted(signal);
  const raw = await client.chat(plan.system, plan.user, { signal });
  throwIfAborted(signal);
  return raw.trim();
}

export interface AskTimerApi {
  setTimer(fn: () => void, ms: number): any;
  clearTimer(id: any): void;
}

const DEFAULT_ASK_TIMER_API: AskTimerApi = {
  setTimer: (fn, ms) => setTimeout(fn, ms),
  clearTimer: (id) => clearTimeout(id),
};

/**
 * Debounced local-retrieval scheduler matching old Android AIController.onAskQueryChange:
 * typing restarts the 350ms timer so only the latest non-blank query searches; cancel()
 * drops a pending timer (episode switch / page leave); now() searches immediately (askSearchNow).
 */
export class AskSearchDebounce {
  private timer: any = null;
  private seq = 0;
  private readonly delayMs: number;
  private readonly api: AskTimerApi;

  constructor(delayMs = ASK_DEBOUNCE_MS, api: AskTimerApi = DEFAULT_ASK_TIMER_API) {
    this.delayMs = delayMs;
    this.api = api;
  }

  get pending(): boolean {
    return this.timer !== null;
  }

  cancel(): void {
    this.seq += 1;
    if (this.timer !== null) {
      this.api.clearTimer(this.timer);
      this.timer = null;
    }
  }

  schedule(query: string, run: (query: string) => void): void {
    this.cancel();
    const q = query.trim();
    if (!q) return;
    const my = this.seq;
    this.timer = this.api.setTimer(() => {
      this.timer = null;
      if (my !== this.seq) return;
      run(q);
    }, this.delayMs);
  }

  now(query: string, run: (query: string) => void): void {
    this.cancel();
    const q = query.trim();
    if (q) run(q);
  }
}
