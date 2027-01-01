// Round 6 backup workflow: settings section + host save/pick export and import interactions.
import { expect, open, test } from "nsh/test";
import { newVocabItem } from "../../study/srs";
import { parseSnapshot } from "../settings/backup";

const APP = "../../../App.tsx";

const STATION = {
  a: "ed7af691-a497-47bc-8514-748a3faa5f91",
  b: "8cf69c8e-0d32-4f6c-ac83-2e7c3acf4349",
  c: "83b0ce00-c868-42af-8b92-7dba6c9a05fc",
  d: "cooltv:name_15ef1576",
  e: "cooltv:s_dd41d8ec_e2a78c50",
  f: "50f67ddb-38d1-4631-b928-83e8d8f4e3d6",
};

const SUB_ONE = {
  id: "sub-1",
  title: "节目一",
  feedUrl: "https://example.com/feed.xml",
  htmlUrl: "https://example.com",
  imageUrl: "",
  description: "节目简介",
  link: "https://example.com",
  lastFetchedAt: 1000,
  items: [
    {
      guid: "ep-1",
      title: "第一集",
      pubDateMillis: null,
      durationSec: 120,
      audioUrl: "https://example.com/a.mp3",
      videoUrl: null,
      videoMime: null,
      description: "一集简介",
      link: "https://example.com/ep1",
      transcriptUrl: null,
      chapters: [{ startSec: 0, title: "开场" }],
      chaptersUrl: null,
      imageUrl: "",
      persons: [{ name: "主播", role: "host", href: "", img: "" }],
      alternates: [],
    },
  ],
};

const SUB_LOCAL = {
  id: "sub-local",
  title: "本地节目",
  feedUrl: "https://local.example.com/feed.xml",
  htmlUrl: "",
  imageUrl: "",
  description: "",
  link: "",
  lastFetchedAt: 0,
  items: [],
};

const TRANSCRIPT_PREFS = { fontSp: 19, lead: 1.6, paraDp: 22, bilingual: true, trLang: "en", wordMode: true, autoScroll: false };

function makeVocab(word: string, meaning: string, status: string) {
  const v = newVocabItem(word, 1000);
  v.meaning = meaning;
  v.status = status;
  return v;
}

function storedState(sub: any, overrides: Record<string, unknown> = {}) {
  return JSON.stringify({
    schemaVersion: 2,
    appearance: "system",
    a11y: { highContrast: false, eink: false, reduceMotion: false, fontScale: 1 },
    activeThemeId: "default",
    playerStyleSlot: null,
    lyricStyleSlot: null,
    customThemes: [],
    followed: [],
    favorites: [],
    history: [],
    plugins: [],
    radioSort: "default",
    radioGroup: "none",
    radioCatalogVersion: "",
    podcastSubscriptions: [sub],
    playbackRate: 1,
    ...overrides,
  });
}

const LIB_ONE = {
  favorites: [{ subId: "sub-1", guid: "ep-1", title: "第一集", show: "节目一", artwork: "", durationSec: 120, savedAt: 1000 }],
  bookmarks: [
    {
      id: "bm-1",
      episodeId: "ep-1",
      episodeTitle: "第一集",
      show: "节目一",
      subId: "sub-1",
      guid: "ep-1",
      startSec: 1,
      endSec: 2,
      text: "hello",
      zh: "你好",
      createdAt: 1000,
    },
  ],
  notes: [
    {
      id: "note-1",
      episodeId: "ep-1",
      subId: "sub-1",
      guid: "ep-1",
      episodeTitle: "第一集",
      show: "节目一",
      body: "一条笔记",
      createdAt: 1000,
    },
  ],
  inbox: { auto: false, read: { "sub-1|ep-1": 1000 }, removed: {} },
  downloadPrefs: { includeTranscript: true, wifiOnly: true },
};

