import { expect, open, test } from "nsh/test";

const APP = "../../../App.tsx";

test("android platform boots mobile chrome with the old three available dock tabs and no music entry without a provider", async () => {
  const app = await open(APP, { platform: "android" });
  await app.waitFor("id:android-shell");

  expect(app.viewStyle("id:android-content")).not.toBeNull();
  expect(app.viewStyle("id:android-dock")).not.toBeNull();
  expect(app.viewStyle("id:android-dock-track")).not.toBeNull();
  expect(app.viewStyle("id:android-dock-home")).not.toBeNull();
  expect(app.viewStyle("id:android-dock-radio")).not.toBeNull();
  expect(app.viewStyle("id:android-dock-discover")).not.toBeNull();
  // Library/Me are top-bar page states, never dock tabs.
  expect(app.viewStyle("id:android-dock-library")).toBeNull();
  expect(app.viewStyle("id:android-dock-me")).toBeNull();
  expect(app.viewStyle("id:android-dock-search")).not.toBeNull();
  // No usable media provider in a fresh install: hide the music destination.
  expect(app.viewStyle("id:android-dock-music")).toBeNull();
  expect(app.viewStyle("id:android-home-music")).toBeNull();
  expect(app.viewStyle("id:android-mini-player")).toBeNull();

  // Desktop-only chrome never mounts on the Android platform.
  expect(app.viewStyle("id:bottom-tabs")).toBeNull();
  expect(app.viewStyle("id:sidebar-theme")).toBeNull();
  expect(app.viewStyle("id:home-hero")).toBeNull();
  expect(app.viewStyle("id:nav-radio")).toBeNull();

  const home = app.accessibility("id:android-dock-home")!;
  expect(home.role).toBe("tab");
  expect(home.label).toBe("播客");
  expect(home.selected).toBe(true);
  const radio = app.accessibility("id:android-dock-radio")!;
  expect(radio.label).toBe("电台");
  expect(radio.selected).toBe(false);
  const discover = app.accessibility("id:android-dock-discover")!;
  expect(discover.label).toBe("发现");
  expect(discover.selected).toBe(false);
  expect(app.accessibility("id:android-dock")!.role).toBe("toolbar");
  expect(app.accessibility("id:android-dock")!.label).toBe("主导航");

  expect(app.texts()).toContain("播客");
  expect(app.texts()).toContain("电台");
  expect(app.texts()).toContain("发现");
  expect(app.texts()).toContain("我的");
  expect(app.viewStyle("id:android-home-scroll")).not.toBeNull();
  expect(app.texts("id:android-home-filter-episodes")[0]).toBe("单集 0");
  expect(app.texts("id:android-home-filter-favorites")[0]).toBe("收藏 0");
  expect(app.texts("id:android-home-no-podcast")[0]).toBe("还没有播客单集");
  expect(app.texts().some((t) => t.includes("迁移中"))).toBe(false);
});

test("dock switches main tabs, top-bar Me opens My page and search keeps query, online results and recent history", async () => {
  const app = await open(APP, { platform: "android" });
  await app.waitFor("id:android-shell");

  await app.press("id:android-dock-radio");
  await app.waitFor("id:android-radio-page");
  expect(app.accessibility("id:android-dock-radio")!.selected).toBe(true);
  expect(app.accessibility("id:android-dock-home")!.selected).toBe(false);
  expect(app.viewStyle("id:android-dock")).not.toBeNull();
  expect(app.texts("id:android-radio-count")[0].includes("/")).toBe(true);

  await app.press("id:android-dock-discover");
  await app.waitFor("id:android-discover-scroll");
  expect(app.accessibility("id:android-dock-discover")!.selected).toBe(true);
  expect(app.accessibility("id:android-dock-radio")!.selected).toBe(false);

  // Discover page's top-bar Me entry opens the My page, which is not a dock tab.
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-stats");
  expect(app.texts()).toContain("还没有收听记录");
  expect(app.accessibility("id:android-dock-home")!.selected).toBe(false);
  expect(app.accessibility("id:android-dock-discover")!.selected).toBe(false);

  await app.press("id:android-dock-home");
  await app.waitFor("id:android-home-scroll");
  expect(app.accessibility("id:android-dock-home")!.selected).toBe(true);

  await app.press("id:android-dock-search");
  await app.waitFor("id:android-search-page");
  // Secondary screens hide dock and mini capsule.
  expect(app.viewStyle("id:android-dock")).toBeNull();
  expect(app.viewStyle("id:android-search-recent-empty")).not.toBeNull();

  // Three separate keystrokes keep each controlled re-render settled before the next key.
  await app.type("id:android-search-input", "K");
  await app.type("id:android-search-input", "B");
  await app.type("id:android-search-input", "S");
  expect(app.value("id:android-search-input")).toBe("KBS");
  await app.press("id:android-search-submit");
  await app.waitFor("text:KBS韩国国际广播电台");
  expect(app.texts().some((t) => t.includes("在线检索中"))).toBe(false);

  await app.press("id:android-search-clear");
  await app.waitFor(`id:android-search-recent-${encodeURIComponent("KBS")}`);
  await app.press(`id:android-search-recent-delete-${encodeURIComponent("KBS")}`);
  await app.waitFor("id:android-search-recent-empty");

  await app.press("id:android-search-close");
  await app.waitFor("id:android-home-scroll");
  expect(app.viewStyle("id:android-dock")).not.toBeNull();
  expect(app.accessibility("id:android-dock-home")!.selected).toBe(true);
});
