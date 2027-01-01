import { expect, test } from "nsh/test";
import type {
  AndroidAudioFocusEvent,
  AndroidLifecycleEvent,
  AndroidLyricsPayload,
  AndroidSessionPayload,
  AndroidTransportEvent,
} from "../../platform/android";
import {
  buildAndroidLyricsPayload,
  buildAndroidSessionPayload,
  createAndroidHostPlaybackBridge,
  ensureAndroidHostPlayback,
  readAndroidHostPlaybackSnapshot,
  stopAndroidHostPlayback,
  syncAndroidHostPlayback,
  type AndroidHostPlaybackBridgeDeps,
  type AndroidHostPlaybackSnapshot,
} from "../../platform/androidHostPlayback";
import { playback, queue, queueIndex, repeat, shuffle, track } from "../../store";

function snap(patch: Partial<AndroidHostPlaybackSnapshot> = {}): AndroidHostPlaybackSnapshot {
  const base: AndroidHostPlaybackSnapshot = {
    track: {
      id: "music:1",
      title: "夜航",
      subtitle: "歌手 · MyTranscript",
      artwork: "https://cover/1.jpg",
      isLive: false,
    },
    status: "playing",
    buffering: false,
    current: 0,
    duration: 220,
    queueLength: 3,
    queueIndex: 1,
    repeat: "off",
    shuffle: false,
  };
  return { ...base, ...patch };
}

interface Harness {
  deps: AndroidHostPlaybackBridgeDeps;
  sessions: AndroidSessionPayload[];
  lyrics: AndroidLyricsPayload[];
  cleared: () => number;
  controls: string[];
  seekCalls: number[];
  snapshot: { value: AndroidHostPlaybackSnapshot };
  playing: { value: boolean };
  clock: { value: number };
  counts: {
    transport: number;
    focus: number;
    lifecycle: number;
    offTransport: number;
    offFocus: number;
    offLifecycle: number;
  };
  setActive: (value: boolean) => void;
  emitTransport: (action: string, positionMs?: number) => void;
  emitFocus: (state: AndroidAudioFocusEvent["state"], autoResume?: boolean) => void;
  emitLifecycle: (state: AndroidLifecycleEvent["state"]) => void;
}

function makeHarness(options: { active?: boolean; snapshot?: AndroidHostPlaybackSnapshot } = {}): Harness {
  let active = options.active ?? true;
  let clearedCount = 0;
  const clock = { value: 0 };
  const snapshot = { value: options.snapshot ?? snap() };
  const playing = { value: snapshot.value.status === "playing" || snapshot.value.status === "loading" };
  const sessions: AndroidSessionPayload[] = [];
  const lyrics: AndroidLyricsPayload[] = [];
  const controls: string[] = [];
  const seekCalls: number[] = [];
  const counts = {
    transport: 0,
    focus: 0,
    lifecycle: 0,
    offTransport: 0,
    offFocus: 0,
    offLifecycle: 0,
  };
  const transportListeners = new Set<(event: AndroidTransportEvent) => void>();
  const focusListeners = new Set<(event: AndroidAudioFocusEvent) => void>();
  const lifecycleListeners = new Set<(event: AndroidLifecycleEvent) => void>();

  const deps: AndroidHostPlaybackBridgeDeps = {
    active: () => active,
    syncSession: (payload) => sessions.push(payload),
    clearSession: () => {
      clearedCount += 1;
    },
    syncLyrics: (payload) => lyrics.push(payload),
    onTransport: (listener) => {
      counts.transport += 1;
      transportListeners.add(listener);
      return () => {
        counts.offTransport += 1;
        transportListeners.delete(listener);
      };
    },
    onAudioFocus: (listener) => {
      counts.focus += 1;
      focusListeners.add(listener);
      return () => {
        counts.offFocus += 1;
        focusListeners.delete(listener);
      };
    },
    onLifecycle: (listener) => {
      counts.lifecycle += 1;
      lifecycleListeners.add(listener);
      return () => {
        counts.offLifecycle += 1;
        lifecycleListeners.delete(listener);
      };
    },
    readSnapshot: () => snapshot.value,
    isPlaying: () => playing.value,
    resumePlayback: () => {
      controls.push("resume");
      playing.value = true;
    },
    pausePlayback: () => {
      controls.push("pause");
      playing.value = false;
    },
    togglePlayback: () => {
      controls.push("toggle");
      playing.value = !playing.value;
    },
    stopPlayback: () => {
      controls.push("stop");
      playing.value = false;
    },
    nextTrack: () => controls.push("next"),
    prevTrack: () => controls.push("prev"),
    seekTo: (seconds) => seekCalls.push(seconds),
    now: () => clock.value,
  };

  return {
    deps,
    sessions,
    lyrics,
    cleared: () => clearedCount,
    controls,
    seekCalls,
    snapshot,
    playing,
    clock,
    counts,
    setActive: (value) => {
      active = value;
    },
    emitTransport: (action, positionMs) => {
      for (const listener of [...transportListeners]) {
        const event: AndroidTransportEvent =
          typeof positionMs === "number" ? { action: action as AndroidTransportEvent["action"], positionMs } : { action: action as AndroidTransportEvent["action"] };
        listener(event);
      }
    },
    emitFocus: (state, autoResume) => {
      for (const listener of [...focusListeners]) {
        listener(autoResume === undefined ? { state } : { state, autoResume });
      }
    },
    emitLifecycle: (state) => {
      for (const listener of [...lifecycleListeners]) listener({ state });
    },
  };
}

