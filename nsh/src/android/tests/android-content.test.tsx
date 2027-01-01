import { expect, open, test } from "nsh/test";

const APP = "../../../App.tsx";

function pad2(n: number): string {
  return String(n).padStart(2, "0");
}

function localDateKey(d: Date): { date: string; month: string } {
  const month = `${d.getFullYear()}-${pad2(d.getMonth() + 1)}`;
  return { month, date: `${month}-${pad2(d.getDate())}` };
}

test("seeded subscriptions, listening history and library records populate Android home, show/episode, favorites, notes and stats", async () => {
  const now = new Date();
  const { date: today, month } = localDateKey(now);
  const nowMs = now.getTime();
  const subId = "sub-test-1";
  const ep1Guid = "ep-1";
  const ep2Guid = "ep-2";
  const ep1Key = `episode:${subId}:${ep1Guid}`;
  const state = {
    schemaVersion: 2,
    appearance: "light",
    podcastSubscriptions: [
      {
        id: subId,
        title: "测试播客",
        feedUrl: "https://example.com/feed.xml",
        htmlUrl: "https://example.com/",
        imageUrl: "",
        description: "一档用来验证 Android 页面渲染的播客",
        link: "",
        lastFetchedAt: nowMs - 3600_000,
        items: [
          {
            guid: ep1Guid,
            title: "第一集：开场",
            pubDateMillis: nowMs - 3600_000,
            durationSec: 300,
            audioUrl: "https://example.com/ep1.mp3",
            description: "开场简介",
          },
          {
            guid: ep2Guid,
            title: "第二集：续篇",
            pubDateMillis: nowMs - 86_400_000,
            durationSec: 600,
            audioUrl: "https://example.com/ep2.mp3",
            description: "续篇简介",
          },
        ],
      },
    ],
  };
  const listening = {
    entries: [
      {
        episodeId: ep1Key,
        show: "测试播客",
        title: "第一集：开场",
        seconds: 120,
        month,
        date: today,
      },
    ],
    finished: [],
  };
  const library = {
    favorites: [
      {
        subId,
        guid: ep1Guid,
        title: "第一集：开场",
        show: "测试播客",
        artwork: "",
        durationSec: 300,
        savedAt: nowMs - 1000,
      },
    ],
    bookmarks: [
      {
        id: "bookmark-1",
        episodeId: ep1Key,
        episodeTitle: "第一集：开场",
        show: "测试播客",
        subId,
        guid: ep1Guid,
        startSec: 12,
        endSec: 18,
        text: "书签里的句子",
        zh: "",
        createdAt: nowMs - 1000,
      },
    ],
    notes: [
      {
        id: "note-1",
        episodeId: ep1Key,
        subId,
        guid: ep1Guid,
        episodeTitle: "第一集：开场",
        show: "测试播客",
        body: "记一笔重点",
        createdAt: nowMs - 1000,
      },
    ],
  };

  const app = await open(APP, {
    platform: "android",
    storage: {
      "myt.nsh.state.v2": JSON.stringify(state),
      "mt.nsh.listening": JSON.stringify(listening),
      "mt.nsh.android.library.v1": JSON.stringify(library),
    },
  });

  // Home reflects the seeded subscription, episode count and resumable listening entry.
  await app.waitFor("id:android-home-scroll");
  await app.waitFor("id:android-home-filter-episodes");
  expect(app.texts("id:android-home-filter-episodes")[0]).toContain("2");
  await app.waitFor(`id:android-home-show-${subId}`);
  await app.waitFor(`id:android-home-resume-${subId}-${encodeURIComponent(ep1Guid)}`);
  expect(app.texts("id:android-home-resume-history")).toContain("历史");
  expect(app.texts().join(" ")).toContain("继续收听");
  expect(app.viewStyle("id:android-home-episodes-empty")).toBeNull();

  // Library tab lists the subscription instead of the empty state.
  await app.press("id:android-dock-library");
  await app.waitFor("id:android-library-page");
  await app.waitFor(`id:android-library-show-${subId}`);
  expect(app.texts().join(" ")).toContain("测试播客");
  expect(app.texts().join(" ")).toContain("第一集：开场");
  expect(app.viewStyle("id:android-library-empty")).toBeNull();

  // Me → Favorites shows the seeded episode favorite.
  await app.press("id:android-dock-me");
  await app.waitFor("id:android-me-stats");
  expect(app.texts("id:android-me-total")[0]).toContain("累计");
  expect(app.texts("id:android-me-total")[0]).toContain("2 分钟");
  await app.press("id:android-me-favorites");
  await app.waitFor("id:android-favorites-page");
  await app.waitFor(`id:favorite-episode-${subId}-${encodeURIComponent(ep1Guid)}`);
  expect(app.texts().join(" ")).toContain("测试播客");
  await app.press("id:header-back");
  await app.waitFor("id:android-me-stats");

  // Me → Notes shows the seeded bookmark and episode note under their tabs.
  await app.press("id:android-me-notes");
  await app.waitFor("id:android-notes-page");
  await app.waitFor("id:note-bookmark-bookmark-1");
  expect(app.texts().join(" ")).toContain("书签里的句子");
  await app.press("id:notes-tab-notes");
  await app.waitFor("id:note-episode-note-1");
  expect(app.value("id:note-episode-input-note-1")).toBe("记一笔重点");
  expect(app.accessibility("label:打开笔记来源 第一集：开场")!.role).toBe("button");
  await app.press("id:header-back");
  await app.waitFor("id:android-me-stats");

  // Stats: populated month metrics, today's day detail and the real year-end recap.
  await app.press("id:android-me-stats");
  await app.waitFor("id:stats-total");
  expect(app.viewStyle("id:android-stats-empty")).toBeNull();
  expect(app.texts("id:stats-month-minutes")[0]).toBe("2 分钟");
  expect(app.texts("id:stats-month-episodes")[0]).toBe("1 集");
  expect(app.texts("id:stats-streak")[0]).toBe("1 天");
  expect(app.texts("id:stats-total")[0]).toBe("2 分钟");
  expect(app.texts("id:stats-listened")[0]).toBe("1 集");
  await app.waitFor(`id:stats-day-${today}`);
  await app.press(`id:stats-day-${today}`);
  await app.waitFor("id:stats-day-detail");
  expect(app.texts("id:stats-day-detail").join(" ")).toContain("第一集：开场");
  await app.press("id:stats-open-year-end");
  await app.waitFor("id:android-year-end-summary");
  expect(app.viewStyle("id:android-year-end-empty")).toBeNull();
  expect(app.texts("id:android-year-end-summary")[0].length).toBeGreaterThan(0);
  await app.press("id:header-back");
  await app.waitFor("id:android-me-stats");
});
