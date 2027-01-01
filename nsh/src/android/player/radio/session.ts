// Polling session for the radio page's now-playing card and LRCLIB lyrics.
//
// Cancellation strategy:
// - one session per (station, playback-active) effect run; cleanup increments a
//   token, aborts the in-flight AbortControllers, clears the poll timer and
//   drops any late response so an old station/track can never overwrite new data.
// - polling only runs while the station is active AND playbackActive() is true;
//   pause/switch/page unmount stops the timer and aborts in-flight requests.
// - lyrics requests are cancelled and restarted per track key; responses are
//   guarded by both a session token and a per-request lyric token.

import { signal } from "nsh";
import type { RadioStation } from "../../../data/radio";
import type { LyricsVersion } from "../../../content/lrc";
import { fetchNowPlaying, nowPlayingPlan } from "./fetchNowPlaying";
import { type RadioNowPlaying, pollIntervalFor, withAnchor } from "./nowplaying";
import {
  fetchRadioLyricsVersions,
  nextRadioLyricIndex,
  preferredRadioLyricIndex,
  radioLyricKey,
} from "./lyrics";

export type RadioNowPlayingPhase = "idle" | "loading" | "ready" | "empty" | "error" | "unsupported" | "invalid-config";
export type RadioLyricsPhase = "idle" | "loading" | "ready" | "error";

export interface RadioLyricsState {
  key: string;
  phase: RadioLyricsPhase;
  versions: LyricsVersion[];
  index: number;
  error: string | null;
}

export interface RadioNowPlayingState {
  stationId: string | null;
  phase: RadioNowPlayingPhase;
  nowPlaying: RadioNowPlaying | null;
  error: string | null;
  lyrics: RadioLyricsState;
}

export function emptyRadioLyrics(): RadioLyricsState {
  return { key: "", phase: "idle", versions: [], index: 0, error: null };
}

function initialState(): RadioNowPlayingState {
  return { stationId: null, phase: "idle", nowPlaying: null, error: null, lyrics: emptyRadioLyrics() };
}

export const radioNowPlayingState = signal<RadioNowPlayingState>(initialState());

let sessionToken = 0;
let lyricsRetryHandler: (() => void) | null = null;

function noop(): void {}

/** 循环切换到下一个歌词版本（仅当存在多个版本时）。 */
export function nextRadioLyricsVersion(): void {
  const cur = radioNowPlayingState();
  const lyrics = cur.lyrics;
  if (lyrics.phase !== "ready" || lyrics.versions.length <= 1) return;
  const index = nextRadioLyricIndex(lyrics.index, lyrics.versions.length);
  if (index < 0) return;
  radioNowPlayingState.set({ ...cur, lyrics: { ...lyrics, index } });
}

/** 重新尝试当前曲目的歌词匹配（歌词失败状态下的显式重试）。 */
export function retryRadioLyrics(): void {
  lyricsRetryHandler?.();
}

/**
 * 在 AndroidRadioPage 的 effect 中调用：站内播放且处于播放/缓冲状态时开始轮询，
 * 暂停 / 切台 / 离开页面时由 nsh effect cleanup 自动取消。
 */
