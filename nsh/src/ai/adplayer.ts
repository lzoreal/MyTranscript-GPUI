// Ad scan results wired into playback: conservative skip target + per-line marks.
// Pure logic; persistence lives in adplayer_state.ts.

import { analyzeAds, skipAllowed, tagName, type AdRange, type SkipLevel } from "./adscan";

export interface AdPlayerSettings {
  autoSkip: boolean;
  level: SkipLevel;
  /** Skip only strong heuristic hits or AI-confirmed ranges (default: on, avoids false skips). */
  strongOnly: boolean;
  /** Tag ad lines in the player transcript. */
  mark: boolean;
}

export function defaultAdPlayerSettings(): AdPlayerSettings {
  return { autoSkip: false, level: "ads", strongOnly: true, mark: true };
}

export function parseAdPlayerSettings(raw: any): AdPlayerSettings {
  const base = defaultAdPlayerSettings();
  if (!raw || typeof raw !== "object") return base;
  if (typeof raw.autoSkip === "boolean") base.autoSkip = raw.autoSkip;
  if (raw.level === "off" || raw.level === "ads" || raw.level === "ads_promo" || raw.level === "all") base.level = raw.level;
  if (typeof raw.strongOnly === "boolean") base.strongOnly = raw.strongOnly;
  if (typeof raw.mark === "boolean") base.mark = raw.mark;
  return base;
}

const LEVELS: SkipLevel[] = ["ads", "ads_promo", "all", "off"];
export function nextAdLevel(level: SkipLevel): SkipLevel {
  const i = LEVELS.indexOf(level);
  return LEVELS[(i + 1) % LEVELS.length];
}

export function adLevelLabel(level: SkipLevel): string {
  return level === "ads" ? "仅广告" : level === "ads_promo" ? "广告和推广" : level === "all" ? "含填充片段" : "已关闭";
}

export function adTagLabel(tag: string): string {
  return tag === "ad" ? "广告" : tag === "promo" ? "推广" : tag === "filler" ? "填充" : "广告";
}

export interface AdTrackLike {
  id: string;
  transcript?: Array<{ time: number; text: string }>;
  durationSec?: number;
}

/** Turn transcript lines into [start, end, text] cues for analyzeAds. */
export function adCuesFromLines(lines: Array<{ time: number; text: string }>, durationSec: number): Array<[number, number, string]> {
  const cues: Array<[number, number, string]> = [];
  for (let i = 0; i < lines.length; i++) {
    const start = Math.max(0, lines[i].time);
    const nextTime = i + 1 < lines.length ? lines[i + 1].time : durationSec > 0 ? durationSec : start + 6;
    const end = Math.max(start + 0.5, Math.min(nextTime, start + 30));
    cues.push([start, end, lines[i].text || ""]);
  }
  return cues;
}

const rangeCache = new Map<string, AdRange[]>();

/** Heuristic ad ranges for a track's transcript (cached by track id + line count). */
export function adRangesForTrack(track: AdTrackLike | null): AdRange[] {
  if (!track || !track.transcript || track.transcript.length === 0) return [];
  const key = `${track.id}|${track.transcript.length}|${track.durationSec ?? 0}`;
  const cached = rangeCache.get(key);
  if (cached) return cached;
  const ranges = analyzeAds(adCuesFromLines(track.transcript, track.durationSec ?? 0));
  if (rangeCache.size >= 8) {
    const oldest = rangeCache.keys().next().value;
    if (oldest !== undefined) rangeCache.delete(oldest);
  }
  rangeCache.set(key, ranges);
  return ranges;
}

export function clearAdRangeCache(): void {
  rangeCache.clear();
}

/**
 * Return the ad range to jump past when continuous forward playback crosses its start.
 * Seeks/jumps, pauses, levels that exclude the tag, weak hits under strongOnly, and
 * ranges starting at 0 all stay untouched (default settings skip nothing at all).
 */
export function nextAdSkipTarget(ranges: AdRange[], settings: AdPlayerSettings, prevSec: number, curSec: number, durationSec: number): AdRange | null {
  if (!settings.autoSkip || settings.level === "off") return null;
  const delta = curSec - prevSec;
  if (!(delta > 0 && delta <= 3)) return null;
  const limit = Number.isFinite(durationSec) && durationSec > 0 ? durationSec : Number.POSITIVE_INFINITY;
  const sorted = ranges.slice().sort((a, b) => a.start - b.start || a.end - b.end);
  for (const r of sorted) {
    if (!skipAllowed(settings.level, tagName(r))) continue;
    if (settings.strongOnly && !(r.strong || r.ai)) continue;
    const end = Math.min(r.end, limit);
    if (prevSec < r.start && curSec >= r.start && curSec < end && end - curSec >= 0.5) {
      return { ...r, end };
    }
  }
  return null;
}

export function adRangeAt(ranges: AdRange[], sec: number): AdRange | null {
  for (const r of ranges) {
    if (sec >= r.start && sec <= r.end) return r;
  }
  return null;
}
