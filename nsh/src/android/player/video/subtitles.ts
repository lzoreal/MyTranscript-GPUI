// Episode subtitle loading for the video page: fetch the RSS transcript (VTT/SRT/JSON), parse it
// with the shared transcript document module, cache per episode and attach lines to the live track.

import { signal } from "nsh";
import { queue, track } from "../../../store";
import { importExperiment, looksVtt, parseTranscript, parseVtt, type Doc } from "../../../transcript/document";
import type { SubtitleLine, SubtitleState, VideoEpisode } from "./types";
import { videoTrackId } from "./playback";

export const subtitleStates = signal<Record<string, SubtitleState>>({});
let loadSeq = 0;
const pending = new Map<string, number>();

export function subtitleStateFor(key: string): SubtitleState {
  return subtitleStates()[key] ?? { phase: "idle", lines: [] };
}

function setSubtitleState(key: string, next: SubtitleState): void {
  subtitleStates.set({ ...subtitleStates(), [key]: next });
}

function linesFromDoc(doc: Doc): SubtitleLine[] {
  const speakers = new Map<number, string>();
  for (const sp of doc.speakers) speakers.set(sp.id, sp.name);
  const out: SubtitleLine[] = [];
  for (const c of doc.cues) {
    const en = (c.en ?? "").trim();
    const zh = (c.zh ?? "").trim();
    const text = en || zh;
    if (!text) continue;
    const speaker = !doc.speaker_inferred && typeof c.speaker === "number" ? speakers.get(c.speaker) ?? "" : "";
    const line: SubtitleLine = { time: Math.max(0, c.t), speaker, text };
    if (en && zh && zh !== en) line.zh = zh;
    out.push(line);
  }
  return out;
}

function trackSubtitleLines(trackId: string): SubtitleLine[] | null {
  const t = track();
  if (!t || t.id !== trackId || !t.transcript || t.transcript.length === 0) return null;
  return t.transcript.map((l) => ({ time: l.time, speaker: l.speaker ?? "", text: l.text }));
}

function attachTranscriptToTrack(trackId: string, lines: SubtitleLine[]): void {
  const t = track();
  if (!t || t.id !== trackId || lines.length === 0) return;
  const same =
    t.transcript &&
    t.transcript.length === lines.length &&
    t.transcript.every((l, i) => l.time === lines[i].time && l.text === lines[i].text && (l.speaker ?? "") === lines[i].speaker);
  if (same) return;
  const next = lines.map((l) => ({ time: l.time, speaker: l.speaker, text: l.text }));
  track.update((cur) => (cur && cur.id === trackId ? { ...cur, transcript: next } : cur));
  queue.update((list) => list.map((item) => (item.id === trackId ? { ...item, transcript: next } : item)));
}

function parseSubtitleRaw(raw: string, fileName: string): Doc | null {
  const text = raw.replace(/^\ufeff/, "");
  const trimmed = text.trimStart();
  if (!trimmed) return null;
  if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
    const direct = parseTranscript(text);
    if (direct) return direct;
    try {
      const doc = importExperiment(text, fileName, null);
      return doc.cues.length > 0 ? doc : null;
    } catch {
      return null;
    }
  }
  if (looksVtt(text)) {
    const doc = parseVtt(text);
    return doc.cues.length > 0 ? doc : null;
  }
  return null;
}

async function fetchSubtitleDoc(url: string): Promise<Doc> {
  const res = await fetch(url, { headers: { Accept: "application/json, text/vtt, text/plain, */*" } });
  if (!res.ok) throw new Error(`加载字幕失败：HTTP ${res.status}`);
  const raw = await res.text();
  if (!raw.trim()) throw new Error("加载字幕失败：字幕内容为空");
  const name = url.split("?")[0].split("/").pop() || "subtitle";
  const doc = parseSubtitleRaw(raw, name);
  if (!doc) throw new Error("加载字幕失败：无法解析字幕格式");
  return doc;
}

/** Ensure a subtitle state exists for this episode. `force` reloads from the RSS transcript URL. */
export async function ensureVideoSubtitle(ep: VideoEpisode, force = false): Promise<void> {
  const key = ep.key;
  const trackId = videoTrackId(ep.sub, ep.item);
  const prev = subtitleStates()[key];
  if (!force && prev && (prev.phase === "loading" || prev.phase === "ready" || prev.phase === "error")) {
    if (prev.phase === "ready" && prev.lines.length > 0) attachTranscriptToTrack(trackId, prev.lines);
    return;
  }
  const fromTrack = force ? null : trackSubtitleLines(trackId);
  if (fromTrack && fromTrack.length > 0) {
    setSubtitleState(key, { phase: "ready", lines: fromTrack, source: "track" });
    return;
  }
  const url = (ep.item.transcriptUrl ?? "").trim();
  if (!url) {
    setSubtitleState(key, { phase: "ready", lines: [], source: "none" });
    return;
  }
  const seq = ++loadSeq;
  pending.set(key, seq);
  setSubtitleState(key, { phase: "loading", lines: [] });
  try {
    const doc = await fetchSubtitleDoc(url);
    if (pending.get(key) !== seq) return;
    pending.delete(key);
    const lines = linesFromDoc(doc);
    setSubtitleState(key, { phase: "ready", lines, source: "rss" });
    attachTranscriptToTrack(trackId, lines);
  } catch (err) {
    if (pending.get(key) !== seq) return;
    pending.delete(key);
    setSubtitleState(key, {
      phase: "error",
      lines: [],
      error: err instanceof Error ? err.message : String(err),
    });
  }
}

/** If the track for this episode is current and its subtitles are cached, attach them. */
export function attachLoadedSubtitle(ep: VideoEpisode): void {
  const st = subtitleStates()[ep.key];
  if (!st || st.phase !== "ready" || st.lines.length === 0) return;
  attachTranscriptToTrack(videoTrackId(ep.sub, ep.item), st.lines);
}