export function runRadioNowPlayingSession(station: RadioStation | null, active: boolean): () => void {
  const token = ++sessionToken;
  lyricsRetryHandler = null;

  if (!station) {
    const cur = radioNowPlayingState();
    if (cur.stationId !== null || cur.phase !== "idle" || cur.nowPlaying !== null || cur.lyrics.phase !== "idle") {
      radioNowPlayingState.set(initialState());
    }
    return noop;
  }

  const existing = radioNowPlayingState();
  if (existing.stationId !== station.id) {
    // 切台时同步清空旧台在播与歌词，绝不在新台界面残留旧台数据。
    radioNowPlayingState.set({ stationId: station.id, phase: "idle", nowPlaying: null, error: null, lyrics: emptyRadioLyrics() });
  }

  const plan = nowPlayingPlan(station);
  if (plan.kind !== "ready") {
    radioNowPlayingState.set({
      stationId: station.id,
      phase: plan.kind,
      nowPlaying: null,
      error: null,
      lyrics: emptyRadioLyrics(),
    });
    return noop;
  }

  if (!active) {
    // 暂停：保留同台最近一次真实数据，但去掉 loading 悬挂状态，不发起任何请求。
    const cur = radioNowPlayingState();
    if (cur.stationId === station.id) {
      let changed = false;
      const next: RadioNowPlayingState = { ...cur };
      if (!cur.nowPlaying && cur.phase === "loading") {
        next.phase = "idle";
        changed = true;
      }
      if (cur.lyrics.phase === "loading") {
        next.lyrics = cur.lyrics.versions.length > 0 ? { ...cur.lyrics, phase: "ready" } : { ...cur.lyrics, phase: "idle" };
        changed = true;
      }
      if (changed) radioNowPlayingState.set(next);
    }
    return noop;
  }

  let disposed = false;
  let npTimer: number | undefined;
  let npController: AbortController | null = null;
  let lyricsController: AbortController | null = null;
  let lyricRequestToken = 0;
  const intervalMs = pollIntervalFor(station);

  const isCurrent = () => !disposed && sessionToken === token;

  const patch = (fn: (state: RadioNowPlayingState) => RadioNowPlayingState): void => {
    if (!isCurrent()) return;
    radioNowPlayingState.set(fn(radioNowPlayingState()));
  };

  const cancelLyricsRequest = (): void => {
    lyricRequestToken++;
    if (lyricsController) {
      lyricsController.abort();
      lyricsController = null;
    }
  };

  function resetLyricsState(): void {
    patch((s) => {
      if (s.lyrics.key === "" && s.lyrics.phase === "idle" && s.lyrics.versions.length === 0) return s;
      return { ...s, lyrics: emptyRadioLyrics() };
    });
  }

  async function loadLyrics(artist: string, title: string, key: string): Promise<void> {
    if (!isCurrent()) return;
    if (lyricsController) lyricsController.abort();
    lyricRequestToken++;
    const myToken = lyricRequestToken;
    const ctrl = new AbortController();
    lyricsController = ctrl;
    patch((s) => ({ ...s, lyrics: { key, phase: "loading", versions: [], index: 0, error: null } }));
    let res: Awaited<ReturnType<typeof fetchRadioLyricsVersions>>;
    try {
      res = await fetchRadioLyricsVersions(artist, title, { signal: ctrl.signal, timeoutMs: 10_000 });
    } catch {
      res = { status: "error", message: "网络请求失败" };
    }
    if (lyricsController === ctrl) lyricsController = null;
    if (!isCurrent() || myToken !== lyricRequestToken || ctrl.signal.aborted) return;
    if (res.status === "aborted") return;
    if (res.status === "error") {
      patch((s) => ({ ...s, lyrics: { key, phase: "error", versions: [], index: 0, error: res.message } }));
      return;
    }
    const versions = res.versions;
    const preferred = preferredRadioLyricIndex(versions);
    patch((s) => ({
      ...s,
      lyrics: { key, phase: "ready", versions, index: preferred >= 0 ? preferred : 0, error: null },
    }));
  }

  function syncLyrics(np: RadioNowPlaying | null): void {
    if (!isCurrent()) return;
    if (!np || !np.title.trim()) {
      cancelLyricsRequest();
      resetLyricsState();
      return;
    }
    const key = radioLyricKey(np.artist, np.title);
    if (!key) {
      cancelLyricsRequest();
      resetLyricsState();
      return;
    }
    const cur = radioNowPlayingState().lyrics;
    if (cur.key === key) {
      if (cur.phase === "ready" || cur.phase === "error") return;
      if (cur.phase === "loading" && lyricsController !== null) return;
    }
    void loadLyrics(np.artist, np.title, key);
  }

  lyricsRetryHandler = () => {
    if (!isCurrent()) return;
    const np = radioNowPlayingState().nowPlaying;
    if (!np) return;
    const key = radioLyricKey(np.artist, np.title);
    if (!key) return;
    void loadLyrics(np.artist, np.title, key);
  };

  function scheduleNext(): void {
    if (!isCurrent() || npTimer !== undefined) return;
    npTimer = setTimeout(() => {
      npTimer = undefined;
      void tick().catch(() => {
        scheduleNext();
      });
    }, intervalMs);
  }

  async function tick(): Promise<void> {
    if (!isCurrent()) return;
    const ctrl = new AbortController();
    npController = ctrl;
    const res = await fetchNowPlaying(station!, { signal: ctrl.signal, nowMs: Date.now() });
    if (npController === ctrl) npController = null;
    if (!isCurrent() || ctrl.signal.aborted) return;
    if (res.status === "aborted") return;

    if (res.status === "ok") {
      const prev = radioNowPlayingState().nowPlaying;
      const anchored = withAnchor(prev, res.nowPlaying) ?? res.nowPlaying;
      patch((s) => ({ ...s, phase: "ready", nowPlaying: anchored, error: null }));
      syncLyrics(anchored);
    } else if (res.status === "empty") {
      cancelLyricsRequest();
      patch((s) => ({ ...s, phase: "empty", nowPlaying: null, error: null, lyrics: emptyRadioLyrics() }));
    } else if (res.status === "error") {
      patch((s) => ({
        ...s,
        phase: s.nowPlaying ? "ready" : "error",
        error: res.message,
        lyrics: s.nowPlaying ? s.lyrics : emptyRadioLyrics(),
      }));
      if (!radioNowPlayingState().nowPlaying) cancelLyricsRequest();
    } else if (res.status === "unsupported" || res.status === "invalid-config") {
      cancelLyricsRequest();
      patch((s) => ({ ...s, phase: res.status, nowPlaying: null, error: null, lyrics: emptyRadioLyrics() }));
      return;
    }
    scheduleNext();
  }

  const curStart = radioNowPlayingState();
  if (curStart.nowPlaying) {
    if (curStart.phase !== "ready") patch((s) => ({ ...s, phase: "ready" }));
    syncLyrics(curStart.nowPlaying);
  } else {
    patch((s) => ({ ...s, phase: "loading", error: null }));
  }
  void tick().catch(() => {
    scheduleNext();
  });

  return () => {
    disposed = true;
    if (npTimer !== undefined) {
      clearTimeout(npTimer);
      npTimer = undefined;
    }
    if (npController) {
      npController.abort();
      npController = null;
    }
    cancelLyricsRequest();
    if (sessionToken === token) {
      sessionToken++;
      lyricsRetryHandler = null;
    }
    const cur = radioNowPlayingState();
    if (cur.stationId === station.id) {
      let changed = false;
      const next: RadioNowPlayingState = { ...cur };
      if (!cur.nowPlaying && cur.phase === "loading") {
        next.phase = "idle";
        changed = true;
      }
      if (cur.lyrics.phase === "loading") {
        next.lyrics = cur.lyrics.versions.length > 0 ? { ...cur.lyrics, phase: "ready" } : { ...cur.lyrics, phase: "idle" };
        changed = true;
      }
      if (changed) radioNowPlayingState.set(next);
    }
  };
}
