import { expect, test } from "nsh/test";
import type { PodcastSubscription, RssItem } from "../../content/podcast";
import type { RadioStation } from "../../data/radio";
import { navigateTab, screen } from "../../store";
import { selectedEpisode, selectedShowId } from "../library/state";
import { localDate, type ListeningLog } from "../../study/listening";
import type { ListeningEntry } from "../../study/yearreview";
import {
  DAY_MS,
  addRecentSearch,
  allPodcastEpisodes,
  buildMonthGrid,
  calendarDateTitle,
  dayKey,
  dayStart,
  episodeId,
  episodeKey,
  episodePlayable,
  formatDate,
  formatDuration,
  formatMinutes,
  latestPodcastEpisodes,
  localRadioHits,
  musicAvailability,
  openPodcastEpisode,
  openPodcastShow,
  podcastTone,
  predictNextRelease,
  recentSearches,
  relativeDayLabel,
  releasePredictions,
  releasesByDay,
  removeRecentSearch,
  resolveEpisodeRef,
  resumeEpisodes,
  searchCatalogStations,
  searchPodcastEpisodes,
  searchPodcastShows,
  stationCategoriesText,
  stationMeta,
  stationTone,
  suggestedSearchTerms,
  summarizeListening,
  topStations,
} from "../home/adapters";

