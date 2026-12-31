import { expect, test } from "nsh/test";
import { captionAt, cueIndexAtTime, lineIndexAt, sentenceCuesFor } from "./desktop/captions";
import {
  DESKTOP_WALLPAPER_GAP_REASON,
  attachDesktopWallpaper,
  desktopNativeCapabilities,
  desktopSmtcStateFor,
  detachDesktopWallpaper,
  installDesktopNativeBridge,
  mediaMetadataForTrack,
  syncDesktopSmtc,
} from "./desktopNative";

const TRACK = {
  transcript: [
    { time: 0, speaker: "主持人", text: "夜色缓缓合上城市的窗" },
    { time: 5, speaker: "主持人", text: "最后一班地铁驶过桥面" },
    { time: 12, speaker: "嘉宾", text: "我们沿着河岸慢慢走" },
  ],
  lyrics: [
    { time: 0, text: "夜色缓缓合上城市的窗" },
    { time: 16, text: "夜航的人不问终点" },
  ],
};

test("captions: active line follows playback time", () => {
  expect(lineIndexAt([], 0)).toBe(-1);
  expect(lineIndexAt(TRACK.lyrics, 0)).toBe(0);
  expect(lineIndexAt(TRACK.lyrics, 15.9)).toBe(0);
  expect(lineIndexAt(TRACK.lyrics, 16)).toBe(1);
  expect(lineIndexAt([{ time: 12 }], 0)).toBe(0);
  expect(lineIndexAt([{ time: 12 }], 12.04)).toBe(0);
  expect(lineIndexAt([{ time: 12 }], 12.06)).toBe(0);

  const first = captionAt(TRACK, 1);
  expect(first?.kind).toBe("transcript");
  expect(first?.index).toBe(0);
  expect(first?.speaker).toBe("主持人");
  expect(first?.text).toBe("夜色缓缓合上城市的窗");
  const last = captionAt(TRACK, 13);
  expect(last?.index).toBe(2);
  expect(last?.speaker).toBe("嘉宾");
  expect(last?.text).toBe("我们沿着河岸慢慢走");

  const musicOnly = { lyrics: TRACK.lyrics };
  const lyric = captionAt(musicOnly, 20);
  expect(lyric?.kind).toBe("lyrics");
  expect(lyric?.index).toBe(1);
  expect(lyric?.text).toBe("夜航的人不问终点");
  expect(lyric?.speaker).toBeNull();

  expect(captionAt({}, 1)).toBeNull();
  expect(captionAt(null, 1)).toBeNull();
  expect(captionAt({ transcript: [{ time: 0, speaker: "   ", text: "无说话人" }] }, 0)?.speaker).toBeNull();
});

test("captions: sentence cues bound each line and prefer transcript over lyrics", () => {
  const meta = { episodeId: "demo:night-flight", episodeTitle: "夜航", show: "MyTranscript Studio" };
  const src = sentenceCuesFor(TRACK, meta);
  expect(src?.kind).toBe("transcript");
  expect(src?.cues.length).toBe(3);
  expect(src?.cues[0]).toEqual({ t: 0, end: 5, en: "夜色缓缓合上城市的窗" });
  expect(src?.cues[1]).toEqual({ t: 5, end: 12, en: "最后一班地铁驶过桥面" });
  expect(src?.cues[2]).toEqual({ t: 12, end: 16, en: "我们沿着河岸慢慢走" });
  expect(src?.meta).toEqual(meta);

  const lyrics = sentenceCuesFor({ lyrics: TRACK.lyrics }, { episodeId: "m1", episodeTitle: "歌", show: "歌手" });
  expect(lyrics?.kind).toBe("lyrics");
  expect(lyrics?.cues[0]).toEqual({ t: 0, end: 16, en: "夜色缓缓合上城市的窗" });
  expect(lyrics?.cues[1]).toEqual({ t: 16, end: 20, en: "夜航的人不问终点" });

  expect(sentenceCuesFor({}, meta)).toBeNull();
  expect(sentenceCuesFor(null, meta)).toBeNull();

  expect(cueIndexAtTime(src!.cues, 6)).toBe(1);
  expect(cueIndexAtTime(src!.cues, 0)).toBe(0);
  expect(cueIndexAtTime([], 0)).toBe(-1);
});

