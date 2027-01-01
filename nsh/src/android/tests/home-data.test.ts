import { expect, test } from "nsh/test";
import type { ListeningEntry } from "../../study/yearreview";
import { localDate } from "../../study/listening";
import { computeListeningStats } from "../settings/stats";
import {
  DEFAULT_HIDDEN,
  DEFAULT_ORDER,
  FIXED_MODULES,
  HIDDEN_ADDED_V2,
  HIDDEN_DEFAULTS_V1,
  HIDDEN_DEFAULTS_VERSION,
  HOME_LAYOUT_KEY,
  HOME_LAYOUT_VERSION,
  HOME_MODULES,
  SINGLE_VARIANT,
  allVariants,
  decodeLayout,
  defaultHomeLayout,
  encodeHidden,
  encodeLayout,
  defaultStyleOf,
  isDefaultLayout,
  migrateHidden,
  moduleDef,
  setStyle,
  styleOf,
  type HomeModuleKey,
} from "../home/modules";
import {
  ACHIEVEMENT_TARGETS,
  HEATMAP_DAYS,
  HEATMAP_WEEKS,
  buildAchievements,
  buildHeatDays,
  buildMilestoneData,
  buildShowPreferences,
  buildYearMonths,
  listenedParts,
  pickRandomIndex,
  yearMonthsHaveData,
} from "../home/homeData";

const NOW = new Date(2026, 5, 15, 10, 30, 0).getTime(); // local 2026-06-15 10:30

function dayKeyAt(baseMs: number, offsetDays: number): string {
  const d = new Date(baseMs);
  d.setHours(12, 0, 0, 0);
  d.setDate(d.getDate() + offsetDays);
  return localDate(d.getTime()).date;
}

function entry(patch: Partial<ListeningEntry> & { seconds: number }): ListeningEntry {
  const date = patch.date ?? "2026-06-15";
  return {
    episodeId: "ep-default",
    show: "默认节目",
    title: "默认单集",
    month: date.slice(0, 7),
    date,
    ...patch,
  };
}

function entryOn(offsetDays: number, patch: Partial<ListeningEntry> & { seconds: number }): ListeningEntry {
  const date = dayKeyAt(NOW, offsetDays);
  return entry({ date, ...patch });
}

// ---------- Registry, defaults & legacy migration ----------

test("home module registry appends the six legacy review/data modules after the existing fourteen", () => {
  const keys = HOME_MODULES.map((m) => m.key);
  expect(keys.length).toBe(20);
  expect(keys.slice(0, 14)).toEqual([
    "Hero",
    "Resume",
    "Queue",
    "Inbox",
    "Shows",
    "Latest",
    "Replay",
    "Shortcuts",
    "Discover",
    "Calendar",
    "Stats",
    "Vocab",
    "Music",
    "Radio",
  ]);
  expect(keys.slice(14)).toEqual(["Heatmap", "Milestone", "Categories", "Achievements", "YearMonths", "RandomPick"]);
  expect(DEFAULT_ORDER).toEqual(keys);
  expect(HIDDEN_ADDED_V2).toEqual(["Heatmap", "Milestone", "Categories", "Achievements", "YearMonths", "RandomPick"]);
  expect(FIXED_MODULES).toEqual(["Hero"]);

  const labels: Record<string, string> = {
    Heatmap: "收听日历",
    Milestone: "收听里程碑",
    Categories: "常听节目",
    Achievements: "收听成就",
    YearMonths: "月度节奏",
    RandomPick: "随机推荐",
  };
  const categories: Record<string, string> = {
    Heatmap: "data",
    Milestone: "data",
    Categories: "data",
    Achievements: "review",
    YearMonths: "review",
    RandomPick: "review",
  };
  for (const key of HIDDEN_ADDED_V2) {
    const def = moduleDef(key);
    expect(def.defaultOn).toBe(false);
    expect(def.category).toBe(categories[key]);
    expect(def.label).toBe(labels[key]);
    expect(DEFAULT_HIDDEN.has(key)).toBe(true);
    expect(allVariants(key)).toEqual([SINGLE_VARIANT]);
    expect(defaultStyleOf(key)).toBe("default");
    expect(styleOf({}, key)).toBe("default");
    // A single-variant module never stores a variant override.
    expect(setStyle({}, key, "cards")).toEqual({});
  }
  expect(new Set(DEFAULT_HIDDEN).size).toBe(8);
  expect([...DEFAULT_HIDDEN].sort()).toEqual([...HIDDEN_DEFAULTS_V1, ...HIDDEN_ADDED_V2].sort());
  expect(HOME_LAYOUT_VERSION).toBe(2);
  expect(HIDDEN_DEFAULTS_VERSION).toBe(2);
  expect(HOME_LAYOUT_KEY).toBe("mt.nsh.android.home.modules.v1");
  expect(defaultHomeLayout().hidden).toEqual([
    "Calendar",
    "Vocab",
    "Heatmap",
    "Milestone",
    "Categories",
    "Achievements",
    "YearMonths",
    "RandomPick",
  ]);
});

