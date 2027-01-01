import { expect, open, test } from "nsh/test";
import { HOME_LAYOUT_KEY, HOME_MODULES, encodeLayout, type HomeModuleKey } from "../home/modules";
import { formatMinutes } from "../home/adapters";

const APP = "../../../App.tsx";
const STATE_KEY = "myt.nsh.state.v2";
const LISTENING_KEY = "mt.nsh.listening";
const DATA_KEYS: HomeModuleKey[] = ["Heatmap", "Milestone", "Categories", "Achievements", "YearMonths", "RandomPick"];

function pad2(n: number): string {
  return String(n).padStart(2, "0");
}

function localDateAt(base: Date, offsetDays: number): { month: string; date: string } {
  const d = new Date(base);
  d.setHours(12, 0, 0, 0);
  d.setDate(d.getDate() + offsetDays);
  const month = `${d.getFullYear()}-${pad2(d.getMonth() + 1)}`;
  return { month, date: `${month}-${pad2(d.getDate())}` };
}

/** Persisted v2 layout where only the six data/review modules are enabled. */
function dataModulesOnlyLayout(): string {
  const hidden = HOME_MODULES.filter((m) => m.key !== "Hero" && !DATA_KEYS.includes(m.key)).map((m) => m.key);
  return encodeLayout({ order: HOME_MODULES.map((m) => m.key), hidden, styles: {} });
}

function seedState(nowMs: number): string {
  return JSON.stringify({
    schemaVersion: 2,
    appearance: "light",
    podcastSubscriptions: [
      {
        id: "sub-test-1",
        title: "测试播客",
        feedUrl: "https://example.com/feed.xml",
        htmlUrl: "https://example.com/",
        imageUrl: "",
        description: "一档用来验证首页数据模块的播客",
        link: "",
        lastFetchedAt: nowMs - 3600_000,
        items: [
          {
            guid: "ep-1",
            title: "第一集：开场",
            pubDateMillis: nowMs - 3600_000,
            durationSec: 300,
            audioUrl: "https://example.com/ep1.mp3",
            description: "开场简介",
          },
          {
            guid: "ep-2",
            title: "第二集：续篇",
            pubDateMillis: nowMs - 86_400_000,
            durationSec: 600,
            audioUrl: "https://example.com/ep2.mp3",
            description: "续篇简介",
          },
        ],
      },
    ],
  });
}

