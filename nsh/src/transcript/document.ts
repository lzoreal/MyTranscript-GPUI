// Transcript document parsing & export (ported from crates/mt-core/src/transcript.rs).
// Pure logic: eats strings / JSON, no IO, no network.

import { jsonSpeaker, resolveSpeakers, vttVoiceName, type SpeakerInfo } from "./speaker";

export interface Word {
  text: string;
  s: number;
  e: number;
}

export interface Cue {
  t: number;
  end: number;
  en: string;
  zh?: string | null;
  words: Word[];
  speaker?: number | null;
}

export interface Doc {
  cues: Cue[];
  audio_secs: number;
  speakers: SpeakerInfo[];
  speaker_inferred: boolean;
}

export function isCjk(ch: string): boolean {
  const c = ch.codePointAt(0) ?? 0;
  return (
    (c >= 0x4e00 && c <= 0x9fff) ||
    (c >= 0x3040 && c <= 0x30ff) ||
    (c >= 0xac00 && c <= 0xd7af) ||
    (c >= 0x3400 && c <= 0x4dbf)
  );
}

export function estimateLineEnd(text: string, start: number, nextStart: number | null): number {
  let duration = Math.max(0.1, nextStart === null ? 5 : nextStart - start);
  const reading = Array.from(text).length * 0.5;
  if (duration > reading + 2 && duration > 5) duration = Math.min(duration, reading + 2);
  return start + duration;
}

const PUNCT = new Set(["，", "。", "！", "？", "、", "：", "；", '"', "'", "）", "（", ",", ".", "!", "?", ":", ";"]);

export function buildTimedWords(text: string, start: number, end: number): Word[] {
  const duration = Math.max(0.1, end - start);
  const tokens: Array<[string, number]> = [];
  let totalWeight = 0;
  for (const raw of text.split(/\s+/).filter(Boolean)) {
    if (Array.from(raw).some(isCjk)) {
      for (const ch of Array.from(raw)) {
        const w = PUNCT.has(ch) ? 0 : 1;
        tokens.push([ch, w]);
        totalWeight += w;
      }
    } else {
      const w = 1 + Array.from(raw).length * 0.15;
      tokens.push([raw, w]);
      totalWeight += w;
    }
  }
  if (tokens.length === 0) return [];
  if (totalWeight <= 0) totalWeight = 1;
  const perWeight = (duration * 0.9) / totalWeight;
  const words: Word[] = [];
  let cursor = start;
  for (const [t, w] of tokens) {
    const d = Math.max(0.05, w * perWeight);
    words.push({ text: t, s: cursor, e: cursor + d });
    cursor += w > 0 ? w * perWeight : 0.05;
  }
  const last = words[words.length - 1];
  if (last && last.e > end && end > start) {
    const scale = (end - start) / (last.e - start);
    for (const w of words) {
      w.s = start + (w.s - start) * scale;
      w.e = start + (w.e - start) * scale;
    }
  }
  return words;
}

function normalizeWords(cues: Cue[], ends: number[]): void {
  for (let ci = 0; ci < cues.length; ci++) {
    const cueEnd = ends[ci] ?? 0;
    const nextStart = ci + 1 < cues.length ? cues[ci + 1].t : null;
    const ws = cues[ci].words;
    const n = ws.length;
    let i = 0;
    while (i < n) {
      const s = ws[i].s;
      let j = i + 1;
      while (j < n && ws[j].s === s) j++;
      let anyZero = false;
      for (let k = i; k < j; k++) if (ws[k].e <= ws[k].s) anyZero = true;
      if (anyZero) {
        let tEnd = j < n ? ws[j].s : cueEnd;
        if (tEnd <= s) tEnd = nextStart !== null && nextStart > s ? nextStart : s + 0.4;
        const span = tEnd - s;
        if (span > 0) {
          const step = span / (j - i);
          for (let k = i; k < j; k++) {
            ws[k].s = s + step * (k - i);
            ws[k].e = s + step * (k - i + 1);
          }
        }
      }
      i = j;
    }
  }
}

function fillMissingWordTimings(cues: Cue[], ends: number[]): void {
  for (let i = 0; i < cues.length; i++) {
    if (cues[i].words.some((w) => w.e > w.s)) continue;
    const start = cues[i].t;
    const next = i + 1 < cues.length ? cues[i + 1].t : null;
    const rawEnd = ends[i] !== undefined && ends[i] > start ? ends[i] : null;
    const end = rawEnd !== null ? rawEnd : estimateLineEnd(cues[i].en, start, next);
    cues[i].words = buildTimedWords(cues[i].en, start, end);
  }
}

