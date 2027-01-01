// Round 9 workflow 3 (android-player): Android player / queue / video / live / radio gap fixes.
import { expect, open, test } from "nsh/test";
import { asrProbe, effectiveLiveSession, invalidateAsrProbe, liveSession } from "../player/video/live";

const APP = "../../../App.tsx";

function minimalState(extra: Record<string, unknown> = {}) {
  return JSON.stringify({
    schemaVersion: 2,
    appearance: "light",
    followed: [],
    favorites: [],
    history: [],
    plugins: [],
    podcastSubscriptions: [],
    ...extra,
  });
}

function episode(guid: string, title: string, overrides: Record<string, unknown> = {}) {
  return {
    guid,
    title,
    pubDateMillis: Date.now() - 3600_000,
    durationSec: 1800,
    audioUrl: `https://example.com/${guid}.mp3`,
    videoUrl: null,
    videoMime: null,
    description: "简介",
    link: "",
    transcriptUrl: null,
    chapters: [],
    chaptersUrl: null,
    imageUrl: "",
    persons: [],
    alternates: [],
    ...overrides,
  };
}

function sub(id: string, title: string, items: any[] = []) {
  return {
    id,
    title,
    feedUrl: `https://example.com/${id}.xml`,
    htmlUrl: "",
    imageUrl: "",
    description: "",
    link: "",
    lastFetchedAt: 1000,
    items,
  };
}

test("demo player: skip ±15/30, 0.5× speed preset, sleep end-of-track and AI entry work", async () => {
  const app = await open(APP, { platform: "android", urlScheme: "myt://player" });
  await app.waitFor("id:android-player-empty");
  await app.press("id:android-player-empty-demo");
  await app.waitFor("id:android-player-title");
  expect(app.texts("id:android-player-title")[0]).toBe("夜航");

  // Old Android five-key transport: skip −15s / +30s flank the play button; shuffle/repeat stay available.
  expect(app.viewStyle("id:android-player-skip-back")).not.toBeNull();
  expect(app.viewStyle("id:android-player-skip-forward")).not.toBeNull();
  expect(app.viewStyle("id:android-player-shuffle")).not.toBeNull();
  expect(app.viewStyle("id:android-player-repeat")).not.toBeNull();

  // Seek to a transcript line at 20s, then skip back 15s → 5s, forward 30s → past 5s.
  await app.press("id:android-player-tab-transcript");
  await app.waitFor("id:android-player-transcript-4");
  await app.press("id:android-player-transcript-4");
  await app.waitUntil(() => app.audio().some((c) => c.command === "seek" && c.position === 20));

  const seeksBefore = app.audio().filter((c) => c.command === "seek").length;
  await app.press("id:android-player-skip-back");
  await app.waitUntil(() => app.audio().filter((c) => c.command === "seek").length > seeksBefore);
  let seeks = app.audio().filter((c) => c.command === "seek");
  expect(seeks[seeks.length - 1]!.position).toBe(5);

  await app.press("id:android-player-skip-forward");
  await app.waitUntil(() => app.audio().filter((c) => c.command === "seek").length > seeksBefore + 1);
  seeks = app.audio().filter((c) => c.command === "seek");
  expect(seeks[seeks.length - 1]!.position).toBeGreaterThan(5);

  // Speed sheet exposes the full supported range including 0.5×.
  await app.press("id:android-player-speed-chip");
  await app.waitFor("id:android-player-speed-0.5");
  await app.press("id:android-player-speed-0.5");
  expect(app.texts("id:android-player-speed-value")[0]).toBe("0.5×");
  await app.press("id:android-player-speed-reset");
  expect(app.texts("id:android-player-speed-value")[0]).toBe("1×");
  await app.press("id:android-sheet-close");

  // Sleep timer can arm end-of-track and be cleared again.
  await app.press("id:android-player-sleep-chip");
  await app.waitFor("id:android-player-sleep-end");
  await app.press("id:android-player-sleep-end");
  expect(app.texts("id:android-player-sleep-value")[0]).toBe("本曲结束");
  await app.press("id:android-player-sleep-off");
  expect(app.texts("id:android-player-sleep-value")[0]).toBe("未开启");
  await app.press("id:android-sheet-close");

  // AI assistant entry on the transcript panel opens the real Android AI page.
  await app.press("id:android-player-open-ai");
  await app.waitFor("id:android-ai-page");
});

