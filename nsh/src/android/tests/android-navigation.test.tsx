import { expect, open, test } from "nsh/test";

const APP = "../../../App.tsx";

test("Me hub opens library pages and back returns to the My page without a dock selection", async () => {
  const app = await open(APP, { platform: "android" });
  await app.waitFor("id:android-topbar-me");
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-stats");
  expect(app.texts("id:android-me-version")[0]).toMatch(/\d/);
  expect(app.viewStyle("id:android-dock-me")).toBeNull();

  const pages: Array<[string, string]> = [
    ["android-me-favorites", "android-favorites-page"],
    ["android-me-history", "android-history-page"],
    ["android-me-downloads", "android-downloads-page"],
    ["android-me-notes", "android-notes-page"],
    ["android-me-localfiles", "android-localfiles-page"],
  ];
  for (const [row, page] of pages) {
    await app.press(`id:${row}`);
    await app.waitFor(`id:${page}`);
    expect(app.viewStyle(`id:${page}`)).not.toBeNull();
    expect(app.viewStyle("id:header-back")).not.toBeNull();
    expect(app.texts().join(" ")).not.toContain("迁移中");
    await app.press("id:header-back");
    await app.waitFor("id:android-me-stats");
    // Me is a top-bar page state, not a dock tab: dock stays visible with no dock tab selected.
    expect(app.viewStyle("id:android-dock")).not.toBeNull();
    expect(app.accessibility("id:android-dock-home")!.selected).toBe(false);
    expect(app.accessibility("id:android-dock-discover")!.selected).toBe(false);
  }
});

test("Me hub reaches stats, year-end sample, settings, themes, plugins and audio sources with empty/degraded states", async () => {
  const app = await open(APP, { platform: "android" });
  await app.waitFor("id:android-topbar-me");
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-stats");

  // Empty listening stats fall back to an empty state whose action returns to Home.
  await app.press("id:android-me-stats");
  await app.waitFor("id:android-stats-empty");
  expect(app.viewStyle("id:android-stats-empty")).not.toBeNull();
  await app.press("id:android-stats-go-home");
  await app.waitFor("id:android-home-scroll");
  expect(app.accessibility("id:android-dock-home")!.selected).toBe(true);

  // Year-end recap: empty state → sample preview → exit sample → empty state.
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-stats");
  await app.press("id:android-me-year-end");
  await app.waitFor("id:android-year-end-empty");
  await app.press("id:android-year-end-sample");
  await app.waitFor("id:android-year-end-exit-sample");
  expect(app.viewStyle("id:android-year-end-summary")).not.toBeNull();
  expect(app.texts("id:android-year-end-summary")[0].length).toBeGreaterThan(0);
  await app.press("id:android-year-end-exit-sample");
  await app.waitFor("id:android-year-end-empty");
  await app.press("id:header-back");
  await app.waitFor("id:android-me-stats");

  // Settings: appearance and feature rows render; theme editor opens from Settings.
  await app.press("id:android-me-settings");
  await app.waitFor("id:android-settings-font-scale");
  expect(app.viewStyle("id:android-settings-mode-light")).not.toBeNull();
  expect(app.viewStyle("id:android-settings-mode-dark")).not.toBeNull();
  expect(app.viewStyle("id:android-settings-themes")).not.toBeNull();
  expect(app.viewStyle("id:android-settings-transcript")).not.toBeNull();
  expect(app.viewStyle("id:android-settings-about")).not.toBeNull();
  await app.press("id:android-settings-themes");
  await app.waitFor("id:android-repo-input");
  expect(app.viewStyle("id:android-theme-import")).not.toBeNull();
  expect(app.texts().join(" ")).not.toContain("迁移中");
  await app.press("id:header-back");
  // Secondary routes pop back to the active Me tab main screen.
  await app.waitFor("id:android-me-stats");

  // Plugin management and audio sources render their degraded summaries cleanly.
  await app.press("id:android-me-plugins");
  await app.waitFor("id:android-plugin-runtime");
  expect(app.texts("id:android-plugin-summary")[0].length).toBeGreaterThan(0);
  expect(app.viewStyle("id:android-plugin-signature-policy")).not.toBeNull();
  await app.press("id:header-back");
  await app.waitFor("id:android-me-stats");

  await app.press("id:android-me-audio-sources");
  await app.waitFor("id:android-audio-sources-summary");
  expect(app.texts("id:android-audio-sources-summary")[0].length).toBeGreaterThan(0);
  expect(app.viewStyle("id:android-audio-sources-open-plugins")).not.toBeNull();
  await app.press("id:header-back");
  await app.waitFor("id:android-me-stats");
});