const LIB_LOCAL = {
  favorites: [{ subId: "sub-local", guid: "ep-local", title: "本地集", show: "本地节目", artwork: "", durationSec: 60, savedAt: 500 }],
  bookmarks: [
    {
      id: "bm-local",
      episodeId: "ep-local",
      episodeTitle: "本地集",
      show: "本地节目",
      subId: "sub-local",
      guid: "ep-local",
      startSec: 3,
      endSec: 4,
      text: "local quote",
      zh: "",
      createdAt: 500,
    },
  ],
  notes: [
    {
      id: "note-local",
      episodeId: "ep-local",
      subId: "sub-local",
      guid: "ep-local",
      episodeTitle: "本地集",
      show: "本地节目",
      body: "本地笔记",
      createdAt: 500,
    },
  ],
  inbox: { auto: true, read: { "sub-local|ep-local": 500 }, removed: {} },
  downloadPrefs: { includeTranscript: false, wifiOnly: true },
};

const EXPORT_SEED: Record<string, string> = {
  "myt.nsh.state.v2": storedState(SUB_ONE, {
    appearance: "dark",
    a11y: { highContrast: true, eink: false, reduceMotion: true, fontScale: 1.2 },
    followed: [STATION.a],
    favorites: [STATION.b],
    history: [STATION.c],
    playbackRate: 1.25,
    radioSort: "name",
    radioGroup: "country",
  }),
  "mt.nsh.ai.config": JSON.stringify({
    llm: { provider: "deepseek", endpoint: "https://api.deepseek.com/v1", key: "sk-export-secret", model: "deepseek-chat" },
    translate: { engine: "google", target: "简体中文", key: "tr-export-secret", endpoint: "", region: "", model: "" },
    lang: "日本語",
    studyTarget: "简体中文",
  }),
  "mt.nsh.study": JSON.stringify({ vocab: [makeVocab("hello", "你好", "known")], status: { hello: "known" } }),
  "mt.nsh.excerpts": JSON.stringify({
    items: [
      {
        id: "ex-1",
        text: "Hello world",
        start: 0,
        end: 2,
        note: "摘录笔记",
        createdAt: 1000,
        episodeId: "ep-1",
        episodeTitle: "第一集",
        show: "节目一",
        vocab: ["hello"],
      },
    ],
  }),
  "mt.nsh.listening": JSON.stringify({
    entries: [{ episodeId: "ep-1", show: "节目一", title: "第一集", seconds: 30, month: "2026-12", date: "2026-12-31" }],
    finished: [{ episodeId: "ep-1", show: "节目一", title: "第一集", seconds: 120, month: "2026-12", date: "2026-12-31" }],
  }),
  "mt.nsh.android.library.v1": JSON.stringify(LIB_ONE),
  "mt.nsh.speakers": JSON.stringify({ "ep-1:0": "主播甲" }),
  "mt.nsh.adplayer": JSON.stringify({ autoSkip: true, level: "ads_promo", strongOnly: false, mark: true }),
  "mt.android.transcript.prefs": JSON.stringify({ ...TRANSCRIPT_PREFS, trLang: "zh" }),
  "mt.android.transcript.bookmarks": JSON.stringify([
    { id: "rb-1", episodeId: "ep-1", startSec: 1, quote: "quote", zh: "", source: "", createdAt: 1000 },
  ]),
  "mt.android.transcript.notes": JSON.stringify([
    {
      id: "rn-1",
      episodeId: "ep-1",
      episodeTitle: "第一集",
      show: "节目一",
      kind: "line",
      title: "笔记",
      body: "body",
      quote: "",
      source: "",
      startSec: 1,
      at: 1000,
    },
  ]),
  "mt.android.transcript.intensive": JSON.stringify({ "ep-1": [true, false, true, false] }),
};

