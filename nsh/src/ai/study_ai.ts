// AI study/episode analysis protocol (ported from mt-core/src/study_ai/*).
// Prompts + tolerant JSON parsers + chunking + accumulators. Pure logic, no IO.

import { extractJson } from "./llm";

export const EPISODE_CHUNKS = 3;

export function langName(target: string): string {
  switch (target) {
    case "English":
      return "English";
    case "日本語":
      return "Japanese";
    case "한국어":
      return "Korean";
    case "繁體中文":
      return "Traditional Chinese";
    case "简体中文":
      return "Simplified Chinese";
    default:
      return target || "Simplified Chinese";
  }
}

export interface Grammar { point: string; detail: string }
export interface SameRoot { word: string; meaning: string }
export interface VocabNote {
  word: string;
  phonetic: string;
  meaning: string;
  example: string;
  example_zh: string;
  root_breakdown: string;
  root_meaning: string;
  same_root: SameRoot[];
  memory_hook: string;
}
export interface Phrase {
  phrase: string;
  kind: string;
  meaning: string;
  example: string;
  example_zh: string;
}
export interface Current {
  translation: string;
  literal: string;
  explanation: string;
  paraphrase: string;
  grammar: Grammar[];
  vocabulary: VocabNote[];
  phrases: Phrase[];
  raw: string;
}
export interface Topic { title: string; start: number | null; end: number | null; summary: string }
export interface Ad { start: number | null; end: number | null; label: string }
export interface HardSentence { en: string; zh: string; why: string }
export interface EpisodeAnalysis {
  summary: string;
  topics: Topic[];
  ads: Ad[];
  key_points: string[];
  vocabulary: VocabNote[];
  phrases: Phrase[];
  hard_sentences: HardSentence[];
  questions: string[];
  raw: string;
}
export interface StudyAnswer { answer: string; cites: number[]; raw: string }
export interface Chapter { ci: number; title: string; summary: string }
export interface Quote { ci: number; reason: string }

function str(v: any, key: string): string {
  const x = v?.[key];
  return typeof x === "string" ? x.trim() : "";
}
function arr(v: any, key: string): any[] {
  const x = v?.[key];
  return Array.isArray(x) ? x : [];
}

export function parseObject(text: string): any | null {
  const raw = extractJson(text);
  if (!raw) return null;
  try {
    const v = JSON.parse(raw);
    return v && typeof v === "object" && !Array.isArray(v) ? v : null;
  } catch {
    return null;
  }
}

export function clockSeconds(v: any): number | null {
  if (typeof v === "number") return Number.isFinite(v) ? Math.max(0, v) : null;
  if (typeof v !== "string") return null;
  const t = v.trim().replace(/^\[|\]$/g, "");
  if (!t) return null;
  const parts = t.split(":");
  if (parts.length > 3) return null;
  let total = 0;
  for (const p of parts) {
    const n = Number(p.trim());
    if (!Number.isFinite(n) || n < 0) return null;
    total = total * 60 + n;
  }
  return total;
}

function clock(v: any, key: "start" | "end"): number | null {
  const keys = key === "start" ? ["start", "time", "timestamp"] : ["end", "to", "duration"];
  for (const k of keys) {
    const x = clockSeconds(v?.[k]);
    if (x !== null) return x;
  }
  return null;
}

export function kindOf(raw: string): string {
  const k = raw.trim().toLowerCase().replace(/[ _]/g, "-");
  return ["slang", "idiom", "phrasal-verb", "collocation"].includes(k) ? k : "";
}

export function kindLabel(kind: string): string {
  switch (kind) {
    case "slang": return "俚语";
    case "idiom": return "习语";
    case "phrasal-verb": return "短语动词";
    case "collocation": return "固定搭配";
    default: return "";
  }
}

export function vocabHasRoot(v: VocabNote): boolean {
  return !!(v.root_breakdown || v.root_meaning || v.same_root.length || v.memory_hook);
}

