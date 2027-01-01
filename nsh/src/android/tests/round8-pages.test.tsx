// Round 8 workflow 4 (android-pages): notes hub, history confirm, home/library filters,
// all-shows pagination, smart-rule context and study notebook/jump parity fixes.
import { expect, open, test } from "nsh/test";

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

function episode(overrides: Record<string, unknown> = {}) {
  return {
    guid: "ep-1",
    title: "第一集",
    pubDateMillis: Date.now() - 3600_000,
    durationSec: 120,
    audioUrl: "https://example.com/ep1.mp3",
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

function sub(id: string, title: string, items: any[] = [episode()]) {
  return {
    id,
    title,
    feedUrl: "https://example.com/feed.xml",
    htmlUrl: "",
    imageUrl: "",
    description: "",
    link: "",
    lastFetchedAt: 1000,
    items,
  };
}

test("round8 notes hub merges transcript bookmarks and local notes with edit/delete and library count", async () => {
  const now = Date.now();
  const epKey = "local:Show|Ep|";
  const library = {
    bookmarks: [
      {
        id: "bm-1",
        episodeId: "episode:sub-n:ep-1",
        episodeTitle: "Ep",
        show: "Show",
        subId: "sub-n",
        guid: "ep-1",
        startSec: 12,
        endSec: 18,
        text: "书签里的句子",
        zh: "",
        createdAt: now,
      },
    ],
    notes: [
      {
        id: "en-1",
        episodeId: "episode:sub-n:ep-1",
        subId: "sub-n",
        guid: "ep-1",
        episodeTitle: "Ep",
        show: "Show",
        body: "单集笔记内容",
        createdAt: now,
      },
    ],
  };
  const trBookmarks = [
    { id: "trbm-1", episodeId: epKey, startSec: 12, quote: "转写书签句", zh: "", source: "Show", createdAt: now },
  ];
  const trNotes = [
    {
      id: "trnote-1",
      episodeId: epKey,
      episodeTitle: "Ep",
      show: "Show",
      kind: "line",
      title: "句子笔记",
      body: "转写笔记内容",
      quote: "转写原句",
      source: "Show · 0:12",
      startSec: 12,
      at: now,
    },
  ];
  const app = await open(APP, {
    platform: "android",
    storage: {
      "myt.nsh.state.v2": minimalState({ podcastSubscriptions: [sub("sub-n", "Show")] }),
      "mt.nsh.android.library.v1": JSON.stringify(library),
      "mt.android.transcript.bookmarks": JSON.stringify(trBookmarks),
      "mt.android.transcript.notes": JSON.stringify(trNotes),
    },
  });
  await app.waitFor("id:android-dock-library");
  await app.press("id:android-dock-library");
  await app.waitFor("id:android-library-page");
  await app.waitFor("id:lib-shortcut-notes");
  await app.waitUntil(() => app.texts("id:lib-shortcut-notes").join(" ").includes("4"));

  await app.press("id:lib-shortcut-notes");
  await app.waitFor("id:android-notes-page");
  await app.waitFor("id:note-bookmark-bm-1");
  await app.waitFor("id:note-transcript-bookmark-trbm-1");
  expect(app.texts().join(" ")).toContain("转写书签句");
  expect(app.texts("id:notes-tab-bookmarks").join(" ")).toContain("书签 2");

  await app.press("id:notes-tab-notes");
  await app.waitFor("id:note-episode-en-1");
  await app.waitFor("id:note-local-trnote-1");
  expect(app.texts("id:notes-tab-notes").join(" ")).toContain("笔记 2");
  expect(app.value("id:note-local-input-trnote-1")).toBe("转写笔记内容");
  await app.type("id:note-local-input-trnote-1", "改写后的转写笔记");
  expect(app.value("id:note-local-input-trnote-1")).toContain("改写后的转写笔记");

  await app.press("id:note-local-remove-trnote-1");
  await app.waitUntil(() => app.viewStyle("id:note-local-trnote-1") === null);
  expect(app.texts("id:notes-tab-notes").join(" ")).toContain("笔记 1");

  // Leaving and returning resets the tab/search to the defaults on the Notes page.
  await app.press("id:notes-tab-bookmarks");
  await app.press("id:note-transcript-bookmark-remove-trbm-1");
  await app.waitUntil(() => app.texts("id:notes-tab-bookmarks").join(" ").includes("书签 1"));

  await app.press("id:header-back");
  await app.waitFor("id:android-library-page");
  await app.waitUntil(() => app.texts("id:lib-shortcut-notes").join(" ").includes("2"));
  await app.press("id:lib-shortcut-notes");
  await app.waitFor("id:android-notes-page");
  await app.waitFor("id:note-bookmark-bm-1");
  expect(app.viewStyle("id:note-transcript-bookmark-trbm-1")).toBeNull();
});

test("round8 episode cue bookmarks share the transcript store and saved progress offers replay from start", async () => {
  const now = Date.now();
  const pack = {
    version: 1,
    meta: { title: "第一集", show: "测试播客", date: "" },
    doc: {
      cues: [{ t: 10, end: 16, en: "Hello cue", zh: "", words: [], speaker: null }],
      audio_secs: 60,
      speakers: [],
      speaker_inferred: false,
    },
    savedAt: now,
  };
  const library = {
    records: {
      "sub-e1|ep-1": {
        key: "sub-e1|ep-1",
        subId: "sub-e1",
        guid: "ep-1",
        show: "测试播客",
        title: "第一集",
        artwork: "",
        positionSec: 20,
        durationSec: 120,
        finished: false,
        updatedAt: now,
      },
    },
  };
  const app = await open(APP, {
    platform: "android",
    storage: {
      "myt.nsh.state.v2": minimalState({ podcastSubscriptions: [sub("sub-e1", "测试播客")] }),
      "mt.nsh.android.library.v1": JSON.stringify(library),
      "mt.nsh.transcript": JSON.stringify(pack),
    },
  });
  await app.waitFor("id:android-dock-library");
  await app.press("id:android-dock-library");
  await app.waitFor("id:android-library-page");
  await app.waitFor("id:lib-continue-card");
  await app.press("id:lib-continue-card");
  await app.waitFor("id:android-episode-page");
  await app.waitFor("id:episode-cue-0");
  expect(app.viewStyle("id:episode-replay")).not.toBeNull();

  await app.press("id:episode-cue-bookmark-0");
  await app.waitFor("id:episode-cue-bookmark-0");
  await app.press("id:header-back");
  await app.waitFor("id:android-library-page");
  await app.press("id:lib-shortcut-notes");
  await app.waitFor("id:android-notes-page");
  const trId = encodeURIComponent("local:测试播客|第一集||10.00");
  await app.waitFor(`id:note-transcript-bookmark-${trId}`);
  expect(app.texts("id:notes-tab-bookmarks").join(" ")).toContain("书签 1");
  expect(app.texts().join(" ")).toContain("Hello cue");
  await app.press(`id:note-transcript-bookmark-remove-${trId}`);
  await app.waitUntil(() => app.texts("id:notes-tab-bookmarks").join(" ").includes("书签 0"));
});

test("round8 radio history clear asks for confirmation and resets armed state across visits", async () => {
  const stationId = "ed7af691-a497-47bc-8514-748a3faa5f91";
  const app = await open(APP, {
    platform: "android",
    storage: {
      "myt.nsh.state.v2": minimalState({ history: [stationId] }),
    },
  });
  await app.waitFor("id:android-dock-library");
  await app.press("id:android-dock-library");
  await app.waitFor("id:android-library-page");
  await app.press("id:lib-shortcut-history");
  await app.waitFor("id:android-history-page");
  await app.press("id:history-tab-radio");
  await app.waitFor("id:history-radio-clear");
  await app.waitFor(`id:history-radio-remove-${stationId}`);

  await app.press("id:history-radio-clear");
  await app.waitFor("id:history-radio-clear-confirm");
  expect(app.viewStyle(`id:history-radio-remove-${stationId}`)).not.toBeNull();
  await app.press("id:history-radio-clear-cancel");
  await app.waitUntil(() => app.viewStyle("id:history-radio-clear-confirm") === null);
  expect(app.viewStyle(`id:history-radio-remove-${stationId}`)).not.toBeNull();

  await app.press("id:history-radio-clear");
  await app.waitFor("id:history-radio-clear-confirm");
  await app.press("id:header-back");
  await app.waitFor("id:android-library-page");
  await app.press("id:lib-shortcut-history");
  await app.waitFor("id:android-history-page");
  await app.press("id:history-tab-radio");
  await app.waitFor("id:history-radio-clear");
  expect(app.viewStyle("id:history-radio-clear-confirm")).toBeNull();
  expect(app.viewStyle(`id:history-radio-remove-${stationId}`)).not.toBeNull();

  await app.press("id:history-radio-clear");
  await app.waitFor("id:history-radio-clear-confirm");
  await app.press("id:history-radio-clear-confirm");
  await app.waitFor("id:history-radio-empty");
});

test("round8 all shows paginates podcast-only lists and ignores stale category in podcast scope", async () => {
  const subs = Array.from({ length: 62 }, (_, i) =>
    sub(`sub-${String(i).padStart(2, "0")}`, `节目 ${i}`, []),
  );
  const app = await open(APP, {
    platform: "android",
    storage: {
      "myt.nsh.state.v2": minimalState({ podcastSubscriptions: subs }),
    },
  });
  await app.waitFor("id:android-dock-library");
  await app.press("id:android-dock-library");
  await app.waitFor("id:android-library-page");
  await app.press("id:lib-shortcut-shows");
  await app.waitFor("id:android-all-shows-scroll");
  await app.waitFor("id:android-all-shows-podcast-sub-00");
  await app.press("id:android-all-shows-category-news");
  await app.waitFor("id:android-all-shows-summary");
  await app.press("id:android-all-shows-scope-podcast");
  await app.waitUntil(() => app.viewStyle("id:android-all-shows-summary") === null);
  await app.waitFor("id:android-all-shows-more");
  expect(app.viewStyle("id:android-all-shows-podcast-sub-60")).toBeNull();
  await app.press("id:android-all-shows-more");
  await app.waitFor("id:android-all-shows-podcast-sub-60");
});

test("round8 smart rules use real favorites, download state and history progress", async () => {
  const now = Date.now();
  const subR = sub("sub-r", "规则节目", [
    episode({ guid: "ep-1", title: "第一集" }),
    episode({ guid: "ep-2", title: "第二集" }),
  ]);
  const library = {
    favorites: [
      { subId: "sub-r", guid: "ep-1", title: "第一集", show: "规则节目", artwork: "", durationSec: 120, savedAt: now },
    ],
    records: {
      "sub-r|ep-2": {
        key: "sub-r|ep-2",
        subId: "sub-r",
        guid: "ep-2",
        show: "规则节目",
        title: "第二集",
        artwork: "",
        positionSec: 120,
        durationSec: 120,
        finished: true,
        updatedAt: now,
      },
    },
    downloads: [
      {
        key: "sub-r|ep-1",
        subId: "sub-r",
        guid: "ep-1",
        title: "第一集",
        show: "规则节目",
        artwork: "",
        audioUrl: "https://example.com/ep1.mp3",
        durationSec: 120,
        status: "done",
        received: 100,
        total: 100,
        bytes: 100,
        path: "/tmp/ep1.mp3",
        error: "",
        includeTranscript: false,
        transcriptSaved: false,
        createdAt: now,
        updatedAt: now,
      },
    ],
  };
  const rules = [
    { rule: { id: 1, name: "收藏优先", status: "any", fav_only: true, sort: "newest", limit: 5 }, enabled: true },
    { rule: { id: 2, name: "已听完", status: "played", sort: "newest", limit: 5 }, enabled: true },
    { rule: { id: 3, name: "离线优先", status: "any", downloaded_only: true, sort: "newest", limit: 5 }, enabled: true },
  ];
  const app = await open(APP, {
    platform: "android",
    storage: {
      "myt.nsh.state.v2": minimalState({ podcastSubscriptions: [subR] }),
      "mt.nsh.android.library.v1": JSON.stringify(library),
      "mt.nsh.rules": JSON.stringify(rules),
    },
  });
  await app.waitFor("id:android-topbar-me");
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-stats");
  await app.press("id:android-me-settings");
  await app.waitFor("id:android-settings-ai");
  await app.press("id:android-settings-rules");
  await app.waitFor("id:android-rules-page");
  await app.waitFor("id:rule-row-2");
  await app.waitUntil(() => app.texts("id:rule-applied-0").join(" ").includes("命中 1 集"));
  expect(app.texts("id:rule-result-0-0").join(" ")).toContain("第一集");
  await app.waitUntil(() => app.texts("id:rule-applied-1").join(" ").includes("命中 1 集"));
  expect(app.texts("id:rule-result-1-0").join(" ")).toContain("第二集");
  await app.waitUntil(() => app.texts("id:rule-applied-2").join(" ").includes("命中 1 集"));
  expect(app.texts("id:rule-result-2-0").join(" ")).toContain("第一集");
});

test("round8 study notebook labels other-episode notes/excerpts and resets practice state", async () => {
  const now = Date.now();
  const otherEp = "local:其他节目|另一集|";
  const notes = [
    {
      id: "n-cur",
      episodeId: "demo:night-flight",
      episodeTitle: "夜航",
      show: "MyTranscript Studio",
      kind: "line",
      title: "句子笔记",
      body: "当前集笔记",
      quote: "current quote",
      source: "MyTranscript Studio · 0:05",
      startSec: 5,
      at: now,
    },
    {
      id: "n-other",
      episodeId: otherEp,
      episodeTitle: "另一集",
      show: "其他节目",
      kind: "intensive",
      title: "精听复述",
      body: "其他集笔记",
      quote: "",
      source: "其他节目",
      startSec: 0,
      at: now - 1000,
    },
  ];
  const excerpts = {
    items: [
      { id: "ex-cur", text: "Current excerpt", start: 5, end: 8, note: "", createdAt: now, episodeId: "demo:night-flight", episodeTitle: "夜航", show: "MyTranscript Studio", vocab: [] },
      { id: "ex-other", text: "Other excerpt", start: 5, end: 8, note: "", createdAt: now - 1000, episodeId: otherEp, episodeTitle: "另一集", show: "其他节目", vocab: [] },
    ],
  };
  const app = await open(APP, {
    platform: "android",
    storage: {
      "myt.nsh.state.v2": minimalState(),
      "mt.android.transcript.notes": JSON.stringify(notes),
      "mt.nsh.excerpts": JSON.stringify(excerpts),
    },
  });
  await app.waitFor("id:android-dock-library");
  await app.press("id:android-dock-library");
  await app.waitFor("id:android-library-page");
  await app.press("id:lib-shortcut-study");
  await app.waitFor("id:study-tab-notes");
  await app.press("id:study-tab-notes");
  await app.waitFor("id:study-note-n-cur");
  await app.waitFor("id:study-note-n-other");
  expect(app.viewStyle("id:study-note-jump-n-cur")).not.toBeNull();
  expect(app.viewStyle("id:study-note-jump-n-other")).toBeNull();
  expect(app.viewStyle("id:study-note-other-n-other")).not.toBeNull();

  await app.press("id:study-tab-excerpts");
  await app.waitFor("id:study-excerpt-ex-cur");
  await app.waitFor("id:study-excerpt-ex-other");
  expect(app.viewStyle("id:study-excerpt-jump-ex-cur")).not.toBeNull();
  expect(app.viewStyle("id:study-excerpt-jump-ex-other")).toBeNull();
  expect(app.viewStyle("id:study-excerpt-other-ex-other")).not.toBeNull();

  await app.press("id:study-tab-practice");
  await app.waitFor("id:study-practice-pos");
  await app.waitUntil(() => (app.texts("id:study-practice-pos")[0] ?? "").includes("第 1 /"));
  await app.press("id:study-practice-next");
  await app.waitUntil(() => (app.texts("id:study-practice-pos")[0] ?? "").includes("第 2 /"));
  await app.press("id:study-back");
  await app.waitFor("id:android-library-page");
  await app.press("id:lib-shortcut-study");
  await app.waitFor("id:study-tab-practice");
  await app.press("id:study-tab-practice");
  await app.waitFor("id:study-practice-pos");
  await app.waitUntil(() => (app.texts("id:study-practice-pos")[0] ?? "").includes("第 1 /"));
});