test("v1 persisted layouts merge only the newly added modules hidden without overriding existing choices", () => {
  const raw = JSON.stringify({ v: 1, order: "Hero,Resume,Radio,Stats", hidden: ["Vocab"], styles: "Stats=ring" });
  const migrated = decodeLayout(raw);
  // Calendar was explicitly enabled in the v1 layout and stays visible; Vocab stays hidden.
  expect(migrated.hidden.includes("Calendar")).toBe(false);
  expect(migrated.hidden.includes("Resume")).toBe(false);
  expect(migrated.hidden).toEqual(["Vocab", "Heatmap", "Milestone", "Categories", "Achievements", "YearMonths", "RandomPick"]);
  // Existing relative order is kept; missing modules are appended in declaration order.
  expect(migrated.order[0]).toBe("Hero");
  expect(migrated.order.slice(1, 5)).toEqual(["Resume", "Radio", "Stats", "Queue"]);
  expect(migrated.order.slice(-6)).toEqual(["Heatmap", "Milestone", "Categories", "Achievements", "YearMonths", "RandomPick"]);
  expect(migrated.order.length).toBe(20);
  expect(migrated.styles.Stats).toBe("ring");

  // migrateHidden is version-stepped: v0 gets the v1 baseline too, v1 only gets the v2 additions.
  expect([...migrateHidden(new Set(), 0)].sort()).toEqual([...HIDDEN_DEFAULTS_V1, ...HIDDEN_ADDED_V2].sort());
  expect([...migrateHidden(new Set<HomeModuleKey>(["Calendar"]), 1)].sort()).toEqual([
    "Achievements",
    "Calendar",
    "Categories",
    "Heatmap",
    "Milestone",
    "RandomPick",
    "YearMonths",
  ]);
  expect(migrateHidden(new Set<HomeModuleKey>(["Heatmap"]), 1).has("Heatmap")).toBe(true);
  // Already v2: stored visibility is authoritative, including an enabled Heatmap.
  const v2 = migrateHidden(new Set<HomeModuleKey>(["Calendar"]), 2);
  expect([...v2]).toEqual(["Calendar"]);
});

test("v2 layouts round-trip visibility, order and styles without re-hiding enabled modules", () => {
  const raw = encodeLayout({
    order: ["Hero", "Heatmap", "Resume", "RandomPick", "Radio"] as HomeModuleKey[],
    hidden: ["Resume", "Calendar", "Categories", "Milestone"] as HomeModuleKey[],
    styles: {},
  });
  const parsed = JSON.parse(raw);
  expect(parsed.v).toBe(2);
  // Declaration order: Milestone comes before Categories in HOME_MODULES.
  expect(parsed.hidden).toEqual(["Resume", "Calendar", "Milestone", "Categories"]);

  const decoded = decodeLayout(raw);
  expect(decoded.hidden).toEqual(["Resume", "Calendar", "Milestone", "Categories"]);
  expect(decoded.hidden.includes("Heatmap")).toBe(false);
  expect(decoded.hidden.includes("RandomPick")).toBe(false);
  expect(decoded.order[0]).toBe("Hero");
  expect(decoded.order.slice(1, 4)).toEqual(["Heatmap", "Resume", "RandomPick"]);
  expect(decoded.order[4]).toBe("Radio");
  expect(decoded.order.length).toBe(20);
  // Re-encoding a v2 layout is stable: no migration growth and no dropped choices.
  expect(encodeLayout(decoded)).toBe(raw);
  expect(isDefaultLayout(decoded)).toBe(false);

  // The default layout for a fresh install still hides all eight default-hidden modules.
  const fresh = defaultHomeLayout();
  expect(isDefaultLayout(fresh)).toBe(true);
  expect(fresh.hidden).toEqual(encodeHidden(DEFAULT_HIDDEN));
});

