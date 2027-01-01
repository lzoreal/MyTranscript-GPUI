import { expect, open, test } from "nsh/test";
import { RADIO_STATIONS } from "../../data/radio";

const APP = "../../../App.tsx";

test("myt://player deep link opens the empty Android player and the built-in demo starts playback", async () => {
  const app = await open(APP, { platform: "android", urlScheme: "myt://player" });
  await app.waitFor("id:android-player-page");
  await app.waitFor("id:android-player-empty");
  expect(app.viewStyle("id:android-player-empty")).not.toBeNull();
  expect(app.viewStyle("id:android-player-empty-demo")).not.toBeNull();
  expect(app.viewStyle("id:android-dock")).toBeNull();
  expect(app.texts().join(" ")).not.toContain("迁移中");

  await app.press("id:android-player-empty-demo");
  await app.waitFor("id:android-player-title");
  expect(app.texts("id:android-player-title")[0]).toBe("夜航");
  expect(app.viewStyle("id:android-player-tab-transcript")).not.toBeNull();
  expect(app.audio().some((c) => c.command === "open")).toBe(true);
});

test("myt://radio?station=... deep link plays the station and back lands on the radio tab with the mini capsule", async () => {
  const station = RADIO_STATIONS[0]!;
  const app = await open(APP, { platform: "android", urlScheme: `myt://radio?station=${station.id}` });
  await app.waitFor("id:android-player-page");
  expect(app.texts("id:android-player-title")[0]).toBe(station.name);
  expect(app.audio().some((c) => c.command === "open" && c.src === station.url)).toBe(true);

  await app.press("id:android-player-back");
  await app.waitFor("id:android-radio-page");
  await app.waitFor("id:android-dock");
  await app.waitFor("id:android-mini-player");
  expect(app.accessibility("id:android-dock-radio")!.selected).toBe(true);
  expect(app.texts("id:android-mini-title")[0]).toBe(station.name);
});

test("myt://radio?station=<unknown> deep link falls back to the radio tab without starting playback", async () => {
  const app = await open(APP, { platform: "android", urlScheme: "myt://radio?station=missing-station-id" });
  await app.waitFor("id:android-radio-page");
  expect(app.viewStyle("id:android-player-page")).toBeNull();
  expect(app.viewStyle("id:android-mini-player")).toBeNull();
  expect(app.accessibility("id:android-dock-radio")!.selected).toBe(true);
  expect(app.audio().some((c) => c.command === "open")).toBe(false);
});

test("myt://themes and myt://me deep links target Android theme editor and Me tab", async () => {
  const themesApp = await open(APP, { platform: "android", urlScheme: "myt://themes" });
  await themesApp.waitFor("id:android-repo-input");
  expect(themesApp.viewStyle("id:android-theme-import")).not.toBeNull();
  expect(themesApp.viewStyle("id:android-mini-player")).toBeNull();

  const meApp = await open(APP, { platform: "android", urlScheme: "myt://me" });
  await meApp.waitFor("id:android-me-stats");
  expect(meApp.viewStyle("id:android-me-stats")).not.toBeNull();
  expect(meApp.viewStyle("id:android-dock-me")).toBeNull();
  expect(meApp.accessibility("id:android-dock-home")!.selected).toBe(false);
});
