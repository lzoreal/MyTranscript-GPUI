// Cross-episode Q&A library: converts local transcripts into CorpusEp entries and keeps
// replaced transcripts archived so searches and answers span real episodes.
// Pure logic; state.ts owns the persisted signal.

import { citationName, type CorpusEp, type LibHit } from "./ask";
import { clockLabel, type Doc } from "../transcript/document";
import { readDoc, type TranscriptMeta } from "../transcript/persist";

export interface ArchivedEp {
  id: string;
  meta: TranscriptMeta;
  doc: Doc;
  savedAt: number;
}

export const MAX_ARCHIVED = 6;
export const MAX_LIBRARY_CHARS = 2_000_000;

/** The built-in demo transcript is sample content, not a library episode. */
export function isSampleEpisode(meta: TranscriptMeta): boolean {
  return meta.title.trim() === "夜航" && meta.show.trim() === "MyTranscript Studio" && meta.date.trim() === "";
}

export function episodeKey(meta: TranscriptMeta): string {
  return `${meta.show.trim()}|${meta.title.trim()}|${meta.date.trim()}`;
}

export function docToCorpusCues(doc: Doc): CorpusEp["cues"] {
  return doc.cues.map((c) => [c.t, c.end, c.en || c.zh || "", c.zh ?? ""] as CorpusEp["cues"][number]);
}

export function episodeToCorpus(meta: TranscriptMeta, doc: Doc): CorpusEp {
  return { id: episodeKey(meta), show: meta.show || meta.title, title: meta.title || "未命名", cues: docToCorpusCues(doc) };
}

function episodeChars(meta: TranscriptMeta, doc: Doc): number {
  try {
    return JSON.stringify({ meta, doc }).length;
  } catch {
    return Number.MAX_SAFE_INTEGER;
  }
}

/** Archive a replaced transcript (deduped by show|title|date, newest kept, bounded by count and chars). */
export function archiveEpisode(list: ArchivedEp[], meta: TranscriptMeta, doc: Doc, savedAt: number): ArchivedEp[] {
  if (isSampleEpisode(meta)) return list;
  if (doc.cues.length === 0) return list;
  if (episodeChars(meta, doc) > MAX_LIBRARY_CHARS) return list;
  const key = episodeKey(meta);
  const next = [{ id: key, meta: { ...meta }, doc, savedAt }, ...list.filter((e) => e.id !== key)].slice(0, MAX_ARCHIVED);
  let total = 0;
  const kept: ArchivedEp[] = [];
  for (const ep of next) {
    const size = episodeChars(ep.meta, ep.doc);
    if (total + size > MAX_LIBRARY_CHARS) break;
    total += size;
    kept.push(ep);
  }
  return kept;
}

export function parseArchivedList(raw: any): ArchivedEp[] {
  if (!Array.isArray(raw)) return [];
  const out: ArchivedEp[] = [];
  for (const item of raw) {
    if (!item || typeof item !== "object") continue;
    const doc = readDoc(item.doc);
    if (!doc) continue;
    const meta = {
      title: typeof item.meta?.title === "string" ? item.meta.title : "",
      show: typeof item.meta?.show === "string" ? item.meta.show : "",
      date: typeof item.meta?.date === "string" ? item.meta.date : "",
    };
    if (isSampleEpisode(meta)) continue;
    out.push({ id: episodeKey(meta), meta, doc, savedAt: typeof item.savedAt === "number" ? item.savedAt : 0 });
    if (out.length >= MAX_ARCHIVED) break;
  }
  return out;
}

/** All searchable episodes: current transcript (unless still the built-in sample) followed by archived ones. */
export function libraryCorpus(meta: TranscriptMeta, doc: Doc, archived: ArchivedEp[]): CorpusEp[] {
  const eps: CorpusEp[] = [];
  const seen = new Set<string>();
  if (!isSampleEpisode(meta) && doc.cues.length > 0) {
    const ep = episodeToCorpus(meta, doc);
    eps.push(ep);
    seen.add(ep.id);
  }
  for (const a of archived) {
    if (seen.has(a.id)) continue;
    seen.add(a.id);
    eps.push(episodeToCorpus(a.meta, a.doc));
  }
  return eps;
}

export function hitSourceLabel(hit: LibHit): string {
  return citationName(hit.show, hit.title);
}

export function hitSourceLine(hit: LibHit): string {
  return `${hitSourceLabel(hit)} · ${clockLabel(hit.start)}`;
}

/** Merge duplicate episodes hitting the same cue (searchLibrary caps 3 cues per episode). */
export function uniqueLibraryHits(hits: LibHit[]): LibHit[] {
  const seen = new Set<string>();
  const out: LibHit[] = [];
  for (const h of hits) {
    const key = `${h.ep}#${h.index}`;
    if (seen.has(key)) continue;
    seen.add(key);
    out.push(h);
  }
  return out;
}