test("dirty persisted layout data is normalized instead of trusted", () => {
  const dirty = JSON.stringify({
    v: 2,
    order: "Queue, Nope, Queue, Heatmap, Hero, 42, Resume",
    hidden: ["Heatmap", "Bogus", "Heatmap", 7, "Hero", "RandomPick"],
    styles: "Heatmap=cards,Stats=bogus,Resume=stack,Queue=cards,Nope=x,RandomPick=default,bad",
  });
  const layout = decodeLayout(dirty);
  expect(layout.order[0]).toBe("Hero");
  expect(layout.order.slice(1, 4)).toEqual(["Queue", "Heatmap", "Resume"]);
  expect(layout.order.length).toBe(20);
  expect(new Set(layout.order).size).toBe(20);
  // Unknown keys, duplicates, numbers and the fixed Hero are dropped; known hidden keys stay declared order.
  expect(layout.hidden).toEqual(["Heatmap", "RandomPick"]);
  expect(layout.styles.Queue).toBe("cards");
  expect(layout.styles.Resume).toBe("stack");
  expect(Object.keys(layout.styles).sort()).toEqual(["Queue", "Resume"]);
  expect(layout.styles.Heatmap).toBe(undefined);
  expect(layout.styles.Stats).toBe(undefined);
  expect(layout.styles.RandomPick).toBe(undefined);
  expect(encodeLayout(layout)).toBe(
    JSON.stringify({
      v: 2,
      order: layout.order.join(","),
      hidden: ["Heatmap", "RandomPick"],
      styles: "Resume=stack,Queue=cards",
    }),
  );

  for (const raw of ["", "{bad", "[]", "null", "42", JSON.stringify({ v: "x", order: 9, hidden: 5, styles: [] })]) {
    const fallback = decodeLayout(raw);
    expect(fallback.order).toEqual(DEFAULT_ORDER);
    expect(fallback.hidden).toEqual(encodeHidden(DEFAULT_HIDDEN));
    expect(isDefaultLayout(fallback)).toBe(true);
  }
});

// ---------- Real data derivations ----------

test("heat calendar maps real listening seconds onto the trailing 126 local days", () => {
  const empty = buildHeatDays([], NOW);
  expect(HEATMAP_WEEKS).toBe(18);
  expect(HEATMAP_DAYS).toBe(126);
  expect(empty.length).toBe(126);
  expect(empty[0].date).toBe(dayKeyAt(NOW, -125));
  expect(empty[125].date).toBe("2026-06-15");
  expect(empty[125].today).toBe(true);
  expect(empty.filter((day) => day.today).length).toBe(1);
  expect(empty.every((day) => day.seconds === 0)).toBe(true);

  const entries: ListeningEntry[] = [
    entryOn(0, { episodeId: "e1", show: "A", seconds: 30 }),
    entryOn(0, { episodeId: "e2", show: "A", seconds: 45.5 }),
    entryOn(-125, { episodeId: "e3", show: "B", seconds: 90 }),
    entry({ episodeId: "e4", show: "B", seconds: 60, month: "2025-01", date: "2025-01-03" }),
    entry({ episodeId: "bad", show: "X", seconds: 500, month: "2026-06", date: "not-a-date" }),
    entryOn(-1, { episodeId: "neg", show: "X", seconds: -20 }),
    entryOn(-2, { episodeId: "zero", show: "X", seconds: 0 }),
  ];
  const heat = buildHeatDays(entries, NOW);
  expect(heat.length).toBe(126);
  expect(new Set(heat.map((day) => day.date)).size).toBe(126);
  expect(heat[125].seconds).toBe(75.5);
  expect(heat[0].seconds).toBe(90);
  expect(heat.filter((day) => day.seconds > 0).length).toBe(2);
  expect(heat.find((day) => day.date === "2025-01-03")).toBe(undefined);
  expect(heat[125].today).toBe(true);
  expect(heat[124].today).toBe(false);

  const short = buildHeatDays(entries, NOW, 3);
  expect(short.map((day) => day.date)).toEqual([dayKeyAt(NOW, -2), dayKeyAt(NOW, -1), "2026-06-15"]);
  expect(short[0].seconds).toBe(0);
  expect(short[1].seconds).toBe(0);
  expect(short[2].seconds).toBe(75.5);
  expect(short[2].today).toBe(true);
  expect(buildHeatDays(entries, NOW, 0).length).toBe(1);
});