function item(overrides: Partial<RssItem> & { guid: string; title: string }): RssItem {
  return {
    pubDateMillis: null,
    durationSec: 0,
    audioUrl: "https://cdn.example.com/a.mp3",
    videoUrl: null,
    videoMime: null,
    description: "",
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

function sub(id: string, title: string, items: RssItem[], extra: Partial<PodcastSubscription> = {}): PodcastSubscription {
  return {
    id,
    title,
    feedUrl: `https://example.com/${id}.xml`,
    htmlUrl: "",
    imageUrl: "",
    description: "",
    link: "",
    lastFetchedAt: 0,
    items,
    ...extra,
  };
}

function station(overrides: Partial<RadioStation> & { id: string; name: string }): RadioStation {
  return {
    url: "https://stream.example.com/live",
    tags: "",
    country: "",
    city: "",
    favicon: "",
    codec: "MP3",
    bitrate: 128,
    countryCode: "",
    categories: [],
    subcategories: [],
    homepage: "",
    ...overrides,
  };
}

function day(year: number, monthIndex: number, dayOfMonth: number, hour = 12, minute = 0): number {
  return new Date(year, monthIndex, dayOfMonth, hour, minute, 0, 0).getTime();
}

function entry(partial: Partial<ListeningEntry> & { episodeId: string; show: string; seconds: number; month: string; date: string }): ListeningEntry {
  return { title: partial.title ?? "未命名单集", ...partial };
}

test("duration, date and minute formatting handles empty and boundary values", () => {
  expect(formatDuration(0)).toBe("");
  expect(formatDuration(-5)).toBe("");
  expect(formatDuration(Number.NaN)).toBe("");
  expect(formatDuration(59.4)).toBe("0:59");
  expect(formatDuration(59.6)).toBe("1:00");
  expect(formatDuration(3599)).toBe("59:59");
  expect(formatDuration(3600)).toBe("1:00:00");
  expect(formatDuration(3661)).toBe("1:01:01");

  expect(formatDate(null)).toBe("");
  expect(formatDate(0)).toBe("");
  expect(formatDate(Number.NaN)).toBe("");
  expect(formatDate(day(2026, 0, 5))).toBe("2026-01-05");

  expect(formatMinutes(Number.NaN)).toBe("0 分钟");
  expect(formatMinutes(-1)).toBe("0 分钟");
  expect(formatMinutes(0)).toBe("0 分钟");
  expect(formatMinutes(45)).toBe("45 秒");
  expect(formatMinutes(60)).toBe("1 分钟");
  expect(formatMinutes(90)).toBe("2 分钟");
  expect(formatMinutes(3600)).toBe("1 小时");
  expect(formatMinutes(3660)).toBe("1 小时 1 分钟");
  expect(formatMinutes(5400)).toBe("1 小时 30 分钟");
});

test("station metadata prefers country names and omits unknown bitrate", () => {
  const full = station({ id: "s1", name: "KBS", country: "China", countryCode: "CN", codec: "AAC", bitrate: 127, tags: "新闻 · 国际" });
  expect(stationMeta(full)).toBe("China · AAC · 127 kbps");
  expect(stationCategoriesText(full)).toBe("China · 新闻 · 国际");

  const sparse = station({ id: "s2", name: "Sparse", country: "", countryCode: "TW", codec: "MP3", bitrate: 0, tags: "" });
  expect(stationMeta(sparse)).toBe("TW · MP3");
  expect(stationCategoriesText(sparse)).toBe("TW");
});

test("tones are deterministic per id and differ between podcast and station palettes", () => {
  expect(podcastTone("abc")).toBe(podcastTone("abc"));
  expect(stationTone("abc")).toBe(stationTone("abc"));
  expect(podcastTone("abc")).not.toBe(podcastTone("abd"));
  expect(podcastTone("abc")).toMatch(/^hsl\(\d+, 38%, 38%\)$/);
  expect(stationTone("abc")).toMatch(/^hsl\(\d+, 36%, 38%\)$/);
});

test("episode identity, playability and resolution round-trip", () => {
  const playable = item({ guid: "g1", title: "One" });
  const videoOnly = item({ guid: "g2", title: "Two", audioUrl: null, videoUrl: "https://cdn.example.com/v.mp4" });
  const silent = item({ guid: "g3", title: "Three", audioUrl: null, videoUrl: null });
  expect(episodePlayable(playable)).toBe(true);
  expect(episodePlayable(videoOnly)).toBe(true);
  expect(episodePlayable(silent)).toBe(false);

  const s1 = sub("sub-1", "Show", [playable, videoOnly, silent]);
  const s2 = sub("sub-2", "Other", [item({ guid: "a:b", title: "Colon" })]);
  expect(episodeKey(s1, playable)).toBe("episode:sub-1:g1");
  expect(episodeId(s1, playable)).toBe("episode:sub-1:g1");

  const ref = resolveEpisodeRef([s1, s2], "episode:sub-1:g2");
  expect(ref?.sub.id).toBe("sub-1");
  expect(ref?.item.guid).toBe("g2");
  expect(resolveEpisodeRef([s1, s2], "episode:sub-2:a:b")?.item.guid).toBe("a:b");
  expect(resolveEpisodeRef([s1, s2], "episode:sub-1:missing")).toBeNull();
  expect(resolveEpisodeRef([s1, s2], "episode:unknown:g1")).toBeNull();
  expect(resolveEpisodeRef([s1], "g1")).toBeNull();
});

test("episode lists sort newest first and honour the limit", () => {
  const sA = sub("a", "A", [
    item({ guid: "old", title: "Old", pubDateMillis: day(2026, 0, 1) }),
    item({ guid: "undated", title: "Undated", pubDateMillis: null }),
    item({ guid: "new", title: "New", pubDateMillis: day(2026, 0, 5) }),
  ]);
  const sB = sub("b", "B", [item({ guid: "mid", title: "Mid", pubDateMillis: day(2026, 0, 3) })]);

  expect(allPodcastEpisodes([sA, sB]).map((r) => r.item.guid)).toEqual(["new", "mid", "old", "undated"]);
  expect(latestPodcastEpisodes([sA, sB], 2).map((r) => r.item.guid)).toEqual(["new", "mid"]);
  expect(latestPodcastEpisodes([sA, sB], 0)).toEqual([]);
});

test("resume episodes take unfinished playable entries newest first without duplicates", () => {
  const s = sub("a", "Show", [
    item({ guid: "e1", title: "E1" }),
    item({ guid: "e2", title: "E2" }),
    item({ guid: "noplay", title: "No Play", audioUrl: null, videoUrl: null }),
    item({ guid: "e3", title: "E3" }),
  ]);
  const log: ListeningLog = {
    entries: [
      entry({ episodeId: "episode:a:e1", show: "Show", seconds: 30, month: "2026-01", date: "2026-01-01" }),
      entry({ episodeId: "episode:a:noplay", show: "Show", seconds: 10, month: "2026-01", date: "2026-01-01" }),
      entry({ episodeId: "episode:a:e1", show: "Show", seconds: 20, month: "2026-01", date: "2026-01-02" }),
      entry({ episodeId: "episode:a:ghost", show: "Show", seconds: 15, month: "2026-01", date: "2026-01-02" }),
      entry({ episodeId: "episode:a:e2", show: "Show", seconds: 40, month: "2026-01", date: "2026-01-03" }),
      entry({ episodeId: "episode:a:e3", show: "Show", seconds: 50, month: "2026-01", date: "2026-01-04" }),
    ],
    finished: [entry({ episodeId: "episode:a:e3", show: "Show", seconds: 60, month: "2026-01", date: "2026-01-04" })],
  };
  const resumed = resumeEpisodes([s], log, 5);
  expect(resumed.map((r) => r.item.guid)).toEqual(["e2", "e1"]);
  expect(resumeEpisodes([s], log, 1).map((r) => r.item.guid)).toEqual(["e2"]);
});

test("podcast search matches show titles, descriptions and episode fields", () => {
  const s1 = sub("a", "夜航书桌", [item({ guid: "1", title: "爵士乐入门", description: "聊 Bill Evans" })]);
  const s2 = sub("b", "Tech Weekly", [item({ guid: "2", title: "Rust 内存", description: "" })], { description: "工程实践" });

  expect(searchPodcastShows([s1, s2], "   ")).toEqual([]);
  expect(searchPodcastShows([s1, s2], "夜航").map((s) => s.id)).toEqual(["a"]);
  expect(searchPodcastShows([s1, s2], "工程").map((s) => s.id)).toEqual(["b"]);
  expect(searchPodcastShows([s1, s2], "weekly").map((s) => s.id)).toEqual(["b"]);

  expect(searchPodcastEpisodes([s1, s2], "")).toEqual([]);
  expect(searchPodcastEpisodes([s1, s2], "bill").map((r) => r.item.guid)).toEqual(["1"]);
  // Episode search also looks at the parent show title.
  expect(searchPodcastEpisodes([s1, s2], "tech").map((r) => r.item.guid)).toEqual(["2"]);
});

test("catalog search filters by station query and local hits dedupe library ids", () => {
  const catalog = [
    station({ id: "kbs", name: "KBS韩国国际广播电台", tags: "新闻 · 国际新闻", country: "China", countryCode: "CN" }),
    station({ id: "jazz", name: "深夜爵士", tags: "爵士 · 深夜", language: "zh" }),
    station({ id: "rock", name: "Rock FM", tags: "摇滚", country: "US", countryCode: "US" }),
  ];
  expect(searchCatalogStations("", catalog)).toEqual([]);
  expect(searchCatalogStations(" kbs ", catalog).map((s) => s.id)).toEqual(["kbs"]);
  expect(searchCatalogStations("爵士", catalog).map((s) => s.id)).toEqual(["jazz"]);
  expect(searchCatalogStations("zh", catalog).map((s) => s.id)).toEqual(["jazz"]);

  const lookup = (id: string) => catalog.find((s) => s.id === id);
  expect(localRadioHits("  ", ["kbs"], ["jazz"], [], lookup)).toEqual([]);
  expect(localRadioHits("fm", ["kbs"], ["rock"], ["rock"], lookup).map((s) => s.id)).toEqual(["rock"]);
  expect(localRadioHits("kbs", [], ["kbs"], ["kbs"], lookup).map((s) => s.id)).toEqual(["kbs"]);
  expect(localRadioHits("missing", ["ghost"], ["kbs"], [], lookup)).toEqual([]);
});

test("topStations ranks HQ https stations ahead and breaks ties with bitrate", () => {
  const hq = station({ id: "hq", name: "HQ", hq: true, bitrate: 128, favicon: "f", homepage: "h", language: "zh", country: "CN", countryCode: "CN" });
  const plain = station({ id: "plain", name: "Plain", bitrate: 320 });
  const low = station({ id: "low", name: "Low", bitrate: 64 });
  const httpOnly = station({ id: "http", name: "HTTP", url: "http://stream.example.com/live", bitrate: 128 });
  const ranked = topStations([httpOnly, plain, low, hq], 3);
  expect(ranked.map((s) => s.id)).toEqual(["hq", "plain", "low"]);
  expect(ranked.some((s) => s.id === "http")).toBe(false);
  // The plain http stream loses its https bonus and ranks below the https station.
  expect(topStations([httpOnly, plain], 2).map((s) => s.id)).toEqual(["plain", "http"]);
  // Input array is not mutated.
  expect([httpOnly, plain, low, hq].map((s) => s.id)).toEqual(["http", "plain", "low", "hq"]);
});

test("predictNextRelease needs two dated episodes and prefers a steady weekday", () => {
  const dateless = sub("a", "A", [item({ guid: "1", title: "One", pubDateMillis: day(2026, 0, 5) })]);
  expect(predictNextRelease(dateless, day(2026, 0, 6))).toBeNull();

  // 2026-01-05, 01-12, 01-19 are Mondays → weekly weekday schedule.
  const weekly = sub("w", "Weekly", [
    item({ guid: "1", title: "One", pubDateMillis: day(2026, 0, 19) }),
    item({ guid: "2", title: "Two", pubDateMillis: day(2026, 0, 5) }),
    item({ guid: "3", title: "Three", pubDateMillis: day(2026, 0, 12) }),
  ]);
  const pred = predictNextRelease(weekly, day(2026, 0, 28));
  expect(pred?.basis).toBe("weekday");
  expect(pred?.stepDays).toBe(7);
  expect(pred?.lastMs).toBe(day(2026, 0, 19));
  expect(pred?.dueMs).toBe(dayStart(day(2026, 0, 26)));
  expect(pred?.overdueDays).toBe(2);
  expect(predictNextRelease(weekly, day(2026, 0, 22))?.overdueDays).toBe(0);

  // Every other Monday: the last gap of 14 days is kept rather than snapped to 7.
  const biweekly = sub("b", "Biweekly", [
    item({ guid: "1", title: "One", pubDateMillis: day(2026, 0, 5) }),
    item({ guid: "2", title: "Two", pubDateMillis: day(2026, 0, 19) }),
    item({ guid: "3", title: "Three", pubDateMillis: day(2026, 1, 2) }),
  ]);
  const bi = predictNextRelease(biweekly, day(2026, 1, 3));
  expect(bi?.basis).toBe("weekday");
  expect(bi?.stepDays).toBe(14);
  expect(bi?.dueMs).toBe(dayStart(day(2026, 1, 16)));
});

test("predictNextRelease falls back to the rounded average gap for irregular feeds", () => {
  // Gaps: 2 days and 4 days → average 3 days.
  const irregular = sub("i", "Irregular", [
    item({ guid: "1", title: "One", pubDateMillis: day(2026, 0, 1) }),
    item({ guid: "2", title: "Two", pubDateMillis: day(2026, 0, 3) }),
    item({ guid: "3", title: "Three", pubDateMillis: day(2026, 0, 7) }),
  ]);
  const pred = predictNextRelease(irregular, day(2026, 0, 12));
  expect(pred?.basis).toBe("interval");
  expect(pred?.stepDays).toBe(3);
  expect(pred?.dueMs).toBe(dayStart(day(2026, 0, 10)));
  expect(pred?.overdueDays).toBe(2);
  expect(predictNextRelease(irregular, day(2026, 0, 9))?.overdueDays).toBe(0);

  // Gaps longer than 120 days are ignored; with no usable gap there is no prediction.
  const stale = sub("s", "Stale", [
    item({ guid: "1", title: "One", pubDateMillis: day(2025, 0, 1) }),
    item({ guid: "2", title: "Two", pubDateMillis: day(2025, 7, 1) }),
  ]);
  expect(predictNextRelease(stale, day(2026, 0, 1))).toBeNull();

  // Same-day duplicates alone yield no usable gap.
  const sameDay = sub("d", "Dup", [
    item({ guid: "1", title: "One", pubDateMillis: day(2026, 0, 1, 9) }),
    item({ guid: "2", title: "Two", pubDateMillis: day(2026, 0, 1, 18) }),
  ]);
  expect(predictNextRelease(sameDay, day(2026, 0, 2))).toBeNull();
});

test("releasePredictions sorts due feeds and skips feeds without evidence", () => {
  const weekly = sub("w", "Weekly", [
    item({ guid: "1", title: "One", pubDateMillis: day(2026, 0, 5) }),
    item({ guid: "2", title: "Two", pubDateMillis: day(2026, 0, 12) }),
    item({ guid: "3", title: "Three", pubDateMillis: day(2026, 0, 19) }),
  ]);
  const irregular = sub("i", "Irregular", [
    item({ guid: "1", title: "One", pubDateMillis: day(2026, 0, 1) }),
    item({ guid: "2", title: "Two", pubDateMillis: day(2026, 0, 3) }),
    item({ guid: "3", title: "Three", pubDateMillis: day(2026, 0, 7) }),
  ]);
  const unknown = sub("u", "Unknown", [item({ guid: "1", title: "One", pubDateMillis: day(2026, 0, 1) })]);
  const preds = releasePredictions([weekly, unknown, irregular], day(2026, 0, 20));
  expect(preds.map((p) => p.sub.id)).toEqual(["i", "w"]);
  expect(preds[0].dueMs <= preds[1].dueMs).toBe(true);
});

test("month grid is Monday-first with padded leading and trailing cells", () => {
  // February 2026 starts on Sunday → six leading cells from January.
  const feb = buildMonthGrid(2026, 1);
  expect(feb.year).toBe(2026);
  expect(feb.monthIndex).toBe(1);
  expect(feb.weekDays).toEqual(["一", "二", "三", "四", "五", "六", "日"]);
  expect(feb.weeks.length).toBe(5);
  expect(feb.weeks.every((w) => w.length === 7)).toBe(true);
  expect(dayKey(feb.weeks[0][0].dayMs)).toBe("2026-01-26");
  expect(feb.weeks[0][0].inMonth).toBe(false);
  expect(dayKey(feb.weeks[0][6].dayMs)).toBe("2026-02-01");
  expect(feb.weeks[0][6]).toEqual({ dayMs: dayStart(day(2026, 1, 1)), inMonth: true, day: 1 });
  const febDays = feb.weeks.flat().filter((c) => c.inMonth);
  expect(febDays.length).toBe(28);
  expect(febDays[febDays.length - 1].day).toBe(28);
  expect(feb.weeks[4][0].inMonth).toBe(true);
  expect(feb.weeks[4][0].day).toBe(23);
  expect(feb.weeks[4][6].inMonth).toBe(false);
  expect(feb.weeks[4][6].day).toBe(1);

  // June 2026 starts on Monday → no leading padding, 30 days fill 5 weeks.
  const jun = buildMonthGrid(2026, 5);
  expect(jun.weeks.length).toBe(5);
  expect(jun.weeks[0][0]).toEqual({ dayMs: dayStart(day(2026, 5, 1)), inMonth: true, day: 1 });
  expect(jun.weeks.flat().filter((c) => c.inMonth).length).toBe(30);
});

test("releases group by local day and skip undated episodes", () => {
  const s1 = sub("a", "A", [
    item({ guid: "1", title: "Morning", pubDateMillis: day(2026, 0, 5, 8) }),
    item({ guid: "2", title: "Night", pubDateMillis: day(2026, 0, 5, 23) }),
    item({ guid: "3", title: "Undated", pubDateMillis: null }),
  ]);
  const s2 = sub("b", "B", [item({ guid: "4", title: "Other", pubDateMillis: day(2026, 0, 5, 12) })]);
  const map = releasesByDay([s1, s2]);
  expect([...map.keys()]).toEqual(["2026-01-05"]);
  expect(map.get("2026-01-05")?.map((r) => r.item.guid).sort()).toEqual(["1", "2", "4"]);
});

test("relative day labels and calendar titles compare local calendar days", () => {
  const today = day(2026, 0, 5, 20);
  expect(relativeDayLabel(day(2026, 0, 5, 1), today)).toBe("今天");
  expect(relativeDayLabel(day(2026, 0, 6, 1), today)).toBe("明天");
  expect(relativeDayLabel(day(2026, 0, 7, 1), today)).toBe("后天");
  expect(relativeDayLabel(day(2026, 0, 9), today)).toBe("1月9日");
  expect(relativeDayLabel(day(2026, 0, 4), today)).toBe("1月4日");

  // 2026-01-05 is a Monday, 2026-01-04 a Sunday.
  expect(calendarDateTitle(day(2026, 0, 5, 1), today)).toBe("今天 · 1月5日 周一");
  expect(calendarDateTitle(day(2026, 0, 4), today)).toBe("1月4日 周日");
});

test("listening summary aggregates only positive entries and counts streaks", () => {
  const now = day(2026, 2, 10, 18);
  const todayKey = localDate(now);
  const yesterday = localDate(day(2026, 2, 9));
  const twoDaysAgo = localDate(day(2026, 2, 8));
  const prevMonth = localDate(day(2026, 1, 20));
  const entries: ListeningEntry[] = [
    entry({ episodeId: "e1", show: "夜航", title: "One", seconds: 30, month: todayKey.month, date: todayKey.date }),
    entry({ episodeId: "e2", show: "书桌", title: "Two", seconds: 60, month: yesterday.month, date: yesterday.date }),
    entry({ episodeId: "e3", show: "夜航", title: "Three", seconds: 45.5, month: twoDaysAgo.month, date: twoDaysAgo.date }),
    entry({ episodeId: "e1", show: "夜航", title: "One", seconds: 20, month: prevMonth.month, date: prevMonth.date }),
    entry({ episodeId: "zero", show: "零", title: "Zero", seconds: 0, month: todayKey.month, date: todayKey.date }),
    entry({ episodeId: "bad", show: "坏", title: "Bad", seconds: Number.NaN, month: todayKey.month, date: todayKey.date }),
    entry({ episodeId: "neg", show: "负", title: "Neg", seconds: -10, month: todayKey.month, date: todayKey.date }),
  ];
  const finished: ListeningEntry[] = [
    entry({ episodeId: "e1", show: "夜航", title: "One", seconds: 60, month: todayKey.month, date: todayKey.date }),
    entry({ episodeId: "old", show: "夜航", title: "Old", seconds: 60, month: prevMonth.month, date: prevMonth.date }),
  ];
  const summary = summarizeListening(entries, finished, now);
  expect(summary.todaySec).toBe(30);
  expect(summary.monthSec).toBe(135.5);
  expect(summary.totalSec).toBe(155.5);
  expect(summary.finishedCount).toBe(1);
  // Zero/negative entries are excluded entirely, so they do not add shows or days.
  expect(summary.distinctShows).toBe(2);
  expect(summary.topShow).toEqual({ name: "夜航", seconds: 95.5 });
  expect(summary.streakDays).toBe(3);
});

test("listening streak can end yesterday when today has no play yet", () => {
  const now = day(2026, 2, 10, 9);
  const y = localDate(day(2026, 2, 9));
  const y2 = localDate(day(2026, 2, 8));
  const gap = localDate(day(2026, 2, 6));
  const entries = [
    entry({ episodeId: "a", show: "A", seconds: 10, month: y.month, date: y.date }),
    entry({ episodeId: "b", show: "B", seconds: 10, month: y2.month, date: y2.date }),
    entry({ episodeId: "c", show: "C", seconds: 10, month: gap.month, date: gap.date }),
  ];
  const summary = summarizeListening(entries, [], now);
  expect(summary.todaySec).toBe(0);
  expect(summary.streakDays).toBe(2);
  expect(summarizeListening([], [], now).streakDays).toBe(0);
  expect(summarizeListening([], [], now).topShow).toBeNull();
});

test("music availability degrades to no-plugin when nothing provides media.home", () => {
  const availability = musicAvailability();
  expect(availability.available).toBe(false);
  expect(availability.reason).toBe("no-plugin");
  expect(availability.pluginNames).toEqual([]);
});

test("search history trims, dedupes, caps and drives suggestions", () => {
  recentSearches.set([]);
  addRecentSearch("   ");
  expect(recentSearches()).toEqual([]);
  addRecentSearch("  新闻 ");
  addRecentSearch("爵士");
  addRecentSearch("新闻");
  expect(recentSearches()).toEqual(["新闻", "爵士"]);
  for (const term of ["a", "b", "c", "d", "e", "f", "g"]) addRecentSearch(term);
  expect(recentSearches().length).toBe(8);
  expect(recentSearches()[0]).toBe("g");
  removeRecentSearch("g");
  expect(recentSearches().includes("g")).toBe(false);

  recentSearches.set(["新闻", "音乐"]);
  const suggestions = suggestedSearchTerms(4);
  expect(suggestions).toEqual(["谈话", "体育", "文化", "生活"]);
  expect(suggestedSearchTerms(20).includes("新闻")).toBe(false);
  expect(suggestedSearchTerms(20).includes("科技")).toBe(true);
  recentSearches.set([]);
});

test("show and episode route helpers set selection and screen", () => {
  try {
    openPodcastShow("sub-9");
    expect(selectedShowId()).toBe("sub-9");
    expect(screen()).toBe("android-show");
    openPodcastEpisode("sub-9", "guid-3");
    expect(selectedShowId()).toBe("sub-9");
    expect(selectedEpisode()).toEqual({ subId: "sub-9", guid: "guid-3" });
    expect(screen()).toBe("android-episode");
  } finally {
    selectedShowId.set(null);
    selectedEpisode.set(null);
    navigateTab("home");
  }
});

test("day helpers normalise timestamps to local midnight", () => {
  expect(dayStart(day(2026, 2, 10, 23, 59))).toBe(day(2026, 2, 10, 0));
  expect(dayKey(day(2026, 2, 10, 0))).toBe("2026-03-10");
  expect((day(2026, 2, 10, 0) - day(2026, 2, 9, 0)) / DAY_MS).toBe(1);
});
