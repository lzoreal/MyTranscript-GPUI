// Shared state + persistence for AI/study/transcript screens (nsh Storage backed).

import { Clipboard, Storage, signal } from "nsh";
import { buildMindMap, type MindMap } from "../ai/mindmap";
import { parseOverview, extractMentions, type Overview } from "../ai/overview";
import { defaultSettings, parseSettings, loadJSON, saveJSON, KEYS, type KeyValue, type AiSettings } from "../study/store";
import { Study } from "../study/srs";
import { ExcerptStore, captureExcerpt, type Excerpt } from "../study/excerpts";
import { parseTranscript, docFromLines, importExperiment, type Doc, type Cue } from "../transcript/document";
import { loadTranscriptPack, saveTranscriptPack, type TranscriptMeta } from "../transcript/persist";
import { archiveEpisode, parseArchivedList, type ArchivedEp } from "../ai/library";
import { bootstrapRules } from "../ai/rules_state";
import { bootstrapAdPlayer } from "../ai/adplayer_state";
import { localDate } from "../study/listening";
import { DEMO_TRANSCRIPT } from "../data/content";
import { playDemo, track, showToast } from "../store";

const kv: KeyValue = {
  getItem: (k) => Storage.getItem(k),
  setItem: (k, v) => Storage.setItem(k, v),
  removeItem: (k) => Storage.removeItem(k),
};

export const settings = signal<AiSettings>(defaultSettings());
export const studyStore = signal<Study>(new Study());
export const excerptStore = signal<ExcerptStore>(new ExcerptStore());
export const transcriptDoc = signal<Doc>(demoDoc());
export const transcriptMeta = signal<{ title: string; show: string; date: string }>({ title: "夜航", show: "MyTranscript Studio", date: "" });
/** Timestamp of the last successful persist to `mt.nsh.transcript` (null until saved/loaded). */
export const transcriptSavedAt = signal<number | null>(null);
export const transcriptSaveError = signal<string | null>(null);
/** Transcripts replaced by a newer import, kept for cross-episode library Q&A. */
export const archivedTranscripts = signal<ArchivedEp[]>([]);
/** Custom speaker display names keyed by `overrideKey(episodeId, speakerId)`. */
export const speakerNames = signal<Record<string, string>>({});
export const aiOverview = signal<Overview | null>(null);
export const aiMindmap = signal<MindMap | null>(null);
export const aiBusy = signal(false);
export const aiError = signal<string | null>(null);

export function demoDoc(): Doc {
  const lines = DEMO_TRANSCRIPT.map((l) => ({ time: l.time, speaker: l.speaker, text: l.text }));
  const doc = docFromLines(lines, 30);
  return doc;
}

let booted = false;
export async function bootstrapAiState(): Promise<void> {
  if (booted) return;
  booted = true;
  try {
    const raw = await kv.getItem(KEYS.config);
    settings.set(parseSettings(raw));
  } catch {}
  try {
    const rawStudy = await loadJSON<any>(kv, KEYS.study, null);
    if (rawStudy) studyStore.set(Study.fromJSON(rawStudy));
  } catch {}
  try {
    const rawEx = await loadJSON<any>(kv, KEYS.excerpts, null);
    if (rawEx) excerptStore.set(ExcerptStore.fromJSON(rawEx));
  } catch {}
  try {
    const pack = await loadTranscriptPack(kv);
    if (pack) {
      transcriptDoc.set(pack.doc);
      transcriptMeta.set(pack.meta);
      transcriptSavedAt.set(pack.savedAt || null);
    }
  } catch {}
  try {
    const rawLib = await loadJSON<any>(kv, KEYS.library, null);
    if (rawLib) archivedTranscripts.set(parseArchivedList(rawLib));
  } catch {}
  try {
    await bootstrapRules();
  } catch {}
  try {
    await bootstrapAdPlayer();
  } catch {}
  try {
    const rawSp = await loadJSON<any>(kv, KEYS.speakers, null);
    if (rawSp && typeof rawSp === "object" && !Array.isArray(rawSp)) {
      const clean: Record<string, string> = {};
      for (const [k, v] of Object.entries(rawSp)) {
        if (typeof v === "string" && v.trim()) clean[k] = v.trim().slice(0, 24);
      }
      speakerNames.set(clean);
    }
  } catch {}
}

/** Episode id used by local study/excerpt/speaker records. */
export function currentEpisodeId(): string {
  const meta = transcriptMeta();
  if (meta.title === "夜航" && meta.show === "MyTranscript Studio" && !meta.date) return "demo:night-flight";
  return `local:${meta.show}|${meta.title}|${meta.date}`;
}

/** Set or clear a custom speaker name for the current episode and persist `mt.nsh.speakers`. */
export function renameSpeaker(episodeId: string, speakerId: number, rawName: string): void {
  const key = `${episodeId}:${speakerId}`;
  const next = { ...speakerNames() };
  const name = Array.from(rawName.trim()).slice(0, 24).join("");
  if (name) next[key] = name;
  else delete next[key];
  speakerNames.set(next);
  void saveJSON(kv, KEYS.speakers, next);
}