const IMPORT_SEED: Record<string, string> = {
  "myt.nsh.state.v2": storedState(SUB_LOCAL, {
    appearance: "light",
    followed: [STATION.d],
    favorites: [STATION.e],
    history: [STATION.f],
    playbackRate: 0.75,
    radioSort: "bitrate",
    radioGroup: "language",
  }),
  "mt.nsh.ai.config": JSON.stringify({
    llm: { provider: "openai", endpoint: "https://api.openai.com/v1", key: "sk-local-secret", model: "gpt-4o-mini" },
    translate: { engine: "mymemory", target: "简体中文", key: "tr-local-secret", endpoint: "", region: "", model: "" },
    lang: "简体中文",
    studyTarget: "简体中文",
  }),
  "mt.nsh.study": JSON.stringify({ vocab: [makeVocab("localword", "本地词", "learning")], status: { localword: "learning" } }),
  "mt.nsh.listening": JSON.stringify({
    entries: [{ episodeId: "ep-local", show: "本地节目", title: "本地集", seconds: 20, month: "2026-12", date: "2026-12-30" }],
    finished: [],
  }),
  "mt.nsh.android.library.v1": JSON.stringify(LIB_LOCAL),
  "mt.android.transcript.bookmarks": JSON.stringify([
    { id: "rb-local", episodeId: "ep-local", startSec: 3, quote: "local", zh: "", source: "", createdAt: 500 },
  ]),
  "mt.android.transcript.notes": JSON.stringify([
    {
      id: "rn-local",
      episodeId: "ep-local",
      episodeTitle: "本地集",
      show: "本地节目",
      kind: "line",
      title: "本地笔记",
      body: "local body",
      quote: "",
      source: "",
      startSec: 3,
      at: 500,
    },
  ]),
  "mt.android.transcript.intensive": JSON.stringify({ "ep-local": [true, true, false, false] }),
};

async function openSettings(app: any): Promise<void> {
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-stats");
  await app.press("id:android-me-settings");
  await app.waitFor("id:android-settings-backup-section");
  await app.waitFor("id:android-settings-backup-export");
}

test("backup export: real counts, host save result, secrets skipped, cancel and failure handled honestly", async () => {
  let saveMode: "ok" | "cancel" | "error" | "defer" = "ok";
  let deferredRelease: (() => void) | null = null;
  const saved: any[] = [];
  const app = await open(APP, {
    platform: "android",
    storage: EXPORT_SEED,
    host: {
      handlers: {
        "myt.android.files.save": (data: any) => {
          saved.push(data);
          if (saveMode === "cancel") return { saved: false, cancelled: true };
          if (saveMode === "error") return { saved: false, errorCode: "io_error", error: "磁盘已满" };
          if (saveMode === "defer") {
            return new Promise((resolve) => {
              deferredRelease = () => resolve({ saved: true, name: data.name });
            });
          }
          return { saved: true, name: data.name };
        },
      },
    },
  });
  await app.waitFor("id:android-topbar-me");
  await openSettings(app);
  await app.waitUntil(() => app.texts("id:android-settings-backup-subscriptions")[0] === "1 个");
  expect(app.texts("id:android-settings-backup-favorites")[0]).toBe("1 / 1");
  expect(app.texts("id:android-settings-backup-history")[0]).toBe("1 条");
  expect(app.texts("id:android-settings-backup-bookmarks")[0]).toBe("1 / 2");
  expect(app.texts("id:android-settings-data-listening")[0]).toContain("1 条");

  await app.press("id:android-settings-backup-export");
  await app.waitFor("id:android-settings-backup-notice");
  expect(app.texts("id:android-settings-backup-notice")[0]).toMatch(/^已导出备份：MyTranscript-backup-\d{8}-\d{4}\.json$/);
  expect(saved).toHaveLength(1);
  expect(saved[0].name).toMatch(/^MyTranscript-backup-\d{8}-\d{4}\.json$/);
  expect(saved[0].mime).toBe("application/json");
  const text: string = saved[0].text;
  expect(text).not.toContain("sk-export-secret");
  expect(text).not.toContain("tr-export-secret");
  const parsed = parseSnapshot(text);
  expect(parsed.ok).toBe(true);
  if (parsed.ok) {
    expect(parsed.snapshot.skipped).toContain("settings.llm.key");
    expect(parsed.snapshot.skipped).toContain("settings.translate.key");
    expect(parsed.snapshot.data.preferences.ai.llm.provider).toBe("deepseek");
    expect(parsed.snapshot.data.preferences.ai.translate.engine).toBe("google");
    expect(parsed.snapshot.data.subscriptions).toHaveLength(1);
    expect(parsed.snapshot.data.library.bookmarks).toHaveLength(1);
    expect(parsed.snapshot.data.reading.bookmarks).toHaveLength(1);
    expect(parsed.snapshot.data.preferences.speakerNames["ep-1:0"]).toBe("主播甲");
  }

  saveMode = "cancel";
  await app.press("id:android-settings-backup-export");
  await app.waitUntil(() => app.texts("id:android-settings-backup-notice")[0] === "已取消导出");
  expect(app.texts("id:android-settings-backup-notice")[0]).toBe("已取消导出");

  saveMode = "error";
  await app.press("id:android-settings-backup-export");
  await app.waitUntil(() => app.texts("id:android-settings-backup-notice")[0].includes("导出失败"));
  expect(app.texts("id:android-settings-backup-notice")[0]).toBe("导出失败：磁盘已满");

  saveMode = "ok";
  await app.press("id:android-settings-backup-export");
  await app.waitUntil(() => app.texts("id:android-settings-backup-notice")[0].startsWith("已导出备份"));

  // While the save sheet is pending both buttons are disabled and a second press is rejected.
  saveMode = "defer";
  const pending = app.press("id:android-settings-backup-export");
  await app.waitUntil(() => deferredRelease !== null);
  expect(app.texts("id:android-settings-backup-export")[0]).toBe("导出中…");
  expect(app.accessibility("id:android-settings-backup-export")?.disabled).toBe(true);
  expect(app.accessibility("id:android-settings-backup-import")?.disabled).toBe(true);
  await expect(app.press("id:android-settings-backup-export")).rejects.toMatchObject({ code: "ERR_NSH_TEST_DISABLED" });
  deferredRelease!();
  await pending;
  await app.waitUntil(() => (app.texts("id:android-settings-backup-notice")[0] ?? "").startsWith("已导出备份"));
  await app.waitUntil(() => (app.texts("id:android-settings-backup-export")[0] ?? "") === "导出备份");
});