function vocabFrom(v: any): VocabNote | null {
  const word = str(v, "word");
  if (!word) return null;
  const same_root: SameRoot[] = [];
  for (const x of arr(v, "sameRootWords")) {
    const w = typeof x === "string" ? x.trim() : str(x, "word");
    if (!w) continue;
    same_root.push({ word: w, meaning: typeof x === "string" ? "" : str(x, "meaning") });
    if (same_root.length >= 2) break;
  }
  return {
    word,
    phonetic: str(v, "phonetic"),
    meaning: str(v, "meaning"),
    example: str(v, "example"),
    example_zh: str(v, "exampleZh"),
    root_breakdown: str(v, "rootBreakdown"),
    root_meaning: str(v, "rootMeaning"),
    same_root,
    memory_hook: str(v, "memoryHook"),
  };
}

function phraseFrom(v: any): Phrase | null {
  const phrase = str(v, "phrase") || str(v, "word");
  if (!phrase) return null;
  return {
    phrase,
    kind: kindOf(str(v, "kind")),
    meaning: str(v, "meaning"),
    example: str(v, "example"),
    example_zh: str(v, "exampleZh"),
  };
}

export function currentSystem(lang: string): string {
  return `You are an English-learning coach for Chinese learners. Explain the target sentence accurately and concisely in ${lang}. Return ONLY a JSON object, no markdown fences, with keys: translation (string), literal (string, word-for-word if useful), explanation (string), grammar (array of {point, detail}), vocabulary (array of {word, phonetic, meaning, example, exampleZh, rootBreakdown, rootMeaning, sameRootWords, memoryHook}), phrases (array of {phrase, kind, meaning, example, exampleZh}), paraphrase (string). For vocabulary, add root analysis only when the word is morphologically transparent: rootBreakdown = prefix + root + suffix with hyphens and Chinese gloss; rootMeaning = literal meaning; sameRootWords = array of up to 2 real English words {word, meaning} sharing the same root; memoryHook = one short Chinese memory sentence. For phrases: identify the slang, idioms, phrasal verbs and fixed collocations that actually appear in the target sentence. kind must be exactly one of "slang", "idiom", "phrasal verb", "collocation"; phrase must be copied verbatim from the target; meaning and exampleZh must be in ${lang}; give a natural example that uses the phrase. Do not list single words that are already in vocabulary; at most 3 phrases. Never invent roots or etymology; leave these fields empty when unsure. Keep vocabulary to at most 6 useful items. Do not invent facts about the episode.`;
}

export function currentUser(target: string, previous: string, next: string, show: string, episode: string): string {
  return JSON.stringify({ target, previous, next, show, episode });
}

export function parseCurrent(text: string): Current {
  const empty: Current = { translation: "", literal: "", explanation: "", paraphrase: "", grammar: [], vocabulary: [], phrases: [], raw: text.trim() };
  const v = parseObject(text);
  if (!v) return empty;
  if ("raw" in v) return { ...empty, raw: str(v, "raw") };
  const grammar: Grammar[] = [];
  for (const g of arr(v, "grammar")) {
    const point = str(g, "point");
    const detail = str(g, "detail");
    if (point || detail) grammar.push({ point, detail });
  }
  return {
    translation: str(v, "translation"),
    literal: str(v, "literal"),
    explanation: str(v, "explanation"),
    paraphrase: str(v, "paraphrase"),
    grammar,
    vocabulary: arr(v, "vocabulary").map(vocabFrom).filter(Boolean).slice(0, 6) as VocabNote[],
    phrases: arr(v, "phrases").map(phraseFrom).filter(Boolean).slice(0, 3) as Phrase[],
    raw: "",
  };
}

export function parseEpisode(text: string): EpisodeAnalysis {
  const empty: EpisodeAnalysis = { summary: "", topics: [], ads: [], key_points: [], vocabulary: [], phrases: [], hard_sentences: [], questions: [], raw: text.trim() };
  const v = parseObject(text);
  if (!v) return empty;
  const topics: Topic[] = [];
  for (const t of arr(v, "topics")) {
    const title = str(t, "title") || str(t, "topic");
    const start = clock(t, "start");
    const end = clock(t, "end");
    const summary = str(t, "summary");
    if (title || start !== null) topics.push({ title, start, end, summary });
  }
  const ads: Ad[] = [];
  for (const a of arr(v, "ads")) {
    const start = clock(a, "start");
    const end = clock(a, "end");
    const label = str(a, "label");
    if (start !== null || end !== null || label) ads.push({ start, end, label });
  }
  return {
    summary: str(v, "summary"),
    topics,
    ads,
    key_points: arr(v, "keyPoints").map((x) => (typeof x === "string" ? x.trim() : "")).filter(Boolean),
    vocabulary: arr(v, "vocabulary").map(vocabFrom).filter(Boolean) as VocabNote[],
    phrases: arr(v, "phrases").map(phraseFrom).filter(Boolean) as Phrase[],
    hard_sentences: arr(v, "hardSentences")
      .map((h) => ({ en: str(h, "en"), zh: str(h, "zh"), why: str(h, "why") }))
      .filter((h) => h.en),
    questions: arr(v, "questions").map((x) => (typeof x === "string" ? x.trim() : "")).filter(Boolean),
    raw: "",
  };
}