test("enabled data/review modules render real listening figures on Android home", async () => {
  const now = new Date();
  const nowMs = now.getTime();
  const today = localDateAt(now, 0);
  const yesterday = localDateAt(now, -1);
  const twoDaysAgo = localDateAt(now, -2);
  const listening = {
    entries: [
      { episodeId: "episode:sub-test-1:ep-1", show: "测试播客", title: "第一集：开场", seconds: 180, month: today.month, date: today.date },
      { episodeId: "episode:sub-test-1:ep-2", show: "测试播客", title: "第二集：续篇", seconds: 60, month: yesterday.month, date: yesterday.date },
      { episodeId: "episode:sub-test-1:ep-3", show: "另一个节目", title: "第三集", seconds: 120, month: twoDaysAgo.month, date: twoDaysAgo.date },
    ],
    finished: [
      { episodeId: "episode:sub-test-1:ep-1", show: "测试播客", title: "第一集：开场", seconds: 180, month: today.month, date: today.date },
    ],
  };

  const app = await open(APP, {
    platform: "android",
    storage: {
      [HOME_LAYOUT_KEY]: dataModulesOnlyLayout(),
      [STATE_KEY]: seedState(nowMs),
      [LISTENING_KEY]: JSON.stringify(listening),
    },
  });
  await app.waitFor("id:android-home-heatmap");

  // Heatmap: real 3-day streak and no empty placeholder.
  expect(app.texts("id:android-home-heatmap-streak")[0]).toBe("连续 3 天");
  expect(app.viewStyle("id:android-home-heatmap-empty")).toBeNull();

  // Milestone: 360s total plus real finished / listened / streak counts.
  expect(app.texts("id:android-home-milestone-total")[0]).toBe("6");
  expect(app.texts("id:android-home-milestone-finished")[0]).toBe("1");
  expect(app.texts("id:android-home-milestone-listened")[0]).toBe("3");
  expect(app.texts("id:android-home-milestone-streak")[0]).toBe("3");
  expect(app.texts("id:android-home-milestone").join(" ")).toContain("累计收听");
  expect(app.texts("id:android-home-milestone").join(" ")).toContain("分钟");

  // Categories: real per-show time shares with only the two seeded shows.
  expect(app.viewStyle("id:android-home-categories")).not.toBeNull();
  expect(app.texts("id:android-home-category-0").join(" ")).toContain("测试播客");
  expect(app.texts("id:android-home-category-0").join(" ")).toContain("4 分钟");
  expect(app.texts("id:android-home-category-1").join(" ")).toContain("另一个节目");
  expect(app.texts("id:android-home-category-1").join(" ")).toContain("2 分钟");
  expect(app.viewStyle("id:android-home-category-2")).toBeNull();

  // Achievements: real thresholds, nothing unlocked yet.
  expect(app.texts("id:android-home-achievements-count")[0]).toBe("已点亮 0 / 3");
  const achievementsText = app.texts("id:android-home-achievements").join(" ");
  expect(achievementsText).toContain("连续 7 天");
  expect(achievementsText).toContain("听完 10 集");
  expect(achievementsText).toContain("累计 10 小时");
  expect(app.viewStyle("id:android-home-badge-streak7")).not.toBeNull();
  expect(app.viewStyle("id:android-home-badge-finished10")).not.toBeNull();
  expect(app.viewStyle("id:android-home-badge-hours10")).not.toBeNull();

  // YearMonths: current month total equals the seeded seconds inside this month.
  const currentPrefix = `${now.getFullYear()}-${pad2(now.getMonth() + 1)}`;
  const currentMonthSeconds = listening.entries
    .filter((entry) => entry.month === currentPrefix)
    .reduce((sum, entry) => sum + entry.seconds, 0);
  expect(app.texts("id:android-home-yearmonths-current-month")[0]).toBe(`${now.getMonth() + 1} 月`);
  expect(app.texts("id:android-home-yearmonths-current-total")[0]).toBe(formatMinutes(currentMonthSeconds));

  // RandomPick: real seeded episodes; 换一期 steps to the other real episode and back.
  expect(app.texts("id:android-home-random-title")[0]).toBe("第一集：开场");
  expect(app.texts("id:android-home-random").join(" ")).toContain("测试播客");
  expect(app.texts("id:android-home-random").join(" ")).toContain("5:00");
  await app.press("id:android-home-random-change");
  expect(app.texts("id:android-home-random-title")[0]).toBe("第二集：续篇");
  expect(app.texts("id:android-home-random").join(" ")).toContain("测试播客");
  expect(app.texts("id:android-home-random").join(" ")).toContain("10:00");
  await app.press("id:android-home-random-change");
  expect(app.texts("id:android-home-random-title")[0]).toBe("第一集：开场");

  // Stats action from the Heatmap header opens the populated stats page and returns home.
  await app.press("id:android-home-heatmap-stats");
  await app.waitFor("id:stats-total");
  expect(app.texts("id:stats-total")[0]).toBe("6 分钟");
  await app.press("id:header-back");
  await app.waitFor("id:android-home-heatmap");
});

test("enabled data modules show honest empty states without listening history or subscriptions", async () => {
  const app = await open(APP, {
    platform: "android",
    storage: { [HOME_LAYOUT_KEY]: dataModulesOnlyLayout() },
  });
  await app.waitFor("id:android-home-heatmap-empty");
  expect(app.texts("id:android-home-heatmap-empty")[0]).toBe("还没有收听记录");
  expect(app.viewStyle("id:android-home-heatmap")).toBeNull();
  expect(app.texts("id:android-home-milestone-empty")[0]).toBe("还没有收听记录");
  expect(app.viewStyle("id:android-home-milestone")).toBeNull();
  expect(app.texts("id:android-home-categories-empty")[0]).toBe("还没有收听记录");
  expect(app.viewStyle("id:android-home-categories")).toBeNull();
  expect(app.texts("id:android-home-achievements-empty")[0]).toBe("还没有收听记录");
  expect(app.viewStyle("id:android-home-achievements")).toBeNull();
  const year = new Date().getFullYear();
  expect(app.texts("id:android-home-yearmonths-empty")[0]).toBe(`${year} 年还没有收听记录`);
  expect(app.viewStyle("id:android-home-yearmonths")).toBeNull();

  // No subscriptions: RandomPick offers discovery instead of inventing an episode.
  expect(app.viewStyle("id:android-home-random")).toBeNull();
  expect(app.texts("id:android-home-random-empty").join(" ")).toContain("还没有可推荐的节目");
  await app.press("id:android-home-random-empty-action");
  await app.waitFor("id:android-discover-scroll");
  await app.back();
  await app.waitFor("id:android-home-scroll");
});