test("podcast player: favorite uses the saved-episode store, more sheet opens episode detail, queue lists only what is next", async () => {
  const state = minimalState({
    podcastSubscriptions: [
      sub("sub-t", "测试播客", [episode("ep-1", "第一集"), episode("ep-2", "第二集"), episode("ep-3", "第三集")]),
    ],
  });
  const app = await open(APP, {
    platform: "android",
    urlScheme: "myt://library",
    storage: { "myt.nsh.state.v2": state },
  });
  await app.waitFor("id:android-library-show-sub-t");
  await app.press("id:android-library-show-sub-t");
  await app.waitFor("id:android-show-page");
  await app.press("id:show-episode-play-sub-t|ep-2");
  await app.waitFor("id:android-mini-player");
  await app.press("id:android-mini-open");
  await app.waitFor("id:android-player-page");
  expect(app.texts("id:android-player-title")[0]).toBe("第二集");

  // Favorite toggles the real library saved-episode record (not a display-only icon).
  expect(app.accessibility("id:android-player-favorite")!.label).toBe("收藏 第二集");
  await app.press("id:android-player-favorite");
  await app.waitUntil(() => app.accessibility("id:android-player-favorite")!.label === "取消收藏 第二集");
  await app.press("id:android-player-favorite");
  await app.waitUntil(() => app.accessibility("id:android-player-favorite")!.label === "收藏 第二集");

  // More sheet carries 单集详情, 收藏单集 and AI 助手 entries for a podcast episode.
  await app.press("id:android-player-more");
  await app.waitFor("id:android-player-more-episode");
  expect(app.viewStyle("id:android-player-more-ai")).not.toBeNull();
  expect(app.texts("id:android-player-more-favorite").join(" ")).toContain("收藏单集");
  await app.press("id:android-player-more-episode");
  await app.waitFor("id:android-episode-page");
  expect(app.texts().join(" ")).toContain("第二集");

  // Re-open the player from the floating mini capsule and inspect the queue.
  await app.press("id:android-mini-open");
  await app.waitFor("id:android-player-page");
  await app.press("id:android-player-queue");
  await app.waitFor("id:android-queue-page");
  expect(app.texts("id:android-queue-current-title")[0]).toBe("第二集");
  // 第一集 (index 0) is already played and must not be listed as "接下来"; the current item (1) is excluded; 第三集 (2) is next.
  expect(app.viewStyle("id:android-queue-row-0")).toBeNull();
  expect(app.viewStyle("id:android-queue-row-1")).toBeNull();
  expect(app.viewStyle("id:android-queue-row-2")).not.toBeNull();
  expect(app.accessibility("id:android-queue-up-2")!.disabled).toBe(true);
  expect(app.accessibility("id:android-queue-down-2")!.disabled).toBe(true);

  // Tapping an upcoming row starts it and opens the player page (old Android queue behavior).
  await app.press("id:android-queue-play-2");
  await app.waitFor("id:android-player-page");
  expect(app.texts("id:android-player-title")[0]).toBe("第三集");
});

test("live controller clears a transient probe and does not leak no-track or old-track session state", () => {
  asrProbe.set({ phase: "checking" });
  invalidateAsrProbe();
  expect(asrProbe().phase).toBe("idle");

  const trackA = { id: "a", kind: "demo", title: "A", subtitle: "", source: "x", isLive: false } as any;
  const trackB = { id: "b", kind: "demo", title: "B", subtitle: "", source: "x", isLive: false } as any;

  // Error raised with nothing playing disappears once a track exists.
  liveSession.set({ phase: "error", error: "还没有播放内容" });
  expect(effectiveLiveSession(null).phase).toBe("error");
  expect(effectiveLiveSession(trackA).phase).toBe("off");

  // A session bound to an old track is inactive after switching tracks.
  liveSession.set({ phase: "follow", targetId: "a", notice: "跟随" });
  expect(effectiveLiveSession(trackA).phase).toBe("follow");
  expect(effectiveLiveSession(trackB).phase).toBe("off");

  liveSession.set({ phase: "off" });
});

test("live page stops its session and resets engine probe when leaving and returning", async () => {
  const app = await open(APP, { platform: "android", urlScheme: "myt://player" });
  await app.waitFor("id:android-player-empty");
  await app.press("id:android-player-empty-demo");
  await app.waitFor("id:android-player-title");
  await app.press("id:android-player-live");
  await app.waitFor("id:android-live-page");

  // Starting a session (follow or error) replaces the start chip with the stop chip.
  await app.waitUntil(() => app.viewStyle("id:android-live-start") !== null || app.viewStyle("id:android-live-checking") === null);
  const startBtn = app.viewStyle("id:android-live-start");
  if (startBtn !== null) {
    await app.press("id:android-live-start");
    await app.waitUntil(() => app.viewStyle("id:android-live-stop") !== null);
  }

  await app.press("id:android-live-back");
  await app.waitUntil(() => app.viewStyle("id:android-live-page") === null);
  await app.waitFor("id:android-mini-player");
  await app.press("id:android-mini-open");
  await app.waitFor("id:android-player-page");
  await app.press("id:android-player-live");
  await app.waitFor("id:android-live-page");

  // Returning must not show the previous session's stop/error state.
  await app.waitUntil(() => app.viewStyle("id:android-live-start") !== null || app.viewStyle("id:android-live-stop") !== null);
  expect(app.viewStyle("id:android-live-stop")).toBeNull();
  expect(app.viewStyle("id:android-live-session-error")).toBeNull();
  expect(app.viewStyle("id:android-live-start")).not.toBeNull();
});

test("radio filter sheet closes when navigating away and returning", async () => {
  const app = await open(APP, { platform: "android", urlScheme: "myt://radio?station=missing" });
  await app.waitFor("id:android-radio-page");
  await app.press("id:android-radio-filter-toggle");
  await app.waitFor("id:android-sheet");
  expect(app.viewStyle("id:android-sheet")).not.toBeNull();

  // System back leaves the radio tab for home while the modal sheet was open.
  await app.back();
  await app.waitUntil(() => app.viewStyle("id:android-radio-page") === null);
  await app.press("id:android-dock-radio");
  await app.waitFor("id:android-radio-page");
  await app.waitUntil(() => app.viewStyle("id:android-sheet") === null);
  expect(app.viewStyle("id:android-sheet")).toBeNull();
});