test("desktop native: WorkerW wallpaper and SMTC extras are explicit no-ops without a native bridge", async () => {
  installDesktopNativeBridge(null);
  expect(desktopNativeCapabilities()).toEqual({ bridge: null, wallpaper: false, smtcExtras: false });
  const attached = await attachDesktopWallpaper({ windowId: "floating-captions" });
  expect(attached.ok).toBe(false);
  expect(attached.supported).toBe(false);
  expect(attached.reason).toBe(DESKTOP_WALLPAPER_GAP_REASON);
  expect(DESKTOP_WALLPAPER_GAP_REASON).toContain("WorkerW");
  expect(await detachDesktopWallpaper()).toBe(false);
  expect(syncDesktopSmtc({ title: "夜航", artist: null, album: null, artworkUrl: null, durationSec: 120, positionSec: 3, playing: true })).toBe(false);
});

test("desktop native: a bridge receives wallpaper and SMTC extras, and failures stay truthful", async () => {
  const calls: any[] = [];
  installDesktopNativeBridge({
    name: "test-bridge",
    attachWallpaper: (req) => {
      calls.push(["attach", req]);
      return { ok: true };
    },
    detachWallpaper: () => {
      calls.push(["detach"]);
    },
    syncSmtc: (state) => {
      calls.push(["smtc", state]);
    },
  });
  try {
    expect(desktopNativeCapabilities()).toEqual({ bridge: "test-bridge", wallpaper: true, smtcExtras: true });
    expect(await attachDesktopWallpaper({ windowId: "floating-captions" })).toEqual({ ok: true, supported: true });
    expect(calls[0]).toEqual(["attach", { windowId: "floating-captions" }]);

    const state = { title: "夜航", artist: "夜航电台", album: null, artworkUrl: null, durationSec: 120, positionSec: 12.2, playing: true };
    expect(syncDesktopSmtc(state)).toBe(true);
    expect(syncDesktopSmtc(state)).toBe(true);
    expect(syncDesktopSmtc({ ...state, positionSec: 13.1 })).toBe(true);
    expect(calls.filter((c) => c[0] === "smtc").length).toBe(2);
    expect(await detachDesktopWallpaper()).toBe(true);
    expect(calls.filter((c) => c[0] === "detach").length).toBe(1);
  } finally {
    installDesktopNativeBridge(null);
  }

  installDesktopNativeBridge({
    name: "broken-bridge",
    attachWallpaper: () => ({ ok: false, reason: "Explorer 未运行" }),
    detachWallpaper: () => {
      throw new Error("detach failed");
    },
  });
  try {
    const res = await attachDesktopWallpaper({ windowId: "floating-captions" });
    expect(res.ok).toBe(false);
    expect(res.supported).toBe(true);
    expect(res.reason).toBe("Explorer 未运行");
    expect(await detachDesktopWallpaper()).toBe(false);
    expect(syncDesktopSmtc(null)).toBe(false);
  } finally {
    installDesktopNativeBridge(null);
  }
});

test("desktop native: SMTC metadata and state come from the playing track", () => {
  expect(mediaMetadataForTrack(null)).toBeNull();
  expect(mediaMetadataForTrack({ title: "  ", subtitle: "x" })).toBeNull();
  expect(mediaMetadataForTrack({ title: "夜航", subtitle: "夜航电台 · Dr. Lin" })).toEqual({
    title: "夜航",
    artist: "夜航电台 · Dr. Lin",
  });
  expect(mediaMetadataForTrack({ title: "夜航", subtitle: "  " })).toEqual({ title: "夜航" });

  const playing = desktopSmtcStateFor({ title: "夜航", subtitle: "夜航电台" }, { status: "playing", current: 12.5, duration: 120 });
  expect(playing).toEqual({
    title: "夜航",
    artist: "夜航电台",
    album: null,
    artworkUrl: null,
    durationSec: 120,
    positionSec: 12.5,
    playing: true,
  });
  const live = desktopSmtcStateFor({ title: "城市之声", subtitle: "FM 98.8", isLive: true }, { status: "playing", current: 30, duration: NaN });
  expect(live?.durationSec).toBeNull();
  expect(live?.positionSec).toBeNull();
  expect(live?.playing).toBe(true);
  const paused = desktopSmtcStateFor({ title: "夜航" }, { status: "paused", current: 5, duration: 100 });
  expect(paused?.playing).toBe(false);
  expect(paused?.artist).toBeNull();
  expect(desktopSmtcStateFor(null, { status: "playing", current: 0, duration: 0 })).toBeNull();
  expect(desktopSmtcStateFor({ title: "  " }, { status: "playing", current: 0, duration: 10 })).toBeNull();
});
