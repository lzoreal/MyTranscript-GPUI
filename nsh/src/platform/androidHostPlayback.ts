// Bridges the app's playback store to the native Android host (foreground service,
// MediaSession, notification, widget, lock-screen lyrics).
//
// Active only while the Kotlin host is available on Android (`nativeMediaHostActive()`);
// everywhere else every entry point is a no-op. `store.ts` skips nsh's built-in MediaSession
// under the same condition, so exactly one component publishes the system media surface.
//
// State/track/queue changes are reported immediately; while playing, position-only changes
// are throttled to one host update per second (and lyric updates also fire immediately when
// the active line changes).

import {
  activeLyricIndex,
  clearSession,
  nativeMediaHostActive,
  onAudioFocus,
  onLifecycle,
  onTransport,
  syncLyrics,
  syncSession,
  type AndroidAudioFocusEvent,
  type AndroidLifecycleEvent,
  type AndroidLifecycleState,
  type AndroidLyricLine,
  type AndroidLyricsPayload,
  type AndroidPlaybackStatus,
  type AndroidSessionPayload,
  type AndroidTransportEvent,
} from "./android";
import {
  nextTrack,
  pausePlayback,
  playback,
  prevTrack,
  queue,
  queueIndex,
  repeat,
  resumePlayback,
  seekTo,
  shuffle,
  stopPlayback,
  togglePlayback,
  track,
  trackIsPlaying,
  type PlaybackStatus,
} from "../store";

export const ANDROID_HOST_PROGRESS_INTERVAL_MS = 1000;

export interface AndroidHostLyricSnapshot {
  time: number;
  text: string;
}

export interface AndroidHostTrackSnapshot {
  id: string;
  title: string;
  subtitle: string;
  artwork?: string;
  isLive: boolean;
  lyrics?: ReadonlyArray<AndroidHostLyricSnapshot> | null;
}

export interface AndroidHostPlaybackSnapshot {
  track: AndroidHostTrackSnapshot | null;
  status: PlaybackStatus;
  buffering: boolean;
  /** Seconds. */
  current: number;
  /** Seconds; may be Infinity for live streams. */
  duration: number;
  queueLength: number;
  queueIndex: number;
  repeat: "off" | "all" | "one";
  shuffle: boolean;
}

/** Snapshot of the live playback store. Reading it inside an nsh `effect` subscribes to changes. */
export function readAndroidHostPlaybackSnapshot(): AndroidHostPlaybackSnapshot {
  const t = track();
  const p = playback();
  const q = queue();
  return {
    track: t
      ? {
          id: t.id,
          title: t.title,
          subtitle: t.subtitle,
          artwork: t.artwork,
          isLive: t.isLive,
          lyrics: t.lyrics,
        }
      : null,
    status: p.status,
    buffering: p.buffering,
    current: p.current,
    duration: p.duration,
    queueLength: q.length,
    queueIndex: queueIndex(),
    repeat: repeat(),
    shuffle: shuffle(),
  };
}

function safePositionMs(current: number): number {
  return Number.isFinite(current) && current > 0 ? Math.round(current * 1000) : 0;
}

/** Host status: `buffering` has no dedicated host value, the Kotlin service maps `loading` to STATE_BUFFERING. */
function hostStatus(s: AndroidHostPlaybackSnapshot): AndroidPlaybackStatus {
  if (s.status === "playing" && s.buffering) return "loading";
  return s.status;
}

/** Builds the session payload; `null` means there is nothing to show and the session should be cleared. */
export function buildAndroidSessionPayload(s: AndroidHostPlaybackSnapshot): AndroidSessionPayload | null {
  const t = s.track;
  if (!t || s.status === "idle") return null;
  const durationMs =
    !t.isLive && Number.isFinite(s.duration) && s.duration > 0 ? Math.round(s.duration * 1000) : undefined;
  const positionMs = safePositionMs(s.current);
  const canNext = s.queueLength > 1;
  const canPrev = s.queueLength > 1 || (!t.isLive && s.current > 3);
  return {
    title: t.title,
    artist: t.subtitle,
    album: t.isLive ? "直播电台" : "MyTranscript",
    status: hostStatus(s),
    isLive: t.isLive,
    durationMs,
    positionMs,
    canNext,
    canPrev,
    artwork: t.artwork,
    queueIndex: s.queueIndex,
    queueCount: s.queueLength,
  };
}