test("listenedParts formats minute/hour thresholds like the legacy stat figure", () => {
  expect(listenedParts(0)).toEqual({ value: "0", unit: "分钟" });
  expect(listenedParts(-50)).toEqual({ value: "0", unit: "分钟" });
  expect(listenedParts(NaN)).toEqual({ value: "0", unit: "分钟" });
  expect(listenedParts(45 * 60)).toEqual({ value: "45", unit: "分钟" });
  expect(listenedParts(3599)).toEqual({ value: "60", unit: "分钟" });
  expect(listenedParts(3600)).toEqual({ value: "1", unit: "小时" });
  expect(listenedParts(1.5 * 3600)).toEqual({ value: "1.5", unit: "小时" });
  expect(listenedParts(3 * 3600 + 5 * 60)).toEqual({ value: "3.1", unit: "小时" });
  expect(listenedParts(10 * 3600)).toEqual({ value: "10", unit: "小时" });
  expect(listenedParts(41 * 3600 + 24 * 60)).toEqual({ value: "41", unit: "小时" });
});

test("milestone totals and achievement badges only unlock from real thresholds", () => {
  const empty = buildMilestoneData(computeListeningStats({ entries: [], finished: [] }, NOW));
  expect(empty).toEqual({
    totalSeconds: 0,
    listenedEpisodes: 0,
    finishedEpisodes: 0,
    streakDays: 0,
    hasData: false,
  });
  const emptyAch = buildAchievements(empty);
  expect(emptyAch.total).toBe(3);
  expect(emptyAch.unlocked).toBe(0);
  expect(emptyAch.badges.map((badge) => badge.label)).toEqual(["连续 7 天", "听完 10 集", "累计 10 小时"]);
  expect(emptyAch.badges.every((badge) => !badge.unlocked)).toBe(true);

  // Three consecutive days ending today; two distinct shows; one finished episode; 360s total.
  const log = {
    entries: [
      entryOn(0, { episodeId: "episode:s1:e1", show: "测试播客", title: "第一集", seconds: 180 }),
      entryOn(-1, { episodeId: "episode:s1:e2", show: "测试播客", title: "第二集", seconds: 60 }),
      entryOn(-2, { episodeId: "episode:s2:e3", show: "另一个节目", title: "第三集", seconds: 120 }),
    ],
    finished: [entryOn(0, { episodeId: "episode:s1:e1", show: "测试播客", title: "第一集", seconds: 180 })],
  };
  const stats = computeListeningStats(log, NOW);
  const data = buildMilestoneData(stats);
  expect(data).toEqual({
    totalSeconds: 360,
    listenedEpisodes: 3,
    finishedEpisodes: 1,
    streakDays: 3,
    hasData: true,
  });
  expect(buildAchievements(data).unlocked).toBe(0);

  expect(buildAchievements({ totalSeconds: 360, finishedEpisodes: 1, streakDays: 6 }).unlocked).toBe(0);
  expect(buildAchievements({ totalSeconds: 360, finishedEpisodes: 1, streakDays: 7 }).badges[0].unlocked).toBe(true);
  expect(buildAchievements({ totalSeconds: 360, finishedEpisodes: 9, streakDays: 1 }).badges[1].unlocked).toBe(false);
  expect(buildAchievements({ totalSeconds: 360, finishedEpisodes: 10, streakDays: 1 }).badges[1].unlocked).toBe(true);
  expect(
    buildAchievements({ totalSeconds: ACHIEVEMENT_TARGETS.totalSeconds - 1, finishedEpisodes: 0, streakDays: 0 }).badges[2]
      .unlocked,
  ).toBe(false);
  const all = buildAchievements({ totalSeconds: 10 * 3600, finishedEpisodes: 10, streakDays: 7 });
  expect(all.unlocked).toBe(3);
  expect(all.badges.every((badge) => badge.unlocked)).toBe(true);
});