test("home modules sheet adds, reorders and removes the new data modules with immediate persistence", async () => {
  const app = await open(APP, { platform: "android" });
  await app.waitFor("id:android-home-modules-entry");
  // Fresh defaults keep every new module hidden.
  expect(app.viewStyle("id:android-home-heatmap")).toBeNull();
  expect(app.viewStyle("id:android-home-heatmap-empty")).toBeNull();

  await app.press("id:android-home-modules-entry");
  await app.waitFor("id:android-home-modules-sheet");
  expect(app.viewStyle("id:android-home-mod-Heatmap")).toBeNull();
  expect(app.viewStyle("id:android-home-mod-RandomPick")).toBeNull();

  // Gallery category chip filters to the data modules; review-only cards are not listed there.
  await app.press("id:android-home-mod-add");
  await app.waitFor("id:android-home-gallery-grid");
  await app.press("id:android-home-gallery-tab-data");
  expect(app.viewStyle("id:android-home-gallery-Heatmap-default")).not.toBeNull();
  expect(app.viewStyle("id:android-home-gallery-Milestone-default")).not.toBeNull();
  expect(app.viewStyle("id:android-home-gallery-Categories-default")).not.toBeNull();
  expect(app.viewStyle("id:android-home-gallery-Achievements-default")).toBeNull();
  expect(app.viewStyle("id:android-home-gallery-RandomPick-default")).toBeNull();
  expect(app.accessibility("id:android-home-gallery-Heatmap-default")!.selected).toBe(false);

  await app.press("id:android-home-gallery-Heatmap-default");
  expect(app.accessibility("id:android-home-gallery-Heatmap-default")!.selected).toBe(true);
  let stored = JSON.parse(app.storage()[HOME_LAYOUT_KEY]!);
  expect(stored.v).toBe(2);
  expect(stored.hidden.includes("Heatmap")).toBe(false);
  for (const key of ["Milestone", "Categories", "Achievements", "YearMonths", "RandomPick", "Calendar", "Vocab"]) {
    expect(stored.hidden.includes(key)).toBe(true);
  }

  await app.press("id:android-home-gallery-tab-review");
  expect(app.viewStyle("id:android-home-gallery-Achievements-default")).not.toBeNull();
  expect(app.viewStyle("id:android-home-gallery-YearMonths-default")).not.toBeNull();
  expect(app.viewStyle("id:android-home-gallery-RandomPick-default")).not.toBeNull();
  await app.press("id:android-home-gallery-RandomPick-default");
  expect(app.accessibility("id:android-home-gallery-RandomPick-default")!.selected).toBe(true);
  stored = JSON.parse(app.storage()[HOME_LAYOUT_KEY]!);
  expect(stored.hidden.includes("RandomPick")).toBe(false);

  // Back to layout editor: both new modules have rows; move Heatmap above Radio and verify order persistence.
  await app.press("id:android-home-gallery-back");
  await app.waitFor("id:android-home-mod-Heatmap");
  await app.waitFor("id:android-home-mod-RandomPick");
  const orderBefore: string = JSON.parse(app.storage()[HOME_LAYOUT_KEY]!).order;
  expect(orderBefore.indexOf("Heatmap")).toBeGreaterThan(orderBefore.indexOf("Radio"));
  await app.press("id:android-home-mod-move-up-Heatmap");
  const orderAfter: string = JSON.parse(app.storage()[HOME_LAYOUT_KEY]!).order;
  expect(orderAfter.indexOf("Heatmap")).toBeLessThan(orderAfter.indexOf("Radio"));
  expect(orderAfter.split(",").length).toBe(20);

  // Remove Heatmap: hidden again immediately and persisted.
  await app.press("id:android-home-mod-remove-Heatmap");
  stored = JSON.parse(app.storage()[HOME_LAYOUT_KEY]!);
  expect(stored.hidden.includes("Heatmap")).toBe(true);
  expect(stored.hidden.includes("RandomPick")).toBe(false);
  expect(app.viewStyle("id:android-home-mod-Heatmap")).toBeNull();

  // Close the sheet: home reflects the config immediately (RandomPick stays, Heatmap is gone).
  await app.press("id:android-home-modules-close");
  await app.waitFor("id:android-home-random-empty");
  expect(app.viewStyle("id:android-home-random-block")).not.toBeNull();
  expect(app.viewStyle("id:android-home-heatmap")).toBeNull();
  expect(app.viewStyle("id:android-home-heatmap-empty")).toBeNull();
});

