// Round 6 workflow 5: Android global search page without a music plugin keeps
// existing scopes, recent searches and online radio behavior, and never shows
// or requests music results.
import { expect, open, test } from "nsh/test";

const APP = "../../../App.tsx";

test("search page hides music scopes and keeps existing scopes, recent search and online results without a plugin", async () => {
  const app = await open(APP, { platform: "android" });
  await app.waitFor("id:android-dock-search");
  await app.press("id:android-dock-search");
  await app.waitFor("id:android-search-page");
  expect(app.viewStyle("id:android-search-recent-empty")).not.toBeNull();

  // Existing scopes stay in place; music scopes are absent while no music plugin is active.
  for (const scope of ["all", "show", "episode", "radio", "online"]) {
    expect(app.viewStyle(`id:android-search-scope-${scope}`)).not.toBeNull();
  }
  for (const scope of ["music", "artists", "albums"]) {
    expect(app.viewStyle(`id:android-search-scope-${scope}`)).toBeNull();
  }
  expect(app.accessibility("id:android-search-scope-all")!.selected).toBe(true);

  // Existing typing/submit behavior still reaches the online radio catalog immediately.
  // Separate keystrokes let each controlled re-render settle before the next key.
  await app.type("id:android-search-input", "K");
  await app.type("id:android-search-input", "B");
  await app.type("id:android-search-input", "S");
  expect(app.value("id:android-search-input")).toBe("KBS");
  expect(app.viewStyle("id:android-search-music-loading")).toBeNull();
  await app.press("id:android-search-submit");
  await app.waitFor("text:KBS韩国国际广播电台");
  expect(app.texts().some((t) => t.includes("正在搜索音乐"))).toBe(false);
  expect(app.texts().some((t) => t.includes("音乐"))).toBe(false);

  // Existing dedicated scopes still report their own empty states for this query.
  await app.press("id:android-search-scope-show");
  await app.waitFor("text:没有匹配的节目");
  await app.press("id:android-search-scope-episode");
  await app.waitFor("text:没有匹配的单集");
  await app.press("id:android-search-scope-radio");
  await app.waitFor("id:android-search-local-radio-empty");
  await app.press("id:android-search-scope-online");
  await app.waitFor("text:KBS韩国国际广播电台");
  expect(app.viewStyle("id:android-search-music-empty")).toBeNull();
  expect(app.viewStyle("id:android-search-music-error")).toBeNull();
  await app.press("id:android-search-scope-all");

  // Recent search recording, deletion and close behavior are unchanged.
  await app.press("id:android-search-clear");
  await app.waitFor(`id:android-search-recent-${encodeURIComponent("KBS")}`);
  expect(app.viewStyle("id:android-search-scope-music")).toBeNull();
  await app.press(`id:android-search-recent-delete-${encodeURIComponent("KBS")}`);
  await app.waitFor("id:android-search-recent-empty");

  await app.press("id:android-search-close");
  await app.waitFor("id:android-home-scroll");
  expect(app.viewStyle("id:android-dock")).not.toBeNull();
  expect(app.accessibility("id:android-dock-home")!.selected).toBe(true);
});