test("show preferences aggregate real listening time and return an honest empty list", () => {
  expect(buildShowPreferences([])).toEqual([]);
  expect(buildShowPreferences([entry({ seconds: 0 }), entry({ seconds: -30 })])).toEqual([]);
  expect(buildShowPreferences([entry({ seconds: 60 })], 0)).toEqual([]);

  const entries: ListeningEntry[] = [
    entryOn(0, { episodeId: "e1", show: "测试播客", seconds: 180 }),
    entryOn(-1, { episodeId: "e1", show: "测试播客", seconds: 60 }),
    entryOn(-2, { episodeId: "e3", show: "另一个节目", seconds: 120 }),
    entryOn(-3, { episodeId: "e4", show: "第三个", seconds: 90 }),
    entryOn(-4, { episodeId: "e5", show: "第四个", seconds: 30 }),
    entryOn(-5, { episodeId: "e6", show: "   ", seconds: 15 }),
    entryOn(-6, { episodeId: "e7", show: "无时长", seconds: 0 }),
    entryOn(-7, { episodeId: "e8", show: "负数", seconds: -5 }),
  ];
  const top = buildShowPreferences(entries, 3);
  expect(top.map((row) => [row.show, row.seconds, row.episodes])).toEqual([
    ["测试播客", 240, 1],
    ["另一个节目", 120, 1],
    ["第三个", 90, 1],
  ]);
  expect(top[0].share).toBe(1);
  expect(top[1].share).toBe(0.5);
  expect(top[2].share).toBe(0.375);

  const all = buildShowPreferences(entries, 6);
  expect(all.map((row) => row.show)).toEqual(["测试播客", "另一个节目", "第三个", "第四个", "未知节目"]);
  expect(all[4].seconds).toBe(15);
  expect(all.every((row) => row.seconds > 0 && row.share > 0 && row.share <= 1)).toBe(true);
});

test("year months flag the current month and stay empty without data", () => {
  const emptyMonths = buildYearMonths(computeListeningStats({ entries: [], finished: [] }, NOW), NOW);
  expect(emptyMonths.length).toBe(12);
  expect(emptyMonths.map((month) => month.month)).toEqual([1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12]);
  expect(emptyMonths.filter((month) => month.current).map((month) => month.month)).toEqual([6]);
  expect(emptyMonths.every((month) => month.seconds === 0 && month.episodes === 0)).toBe(true);
  expect(yearMonthsHaveData(emptyMonths)).toBe(false);

  const log = {
    entries: [
      entry({ episodeId: "m1", seconds: 100, month: "2026-05", date: "2026-05-03" }),
      entry({ episodeId: "m1", seconds: 60, month: "2026-06", date: "2026-06-01" }),
      entry({ episodeId: "m2", seconds: 30, month: "2026-06", date: "2026-06-15" }),
      entry({ episodeId: "old", seconds: 999, month: "2025-12", date: "2025-12-20" }),
    ],
    finished: [],
  };
  const months = buildYearMonths(computeListeningStats(log, NOW), NOW);
  expect(months[4]).toEqual({ month: 5, seconds: 100, episodes: 1, current: false });
  expect(months[5]).toEqual({ month: 6, seconds: 90, episodes: 2, current: true });
  expect(months[0]).toEqual({ month: 1, seconds: 0, episodes: 0, current: false });
  expect(months.reduce((sum, month) => sum + month.seconds, 0)).toBe(190);
  expect(months.reduce((sum, month) => sum + month.episodes, 0)).toBe(3);
  expect(yearMonthsHaveData(months)).toBe(true);
});

test("random pick index walks the pool and skips the playing candidate", () => {
  expect(pickRandomIndex(0, 0)).toBe(-1);
  expect(pickRandomIndex(-3, 0)).toBe(-1);
  expect(pickRandomIndex(NaN, 0)).toBe(-1);
  // A single-candidate pool falls back to that candidate even when it is playing.
  expect(pickRandomIndex(1, 5, 0)).toBe(0);
  expect(pickRandomIndex(3, 0)).toBe(0);
  expect(pickRandomIndex(3, 1)).toBe(1);
  expect(pickRandomIndex(3, 4)).toBe(1);
  expect(pickRandomIndex(3, -1)).toBe(2);
  expect(pickRandomIndex(3, NaN)).toBe(0);

  // Excluded index is skipped and consecutive presses visit every other candidate in order.
  expect([0, 1, 2].map((seed) => pickRandomIndex(3, seed, 0))).toEqual([1, 2, 1]);
  expect([0, 1].map((seed) => pickRandomIndex(3, seed, 1))).toEqual([0, 2]);
  expect([0, 1, 2, 3].map((seed) => pickRandomIndex(4, seed, 2))).toEqual([0, 1, 3, 0]);
  for (let seed = 0; seed < 8; seed++) {
    expect(pickRandomIndex(4, seed, 2)).not.toBe(2);
    expect(pickRandomIndex(4, seed + 1, 2)).not.toBe(pickRandomIndex(4, seed, 2));
  }
  // Out-of-range exclusion behaves like no exclusion.
  expect(pickRandomIndex(3, 1, 9)).toBe(1);
  expect(pickRandomIndex(3, 1, -1)).toBe(1);
});