function assignSpeakers(cues: Cue[], labels: Array<string | null>): { speakers: SpeakerInfo[]; inferred: boolean } {
  const times: Array<[number, number]> = cues.map((c) => [c.t, c.end]);
  const texts = cues.map((c) => c.en);
  const m = resolveSpeakers(labels, times, texts);
  m.ids.forEach((id, i) => {
    if (cues[i]) cues[i].speaker = id;
  });
  return { speakers: m.speakers, inferred: m.inferred };
}

/** Parse the standard transcript JSON (`segments` + optional `audio_seconds`). */
export function parseTranscript(raw: string): Doc | null {
  let v: any;
  try {
    v = JSON.parse(raw);
  } catch {
    return null;
  }
  if (!v || !Array.isArray(v.segments)) return null;
  const audioSecs = typeof v.audio_seconds === "number" ? v.audio_seconds : 0;
  const cues: Cue[] = [];
  const labels: Array<string | null> = [];
  const ends: number[] = [];
  for (const seg of v.segments) {
    if (!seg || typeof seg !== "object") continue;
    const rawStart = typeof seg.start === "number" ? seg.start : typeof seg.startTime === "number" ? seg.startTime * 1000 : 0;
    const rawEnd = typeof seg.end === "number" ? seg.end : typeof seg.endTime === "number" ? seg.endTime * 1000 : 0;
    const start = rawStart / 1000;
    const end = rawEnd / 1000;
    const text =
      typeof seg.text === "string" && seg.text.trim() !== "" ? seg.text : typeof seg.body === "string" ? seg.body : "";
    const nl = text.indexOf("\n");
    let en: string;
    let zh: string | null = null;
    if (nl >= 0) {
      en = text.slice(0, nl).trim();
      const rest = text.slice(nl + 1).trim();
      zh = rest === "" ? null : rest;
    } else {
      en = text.trim();
    }
    if (!en) continue;
    labels.push(jsonSpeaker(seg));
    const words: Word[] = [];
    if (Array.isArray(seg.words)) {
      for (const w of seg.words) {
        if (!Array.isArray(w)) continue;
        const t = typeof w[0] === "string" ? w[0] : "";
        const startMs = typeof w[1] === "number" ? w[1] : 0;
        const durMs = typeof w[2] === "number" ? w[2] : 0;
        const s = startMs / 1000;
        const e = durMs > 0 ? (startMs + durMs) / 1000 : s;
        if (t) words.push({ text: t, s, e });
      }
    }
    cues.push({ t: start, end, en, zh, words, speaker: null });
    ends.push(end);
  }
  if (cues.length === 0) return null;
  normalizeWords(cues, ends);
  fillMissingWordTimings(cues, ends);
  const { speakers, inferred } = assignSpeakers(cues, labels);
  return { cues, audio_secs: audioSecs, speakers, speaker_inferred: inferred };
}

function vttTime(s: string): number | null {
  const tok = s.trim().split(/\s+/)[0];
  if (!tok) return null;
  const parts = tok.split(":");
  let h = 0;
  let m = 0;
  let secStr = "";
  if (parts.length === 3) {
    h = Number(parts[0]);
    m = Number(parts[1]);
    secStr = parts[2];
  } else if (parts.length === 2) {
    m = Number(parts[0]);
    secStr = parts[1];
  } else {
    return null;
  }
  const sec = Number(secStr.replace(",", "."));
  if (!Number.isFinite(h) || !Number.isFinite(m) || !Number.isFinite(sec)) return null;
  return h * 3600 + m * 60 + sec;
}

function stripVttTags(s: string): string {
  let out = "";
  let inTag = false;
  for (const c of s) {
    if (c === "<" || c === "{") inTag = true;
    else if (c === ">" || c === "}") inTag = false;
    else if (!inTag) out += c;
  }
  return out.trim();
}

export function looksVtt(text: string): boolean {
  const t = text.replace(/^\ufeff/, "").trimStart();
  return t.startsWith("WEBVTT") || t.includes("-->");
}