test("bridge is a no-op when the native Android host is inactive", () => {
  const h = makeHarness({ active: false });
  const bridge = createAndroidHostPlaybackBridge(h.deps);
  expect(h.counts.transport).toBe(0);
  expect(h.counts.focus).toBe(0);
  expect(h.counts.lifecycle).toBe(0);
  bridge.sync(h.snapshot.value);
  h.snapshot.value = snap({ track: null, status: "idle" });
  bridge.sync();
  bridge.dispose();
  expect(h.sessions.length).toBe(0);
  expect(h.lyrics.length).toBe(0);
  expect(h.cleared()).toBe(0);
  expect(h.controls).toEqual([]);

  stopAndroidHostPlayback();
  const ensured = ensureAndroidHostPlayback(h.deps);
  ensured.sync(h.snapshot.value);
  ensured.dispose();
  expect(h.counts.transport + h.counts.focus + h.counts.lifecycle).toBe(0);
  expect(h.sessions.length).toBe(0);
  expect(h.controls).toEqual([]);
  stopAndroidHostPlayback();
});

test("turning the host inactive mid-session silences every bridge path", () => {
  const h = makeHarness();
  const bridge = createAndroidHostPlaybackBridge(h.deps);
  h.setActive(false);
  bridge.sync(h.snapshot.value);
  h.emitTransport("next");
  h.emitFocus("lossTransient");
  h.emitLifecycle("background");
  expect(h.sessions.length).toBe(0);
  expect(h.controls).toEqual([]);
  expect(bridge.state().lifecycle).toBeNull();
  bridge.dispose();
});

test("state, track and queue changes sync immediately while playing position is throttled to 1s", () => {
  const h = makeHarness();
  const bridge = createAndroidHostPlaybackBridge(h.deps);
  h.clock.value = 0;
  h.snapshot.value = snap({ current: 1 });
  bridge.sync();
  expect(h.sessions.length).toBe(1);
  expect(h.sessions[0]).toEqual({
    title: "夜航",
    artist: "歌手 · MyTranscript",
    album: "MyTranscript",
    status: "playing",
    isLive: false,
    durationMs: 220000,
    positionMs: 1000,
    canNext: true,
    canPrev: true,
    artwork: "https://cover/1.jpg",
    queueIndex: 1,
    queueCount: 3,
  });

  // Progress ticks under 1s are skipped.
  h.clock.value = 400;
  h.snapshot.value = snap({ current: 1.4 });
  bridge.sync();
  h.clock.value = 999;
  h.snapshot.value = snap({ current: 1.9 });
  bridge.sync();
  expect(h.sessions.length).toBe(1);

  // One second later the position is reported.
  h.clock.value = 1000;
  h.snapshot.value = snap({ current: 2 });
  bridge.sync();
  expect(h.sessions.length).toBe(2);
  expect(h.sessions[1]!.positionMs).toBe(2000);

  // A status change is immediate even inside the throttle window.
  h.clock.value = 1100;
  h.snapshot.value = snap({ status: "paused", current: 2 });
  bridge.sync();
  expect(h.sessions.length).toBe(3);
  expect(h.sessions[2]!.status).toBe("paused");

  // Seeking while paused is immediate too.
  h.clock.value = 1120;
  h.snapshot.value = snap({ status: "paused", current: 30 });
  bridge.sync();
  expect(h.sessions.length).toBe(4);
  expect(h.sessions[3]!.positionMs).toBe(30000);

  // Track and queue change immediately.
  h.clock.value = 1130;
  h.playing.value = true;
  h.snapshot.value = snap({
    track: { id: "music:2", title: "第二首", subtitle: "另一歌手", artwork: "https://cover/2.jpg", isLive: false },
    status: "playing",
    current: 0,
    queueLength: 2,
    queueIndex: 0,
  });
  bridge.sync();
  expect(h.sessions.length).toBe(5);
  expect(h.sessions[4]!.title).toBe("第二首");
  expect(h.sessions[4]!.queueIndex).toBe(0);
  expect(h.sessions[4]!.queueCount).toBe(2);

  // Queue and play-mode changes trigger a sync in the same throttle window.
  h.clock.value = 1140;
  h.snapshot.value = snap({
    track: { id: "music:2", title: "第二首", subtitle: "另一歌手", artwork: "https://cover/2.jpg", isLive: false },
    status: "playing",
    current: 0,
    queueLength: 1,
    queueIndex: 0,
    repeat: "one",
    shuffle: true,
  });
  bridge.sync();
  expect(h.sessions.length).toBe(6);
  expect(h.sessions[5]!.canNext).toBe(false);
  expect(h.sessions[5]!.canPrev).toBe(false);
});

