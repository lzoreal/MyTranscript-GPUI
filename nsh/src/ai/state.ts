// Shared state + persistence for AI/study/transcript screens (nsh Storage backed).

import { Clipboard, Storage, signal } from "nsh";
import { buildMindMap, type MindMap } from "../ai/mindmap";
import { parseOverview, extractMentions, type Overview } from "../ai/overview";
import { defaultSettings, parseSettings, loadJSON, saveJSON, KEYS, type KeyValue, type AiSettings } from "../study/store";
import { Study } from "../study/srs";
import { ExcerptStore, captureExcerpt, type Excerpt } from "../study/excerpts";
import { parseTranscript, docFromLines, type Doc, type Cue } from "../transcript/document";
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