/** Builds the lock-screen lyric payload from the track's real lyric lines (never fabricated). */
export function buildAndroidLyricsPayload(s: AndroidHostPlaybackSnapshot): AndroidLyricsPayload {
  const t = s.track;
  if (!t) return { enabled: false, lines: [] };
  const raw = t.lyrics ?? [];
  const lines: AndroidLyricLine[] = [];
  for (const line of raw) {
    if (!line || !Number.isFinite(line.time) || typeof line.text !== "string") continue;
    if (line.text.trim().length === 0) continue;
    lines.push({ timeMs: Math.max(0, Math.round(line.time * 1000)), text: line.text });
  }
  if (lines.length === 0) return { enabled: false, lines: [] };
  lines.sort((a, b) => a.timeMs - b.timeMs);
  return {
    enabled: true,
    synced: true,
    trackTitle: t.title,
    artist: t.subtitle,
    stationName: t.isLive ? t.title : "",
    positionMs: safePositionMs(s.current),
    lines,
  };
}

export type AudioFocusInterruption = "none" | "transient" | "permanent" | "noisy";

export interface AndroidHostPlaybackState {
  lifecycle: AndroidLifecycleState | null;
  focusInterruption: AudioFocusInterruption;
  ducked: boolean;
}

export interface AndroidHostPlaybackBridgeDeps {
  /** True only when the native Android host is available (`nativeMediaHostActive()`). */
  active: () => boolean;
  syncSession: (payload: AndroidSessionPayload) => void;
  clearSession: () => void;
  syncLyrics: (payload: AndroidLyricsPayload) => void;
  onTransport: (listener: (event: AndroidTransportEvent) => void) => () => void;
  onAudioFocus: (listener: (event: AndroidAudioFocusEvent) => void) => () => void;
  onLifecycle: (listener: (event: AndroidLifecycleEvent) => void) => () => void;
  readSnapshot: () => AndroidHostPlaybackSnapshot;
  isPlaying: () => boolean;
  resumePlayback: () => void;
  pausePlayback: () => void;
  togglePlayback: () => void;
  stopPlayback: () => void;
  nextTrack: () => void;
  prevTrack: () => void;
  seekTo: (seconds: number) => void;
  now?: () => number;
  progressIntervalMs?: number;
}

export interface AndroidHostPlaybackBridge {
  /** Pushes the current playback state to the host. Pass a snapshot to reuse one already read by the caller. */
  sync(snapshot?: AndroidHostPlaybackSnapshot): void;
  /** Unregisters host listeners and stops reacting; calling it more than once is safe. */
  dispose(): void;
  state(): AndroidHostPlaybackState;
}

function initialBridgeState(): AndroidHostPlaybackState {
  return { lifecycle: null, focusInterruption: "none", ducked: false };
}

function noopBridge(): AndroidHostPlaybackBridge {
  return {
    sync: () => {},
    dispose: () => {},
    state: initialBridgeState,
  };
}