export function parseVtt(raw: string): Doc {
  const lines = raw.replace(/\r\n/g, "\n").replace(/\r/g, "\n").split("\n");
  const cues: Cue[] = [];
  const labels: Array<string | null> = [];
  let i = 0;
  while (i < lines.length) {
    const trimmed = lines[i].trim();
    if (trimmed.startsWith("NOTE") || trimmed.startsWith("STYLE") || trimmed.startsWith("REGION")) {
      while (i < lines.length && lines[i].trim() !== "") i++;
      continue;
    }
    if (!trimmed.includes("-->")) {
      i++;
      continue;
    }
    const parts = trimmed.split("-->");
    const start = vttTime(parts[0] ?? "");
    const end = vttTime(parts[1] ?? "");
    i++;
    const body: string[] = [];
    let voice: string | null = null;
    while (i < lines.length && lines[i].trim() !== "" && !lines[i].includes("-->")) {
      if (voice === null) voice = vttVoiceName(lines[i]);
      const l = stripVttTags(lines[i]);
      if (l) body.push(l);
      i++;
    }
    if (start === null || end === null) continue;
    const cjk = body.filter((l) => Array.from(l).some(isCjk));
    const latin = body.filter((l) => !Array.from(l).some(isCjk));
    let en = "";
    let zh: string | null = null;
    if (latin.length > 0) {
      en = latin.join(" ");
      zh = cjk.length > 0 ? cjk.join(" ") : null;
    } else {
      zh = cjk.join(" ");
    }
    cues.push({ t: start, end, en, zh, words: [], speaker: null });
    labels.push(voice);
  }
  const ends = cues.map((c) => c.end);
  normalizeWords(cues, ends);
  fillMissingWordTimings(cues, ends);
  const { speakers, inferred } = assignSpeakers(cues, labels);
  return { cues, audio_secs: 0, speakers, speaker_inferred: inferred };
}

function zhTextOf(c: Cue): string | null {
  const z = c.zh ?? "";
  if (z.trim()) return z;
  if (c.en.trim() && Array.from(c.en).some(isCjk)) return c.en;
  return null;
}

export function mergeZhInto(base: Cue[], zhCues: Cue[]): Cue[] {
  const out = base.map((c) => ({ ...c, words: [...c.words] }));
  if (out.length === zhCues.length) {
    out.forEach((o, i) => {
      const t = zhTextOf(zhCues[i]);
      if (t) o.zh = t;
    });
    return out;
  }
  for (const o of out) {
    let best: Cue | null = null;
    let bestD = Infinity;
    for (const z of zhCues) {
      if (zhTextOf(z) === null) continue;
      const d = Math.abs(z.t - o.t);
      if (d < bestD) {
        bestD = d;
        best = z;
      }
    }
    if (best && bestD <= 2.5) {
      const t = zhTextOf(best);
      if (t) o.zh = t;
    }
  }
  return out;
}

function importVttText(raw: string, base: Doc | null): Doc {
  const doc = parseVtt(raw);
  if (doc.cues.length === 0) throw new Error("VTT 解析为空");
  const hasLatin = doc.cues.some((c) => c.en.trim() !== "");
  if (!hasLatin) {
    if (!base) throw new Error("这是中文字幕，请先加载一集再导入");
    if (base.cues.length === 0) throw new Error("当前没有可套用的英文字幕");
    return { ...base, cues: mergeZhInto(base.cues, doc.cues) };
  }
  return { ...doc, audio_secs: base ? base.audio_secs : doc.audio_secs };
}

/** Import experiment pack: `.vtt`, or JSON with segments/sidecar.segments/timings.segments or vtt/vttText (+ zh). */
export function importExperiment(raw: string, fileName: string, base: Doc | null): Doc {
  const text = raw.replace(/^\ufeff/, "");
  const isVtt = fileName.toLowerCase().endsWith(".vtt") || looksVtt(text);
  if (isVtt && !text.trimStart().startsWith("{")) return importVttText(text, base);
  let v: any;
  try {
    v = JSON.parse(text);
  } catch (e: any) {
    throw new Error(`JSON 解析失败：${e?.message ?? e}`);
  }
  const segs = v?.segments ?? v?.sidecar?.segments ?? v?.timings?.segments;
  if (Array.isArray(segs)) {
    const audio = typeof v.audio_seconds === "number" ? v.audio_seconds : base ? base.audio_secs : 0;
    const obj: any = { segments: segs };
    if (audio > 0) obj.audio_seconds = audio;
    const doc = parseTranscript(JSON.stringify(obj));
    if (!doc) throw new Error("segments 解析为空");
    const zhStr = typeof v.zh === "string" ? v.zh : typeof v.zhText === "string" ? v.zhText : "";
    if (looksVtt(zhStr)) {
      const zhCues = parseVtt(zhStr).cues;
      if (zhCues.length > 0) doc.cues = mergeZhInto(doc.cues, zhCues);
    }
    return doc;
  }
  const vttStr = typeof v.vtt === "string" && looksVtt(v.vtt) ? v.vtt : typeof v.vttText === "string" && looksVtt(v.vttText) ? v.vttText : "";
  if (vttStr) {
    const doc = importVttText(vttStr, base);
    const zhStr = typeof v.zh === "string" ? v.zh : typeof v.zhText === "string" ? v.zhText : "";
    if (looksVtt(zhStr)) {
      const zhCues = parseVtt(zhStr).cues;
      if (zhCues.length > 0) doc.cues = mergeZhInto(doc.cues, zhCues);
    }
    return doc;
  }
  throw new Error("找不到 segments 或 vtt 字段");
}