export function parseAnswer(text: string): StudyAnswer {
  const v = parseObject(text);
  const raw = text.trim();
  if (!v) return { answer: "", cites: [], raw };
  const answer = str(v, "answer");
  if (!answer) return { answer: "", cites: [], raw };
  const cites: number[] = [];
  for (const x of arr(v, "cites")) {
    const n = typeof x === "number" ? x : typeof x === "string" ? Number(x.trim()) : NaN;
    if (Number.isFinite(n) && n > 0) cites.push(Math.floor(n));
  }
  cites.sort((a, b) => a - b);
  const uniq = [...new Set(cites)].slice(0, 4);
  return { answer, cites: uniq, raw: "" };
}

// ---------- Episode accumulator ----------

export class EpisodeAcc {
  summary: string[] = [];
  topics: Topic[] = [];
  ads: Ad[] = [];
  key_points: string[] = [];
  vocabulary: VocabNote[] = [];
  phrases: Phrase[] = [];
  hard_sentences: HardSentence[] = [];
  questions: string[] = [];

  static restore(ep: EpisodeAnalysis): EpisodeAcc {
    const acc = new EpisodeAcc();
    acc.summary = ep.summary.trim() ? ep.summary.split("\n\n") : [];
    acc.topics = ep.topics.map((t) => ({ ...t }));
    acc.ads = ep.ads.map((a) => ({ ...a }));
    acc.key_points = [...ep.key_points];
    acc.vocabulary = ep.vocabulary.map((v) => ({ ...v }));
    acc.phrases = ep.phrases.map((p) => ({ ...p }));
    acc.hard_sentences = ep.hard_sentences.map((h) => ({ ...h }));
    acc.questions = [...ep.questions];
    return acc;
  }

  push(part: EpisodeAnalysis): void {
    if (part.raw) {
      this.summary.push(part.raw);
      return;
    }
    if (part.summary) this.summary.push(part.summary);
    for (const t of part.topics) {
      if (t.start === null || !t.title) continue;
      const k = `${t.title.toLowerCase()}|${Math.round(t.start)}`;
      if (this.topics.some((x) => x.start !== null && `${x.title.toLowerCase()}|${Math.round(x.start)}` === k)) continue;
      this.topics.push({ ...t, start: Math.round(t.start), end: t.end === null ? null : Math.round(t.end) });
    }
    for (const ad of part.ads) {
      if (ad.start === null || ad.end === null || ad.end <= ad.start) continue;
      const k = `${Math.round(ad.start)}|${Math.round(ad.end)}`;
      if (this.ads.some((x) => `${Math.round(x.start ?? -1)}|${Math.round(x.end ?? -1)}` === k)) continue;
      this.ads.push({ ...ad });
    }
    for (const p of part.key_points) if (p && !this.key_points.includes(p)) this.key_points.push(p);
    for (const v of part.vocabulary) {
      const k = v.word.toLowerCase();
      if (k && !this.vocabulary.some((x) => x.word.toLowerCase() === k)) this.vocabulary.push(v);
    }
    for (const p of part.phrases) {
      const k = p.phrase.toLowerCase();
      if (k && !this.phrases.some((x) => x.phrase.toLowerCase() === k)) this.phrases.push(p);
    }
    for (const h of part.hard_sentences) {
      const k = h.en.toLowerCase();
      if (k && !this.hard_sentences.some((x) => x.en.toLowerCase() === k)) this.hard_sentences.push(h);
    }
    for (const q of part.questions) {
      if (q && !this.key_points.includes(q) && !this.questions.includes(q)) this.questions.push(q);
    }
  }

