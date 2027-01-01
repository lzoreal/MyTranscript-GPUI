// Android lyric typography override state, persisted under `mt.android.lyric.tuning`.
// Kept separate from the theme store so switching themes / day-night leaves overrides intact,
// and resetting restores the theme's own lyric style.

import { Storage, signal } from "nsh";
import {
  isDefaultLyricTuning,
  normalizeLyricTuning,
  parseLyricTuning,
  serializeLyricTuning,
  type LyricTuning,
} from "./tuning";

export const LYRIC_TUNING_STORAGE_KEY = "mt.android.lyric.tuning";

export const lyricTuning = signal<LyricTuning>({});

let bootstrapStarted = false;
let persistChain: Promise<unknown> = Promise.resolve();

function persist(next: LyricTuning): void {
  const encoded = serializeLyricTuning(next);
  persistChain = persistChain
    .then(() => (encoded === null ? Storage.removeItem(LYRIC_TUNING_STORAGE_KEY) : Storage.setItem(LYRIC_TUNING_STORAGE_KEY, encoded)))
    .catch(() => {});
}

export function setLyricTuning(next: LyricTuning): void {
  const normalized = normalizeLyricTuning(next);
  lyricTuning.set(normalized);
  persist(normalized);
}

/** Merges a partial change into the override; `undefined`/`null` fields fall back to the theme. */
export function updateLyricTuning(patch: Partial<Record<keyof LyricTuning, LyricTuning[keyof LyricTuning] | null | undefined>>): void {
  const next: Record<string, unknown> = { ...lyricTuning() };
  for (const key of Object.keys(patch)) {
    const value = patch[key as keyof LyricTuning];
    if (value === undefined || value === null) delete next[key];
    else next[key] = value;
  }
  setLyricTuning(next as LyricTuning);
}

/** Drops every override so lyrics follow the active theme lyric style again. */
export function resetLyricTuning(): void {
  setLyricTuning({});
}

/** Loads the persisted override once; corrupt or unknown data degrades to the default (empty) override. */
export async function bootstrapLyricTuning(): Promise<void> {
  if (bootstrapStarted) return;
  bootstrapStarted = true;
  try {
    const raw = await Storage.getItem(LYRIC_TUNING_STORAGE_KEY);
    const parsed = parseLyricTuning(raw);
    if (!isDefaultLyricTuning(parsed)) lyricTuning.set(parsed);
  } catch {
    // Storage unavailable: keep the default override and let later writes retry.
  }
}
