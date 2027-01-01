// Pure lyric rendering helpers: word tokenization for word/word_sweep highlighting,
// line progress and the non-active line dimming that mirrors the old Android
// exLyricDimAlpha rules.

import type { EffectiveLyricTuning, LyricHighlight } from "./tuning";

export interface LyricWordSpan {
  text: string;
  opacity: number;
  current: boolean;
}

const LYRIC_TOKEN_RE = /[A-Za-z0-9'-]+|\s+|[^\sA-Za-z0-9'-]/gu;

export function clamp01(value: number): number {
  return Number.isFinite(value) ? Math.max(0, Math.min(1, value)) : 0;
}

/** Splits a lyric line into tokens whose concatenation is the original text. */
export function lyricTokens(text: string): string[] {
  if (!text) return [];
  const tokens = text.match(LYRIC_TOKEN_RE);
  return tokens && tokens.length > 0 ? tokens : [text];
}

function isWhitespace(token: string): boolean {
  return /^\s+$/u.test(token);
}

/** Progress through the active line [0, 1]; the last line falls back to a 4 second span. */
export function lyricLineProgress(current: number, start: number, next: number): number {
  if (!Number.isFinite(current) || !Number.isFinite(start)) return 0;
  const end = Number.isFinite(next) && next > start ? next : start + 4;
  if (current <= start) return 0;
  if (current >= end) return 1;
  return (current - start) / (end - start);
}

/**
 * Splits the active line into spans for "word" (逐词) and "word_sweep" (逐词扫亮).
 * Timed tokens before the current one stay brighter than those after it, matching the old Android alphas.
 */
export function lyricWordSpans(text: string, highlight: Extract<LyricHighlight, "word" | "word_sweep">, progress: number): LyricWordSpan[] {
  const tokens = lyricTokens(text);
  const timedCount = tokens.filter((token) => !isWhitespace(token)).length;
  if (timedCount === 0) return tokens.map((token) => ({ text: token, opacity: 1, current: true }));
  const active = Math.min(timedCount - 1, Math.max(0, Math.floor(clamp01(progress) * timedCount)));
  const past = highlight === "word" ? 0.86 : 0.72;
  const future = highlight === "word" ? 0.46 : 0.42;
  let timed = 0;
  return tokens.map((token) => {
    if (isWhitespace(token)) return { text: token, opacity: 1, current: false };
    const index = timed++;
    if (index < active) return { text: token, opacity: past, current: false };
    if (index === active) return { text: token, opacity: 1, current: true };
    return { text: token, opacity: future, current: false };
  });
}

/** Dimming of non-active lines; mirrors old exLyricDimAlpha so highlight/effect/layout choices read visibly. */
export function lyricDimAlpha(effective: EffectiveLyricTuning): number {
  if (effective.effect === "glow" || effective.currentScale >= 1.4) return 0.28;
  if (effective.highlight === "gradient") return 0.34;
  if (effective.highlight === "word_sweep") return 0.42;
  if (effective.layout === "paper") return 0.44;
  return 0.42;
}