  finish(): EpisodeAnalysis {
    const topics = [...this.topics].sort((a, b) => (a.start ?? 0) - (b.start ?? 0)).slice(0, 24);
    const ads = mergeStudyAds(this.ads).slice(0, 24);
    return {
      summary: this.summary.join("\n\n"),
      topics,
      ads,
      key_points: this.key_points,
      vocabulary: this.vocabulary.slice(0, 30),
      phrases: this.phrases.slice(0, 30),
      hard_sentences: this.hard_sentences.slice(0, 20),
      questions: this.questions,
      raw: "",
    };
  }
}

export function mergeStudyAds(ads: Ad[]): Ad[] {
  const kept = ads
    .filter((a) => a.start !== null && a.end !== null)
    .map((a) => ({ ...a }))
    .sort((a, b) => (a.start ?? 0) - (b.start ?? 0));
  const out: Ad[] = [];
  for (const ad of kept) {
    const prev = out[out.length - 1];
    const s = ad.start ?? 0;
    const e = ad.end ?? 0;
    if (prev && s <= (prev.end ?? 0) + 3) {
      if (e > (prev.end ?? 0)) prev.end = e;
      if (!prev.label) prev.label = ad.label;
    } else out.push(ad);
  }
  return out;
}

export function episodeSystem(lang: string): string {
  return `You are a podcast editor summarizing a transcript chunk for a Chinese-speaking listener. Return ONLY a JSON object, no markdown fences, with keys: summary (string in ${lang}), topics (array of {title, start, end, summary}), ads (array of {start, end, label}), keyPoints (array of strings), vocabulary (array of {word, phonetic, meaning, example, exampleZh, rootBreakdown, rootMeaning, sameRootWords, memoryHook}), phrases (array of {phrase, kind, meaning, example, exampleZh}), hardSentences (array of {en, zh, why}), questions (array of strings). For topics: title and summary must be in ${lang}; start/end must be copied from the [mm:ss] timestamps in the transcript, in "mm:ss" format; create 2-8 chronological topics covering the chunk, with no overlap. For ads: identify only explicit sponsor reads, host-read advertisements, ad breaks, or promo/discount endorsements; start/end must be copied from the [mm:ss] timestamps in the transcript, in "mm:ss" format; label must be a short ${lang} description such as "赞助口播" or "优惠码推广"; return [] when there is no ad. Do not mark ordinary brand mentions outside an ad segment. For vocabulary root fields: use rootBreakdown (prefix + root + suffix with hyphens and Chinese gloss), rootMeaning (literal meaning), sameRootWords (up to 2 real English words {word, meaning} sharing the root), memoryHook (one short Chinese memory sentence). Never invent roots or etymology; leave those fields empty when unsure. For phrases: identify slang, idioms, phrasal verbs and fixed collocations that actually appear in this transcript chunk. kind must be exactly one of "slang", "idiom", "phrasal verb", "collocation"; phrase must be copied verbatim from the chunk; meaning and exampleZh must be in ${lang}; do not duplicate single words already in vocabulary; at most 6 phrases. Write a faithful content summary; keyPoints should be substantive claims, examples or takeaways, not lesson meta. Keep vocabulary to at most 8 items.`;
}

/** Transcript text for the model: `[mm:ss] sentence` lines, chunked by character budget (EPISODE_CHUNKS). */
export function episodeChunks(lines: Array<{ t: number; text: string }>, chunks = EPISODE_CHUNKS): Array<{ index: number; total: number; text: string }> {
  const formatted = lines
    .filter((l) => l.text.trim())
    .map((l) => `[${clockLabel(l.t)}] ${l.text.trim()}`);
  const totalChars = formatted.reduce((n, l) => n + Array.from(l).length, 0);
  const want = totalChars === 0 ? 1 : Math.max(1, Math.min(chunks, Math.ceil(totalChars / 7000)));
  const n = Math.min(want, Math.max(1, formatted.length));
  const per = Math.ceil(formatted.length / n);
  const out: Array<{ index: number; total: number; text: string }> = [];
  for (let i = 0; i < n; i++) {
    const from = i * per;
    if (from >= formatted.length) break;
    out.push({ index: i, total: n, text: formatted.slice(from, Math.min(from + per, formatted.length)).join("\n") });
  }
  return out;
}

