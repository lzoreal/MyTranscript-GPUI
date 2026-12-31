// Real listening history: aggregates actual playback seconds into ListeningEntry records.
// Pure logic (no nsh/IO); listening_store.ts persists the log through nsh Storage.

import type { ListeningEntry } from "./yearreview";

export interface ListenMeta {
  episodeId: string;
  show: string;
  title: string;
}

export interface ListeningLog {
  entries: ListeningEntry[];
  finished: ListeningEntry[];
}

export interface TrackerState {
  metaKey: string | null;
  lastSec: number;
  finishedKey: string | null;
}

export function emptyLog(): ListeningLog {
  return { entries: [], finished: [] };
}

export function newTracker(): TrackerState {
  return { metaKey: null, lastSec: 0, finishedKey: null };
}

function pad2(n: number): string {
  return String(n).padStart(2, "0");
}

/** Local calendar date strings for an epoch timestamp. */
export function localDate(ms: number): { year: number; month: string; date: string } {
  const d = new Date(ms);
  const y = d.getFullYear();
  const m = d.getMonth() + 1;
  const day = d.getDate();
  return { year: y, month: `${y}-${pad2(m)}`, date: `${y}-${pad2(m)}-${pad2(day)}` };
}

function metaKeyOf(meta: ListenMeta): string {
  return `${meta.episodeId}::${meta.show}::${meta.title}`;
}

function cleanLog(raw: any): ListeningLog {
  const read = (list: any): ListeningEntry[] => {
    if (!Array.isArray(list)) return [];
    const out: ListeningEntry[] = [];
    for (const it of list) {
      if (!it || typeof it !== "object") continue;
      const episodeId = typeof it.episodeId === "string" ? it.episodeId : "";
      const month = typeof it.month === "string" && /^\d{4}-\d{2}$/.test(it.month) ? it.month : "";
      const seconds = Number(it.seconds);
      if (!episodeId || !month || !Number.isFinite(seconds) || seconds <= 0) continue;
      out.push({
        episodeId,
        show: typeof it.show === "string" && it.show ? it.show : "未知节目",
        title: typeof it.title === "string" && it.title ? it.title : "未命名单集",
        seconds: Math.round(seconds * 10) / 10,
        month,
        date: typeof it.date === "string" && it.date ? it.date : `${month}-01`,
      });
    }
    return out;
  };
  return { entries: read(raw?.entries), finished: read(raw?.finished) };
}

export function parseListeningLog(raw: any): ListeningLog {
  return cleanLog(raw);
}

/** Add listened seconds to today's entry for this episode (one entry per episode per local day). */
export function addSeconds(log: ListeningLog, meta: ListenMeta, seconds: number, nowMs: number): ListeningLog {
  if (!(seconds > 0) || !meta.episodeId) return log;
  const { month, date } = localDate(nowMs);
  const entries = log.entries.slice();
  const idx = entries.findIndex((e) => e.episodeId === meta.episodeId && e.date === date);
  if (idx >= 0) {
    entries[idx] = { ...entries[idx], show: meta.show || entries[idx].show, title: meta.title || entries[idx].title, seconds: Math.round((entries[idx].seconds + seconds) * 10) / 10 };
  } else {
    entries.push({ episodeId: meta.episodeId, show: meta.show || "未知节目", title: meta.title || "未命名单集", seconds: Math.round(seconds * 10) / 10, month, date });
  }
  return { entries, finished: log.finished };
}

export function addFinished(log: ListeningLog, meta: ListenMeta, nowMs: number, seconds: number): ListeningLog {
  const { month, date } = localDate(nowMs);
  const exists = log.finished.some((e) => e.episodeId === meta.episodeId && e.date === date);
  if (exists) return log;
  const entry: ListeningEntry = {
    episodeId: meta.episodeId,
    show: meta.show || "未知节目",
    title: meta.title || "未命名单集",
    seconds: Math.max(1, Math.round(seconds * 10) / 10),
    month,
    date,
  };
  return { entries: log.entries, finished: [...log.finished, entry] };
}

export interface TickResult {
  tracker: TrackerState;
  log: ListeningLog;
  changed: boolean;
}

/**
 * Advance the playback tracker by one progress observation.
 * Only normal forward playback increments seconds: pauses reset the baseline, and jumps
 * (seeks, track switches) are ignored so scrubbing never inflates listening history.
 */
export function trackerTick(
  tracker: TrackerState,
  log: ListeningLog,
  meta: ListenMeta,
  currentSec: number,
  durationSec: number,
  playing: boolean,
  nowMs: number,
): TickResult {
  const key = metaKeyOf(meta);
  let next = tracker;
  if (tracker.metaKey !== key) {
    next = { metaKey: key, lastSec: currentSec, finishedKey: tracker.finishedKey };
  }
  if (!playing) {
    return { tracker: { ...next, lastSec: currentSec }, log, changed: false };
  }
  const delta = currentSec - next.lastSec;
  let changed = false;
  let out = log;
  if (delta > 0 && delta <= 3) {
    out = addSeconds(out, meta, delta, nowMs);
    changed = true;
  }
  next = { ...next, lastSec: currentSec };
  if (durationSec > 0 && currentSec >= durationSec * 0.92) {
    const { date } = localDate(nowMs);
    const finKey = `${key}::${date}`;
    if (next.finishedKey !== finKey) {
      const withFin = addFinished(out, meta, nowMs, currentSec);
      if (withFin !== out) {
        out = withFin;
        changed = true;
      }
      next = { ...next, finishedKey: finKey };
    }
  }
  return { tracker: next, log: out, changed };
}

/** Completion report from the player's end event. */
export function trackerFinished(tracker: TrackerState, log: ListeningLog, meta: ListenMeta, seconds: number, nowMs: number): TickResult {
  const key = metaKeyOf(meta);
  const { date } = localDate(nowMs);
  const finKey = `${key}::${date}`;
  if (tracker.finishedKey === finKey) return { tracker, log, changed: false };
  const out = addFinished(log, meta, nowMs, seconds);
  return { tracker: { ...tracker, finishedKey: finKey }, log: out, changed: out !== log };
}

export function totalListeningSeconds(log: ListeningLog): number {
  return log.entries.reduce((n, e) => n + Math.max(0, e.seconds), 0);
}

/** A log counts as real data once at least one second of playback was recorded. */
export function hasRealListening(log: ListeningLog): boolean {
  return totalListeningSeconds(log) >= 1;
}

/** Years (descending) that have listening entries. */
export function listeningYears(log: ListeningLog): number[] {
  const set = new Set<number>();
  for (const e of log.entries) {
    const y = Number(e.month.slice(0, 4));
    if (Number.isFinite(y) && y > 0) set.add(y);
  }
  return [...set].sort((a, b) => b - a);
}

export function listenMetaOf(track: { id: string; title: string; subtitle?: string; kind?: string }): ListenMeta {
  const kind = track.kind ?? "";
  let show = track.subtitle ?? "";
  if (kind === "demo") show = "MyTranscript Studio";
  else if (kind === "music") show = track.subtitle || "音乐";
  return { episodeId: track.id, show: show.trim() || "未知节目", title: track.title || "未命名单集" };
}