export function clockLabel(sec: number): string {
  const total = Math.max(0, Math.floor(sec));
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  const ss = String(s).padStart(2, "0");
  return h > 0 ? `${h}:${String(m).padStart(2, "0")}:${ss}` : `${m}:${ss}`;
}

function pad(n: number, width = 2): string {
  return String(n).padStart(width, "0");
}

function srtStamp(sec: number): string {
  const ms = Math.max(0, Math.round(sec * 1000));
  const h = Math.floor(ms / 3_600_000);
  const m = Math.floor((ms % 3_600_000) / 60_000);
  const s = Math.floor((ms % 60_000) / 1000);
  const r = ms % 1000;
  return `${pad(h)}:${pad(m)}:${pad(s)},${pad(r, 3)}`;
}

function vttStamp(sec: number): string {
  return srtStamp(sec).replace(",", ".");
}

export function toSrt(doc: Doc, opts: { bilingual?: boolean } = {}): string {
  const out: string[] = [];
  doc.cues.forEach((c, i) => {
    const zh = opts.bilingual ? (c.zh ?? "").trim() : "";
    const text = zh && c.en ? `${c.en}\n${zh}` : c.en || zh || c.zh || "";
    if (!text) return;
    const end = c.end > c.t ? c.end : c.t + 2;
    out.push(`${i + 1}\n${srtStamp(c.t)} --> ${srtStamp(end)}\n${text}\n`);
  });
  return out.join("\n");
}

export function toVtt(doc: Doc, opts: { bilingual?: boolean } = {}): string {
  const out = ["WEBVTT", ""];
  for (const c of doc.cues) {
    const text = opts.bilingual && c.zh ? `${c.en}\n${c.zh}` : c.en || c.zh || "";
    if (!text.trim()) continue;
    const end = c.end > c.t ? c.end : c.t + 2;
    out.push(`${vttStamp(c.t)} --> ${vttStamp(end)}`, text, "");
  }
  return out.join("\n");
}

export function toPlainText(doc: Doc, opts: { timestamps?: boolean; bilingual?: boolean } = {}): string {
  return doc.cues
    .map((c) => {
      const line = opts.bilingual && c.zh ? `${c.en || c.zh}\n${c.en ? c.zh : ""}`.trim() : c.en || c.zh || "";
      if (!line.trim()) return "";
      return opts.timestamps ? `[${clockLabel(c.t)}] ${line}` : line;
    })
    .filter(Boolean)
    .join("\n");
}

export interface DocStats {
  cues: number;
  words: number;
  duration: number;
  zhCues: number;
}

export function docStats(doc: Doc): DocStats {
  const last = doc.cues[doc.cues.length - 1];
  const duration = Math.max(doc.audio_secs || 0, last ? last.end : 0);
  return {
    cues: doc.cues.length,
    words: doc.cues.reduce((n, c) => n + c.words.length, 0),
    duration,
    zhCues: doc.cues.filter((c) => (c.zh ?? "").trim() !== "").length,
  };
}

/** Convert simple {time, speaker, text} lines into a Doc (used by demo tracks). */
export function docFromLines(lines: Array<{ time: number; speaker?: string; text: string }>, duration = 0): Doc {
  const cues: Cue[] = lines.map((l, i) => {
    const next = i + 1 < lines.length ? lines[i + 1].time : null;
    const end = next !== null ? next : estimateLineEnd(l.text, l.time, null);
    return { t: l.time, end, en: l.text, zh: null, words: buildTimedWords(l.text, l.time, end), speaker: 0 };
  });
  const labels = lines.map((l) => l.speaker ?? null);
  const { speakers, inferred } = assignSpeakers(cues, labels);
  return { cues, audio_secs: duration || cues.reduce((m, c) => Math.max(m, c.end), 0), speakers, speaker_inferred: inferred };
}