test("buffering maps to loading and live streams omit duration and disallow prev", () => {
  const h = makeHarness();
  const bridge = createAndroidHostPlaybackBridge(h.deps);
  h.snapshot.value = snap({ status: "playing", buffering: true, current: 0.5 });
  bridge.sync();
  expect(h.sessions[0]!.status).toBe("loading");
  expect(h.sessions[0]!.durationMs).toBe(220000);

  h.clock.value = 2000;
  h.snapshot.value = snap({
    track: { id: "station:a", title: "电台A", subtitle: "中国 · news", isLive: true },
    status: "playing",
    duration: Infinity,
    current: 4,
    queueLength: 1,
    queueIndex: 0,
  });
  bridge.sync();
  const live = h.sessions[h.sessions.length - 1]!;
  expect(live.album).toBe("直播电台");
  expect(live.isLive).toBe(true);
  expect(live.durationMs).toBeUndefined();
  expect(live.canPrev).toBe(false);
  expect(live.canNext).toBe(false);

  // A non-live single track past 3s still allows "previous" (it restarts the current track).
  h.clock.value = 4000;
  h.snapshot.value = snap({ status: "playing", current: 5, queueLength: 1, queueIndex: 0 });
  bridge.sync();
  const single = h.sessions[h.sessions.length - 1]!;
  expect(single.canPrev).toBe(true);
  expect(single.canNext).toBe(false);
  expect(single.durationMs).toBe(220000);
});

test("stopping or clearing playback clears the host session once and disables lyrics", () => {
  const h = makeHarness();
  const bridge = createAndroidHostPlaybackBridge(h.deps);
  bridge.sync();
  expect(h.sessions.length).toBe(1);
  expect(h.lyrics.length).toBe(1);
  expect(h.lyrics[0]).toEqual({ enabled: false, lines: [] });

  h.clock.value = 1500;
  h.snapshot.value = snap({ track: null, status: "idle", current: 0 });
  bridge.sync();
  expect(h.cleared()).toBe(1);
  expect(h.sessions.length).toBe(1);
  expect(h.lyrics.length).toBe(2);
  expect(h.lyrics[1]).toEqual({ enabled: false, lines: [] });

  // Repeated pushes while stopped do not clear again.
  bridge.sync();
  h.clock.value = 2500;
  bridge.sync();
  expect(h.cleared()).toBe(1);
  expect(h.lyrics.length).toBe(2);

  // Starting again and then idling clears a second time.
  h.clock.value = 3000;
  h.snapshot.value = snap({ current: 0 });
  bridge.sync();
  expect(h.sessions.length).toBe(2);
  h.clock.value = 3500;
  h.snapshot.value = snap({ track: null, status: "idle" });
  bridge.sync();
  expect(h.cleared()).toBe(2);
  expect(h.lyrics[h.lyrics.length - 1]).toEqual({ enabled: false, lines: [] });
});

