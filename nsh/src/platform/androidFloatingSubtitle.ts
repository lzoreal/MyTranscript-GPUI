// App-side bridge to the Android system floating subtitle overlay.
//
// The native host owns the overlay window, its foreground service and the persisted switch;
// this module only derives the "current sentence + next sentence" frame from the real playback
// store and pushes it via `platform/android.ts`. Off Android, in Web, or without the native
// host every function degrades to a harmless no-op and nothing is fabricated.

import { lineIndexAt } from "../desktop/captions";
import { playback, track, type PlaybackStatus } from "../store";
import {
  hostAvailable,
  syncFloatingSubtitle,
  type AndroidFloatingSubtitlePayload,
} from "./android";

export interface FloatingSubtitleLine {
  time: number;
  text: string;
  speaker?: string | null;
}

export interface FloatingSubtitleSnapshot {
  track: {
    title: string;
    subtitle?: string;
    isLive?: boolean;
    transcript?: ReadonlyArray<{ time: number; text: string; speaker?: string }> | null;
    lyrics?: ReadonlyArray<{ time: number; text: string }> | null;
  } | null;
  status: PlaybackStatus;
  current: number;
}

const LINE_END_FALLBACK_SEC = 4;
const HEADER_MAX = 120;
const PRIMARY_MAX = 240;
const SECONDARY_MAX = 200;
const TITLE_MAX = 160;

function cleanText(value: unknown, max: number): string {
  if (typeof value !== "string") return "";
  const collapsed = value.replace(/\s+/g, " ").trim();
  return collapsed.length > max ? collapsed.slice(0, max) : collapsed;
}

/** `m:ss` clock used by the overlay footer time range. */
export function floatingClock(seconds: number): string {
  const total = Number.isFinite(seconds) ? Math.max(0, Math.floor(seconds)) : 0;
  const minutes = Math.floor(total / 60);
  const rest = total % 60;
  return `${minutes}:${rest < 10 ? "0" : ""}${rest}`;
}

function timedLines(
  raw: ReadonlyArray<{ time: number; text: string }> | null | undefined,
): FloatingSubtitleLine[] {
  if (!Array.isArray(raw)) return [];
  const out: FloatingSubtitleLine[] = [];
  for (const line of raw) {
    if (!line || typeof line.time !== "number" || !Number.isFinite(line.time)) continue;
    const text = typeof line.text === "string" ? line.text : "";
    if (text.trim().length === 0) continue;
    out.push({ time: Math.max(0, line.time), text });
  }
  return out;
}

/**
 * Builds the overlay frame for the playing track at `snapshot.current`:
 * primary = current sentence, secondary = next sentence, footer = `m:ss–m:ss`.
 * Transcript lines win over lyrics (same precedence as the player/desktop captions).
 */
export function buildFloatingSubtitlePayload(
  snapshot: FloatingSubtitleSnapshot | null | undefined,
): AndroidFloatingSubtitlePayload {
  const source = snapshot?.track ?? null;
  if (!source) {
    return { title: "", header: "", primary: "还没有正在播放的单集", secondary: "", footer: "" };
  }
  const title = cleanText(source.title, TITLE_MAX);
  const subtitle = cleanText(source.subtitle, TITLE_MAX);
  const header = cleanText([title, subtitle].filter((part) => part.length > 0).join(" · "), HEADER_MAX);
  const transcript = timedLines(source.transcript);
  const lines = transcript.length > 0 ? transcript : timedLines(source.lyrics);
  if (lines.length === 0) {
    return { title, header, primary: "暂无字幕", secondary: "", footer: "" };
  }
  const currentTime =
    typeof snapshot?.current === "number" && Number.isFinite(snapshot.current) ? Math.max(0, snapshot.current) : 0;
  const index = Math.max(0, lineIndexAt(lines, currentTime));
  const currentLine = lines[index];
  const nextLine = lines[index + 1];
  const start = Math.max(0, currentLine.time);
  const end = nextLine && nextLine.time > start ? nextLine.time : start + LINE_END_FALLBACK_SEC;
  return {
    title,
    header,
    primary: cleanText(currentLine.text, PRIMARY_MAX),
    secondary: cleanText(nextLine?.text, SECONDARY_MAX),
    footer: `${floatingClock(start)}–${floatingClock(end)}`,
  };
}

/** Reads the live playback store into a plain snapshot (safe outside a reactive scope). */
export function readFloatingSubtitleSnapshot(): FloatingSubtitleSnapshot {
  const current = track();
  const state = playback();
  return {
    track: current
      ? {
          title: current.title,
          subtitle: current.subtitle,
          isLive: current.isLive,
          transcript: current.transcript ?? null,
          lyrics: current.lyrics ?? null,
        }
      : null,
    status: state.status,
    current: state.current,
  };
}

/**
 * Builds and pushes the frame for the current playback store. Safe to call every tick: the host
 * bridge deduplicates identical frames, so only a sentence/track change reaches the overlay.
 */
export function pushFloatingSubtitleFromPlayback(): AndroidFloatingSubtitlePayload {
  const payload = buildFloatingSubtitlePayload(readFloatingSubtitleSnapshot());
  syncFloatingSubtitle(payload);
  return payload;
}

export const FLOATING_SUBTITLE_POLL_MS = 500;

let watcherTimer: ReturnType<typeof setInterval> | null = null;

/**
 * Keeps pushing the current sentence on a light 500ms poll so the overlay keeps following
 * playback after the player page unmounts (e.g. while the app is in the background). Only
 * installed when the native host actually exists; headless/Web builds never start a timer.
 */
export function ensureFloatingSubtitleWatcher(): void {
  if (watcherTimer !== null) return;
  if (!hostAvailable()) return;
  watcherTimer = setInterval(() => {
    try {
      pushFloatingSubtitleFromPlayback();
    } catch {
      /* a timer callback must never throw into the runtime */
    }
  }, FLOATING_SUBTITLE_POLL_MS);
}

/** Stops the polling push (tests). */
export function stopFloatingSubtitleWatcherForTest(): void {
  if (watcherTimer !== null) {
    clearInterval(watcherTimer);
    watcherTimer = null;
  }
}
