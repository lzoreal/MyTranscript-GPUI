// Transcript document persistence codec + KV adapter (Storage key `mt.nsh.transcript`).
// Pure validation/serialization; no nsh/IO imports so tests can use memoryKV.

import { KEYS, type KeyValue } from "../study/store";
import type { Cue, Doc, Word } from "./document";
import type { SpeakerInfo } from "./speaker";

export interface TranscriptMeta {
  title: string;
  show: string;
  date: string;
}

export interface TranscriptPack {
  version: 1;
  meta: TranscriptMeta;
  doc: Doc;
  savedAt: number;
}

/** Hard cap keeping one transcript well inside the 5 MB nsh Storage budget. */
export const MAX_TRANSCRIPT_CHARS = 1_500_000;

function finite(n: unknown): n is number {
  return typeof n === "number" && Number.isFinite(n);
}

function readWords(raw: any): Word[] | null {
  if (!Array.isArray(raw)) return null;
  const out: Word[] = [];
  for (const w of raw) {
    if (!w || typeof w !== "object") return null;
    if (typeof w.text !== "string" || !finite(w.s) || !finite(w.e)) return null;
    out.push({ text: w.text, s: w.s, e: w.e });
  }
  return out;
}

function readCue(raw: any): Cue | null {
  if (!raw || typeof raw !== "object") return null;
  if (!finite(raw.t) || !finite(raw.end) || typeof raw.en !== "string") return null;
  const zh = raw.zh === undefined || raw.zh === null ? null : typeof raw.zh === "string" ? raw.zh : undefined;
  if (zh === undefined) return null;
  const words = readWords(raw.words);
  if (!words) return null;
  const speaker = raw.speaker === undefined || raw.speaker === null ? null : Number.isInteger(raw.speaker) ? raw.speaker : undefined;
  if (speaker === undefined) return null;
  return { t: raw.t, end: raw.end, en: raw.en, zh, words, speaker };
}

function readSpeakers(raw: any): SpeakerInfo[] | null {
  if (!Array.isArray(raw)) return null;
  const out: SpeakerInfo[] = [];
  for (const s of raw) {
    if (!s || typeof s !== "object") return null;
    if (!Number.isInteger(s.id) || typeof s.name !== "string" || !finite(s.count) || !finite(s.first_t) || !finite(s.secs)) return null;
    out.push({ id: s.id, name: s.name, count: s.count, first_t: s.first_t, secs: s.secs });
  }
  return out;
}

/** Validate a stored or in-memory document; returns a clean copy or null. */
export function readDoc(raw: any): Doc | null {
  if (!raw || typeof raw !== "object") return null;
  if (!Array.isArray(raw.cues) || raw.cues.length === 0 || raw.cues.length > 100_000) return null;
  const cues: Cue[] = [];
  for (const rawCue of raw.cues) {
    const cue = readCue(rawCue);
    if (!cue) return null;
    cues.push(cue);
  }
  if (!finite(raw.audio_secs) || raw.audio_secs < 0) return null;
  const speakers = readSpeakers(raw.speakers);
  if (!speakers) return null;
  if (typeof raw.speaker_inferred !== "boolean") return null;
  return { cues, audio_secs: raw.audio_secs, speakers, speaker_inferred: raw.speaker_inferred };
}

export function serializeTranscript(meta: TranscriptMeta, doc: Doc, savedAt: number = Date.now()): string | null {
  const pack: TranscriptPack = {
    version: 1,
    meta: { title: String(meta.title ?? ""), show: String(meta.show ?? ""), date: String(meta.date ?? "") },
    doc,
    savedAt,
  };
  let raw: string;
  try {
    raw = JSON.stringify(pack);
  } catch {
    return null;
  }
  return raw.length > MAX_TRANSCRIPT_CHARS ? null : raw;
}

export function parseStoredTranscript(raw: string | null | undefined): TranscriptPack | null {
  if (!raw) return null;
  let v: any;
  try {
    v = JSON.parse(raw);
  } catch {
    return null;
  }
  if (!v || typeof v !== "object" || v.version !== 1) return null;
  const doc = readDoc(v.doc);
  if (!doc) return null;
  const meta = {
    title: typeof v.meta?.title === "string" ? v.meta.title : "",
    show: typeof v.meta?.show === "string" ? v.meta.show : "",
    date: typeof v.meta?.date === "string" ? v.meta.date : "",
  };
  const savedAt = finite(v.savedAt) ? v.savedAt : 0;
  return { version: 1, meta, doc, savedAt };
}

export async function saveTranscriptPack(kv: KeyValue, meta: TranscriptMeta, doc: Doc, savedAt: number = Date.now()): Promise<boolean> {
  const raw = serializeTranscript(meta, doc, savedAt);
  if (raw === null) return false;
  try {
    await kv.setItem(KEYS.transcript, raw);
    return true;
  } catch {
    return false;
  }
}

export async function loadTranscriptPack(kv: KeyValue): Promise<TranscriptPack | null> {
  try {
    return parseStoredTranscript(await kv.getItem(KEYS.transcript));
  } catch {
    return null;
  }
}
