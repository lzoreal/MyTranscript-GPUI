import { expect, open, test } from "nsh/test";
import { RADIO_STATIONS } from "../../data/radio";

const APP = "../../../App.tsx";

function countAudio(app: { audio(): { command: string; src: string }[] }, command: string, src?: string): number {
  return app.audio().filter((c) => c.command === command && (src === undefined || c.src === src)).length;
}

test("radio playback opens the Android player, pauses, returns to the floating mini capsule and reaches queue/live/empty video", async () => {
  const station = RADIO_STATIONS[0]!;
  const app = await open(APP, { platform: "android" });
  await app.waitFor("id:android-dock-radio");
  await app.press("id:android-dock-radio");
  await app.waitFor("id:android-radio-page");
  await app.waitFor(`id:station-play-${station.id}`);
  await app.press(`id:station-play-${station.id}`);

  await app.waitFor("id:android-player-page");
  expect(app.texts("id:android-player-title")[0]).toBe(station.name);
  expect(app.texts("id:android-player-title")[0]).not.toBe("夜航");
  expect(app.viewStyle("id:android-player-live-status")).not.toBeNull();
  expect(app.viewStyle("id:android-player-back")).not.toBeNull();
  expect(countAudio(app, "open", station.url)).toBeGreaterThanOrEqual(1);
  expect(app.texts("id:android-player-live-status").join("")).toMatch(/直播中|连接中|已暂停/);

  // Pause and resume route through the shared playback store.
  const pausesBefore = countAudio(app, "pause");
  await app.press("id:android-player-toggle");
  expect(countAudio(app, "pause")).toBeGreaterThan(pausesBefore);
  const resumesBefore = countAudio(app, "resume");
  await app.press("id:android-player-toggle");
  expect(countAudio(app, "resume")).toBeGreaterThan(resumesBefore);

  // Back to the radio tab: the dock returns and the floating mini capsule stays visible.
  await app.press("id:android-player-back");
  await app.waitFor("id:android-radio-page");
  await app.waitFor("id:android-dock");
  await app.waitFor("id:android-mini-player");
  expect(app.viewStyle("id:android-player-page")).toBeNull();
  expect(app.texts("id:android-mini-title")[0]).toBe(station.name);
  expect(app.texts("id:android-mini-subtitle")[0]).toBe(`${station.country} · ${station.tags}`);
  const miniPausesBefore = countAudio(app, "pause");
  await app.press("id:android-mini-toggle");
  expect(countAudio(app, "pause")).toBeGreaterThan(miniPausesBefore);
  const miniResumesBefore = countAudio(app, "resume");
  await app.press("id:android-mini-toggle");
  expect(countAudio(app, "resume")).toBeGreaterThan(miniResumesBefore);

  // The mini capsule re-opens the player; the queue shows the current station plus upcoming items.
  await app.press("id:android-mini-open");
  await app.waitFor("id:android-player-page");
  await app.press("id:android-player-queue");
  await app.waitFor("id:android-queue-page");
  expect(app.texts("id:android-queue-current-title")[0]).toBe(station.name);
  expect(app.viewStyle("id:android-queue-empty-current")).toBeNull();
  expect(app.viewStyle("id:android-queue-empty-upcoming")).toBeNull();
  await app.press("id:android-queue-back");
  await app.waitFor("id:android-radio-page");
  await app.waitFor("id:android-mini-player");

  // Live recognition route renders its own screen and degrades cleanly without a local engine.
  await app.press("id:android-mini-open");
  await app.waitFor("id:android-player-page");
  await app.press("id:android-player-live");
  await app.waitFor("id:android-live-page");
  expect(app.texts("id:android-live-title")[0]).toBe("实时识别");
  expect(app.viewStyle("id:android-live-status")).not.toBeNull();
  expect(app.texts().join(" ")).not.toContain("迁移中");
  await app.press("id:android-live-back");
  await app.waitFor("id:android-radio-page");
  await app.waitFor("id:android-mini-player");

  // More sheet → video page: a live radio station has no video episodes and shows the empty state.
  await app.press("id:android-mini-open");
  await app.waitFor("id:android-player-page");
  await app.press("id:android-player-more");
  await app.waitFor("id:android-player-more-video");
  await app.press("id:android-player-more-video");
  await app.waitFor("id:android-video-page");
  expect(app.texts("id:android-video-empty")).toContain("暂无视频单集");
  expect(app.viewStyle("id:android-video-pick")).not.toBeNull();
  await app.press("id:android-video-back");
  await app.waitFor("id:android-radio-page");
  await app.waitFor("id:android-mini-player");
});

test("demo transcript playback exposes transcript, study and share card subpages", async () => {
  const app = await open(APP, { platform: "android" });
  await app.waitFor("id:android-topbar-me");
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-stats");

  // Transcript page with no active track can start the built-in demo playback; its back
  // button then jumps straight into the player once a track exists.
  await app.press("id:android-me-transcript");
  await app.waitFor("id:tr-title");
  await app.press("id:tr-play-toggle");
  await app.press("id:tr-back");
  await app.waitFor("id:android-player-page");
  expect(app.texts("id:android-player-title")[0]).toBe("夜航");
  expect(app.viewStyle("id:android-player-tab-transcript")).not.toBeNull();
  await app.press("id:android-player-tab-transcript");
  await app.waitFor("id:android-player-open-transcript");
  expect(app.viewStyle("id:android-player-open-study")).not.toBeNull();
  expect(app.viewStyle("id:android-player-open-share")).not.toBeNull();

  // Transcript reader.
  await app.press("id:android-player-open-transcript");
  await app.waitFor("id:tr-title");
  expect(app.viewStyle("id:tr-back")).not.toBeNull();
  expect(app.texts().join(" ")).not.toContain("迁移中");
  await app.press("id:tr-back");
  await app.waitFor("id:android-player-page");
  // Returning to the player resets the tab override to lyrics; re-open the transcript tab.
  await app.press("id:android-player-tab-transcript");
  await app.waitFor("id:android-player-open-study");

  // Study and excerpt hub; back returns to the Me main screen where the mini capsule opens the player.
  await app.press("id:android-player-open-study");
  await app.waitFor("id:study-title");
  expect(app.texts("id:study-title")[0]).toBe("学习与摘录");
  expect(app.viewStyle("id:study-tab-vocab")).not.toBeNull();
  await app.press("id:study-back");
  await app.waitFor("id:android-me-stats");
  await app.waitFor("id:android-mini-player");

  await app.press("id:android-mini-open");
  await app.waitFor("id:android-player-page");
  await app.press("id:android-player-tab-transcript");
  await app.waitFor("id:android-player-open-share");

  // Share card renders a preview from the demo transcript.
  await app.press("id:android-player-open-share");
  await app.waitFor("id:android-share-preview");
  expect(app.viewStyle("id:android-share-preview")).not.toBeNull();
  expect(app.viewStyle("id:header-back")).not.toBeNull();
  await app.press("id:header-back");
  await app.waitFor("id:android-me-stats");
  expect(app.viewStyle("id:android-player-page")).toBeNull();
  expect(app.viewStyle("id:android-mini-player")).not.toBeNull();
});