test("lyrics follow real track lines with active-line updates and stay disabled without lyrics", () => {
  const lyricsTrack = {
    id: "music:lyric",
    title: "夜航",
    subtitle: "歌手",
    isLive: false,
    lyrics: [
      { time: 0, text: "第一句" },
      { time: 4, text: "第二句" },
      { time: 8, text: "   " },
      { time: 10, text: "第三句" },
    ],
  };
  const h = makeHarness();
  const bridge = createAndroidHostPlaybackBridge(h.deps);
  h.snapshot.value = snap({ track: lyricsTrack, current: 0 });
  bridge.sync();
  expect(h.lyrics.length).toBe(1);
  expect(h.lyrics[0]).toEqual({
    enabled: true,
    synced: true,
    trackTitle: "夜航",
    artist: "歌手",
    stationName: "",
    positionMs: 0,
    lines: [
      { timeMs: 0, text: "第一句" },
      { timeMs: 4000, text: "第二句" },
      { timeMs: 10000, text: "第三句" },
    ],
  });

  // Same line inside the 1s window: no host update.
  h.clock.value = 300;
  h.snapshot.value = snap({ track: lyricsTrack, current: 0.4 });
  bridge.sync();
  expect(h.lyrics.length).toBe(1);

  // Entering the next line updates immediately even under 1s.
  h.clock.value = 500;
  h.snapshot.value = snap({ track: lyricsTrack, current: 4.2 });
  bridge.sync();
  expect(h.lyrics.length).toBe(2);
  expect(h.lyrics[1]!.positionMs).toBe(4200);
  expect(h.lyrics[1]!.lines!.length).toBe(3);

  // Same line, less than 1s since the last lyric update: skipped.
  h.clock.value = 900;
  h.snapshot.value = snap({ track: lyricsTrack, current: 4.6 });
  bridge.sync();
  expect(h.lyrics.length).toBe(2);

  // After 1s the position refreshes even on the same line.
  h.clock.value = 1500;
  h.snapshot.value = snap({ track: lyricsTrack, current: 5.5 });
  bridge.sync();
  expect(h.lyrics.length).toBe(3);
  expect(h.lyrics[2]!.positionMs).toBe(5500);

  // A track without lyrics reports disabled/empty lines instead of fabricating any.
  h.clock.value = 2000;
  h.snapshot.value = snap({ track: { id: "music:plain", title: "纯音乐", subtitle: "演奏者", isLive: false }, current: 0 });
  bridge.sync();
  expect(h.lyrics[h.lyrics.length - 1]).toEqual({ enabled: false, lines: [] });

  // Live stations report their title as stationName when lyric lines exist.
  h.clock.value = 2500;
  h.snapshot.value = snap({
    track: { id: "station:x", title: "电台", subtitle: "地区", isLive: true, lyrics: [{ time: 0, text: "电台词" }] },
    current: 0,
  });
  bridge.sync();
  const station = h.lyrics[h.lyrics.length - 1]!;
  expect(station.stationName).toBe("电台");
  expect(station.enabled).toBe(true);
  expect(station.synced).toBe(true);
  expect(station.lines).toEqual([{ timeMs: 0, text: "电台词" }]);
});

test("transport events map to the real store controls and unknown actions are ignored", () => {
  const h = makeHarness();
  const bridge = createAndroidHostPlaybackBridge(h.deps);
  h.playing.value = false;
  h.emitTransport("play");
  expect(h.controls).toEqual(["resume"]);
  h.playing.value = true;
  h.emitTransport("play");
  expect(h.controls).toEqual(["resume"]);

  h.emitTransport("pause");
  expect(h.controls).toEqual(["resume", "pause"]);
  h.emitTransport("pause");
  expect(h.controls).toEqual(["resume", "pause"]);

  h.emitTransport("toggle");
  expect(h.controls).toEqual(["resume", "pause", "toggle"]);
  h.emitTransport("next");
  h.emitTransport("prev");
  h.emitTransport("stop");
  expect(h.controls.slice(-3)).toEqual(["next", "prev", "stop"]);

  h.emitTransport("seek", 12500);
  expect(h.seekCalls).toEqual([12.5]);
  h.emitTransport("seek");
  h.emitTransport("seek", Number.NaN);
  h.emitTransport("seek", -3000);
  expect(h.seekCalls).toEqual([12.5, 0]);

  const before = h.controls.length;
  h.emitTransport("rewind");
  expect(h.controls.length).toBe(before);
  bridge.dispose();
});