// ---------- Chapters / quotes ----------

export function chunkCount(totalChars: number): number {
  if (totalChars === 0) return 1;
  return Math.max(1, Math.min(3, Math.ceil(totalChars / 7000)));
}

export function chunkSpans(lines: number, chunks: number): Array<[number, number]> {
  if (lines === 0) return [];
  const n = Math.max(1, chunks);
  const per = Math.ceil(lines / n);
  const out: Array<[number, number]> = [];
  for (let from = 0; from < lines; from += per) out.push([from, Math.min(from + per, lines)]);
  return out;
}

export function splitChunks(lines: string[], chunks: number): string[] {
  if (lines.length === 0) return [];
  const parts = Math.max(1, Math.min(chunks, lines.length));
  const per = Math.ceil(lines.length / parts);
  const out: string[] = [];
  for (let i = 0; i < parts; i++) {
    const from = i * per;
    if (from >= lines.length) break;
    out.push(lines.slice(from, Math.min(from + per, lines.length)).join("\n"));
  }
  return out;
}

export function chaptersSystem(lang: string): string {
  return `You build a chapter list for one podcast episode. Transcript lines are prefixed "#<line number> [mm:ss]". Return ONLY a JSON object, no markdown fences: {"chapters":[{"cue": integer line number, "title": string in ${lang}, "summary": string in ${lang}}]}. Each chapter must start at a natural topic boundary, never inside a sentence. Only use line numbers that literally appear in the given lines. Produce 2-6 chronological chapters for this chunk. Titles must be <= 18 characters, summaries <= 40 characters. Never invent content that is not in the transcript.`;
}

export function quotesSystem(lang: string): string {
  return `You pick memorable quotes from one podcast episode for study cards. Transcript lines are prefixed "#<line number> [mm:ss]". Return ONLY a JSON object, no markdown fences: {"quotes":[{"cue": integer line number, "reason": string in ${lang}}]}. Pick 2-3 lines per chunk that are self-contained, insightful, vivid or useful. Only use line numbers that literally appear in the given lines. Reason must be <= 24 characters. Never invent content that is not in the transcript.`;
}

export function chapterUser(index: number, chunks: number, from: number, to: number, lines: string[]): string {
  const body = lines.slice(from, to).join("\n");
  return `Chunk ${index + 1} of ${chunks} (lines #${from} to #${Math.max(0, to - 1)}):\n${body}`;
}

export function parseChapters(text: string, from: number, to: number, cueLen: number): Chapter[] {
  const v = parseObject(text);
  if (!v) return [];
  const lo = Math.max(0, from - 2);
  const hi = Math.min(to + 2, cueLen);
  const out: Chapter[] = [];
  for (const item of arr(v, "chapters")) {
    const raw = item?.cue ?? item?.line ?? item?.index;
    if (typeof raw !== "number" || !Number.isInteger(raw) || raw < 0) continue;
    if (raw < lo || raw >= hi || out.some((c) => c.ci === raw)) continue;
    const title = str(item, "title");
    if (!title) continue;
    out.push({ ci: raw, title, summary: str(item, "summary") });
  }
  out.sort((a, b) => a.ci - b.ci);
  return out;
}

export function parseQuotes(text: string, from: number, to: number, cueLen: number): Quote[] {
  const v = parseObject(text);
  if (!v) return [];
  const lo = Math.max(0, from - 2);
  const hi = Math.min(to + 2, cueLen);
  const out: Quote[] = [];
  for (const item of arr(v, "quotes")) {
    const raw = item?.cue ?? item?.line ?? item?.index;
    if (typeof raw !== "number" || !Number.isInteger(raw) || raw < 0) continue;
    if (raw < lo || raw >= hi || out.some((q) => q.ci === raw)) continue;
    out.push({ ci: raw, reason: str(item, "reason") });
  }
  out.sort((a, b) => a.ci - b.ci);
  return out;
}

export function mergeChapters(parts: Chapter[], max: number): Chapter[] {
  parts.sort((a, b) => a.ci - b.ci);
  const out: Chapter[] = [];
  for (const c of parts) if (!out.some((x) => x.ci === c.ci)) out.push(c);
  return out.slice(0, max);
}

