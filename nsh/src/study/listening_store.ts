// Persistent listening history store: nsh Storage key `mt.nsh.listening`.
// Does not import the player store (type-only Track import) to avoid a runtime cycle.

import { Storage, signal } from "nsh";
import { KEYS, saveJSON, type KeyValue } from "./store";
import {
  emptyLog,
  listenMetaOf,
  newTracker,
  parseListeningLog,
  trackerFinished,
  trackerTick,
  type ListeningLog,
  type TrackerState,
} from "./listening";
import type { Track } from "../store";

const kv: KeyValue = {
  getItem: (k) => Storage.getItem(k),
  setItem: (k, v) => Storage.setItem(k, v),
  removeItem: (k) => Storage.removeItem(k),
};

export const listeningLog = signal<ListeningLog>(emptyLog());

let tracker: TrackerState = newTracker();
let booted = false;
let saveTimer: ReturnType<typeof setTimeout> | undefined;

export async function bootstrapListening(): Promise<void> {
  if (booted) return;
  booted = true;
  try {
    const raw = await Storage.getItem(KEYS.listening);
    if (raw) listeningLog.set(parseListeningLog(JSON.parse(raw)));
  } catch {
    /* corrupt or unavailable history falls back to empty (sample data stays labelled) */
  }
}

function persistSoon(): void {
  if (saveTimer !== undefined) clearTimeout(saveTimer);
  saveTimer = setTimeout(() => {
    saveTimer = undefined;
    void saveJSON(kv, KEYS.listening, listeningLog());
  }, 700);
}

/** Called from the player progress handler; counts only real forward playback time. */
export function listenProgress(track: Track | null, currentSec: number, durationSec: number, playing: boolean, nowMs = Date.now()): void {
  if (!track || track.isLive) return;
  const res = trackerTick(tracker, listeningLog(), listenMetaOf(track), currentSec, durationSec, playing, nowMs);
  tracker = res.tracker;
  if (res.changed) {
    listeningLog.set(res.log);
    persistSoon();
  }
}

/** Called from the player end event so short episodes count as finished too. */
export function listenFinished(track: Track | null, seconds: number, nowMs = Date.now()): void {
  if (!track || track.isLive) return;
  const res = trackerFinished(tracker, listeningLog(), listenMetaOf(track), seconds, nowMs);
  tracker = res.tracker;
  if (res.changed) {
    listeningLog.set(res.log);
    persistSoon();
  }
}

/** Reset the progress baseline without counting the jump (track switch / seek / stop). */
export function resetListeningBaseline(): void {
  tracker = { ...tracker, metaKey: null, lastSec: 0 };
}

export async function flushListening(): Promise<void> {
  if (saveTimer !== undefined) {
    clearTimeout(saveTimer);
    saveTimer = undefined;
  }
  await saveJSON(kv, KEYS.listening, listeningLog());
}

/** Test helper: replace the in-memory log (not persisted until flushListening). */
export function replaceListeningLogForTest(next: ListeningLog): void {
  tracker = newTracker();
  listeningLog.set(next);
}