test("audio focus pauses, resumes and ducks according to host focus states", () => {
  const h = makeHarness();
  const bridge = createAndroidHostPlaybackBridge(h.deps);
  h.playing.value = true;

  // Transient loss pauses; gain resumes once.
  h.emitFocus("lossTransient");
  expect(h.controls).toEqual(["pause"]);
  expect(bridge.state().focusInterruption).toBe("transient");
  h.emitFocus("gain");
  expect(h.controls).toEqual(["pause", "resume"]);
  expect(h.playing.value).toBe(true);
  h.emitFocus("gain");
  expect(h.controls).toEqual(["pause", "resume"]);

  // Permanent loss never auto-resumes on a plain gain.
  h.emitFocus("loss");
  expect(h.controls).toEqual(["pause", "resume", "pause"]);
  h.emitFocus("gain");
  expect(h.controls).toEqual(["pause", "resume", "pause"]);
  expect(bridge.state().focusInterruption).toBe("none");

  // An explicit autoResume on gain resumes after loss.
  h.playing.value = true;
  h.emitFocus("loss");
  expect(h.controls).toEqual(["pause", "resume", "pause", "pause"]);
  h.emitFocus("gain", true);
  expect(h.controls).toEqual(["pause", "resume", "pause", "pause", "resume"]);

  // Duck keeps the transport running and never triggers a later resume.
  h.playing.value = true;
  h.emitFocus("duck");
  expect(bridge.state().ducked).toBe(true);
  expect(h.controls[h.controls.length - 1]).toBe("resume");
  h.emitFocus("gain");
  expect(h.controls[h.controls.length - 1]).toBe("resume");
  expect(bridge.state().ducked).toBe(false);

  // Becoming noisy pauses and does not auto-resume.
  h.emitFocus("becomingNoisy");
  expect(h.controls[h.controls.length - 1]).toBe("pause");
  h.emitFocus("gain");
  expect(h.controls[h.controls.length - 1]).toBe("pause");

  // A user-paused track is neither paused again nor resumed by focus changes.
  h.playing.value = false;
  const count = h.controls.length;
  h.emitFocus("lossTransient");
  h.emitFocus("gain");
  expect(h.controls.length).toBe(count);

  // An explicit transport play clears a pending focus resume.
  h.playing.value = true;
  h.emitFocus("lossTransient");
  const afterPause = h.controls.length;
  h.playing.value = false;
  h.emitTransport("play");
  expect(h.controls.slice(afterPause)).toEqual(["resume"]);
  const afterPlay = h.controls.length;
  h.emitFocus("gain");
  expect(h.controls.length).toBe(afterPlay);
  bridge.dispose();
});

test("lifecycle events record state and flush the latest session without touching transport", () => {
  const h = makeHarness();
  const bridge = createAndroidHostPlaybackBridge(h.deps);
  h.clock.value = 0;
  h.snapshot.value = snap({ current: 1 });
  bridge.sync();
  expect(h.sessions.length).toBe(1);
  expect(bridge.state().lifecycle).toBeNull();

  // Background inside the throttle window forces an immediate flush.
  h.clock.value = 200;
  h.snapshot.value = snap({ current: 1.2 });
  bridge.sync();
  expect(h.sessions.length).toBe(1);
  h.emitLifecycle("background");
  expect(bridge.state().lifecycle).toBe("background");
  expect(h.sessions.length).toBe(2);
  expect(h.sessions[1]!.positionMs).toBe(1200);
  expect(h.controls).toEqual([]);

  // Duplicate lifecycle states are ignored.
  h.clock.value = 250;
  h.emitLifecycle("background");
  expect(h.sessions.length).toBe(2);

  // Returning to the foreground flushes again without changing playback.
  h.clock.value = 300;
  h.emitLifecycle("foreground");
  expect(bridge.state().lifecycle).toBe("foreground");
  expect(h.sessions.length).toBe(3);
  expect(h.controls).toEqual([]);
  bridge.dispose();
});