function persistSoon(): void {
  if (!booted) return;
  void saveJSON(kv, KEYS.config, settings());
  void saveJSON(kv, KEYS.study, studyStore());
  void saveJSON(kv, KEYS.excerpts, excerptStore());
}

export function updateSettings(next: AiSettings): void {
  settings.set(next);
  persistSoon();
}

export function commitStudy(next: Study): void {
  // Store a fresh instance so signal subscribers always re-render (nsh signal skips identical refs).
  studyStore.set(Study.fromJSON(JSON.parse(JSON.stringify(next))));
  persistSoon();
}

export function commitExcerpts(next: ExcerptStore): void {
  excerptStore.set(ExcerptStore.fromJSON(JSON.parse(JSON.stringify(next))));
  persistSoon();
}

/** Replace the current transcript document and persist it to `mt.nsh.transcript`. */
export function commitTranscript(nextDoc: Doc, nextMeta: TranscriptMeta = transcriptMeta()): void {
  const prevMeta = transcriptMeta();
  const prevDoc = transcriptDoc();
  const prevKey = `${prevMeta.show}|${prevMeta.title}|${prevMeta.date}`;
  const nextKey = `${nextMeta.show}|${nextMeta.title}|${nextMeta.date}`;
  // A different document replaces the previous one: keep the replaced transcript for library Q&A.
  if (prevKey !== nextKey) {
    const archived = archiveEpisode(archivedTranscripts(), prevMeta, prevDoc, transcriptSavedAt() ?? Date.now());
    if (archived !== archivedTranscripts()) {
      archivedTranscripts.set(archived);
      void saveJSON(kv, KEYS.library, archived);
    }
  }
  transcriptDoc.set(nextDoc);
  transcriptMeta.set(nextMeta);
  const savedAt = Date.now();
  transcriptSavedAt.set(savedAt);
  transcriptSaveError.set(null);
  void saveTranscriptPack(kv, nextMeta, nextDoc, savedAt).then((ok) => {
    if (!ok) {
      transcriptSavedAt.set(null);
      transcriptSaveError.set("转写未能保存到本机存储");
    }
  });
}

/**
 * Import a `.vtt` or JSON experiment pack from raw text (clipboard or picked file).
 * File imports adopt the file stem as the title and stamp today's date; clipboard keeps the current meta.
 */
export function importTranscriptText(raw: string, fileName: string): Doc {
  const prevDoc = transcriptDoc();
  const prevMeta = transcriptMeta();
  const nextDoc = importExperiment(raw, fileName, prevDoc);
  const lower = fileName.toLowerCase();
  let nextMeta: TranscriptMeta = prevMeta;
  if (lower.endsWith(".vtt") || lower.endsWith(".json")) {
    const stem = fileName.replace(/\.[^.]+$/, "").trim();
    if (stem && stem.toLowerCase() !== "clipboard") {
      nextMeta = { title: stem, show: prevMeta.show, date: prevMeta.date || localDate(Date.now()).date };
    }
  }
  commitTranscript(nextDoc, nextMeta);
  return nextDoc;
}

export function cuesAsRefs(doc: Doc = transcriptDoc()): Array<{ t: number; end: number; en: string }> {
  return doc.cues.map((c: Cue) => ({ t: c.t, end: c.end, en: c.en }));
}

/** Capture excerpt for a demo/current transcript line (also used from Player transcript). */
export function captureLineExcerpt(idx: number): Excerpt | null {
  const doc = transcriptDoc();
  const meta = transcriptMeta();
  const ex = captureExcerpt({ episodeId: "demo:night-flight", episodeTitle: meta.title, show: meta.show }, cuesAsRefs(doc), idx, Date.now());
  if (!ex) return null;
  const store = excerptStore();
  if (!store.add(ex)) {
    showToast("已在摘录中");
    return null;
  }
  commitExcerpts(store);
  showToast("已加入摘录");
  return ex;
}

export function openDemoTranscript(): void {
  if (!track()) playDemo({ openPlayer: false });
  else if (!track()?.transcript) playDemo({ openPlayer: false });
}

export function findCurrentLineIndex(sec: number): number {
  const doc = transcriptDoc();
  let idx = 0;
  for (let i = 0; i < doc.cues.length; i++) if (doc.cues[i].t <= sec + 0.05) idx = i;
  return idx;
}

export function localOverview(doc: Doc = transcriptDoc()): Overview {
  const text = doc.cues.map((c) => c.en || c.zh || "").join(" ");
  const lines = doc.cues.filter((c) => c.en.trim()).slice(0, 5);
  return {
    one_line: lines[0]?.en?.trim() ?? "",
    points: lines.map((c) => ({ at: c.t, text: c.en.trim() })),
    mentions: extractMentions(text),
  };
}

export function ensureMindmap(title: string, doc: Doc = transcriptDoc()): MindMap {
  const existing = aiMindmap();
  if (existing) return existing;
  const map = buildMindMap(title, [], doc.cues.map((c) => [c.t, c.en || c.zh || ""] as [number, string]));
  aiMindmap.set(map);
  return map;
}

export async function copyText(label: string, text: string): Promise<void> {
  try {
    const res = await Clipboard.writeText(text);
    if (res === "failed") showToast(`${label}失败`);
    else showToast(`已复制${label}`);
  } catch {
    showToast(`${label}失败`);
  }
}