test("legacy v1 home layout migrates on boot without surfacing new default-hidden modules", async () => {
  const legacy = JSON.stringify({ v: 1, order: "Hero,Resume,Radio", hidden: ["Calendar", "Vocab"], styles: "" });
  const app = await open(APP, {
    platform: "android",
    storage: { [HOME_LAYOUT_KEY]: legacy },
  });
  await app.waitFor("id:android-home-scroll");
  await app.press("id:android-home-modules-entry");
  await app.waitFor("id:android-home-modules-sheet");
  // The migrated (non-default) order makes Reset visible once storage has been decoded.
  await app.waitFor("id:android-home-mod-reset");

  // Existing order kept: Radio moved right after Resume; new modules stay hidden.
  expect(app.layout("id:android-home-mod-Resume")!.y).toBeLessThan(app.layout("id:android-home-mod-Radio")!.y);
  expect(app.layout("id:android-home-mod-Radio")!.y).toBeLessThan(app.layout("id:android-home-mod-Queue")!.y);
  expect(app.viewStyle("id:android-home-mod-Heatmap")).toBeNull();
  expect(app.viewStyle("id:android-home-mod-RandomPick")).toBeNull();

  // Gallery shows the new module as not added; enabling it persists a v2 layout with migrated hidden set.
  await app.press("id:android-home-mod-add");
  await app.waitFor("id:android-home-gallery-grid");
  expect(app.accessibility("id:android-home-gallery-Heatmap-default")!.selected).toBe(false);
  await app.press("id:android-home-gallery-Heatmap-default");
  expect(app.accessibility("id:android-home-gallery-Heatmap-default")!.selected).toBe(true);
  const stored = JSON.parse(app.storage()[HOME_LAYOUT_KEY]!);
  expect(stored.v).toBe(2);
  expect(stored.hidden.includes("Heatmap")).toBe(false);
  for (const key of ["Milestone", "Categories", "Achievements", "YearMonths", "RandomPick", "Calendar", "Vocab"]) {
    expect(stored.hidden.includes(key)).toBe(true);
  }
  await app.press("id:android-home-modules-close");
  await app.waitFor("id:android-home-heatmap-empty");
  expect(app.viewStyle("id:android-home-heatmap")).toBeNull();
});

test("dirty stored home layout is normalized on boot and applied", async () => {
  const dirty = JSON.stringify({
    v: 2,
    order: "Radio, Nope, Radio, Hero, Resume",
    hidden: ["Heatmap", "Bogus", "Heatmap", "Hero", "Calendar"],
    styles: "Resume=stack,Stats=bogus,Heatmap=cards,RandomPick=default",
  });
  const app = await open(APP, {
    platform: "android",
    storage: { [HOME_LAYOUT_KEY]: dirty },
  });
  await app.waitFor("id:android-home-scroll");
  await app.press("id:android-home-modules-entry");
  await app.waitFor("id:android-home-modules-sheet");
  await app.waitFor("id:android-home-mod-reset");

  // Unknown/duplicate order entries dropped, Hero pinned, valid order kept; unknown hidden keys ignored.
  expect(app.viewStyle("id:android-home-mod-Heatmap")).toBeNull();
  expect(app.viewStyle("id:android-home-mod-Calendar")).toBeNull();
  expect(app.layout("id:android-home-mod-Radio")!.y).toBeLessThan(app.layout("id:android-home-mod-Resume")!.y);
  expect(app.layout("id:android-home-mod-Resume")!.y).toBeLessThan(app.layout("id:android-home-mod-Queue")!.y);

  // Valid stored variant survives; invalid single-variant style falls back to default (module stays hidden).
  await app.press("id:android-home-mod-add");
  await app.waitFor("id:android-home-gallery-grid");
  expect(app.accessibility("id:android-home-gallery-Resume-stack")!.selected).toBe(true);
  expect(app.accessibility("id:android-home-gallery-Resume-cards")!.selected).toBe(false);
  expect(app.accessibility("id:android-home-gallery-Heatmap-default")!.selected).toBe(false);
});