test("ensure installs host listeners once, is idempotent and cleans up on dispose", () => {
  stopAndroidHostPlayback();
  const h1 = makeHarness();
  const first = ensureAndroidHostPlayback(h1.deps);
  const second = ensureAndroidHostPlayback(h1.deps);
  expect(second).toBe(first);
  expect(h1.counts.transport).toBe(1);
  expect(h1.counts.focus).toBe(1);
  expect(h1.counts.lifecycle).toBe(1);

  // The module-level sync entry point forwards to the installed bridge.
  syncAndroidHostPlayback(h1.snapshot.value);
  expect(h1.sessions.length).toBe(1);

  first.dispose();
  first.dispose();
  expect(h1.counts.offTransport).toBe(1);
  expect(h1.counts.offFocus).toBe(1);
  expect(h1.counts.offLifecycle).toBe(1);

  // The disposed bridge no longer reacts to pushes or host events.
  h1.emitTransport("next");
  h1.emitFocus("lossTransient");
  h1.emitLifecycle("background");
  syncAndroidHostPlayback(h1.snapshot.value);
  expect(h1.controls).toEqual([]);
  expect(h1.sessions.length).toBe(1);

  // A fresh installation after dispose registers listeners once and stop() releases them.
  const h2 = makeHarness();
  const third = ensureAndroidHostPlayback(h2.deps);
  expect(third).not.toBe(first);
  expect(h2.counts.transport).toBe(1);
  expect(h2.counts.focus).toBe(1);
  expect(h2.counts.lifecycle).toBe(1);
  stopAndroidHostPlayback();
  stopAndroidHostPlayback();
  expect(h2.counts.offTransport).toBe(1);
  expect(h2.counts.offFocus).toBe(1);
  expect(h2.counts.offLifecycle).toBe(1);

  // Inactive hosts never install listeners.
  const h3 = makeHarness({ active: false });
  const inert = ensureAndroidHostPlayback(h3.deps);
  inert.sync(h3.snapshot.value);
  inert.dispose();
  expect(h3.counts.transport).toBe(0);
  expect(h3.counts.focus).toBe(0);
  expect(h3.counts.lifecycle).toBe(0);
  expect(h3.sessions.length).toBe(0);
  stopAndroidHostPlayback();
});

test("readAndroidHostPlaybackSnapshot reads the real store playback, queue and mode signals", () => {
  const prev = {
    track: track(),
    playback: playback(),
    queue: queue(),
    queueIndex: queueIndex(),
    repeat: repeat(),
    shuffle: shuffle(),
  };
  try {
    const sample = {
      id: "demo:night-flight",
      title: "夜航",
      subtitle: "MyTranscript Studio · 内置试听",
      source: "file://demo",
      isLive: false,
      artwork: "https://cover/demo.jpg",
      lyrics: [
        { time: 0, text: "第一句" },
        { time: 4, text: "第二句" },
      ],
    };
    track.set(sample);
    playback.set({ status: "playing", current: 4.5, duration: 26, buffering: false, error: null });
    queue.set([sample, { ...sample, id: "demo:other" }]);
    queueIndex.set(1);
    repeat.set("all");
    shuffle.set(true);

    const snapshot = readAndroidHostPlaybackSnapshot();
    expect(snapshot.track?.id).toBe("demo:night-flight");
    expect(snapshot.status).toBe("playing");
    expect(snapshot.buffering).toBe(false);
    expect(snapshot.current).toBe(4.5);
    expect(snapshot.duration).toBe(26);
    expect(snapshot.queueLength).toBe(2);
    expect(snapshot.queueIndex).toBe(1);
    expect(snapshot.repeat).toBe("all");
    expect(snapshot.shuffle).toBe(true);

    const payload = buildAndroidSessionPayload(snapshot)!;
    expect(payload.title).toBe("夜航");
    expect(payload.artist).toBe("MyTranscript Studio · 内置试听");
    expect(payload.album).toBe("MyTranscript");
    expect(payload.durationMs).toBe(26000);
    expect(payload.positionMs).toBe(4500);
    expect(payload.queueCount).toBe(2);
    expect(payload.queueIndex).toBe(1);
    expect(payload.canNext).toBe(true);
    expect(payload.canPrev).toBe(true);

    const lyrics = buildAndroidLyricsPayload(snapshot);
    expect(lyrics.enabled).toBe(true);
    expect(lyrics.synced).toBe(true);
    expect(lyrics.trackTitle).toBe("夜航");
    expect(lyrics.lines).toEqual([
      { timeMs: 0, text: "第一句" },
      { timeMs: 4000, text: "第二句" },
    ]);
  } finally {
    track.set(prev.track);
    playback.set(prev.playback);
    queue.set(prev.queue);
    queueIndex.set(prev.queueIndex);
    repeat.set(prev.repeat);
    shuffle.set(prev.shuffle);
  }
});