test("backup import: restores snapshot, merges without clearing local data, preserves device keys and rejects invalid files atomically", async () => {
  // First export a real snapshot from a seeded app.
  const exported: any[] = [];
  const source = await open(APP, {
    platform: "android",
    storage: EXPORT_SEED,
    host: {
      handlers: {
        "myt.android.files.save": (data: any) => {
          exported.push(data);
          return { saved: true, name: data.name };
        },
      },
    },
  });
  await source.waitFor("id:android-topbar-me");
  await openSettings(source);
  await source.press("id:android-settings-backup-export");
  await source.waitFor("id:android-settings-backup-notice");
  const exportText: string = exported[0].text;

  let pickedFiles: any[] = [];
  const pickCalls: any[] = [];
  const app = await open(APP, {
    platform: "android",
    storage: IMPORT_SEED,
    host: {
      handlers: {
        "myt.android.files.pick": (data: any) => {
          pickCalls.push(data);
          return { files: pickedFiles };
        },
      },
    },
  });
  await app.waitFor("id:android-topbar-me");
  await openSettings(app);
  await app.waitUntil(() => app.texts("id:android-settings-backup-subscriptions")[0] === "1 个");
  expect(app.texts("id:android-settings-backup-favorites")[0]).toBe("1 / 1");
  expect(app.texts("id:android-settings-backup-bookmarks")[0]).toBe("1 / 2");
  expect(app.texts("id:android-settings-backup-history")[0]).toBe("1 条");

  // Cancel picker: info, no error, nothing applied.
  pickedFiles = [];
  await app.press("id:android-settings-backup-import");
  await app.waitUntil(() => app.texts("id:android-settings-backup-notice")[0] === "已取消导入");
  expect(pickCalls[0].multiple).toBe(false);
  expect(pickCalls[0].mimeTypes).toEqual(["application/json", "text/*"]);
  expect(pickCalls[0].maxBytes).toBe(8 * 1024 * 1024);
  expect(app.texts("id:android-settings-backup-subscriptions")[0]).toBe("1 个");

  // Oversize picker result and picker error.
  pickedFiles = [{ name: "huge.json", tooLarge: true }];
  await app.press("id:android-settings-backup-import");
  await app.waitUntil(() => app.texts("id:android-settings-backup-notice")[0].includes("超过 8 MB"));
  pickedFiles = [{ name: "broken.json", error: "无法读取文件" }];
  await app.press("id:android-settings-backup-import");
  await app.waitUntil(() => app.texts("id:android-settings-backup-notice")[0] === "导入失败：无法读取文件");

  // Unsupported version and partial-invalid data: rejected atomically, no dirty writes.
  pickedFiles = [{ name: "v9.json", text: JSON.stringify({ app: "MyTranscript", platform: "android", schemaVersion: 9, exportedAt: new Date().toISOString(), data: {} }) }];
  await app.press("id:android-settings-backup-import");
  await app.waitUntil(() => app.texts("id:android-settings-backup-notice")[0].includes("不支持的备份版本：9"));
  const brokenRoot = JSON.parse(exportText);
  brokenRoot.data.library.followed = [STATION.c];
  brokenRoot.data.library.favorites = [STATION.c];
  brokenRoot.data.subscriptions[0].items[0].guid = 123;
  pickedFiles = [{ name: "broken.json", text: JSON.stringify(brokenRoot) }];
  await app.press("id:android-settings-backup-import");
  await app.waitUntil(() => app.texts("id:android-settings-backup-notice")[0].includes("data.subscriptions[0].items[0].guid"));
  expect(app.texts("id:android-settings-backup-favorites")[0]).toBe("1 / 1");
  expect(app.texts("id:android-settings-backup-subscriptions")[0]).toBe("1 个");

  // Valid snapshot through base64 path (as a host may deliver non-text picks).
  const bytes = new TextEncoder().encode(exportText);
  let binary = "";
  for (const b of bytes) binary += String.fromCharCode(b);
  const b64 = btoa(binary);
  pickedFiles = [{ name: "MyTranscript-backup.json", base64: b64 }];
  await app.press("id:android-settings-backup-import");
  await app.waitUntil(() => app.texts("id:android-settings-backup-notice")[0].startsWith("已恢复"));
  const notice = app.texts("id:android-settings-backup-notice")[0];
  expect(notice).toContain("订阅 1");
  expect(notice).toContain("收藏 2");
  expect(notice).toContain("关注 1");
  expect(notice).toContain("历史 1");
  expect(notice).toContain("收听 2");
  expect(notice).toContain("生词 1");
  expect(notice).toContain("摘录 1");
  expect(app.texts("id:android-settings-backup-subscriptions")[0]).toBe("2 个");
  // local followed + backup followed; local favorites + backup favorites.
  expect(app.texts("id:android-settings-backup-favorites")[0]).toBe("2 / 2");
  // local history + backup history merged; store cap 24 keeps both.
  expect(app.texts("id:android-settings-backup-history")[0]).toBe("2 条");
  // 2 episode favorites, 2 library bookmarks + 2 reading bookmarks.
  expect(app.texts("id:android-settings-backup-bookmarks")[0]).toBe("2 / 4");
  expect(app.texts("id:android-settings-data-listening")[0]).toContain("2 条");

  // Persistence: merged state written back and AI keys kept while non-secret prefs restored.
  await app.waitUntil(() => {
    const raw = app.storage()["mt.android.transcript.intensive"];
    if (!raw) return false;
    const obj = JSON.parse(raw);
    return Boolean(obj["ep-1"]) && Boolean(obj["ep-local"]);
  });
  await app.waitUntil(() => {
    const raw = app.storage()["mt.nsh.android.library.v1"];
    if (!raw) return false;
    const lib = JSON.parse(raw);
    return Array.isArray(lib.favorites) && lib.favorites.some((f: any) => f.guid === "ep-1");
  });
  const state = JSON.parse(app.storage()["myt.nsh.state.v2"]);
  expect(state.podcastSubscriptions.map((s: any) => s.id).sort()).toEqual(["sub-1", "sub-local"]);
  expect(state.followed.sort()).toEqual([STATION.a, STATION.d].sort());
  expect(state.favorites.sort()).toEqual([STATION.b, STATION.e].sort());
  expect(state.history.sort()).toEqual([STATION.c, STATION.f].sort());
  expect(state.playbackRate).toBe(1.25);
  expect(state.radioSort).toBe("name");
  expect(state.radioGroup).toBe("country");
  const listening = JSON.parse(app.storage()["mt.nsh.listening"]);
  expect(listening.entries.map((e: any) => e.episodeId).sort()).toEqual(["ep-1", "ep-local"]);
  const study = JSON.parse(app.storage()["mt.nsh.study"]);
  expect(study.vocab.map((v: any) => v.word).sort()).toEqual(["hello", "localword"]);
  expect(study.status.hello).toBe("known");
  expect(study.status.localword).toBe("learning");
  const library = JSON.parse(app.storage()["mt.nsh.android.library.v1"]);
  expect(library.favorites.map((f: any) => f.guid).sort()).toEqual(["ep-1", "ep-local"]);
  expect(library.bookmarks.map((b: any) => b.id).sort()).toEqual(["bm-1", "bm-local"]);
  expect(library.notes.map((n: any) => n.id).sort()).toEqual(["note-1", "note-local"]);
  expect(library.downloadPrefs).toEqual({ includeTranscript: true, wifiOnly: true });
  const transcriptNotes = JSON.parse(app.storage()["mt.android.transcript.notes"]);
  expect(transcriptNotes.map((n: any) => n.id).sort()).toEqual(["rn-1", "rn-local"]);
  const transcriptBookmarks = JSON.parse(app.storage()["mt.android.transcript.bookmarks"]);
  expect(transcriptBookmarks.map((b: any) => b.id).sort()).toEqual(["rb-1", "rb-local"]);
  const speakers = JSON.parse(app.storage()["mt.nsh.speakers"]);
  expect(speakers["ep-1:0"]).toBe("主播甲");
  expect(JSON.parse(app.storage()["mt.nsh.adplayer"]).level).toBe("ads_promo");

  await app.waitUntil(() => {
    const raw = app.storage()["mt.nsh.ai.config"];
    if (!raw) return false;
    const cfg = JSON.parse(raw);
    return cfg.llm.provider === "deepseek" && cfg.translate.engine === "google";
  });
  const aiConfig = JSON.parse(app.storage()["mt.nsh.ai.config"]);
  expect(aiConfig.llm.key).toBe("sk-local-secret");
  expect(aiConfig.translate.key).toBe("tr-local-secret");
  expect(aiConfig.llm.model).toBe("deepseek-chat");
  expect(aiConfig.lang).toBe("日本語");

  // The second import of the same snapshot keeps local-only records (idempotent union).
  pickedFiles = [{ name: "again.json", text: exportText }];
  await app.press("id:android-settings-backup-import");
  await app.waitUntil(() => app.texts("id:android-settings-backup-notice")[0].startsWith("已恢复"));
  expect(app.texts("id:android-settings-backup-subscriptions")[0]).toBe("2 个");
  expect(app.texts("id:android-settings-backup-favorites")[0]).toBe("2 / 2");
});

test("backup export without a host degrades to share/clipboard or reports unavailability instead of faking a file save", async () => {
  const app = await open(APP, { platform: "android", storage: EXPORT_SEED });
  await app.waitFor("id:android-dock-home");
  await openSettings(app);
  await app.press("id:android-settings-backup-export");
  await app.waitFor("id:android-settings-backup-notice");
  const notice = app.texts("id:android-settings-backup-notice")[0];
  expect(notice).not.toMatch(/^已导出备份/);
  expect(/已复制备份内容到剪贴板|已通过系统分享导出备份|导出失败：当前环境无法保存或分享文件/.test(notice)).toBe(true);
});