export function createAndroidHostPlaybackBridge(deps: AndroidHostPlaybackBridgeDeps): AndroidHostPlaybackBridge {
  if (!deps.active()) return noopBridge();
  const now = deps.now ?? (() => Date.now());
  const progressIntervalMs = deps.progressIntervalMs ?? ANDROID_HOST_PROGRESS_INTERVAL_MS;

  let disposed = false;
  let lifecycle: AndroidLifecycleState | null = null;
  let focusInterruption: AudioFocusInterruption = "none";
  let pausedByFocus = false;
  let ducked = false;

  let lastStructuralKey = "";
  let lastSyncedAt = -Infinity;
  let lastLyricsStructuralKey = "";
  let lastLyricsAt = -Infinity;
  let lastActiveLine = -2;
  let cleared = false;

  const live = (): boolean => !disposed && deps.active();

  function clearHostSession(): void {
    if (cleared) return;
    cleared = true;
    deps.clearSession();
    deps.syncLyrics({ enabled: false, lines: [] });
    lastStructuralKey = "";
    lastLyricsStructuralKey = "";
    lastSyncedAt = -Infinity;
    lastLyricsAt = -Infinity;
    lastActiveLine = -2;
  }

  function sync(snapshot?: AndroidHostPlaybackSnapshot): void {
    if (!live()) return;
    const s = snapshot ?? deps.readSnapshot();
    const payload = buildAndroidSessionPayload(s);
    if (!payload) {
      clearHostSession();
      return;
    }
    const lyrics = buildAndroidLyricsPayload(s);
    const at = now();
    cleared = false;

    const structuralKey = JSON.stringify([
      s.track?.id ?? "",
      payload.title,
      payload.artist ?? "",
      payload.album ?? "",
      payload.status,
      payload.isLive,
      payload.durationMs ?? 0,
      payload.canNext ?? false,
      payload.canPrev ?? false,
      payload.artwork ?? "",
      payload.queueIndex ?? -1,
      payload.queueCount ?? 0,
      s.repeat,
      s.shuffle,
    ]);
    const progressStatus = payload.status === "playing" || payload.status === "loading";
    const structural = structuralKey !== lastStructuralKey;
    const sessionDue = structural || !progressStatus || at - lastSyncedAt >= progressIntervalMs;
    if (sessionDue) {
      deps.syncSession(payload);
      lastStructuralKey = structuralKey;
      lastSyncedAt = at;
    }

    const lines = lyrics.lines ?? [];
    const lyricsStructuralKey = JSON.stringify([
      s.track?.id ?? "",
      lyrics.enabled,
      lyrics.trackTitle ?? "",
      lyrics.artist ?? "",
      lyrics.stationName ?? "",
      lines,
    ]);
    const activeLine = lyrics.enabled ? activeLyricIndex(lines, lyrics.positionMs ?? 0) : -2;
    const lyricsStructural = lyricsStructuralKey !== lastLyricsStructuralKey;
    const lyricsDue =
      lyricsStructural ||
      activeLine !== lastActiveLine ||
      !progressStatus ||
      at - lastLyricsAt >= progressIntervalMs;
    if (lyricsDue) {
      deps.syncLyrics(lyrics);
      lastLyricsStructuralKey = lyricsStructuralKey;
      lastActiveLine = activeLine;
      lastLyricsAt = at;
    }
  }

  function handleTransport(event: AndroidTransportEvent): void {
    if (!live()) return;
    // An explicit transport command overrides any pending focus-gain auto resume.
    focusInterruption = "none";
    pausedByFocus = false;
    switch (event.action) {
      case "play":
        if (!deps.isPlaying()) deps.resumePlayback();
        break;
      case "pause":
        if (deps.isPlaying()) deps.pausePlayback();
        break;
      case "toggle":
        deps.togglePlayback();
        break;
      case "next":
        deps.nextTrack();
        break;
      case "prev":
        deps.prevTrack();
        break;
      case "stop":
        deps.stopPlayback();
        break;
      case "seek":
        if (typeof event.positionMs === "number" && Number.isFinite(event.positionMs)) {
          deps.seekTo(Math.max(0, event.positionMs / 1000));
        }
        break;
      default:
        break;
    }
  }

  function handleAudioFocus(event: AndroidAudioFocusEvent): void {
    if (!live()) return;
    switch (event.state) {
      case "loss":
        if (deps.isPlaying()) {
          deps.pausePlayback();
          pausedByFocus = true;
        }
        focusInterruption = "permanent";
        ducked = false;
        break;
      case "lossTransient":
        if (deps.isPlaying()) {
          deps.pausePlayback();
          pausedByFocus = true;
        }
        if (focusInterruption !== "permanent") focusInterruption = "transient";
        ducked = false;
        break;
      case "duck":
        // Volume ducking is handled by the audio player / OS focus stack; transport state stays.
        ducked = true;
        break;
      case "becomingNoisy":
        if (deps.isPlaying()) deps.pausePlayback();
        focusInterruption = "noisy";
        pausedByFocus = false;
        ducked = false;
        break;
      case "gain": {
        ducked = false;
        const shouldResume = pausedByFocus && (focusInterruption === "transient" || event.autoResume === true);
        pausedByFocus = false;
        focusInterruption = "none";
        if (shouldResume && !deps.isPlaying()) deps.resumePlayback();
        break;
      }
      default:
        break;
    }
  }

  function handleLifecycle(event: AndroidLifecycleEvent): void {
    if (!live()) return;
    if (event.state === lifecycle) return;
    lifecycle = event.state;
    // Foreground/background transitions do not stop playback: the host service owns it.
    // Flush the latest session/lyrics position immediately so the notification and widget match.
    lastSyncedAt = -Infinity;
    lastLyricsAt = -Infinity;
    sync();
  }

  const unsubs: Array<() => void> = [];
  unsubs.push(deps.onTransport(handleTransport));
  unsubs.push(deps.onAudioFocus(handleAudioFocus));
  unsubs.push(deps.onLifecycle(handleLifecycle));

  function dispose(): void {
    if (disposed) return;
    disposed = true;
    for (const off of unsubs.splice(0)) {
      try {
        off();
      } catch {
        /* ignore */
      }
    }
  }

  return {
    sync,
    dispose,
    state: () => ({ lifecycle, focusInterruption, ducked }),
  };
}