export function mergeQuotes(parts: Quote[], max: number): Quote[] {
  parts.sort((a, b) => a.ci - b.ci);
  const out: Quote[] = [];
  for (const q of parts) if (!out.some((x) => x.ci === q.ci)) out.push(q);
  return out.slice(0, max);
}

// ---------- Study ask context / suggestions ----------

export interface StudyAskContext { full: boolean; count: number; text: string }

export function studyAskContext(cues: Array<{ t: number; text: string }>, question: string): StudyAskContext {
  const lineOf = (i: number) => `#${i} [${clockLabel(cues[i].t)}] ${cues[i].text}`;
  const totalChars = cues.reduce((n, c) => n + Array.from(c.text).length, 0);
  if (totalChars <= 12000 || cues.length <= 360) {
    return { full: true, count: cues.length, text: cues.map((_, i) => lineOf(i)).join("\n") };
  }
  const stop = new Set(["the", "and", "for", "that", "this", "with", "what", "how", "why", "does", "did", "was", "are", "you", "they"]);
  const terms: string[] = [];
  const lower = question.toLowerCase().replace(/[^a-z0-9'\- \u3400-\u9fff]/g, " ");
  for (const w of lower.split(/\s+/)) if (w) {
    if (Array.from(w).length > 1 && !stop.has(w)) terms.push(w);
  }
  const zhRuns = question.match(/[\u3400-\u9fff]+/g) ?? [];
  for (const run of zhRuns) {
    const chars = Array.from(run);
    for (let i = 0; i + 1 < chars.length; i++) terms.push(chars[i] + chars[i + 1]);
  }
  const scored: Array<[number, number, number]> = [];
  for (let from = 0; from < cues.length; from += 16) {
    const to = Math.min(from + 16, cues.length);
    let score = 0;
    for (let i = from; i < to; i++) {
      const text = cues[i].text.toLowerCase();
      for (const term of terms) if (term && text.includes(term)) score += 1;
    }
    scored.push([score, from, to]);
  }
  scored.sort((a, b) => b[0] - a[0] || a[1] - b[1]);
  const picked = scored.slice(0, 8).map((x) => [x[1], x[2]] as [number, number]).sort((a, b) => a[0] - b[0]);
  const text = picked.map(([from, to]) => {
    const ls: string[] = [];
    for (let i = from; i < to; i++) ls.push(lineOf(i));
    return ls.join("\n");
  }).join("\n…\n");
  return { full: false, count: cues.length, text };
}

export function studyAskSystem(lang: string): string {
  return `You answer questions about one podcast episode for a Chinese-speaking learner. Use ONLY the transcript lines provided. Lines are prefixed "#<line number> [mm:ss]". Return ONLY a JSON object, no markdown fences: {"answer": string in ${lang}, "cites": array of 1-4 integer line numbers you actually relied on}. Every factual claim must be supported by a cited line. Never invent facts, names, numbers or timestamps. If the transcript does not contain the answer, say so plainly in ${lang} and return "cites": []. Be direct and specific; at most 200 words unless the user asks for detail. Do not add a bibliography.`;
}

export function studyAskUser(show: string, episode: string, question: string, ctx: StudyAskContext, history: Array<[string, string]>): string {
  return JSON.stringify({
    show,
    episode,
    question,
    transcript: ctx.text,
    full_transcript: ctx.full,
    total_lines: ctx.count,
    previous_turns: history.map(([role, text]) => ({ role: role === "user" ? "user" : "assistant", text: Array.from(text).slice(0, 300).join("") })),
  });
}

export function askSuggestions(current: string): string[] {
  const items = ["这集的核心观点是什么？", "有哪些值得记下来的方法或例子？", "主持人和嘉宾在哪些地方意见不同？"];
  const cur = Array.from(current.trim()).slice(0, 22).join("");
  if (cur) items.push(`「${cur}」在上下文里是什么意思？`);
  return items;
}

function clockLabel(sec: number): string {
  const s = Math.max(0, Math.floor(sec));
  const m = Math.floor(s / 60);
  const r = s % 60;
  return `${m}:${String(r).padStart(2, "0")}`;
}