function defaultAndroidHostPlaybackDeps(): AndroidHostPlaybackBridgeDeps {
  return {
    active: () => nativeMediaHostActive(),
    syncSession,
    clearSession,
    syncLyrics,
    onTransport,
    onAudioFocus,
    onLifecycle,
    readSnapshot: readAndroidHostPlaybackSnapshot,
    isPlaying: () => trackIsPlaying(),
    resumePlayback,
    pausePlayback,
    togglePlayback,
    stopPlayback,
    nextTrack,
    prevTrack,
    seekTo,
  };
}

let installedBridge: AndroidHostPlaybackBridge | null = null;
const INACTIVE_BRIDGE = noopBridge();

/**
 * Installs the Android host playback bridge once. Repeated calls while a bridge is installed
 * return the same handle without registering host listeners again; inactive hosts get a no-op.
 */
export function ensureAndroidHostPlayback(
  deps: AndroidHostPlaybackBridgeDeps = defaultAndroidHostPlaybackDeps(),
): AndroidHostPlaybackBridge {
  if (installedBridge) return installedBridge;
  if (!deps.active()) return INACTIVE_BRIDGE;
  const inner = createAndroidHostPlaybackBridge(deps);
  let disposed = false;
  const handle: AndroidHostPlaybackBridge = {
    sync: (snapshot) => {
      if (disposed) return;
      inner.sync(snapshot);
    },
    dispose: () => {
      if (disposed) return;
      disposed = true;
      if (installedBridge === handle) installedBridge = null;
      inner.dispose();
    },
    state: () => inner.state(),
  };
  installedBridge = handle;
  return handle;
}

/** Pushes a playback snapshot through the installed bridge (no-op when none is installed). */
export function syncAndroidHostPlayback(snapshot?: AndroidHostPlaybackSnapshot): void {
  installedBridge?.sync(snapshot);
}

/** Disposes the installed bridge and releases its host listeners. */
export function stopAndroidHostPlayback(): void {
  const current = installedBridge;
  installedBridge = null;
  current?.dispose();
}
