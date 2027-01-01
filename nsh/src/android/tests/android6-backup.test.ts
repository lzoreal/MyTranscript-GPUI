// Round 6 backup workflow: pure snapshot codec, strict validation and merge rules.
import { expect, test } from "nsh/test";
import { newVocabItem } from "../../study/srs";
import {
  backupFilename,
  createSnapshot,
  emptyBackupData,
  mergeById,
  mergeExcerpts,
  mergeHistory,
  mergeInbox,
  mergeListening,
  mergeReading,
  mergeSavedEpisodes,
  mergeStudy,
  mergeSubscriptions,
  parseSnapshot,
  restoreReportFor,
  restoreSummary,
  serializeSnapshot,
  SKIPPED_SENSITIVE_FIELDS,
  utf8ByteLength,
  type BackupData,
  type BackupSnapshot,
} from "../settings/backup";

const FIXED = Date.UTC(2027, 0, 1, 1, 5, 0);

function sampleData(): BackupData {
  const data = emptyBackupData();
  data.subscriptions.push({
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
  });
  data.library.followed = ["radio-1"];
  data.library.favorites = ["radio-2"];
  data.library.history = ["radio-3"];
  data.library.episodeFavorites = [
    { subId: "sub-1", guid: "ep-1", title: "第一集", show: "节目一", artwork: "", durationSec: 120, savedAt: 1000 },
  ];
  data.library.bookmarks = [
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
  ];
  data.library.notes = [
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
  ];
  data.library.inbox = { auto: false, read: { "sub-1|ep-1": 1000 }, removed: {} };
  data.library.downloadPrefs = { includeTranscript: true, wifiOnly: true };
  data.library.records = [
    {
      key: "sub-1|ep-1",
      subId: "sub-1",
      guid: "ep-1",
      show: "节目一",
      title: "第一集",
      artwork: "",
      positionSec: 42.5,
      durationSec: 120,
      finished: false,
      updatedAt: 1000,
    },
  ];
  data.listening.entries = [{ episodeId: "ep-1", show: "节目一", title: "第一集", seconds: 30, month: "2026-12", date: "2026-12-31" }];
  data.listening.finished = [{ episodeId: "ep-1", show: "节目一", title: "第一集", seconds: 120, month: "2026-12", date: "2026-12-31" }];
  const vocab = newVocabItem("hello", 1000);
  vocab.meaning = "你好";
  vocab.status = "known";
  data.study.vocab = [vocab];
  data.study.status = { hello: "known" };
  data.excerpts = [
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
  ];
  data.reading.bookmarks = [{ id: "rb-1", episodeId: "ep-1", startSec: 1, quote: "quote", zh: "", source: "", createdAt: 1000 }];
  data.reading.notes = [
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
  ];
  data.reading.intensiveProgress = { "ep-1": [true, false, true, false] };
  data.preferences.appearance = "dark";
  data.preferences.a11y = { highContrast: true, eink: false, reduceMotion: true, fontScale: 1.2 };
  data.preferences.playbackRate = 1.25;
  data.preferences.radioSort = "name";
  data.preferences.radioGroup = "country";
  data.preferences.adPlayer = { autoSkip: true, level: "ads_promo", strongOnly: false, mark: true };
  data.preferences.ai = {
    llm: { provider: "deepseek", endpoint: "https://api.deepseek.com/v1", model: "deepseek-chat" },
    translate: { engine: "google", target: "简体中文", endpoint: "", region: "", model: "" },
    lang: "日本語",
    studyTarget: "简体中文",
  };
  data.preferences.speakerNames = { "ep-1:0": "主播甲" };
  data.preferences.rules = [
    {
      rule: {
        id: 1,
        name: "规则一",
        shows: ["show-a"],
        min_min: 0,
        max_min: 0,
        days: 7,
        status: "unplayed",
        fav_only: false,
        downloaded_only: false,
        transcript_only: false,
        kw: "",
        sort: "newest",
        limit: 5,
        auto_next: false,
        excluded: [],
      },
      enabled: true,
    },
  ];
  return data;
}

function parsedRoot(snapshot: BackupSnapshot): any {
  return JSON.parse(serializeSnapshot(snapshot));
}

test("backup file name uses local time and snapshot header is versioned with skipped secret fields", () => {
  expect(backupFilename(new Date(2027, 0, 2, 9, 7).getTime())).toBe("MyTranscript-backup-20270102-0907.json");
  const snapshot = createSnapshot(sampleData(), FIXED);
  expect(snapshot.app).toBe("MyTranscript");
  expect(snapshot.platform).toBe("android");
  expect(snapshot.schemaVersion).toBe(1);
  expect(snapshot.exportedAt).toBe("2027-01-01T01:05:00.000Z");
  expect(snapshot.skipped).toEqual([...SKIPPED_SENSITIVE_FIELDS]);
  expect(snapshot.skipped).toContain("settings.llm.key");
  expect(snapshot.skipped).toContain("settings.translate.key");
  expect(snapshot.skipped).toContain("settings.webdav（WebDAV 地址、用户名与密码）");
  expect(snapshot.skipped).toContain("plugins（插件配置与凭据）");
  expect(utf8ByteLength("a中😀")).toBe(8);
});

test("snapshot round-trips through serialize and strict parse", () => {
  const snapshot = createSnapshot(sampleData(), FIXED);
  const text = serializeSnapshot(snapshot);
  const parsed = parseSnapshot(text);
  expect(parsed.ok).toBe(true);
  if (!parsed.ok) return;
  expect(parsed.snapshot).toEqual(snapshot);
  expect(parsed.snapshot.data.subscriptions[0].items[0].guid).toBe("ep-1");
  expect(parsed.snapshot.data.preferences.ai).toEqual(snapshot.data.preferences.ai);
  expect((parsed.snapshot.data.preferences.ai.llm as any).key).toBeUndefined();
  expect(serializeSnapshot(parsed.snapshot)).toBe(text);
});

test("top-level parse failures are clear and versioned", () => {
  const cases: Array<[string, string]> = [
    ["", "备份文件为空"],
    ["not json", "不是有效的 JSON"],
    ["[]", "根节点应为对象"],
    [JSON.stringify({ app: "Other", platform: "android", schemaVersion: 1 }), "不是 MyTranscript 备份文件"],
    [JSON.stringify({ app: "MyTranscript", platform: "ios", schemaVersion: 1 }), "备份平台不受支持"],
    [JSON.stringify({ app: "MyTranscript", platform: "android" }), "缺少备份格式版本"],
    [JSON.stringify({ app: "MyTranscript", platform: "android", schemaVersion: "1" }), "schemaVersion 应为整数"],
    [JSON.stringify({ app: "MyTranscript", platform: "android", schemaVersion: 2 }), "不支持的备份版本：2"],
    [JSON.stringify({ app: "MyTranscript", platform: "android", schemaVersion: 1, exportedAt: "x", data: {} }), "导出时间无效"],
    [JSON.stringify({ app: "MyTranscript", platform: "android", schemaVersion: 1, exportedAt: new Date(0).toISOString() }), "data：缺少该字段"],
  ];
  for (const [text, expected] of cases) {
    const res = parseSnapshot(text);
    expect(res.ok).toBe(false);
    if (!res.ok) expect(res.errors.join(" | ")).toContain(expected);
  }
});

test("field-level validation reports every bad path and rejects the whole file without sanitizing away errors", () => {
  const root = parsedRoot(createSnapshot(sampleData(), FIXED));
  root.data.subscriptions[0].items[0].guid = 123;
  root.data.listening.entries[0].seconds = -1;
  root.data.preferences.playbackRate = 9;
  root.data.reading.readerPrefs.fontSp = 100;
  root.data.study.status.bad = "weird";
  root.data.preferences.rules = "x";
  root.data.library.records[0].positionSec = -1;
  root.data.library.records[0].subId = "";
  const res = parseSnapshot(JSON.stringify(root));
  expect(res.ok).toBe(false);
  if (res.ok) return;
  const joined = res.errors.join(" | ");
  expect(joined).toContain("data.subscriptions[0].items[0].guid：应为字符串");
  expect(joined).toContain("data.listening.entries[0].seconds：不能小于 0.1");
  expect(joined).toContain("data.preferences.playbackRate：不能大于 2");
  expect(joined).toContain("data.reading.readerPrefs.fontSp：不能大于 28");
  expect(joined).toContain("data.study.status.bad：取值无效");
  expect(joined).toContain("data.preferences.rules：应为数组");
  expect(joined).toContain("data.library.records[0].positionSec：不能小于 0");
  expect(joined).toContain("data.library.records[0].subId：不能为空");
});

test("array caps, missing sections and extra sensitive fields follow strict whitelist rules", () => {
  const root = parsedRoot(createSnapshot(sampleData(), FIXED));
  root.data.preferences.rules = Array.from({ length: 21 }, (_, i) => ({
    rule: { id: i + 1, name: `规则${i + 1}` },
    enabled: true,
  }));
  delete root.data.excerpts;
  const res = parseSnapshot(JSON.stringify(root));
  expect(res.ok).toBe(false);
  if (!res.ok) {
    const joined = res.errors.join(" | ");
    expect(joined).toContain("data.preferences.rules：最多允许 20 项");
    expect(joined).toContain("data.excerpts：缺少该字段");
  }

  const withSecret = parsedRoot(createSnapshot(sampleData(), FIXED));
  withSecret.data.preferences.ai.llm.key = "sk-never-restore";
  withSecret.data.preferences.ai.translate.key = "tr-never-restore";
  withSecret.data.preferences.ai.extra = { token: "nope" };
  withSecret.data.library.records[0].password = "never-record-secret";
  withSecret.data.library.records[0].extra = "drop-me";
  const ok = parseSnapshot(JSON.stringify(withSecret));
  expect(ok.ok).toBe(true);
  if (ok.ok) {
    const text = JSON.stringify(ok.snapshot);
    expect(text).not.toContain("sk-never-restore");
    expect(text).not.toContain("tr-never-restore");
    expect(text).not.toContain("nope");
    expect(text).not.toContain("never-record-secret");
    expect(text).not.toContain("drop-me");
    expect((ok.snapshot.data.preferences.ai.llm as any).key).toBeUndefined();
    expect((ok.snapshot.data.library.records[0] as any).password).toBeUndefined();
    expect((ok.snapshot.data.library.records[0] as any).extra).toBeUndefined();
  }
});

test("merge rules keep local-only records and let incoming replace matching keys", () => {
  const localSubs = sampleData().subscriptions;
  const incomingSubs = sampleData().subscriptions;
  incomingSubs[0].title = "节目一（新）";
  const extraSub = sampleData().subscriptions[0];
  extraSub.id = "sub-2";
  extraSub.feedUrl = "https://example.com/feed2.xml";
  extraSub.title = "节目二";
  incomingSubs.push(extraSub);
  const localExtra = sampleData().subscriptions[0];
  localExtra.id = "sub-local";
  localExtra.feedUrl = "https://example.com/local.xml";
  localExtra.title = "本地节目";
  localSubs.push(localExtra);
  const mergedSubs = mergeSubscriptions(localSubs, incomingSubs);
  expect(mergedSubs.map((s) => s.id).sort()).toEqual(["sub-1", "sub-2", "sub-local"]);
  expect(mergedSubs.find((s) => s.id === "sub-1")!.title).toBe("节目一（新）");
  expect(mergedSubs.find((s) => s.id === "sub-local")!.title).toBe("本地节目");

  const history = mergeHistory(
    Array.from({ length: 24 }, (_, i) => `local-${i}`),
    ["new-1", "local-0"],
  );
  expect(history[0]).toBe("new-1");
  expect(history.length).toBe(24);
  expect(history).toContain("local-0");
  expect(history).not.toContain("local-23");

  const localListening = {
    entries: [
      { episodeId: "ep-1", show: "A", title: "T", seconds: 50, month: "2026-12", date: "2026-12-31" },
      { episodeId: "ep-local", show: "L", title: "L", seconds: 10, month: "2026-12", date: "2026-12-30" },
    ],
    finished: [{ episodeId: "ep-local", show: "L", title: "L", seconds: 10, month: "2026-12", date: "2026-12-30" }],
  };
  const incomingListening = {
    entries: [
      { episodeId: "ep-1", show: "A", title: "T", seconds: 20, month: "2026-12", date: "2026-12-31" },
      { episodeId: "ep-2", show: "B", title: "T2", seconds: 30, month: "2026-12", date: "2026-12-31" },
    ],
    finished: [],
  };
  const listening = mergeListening(localListening, incomingListening);
  expect(listening.entries.find((e) => e.episodeId === "ep-1")!.seconds).toBe(50);
  expect(listening.entries.find((e) => e.episodeId === "ep-local")!.seconds).toBe(10);
  expect(listening.entries.find((e) => e.episodeId === "ep-2")!.seconds).toBe(30);
  expect(listening.finished.map((e) => e.episodeId)).toEqual(["ep-local"]);

  const localStudy = { vocab: [newVocabItem("Hello", 1), newVocabItem("local", 1)], status: { hello: "learning", local: "learning" } };
  const incomingVocab = newVocabItem("hello", 2);
  incomingVocab.status = "known";
  const study = mergeStudy(localStudy, { vocab: [incomingVocab], status: { hello: "known" } });
  expect(study.vocab.map((v) => v.word).sort()).toEqual(["hello", "local"]);
  expect(study.vocab.find((v) => v.word === "hello")!.status).toBe("known");
  expect(study.status).toEqual({ hello: "known", local: "learning" });

  const localExcerpts = sampleData().excerpts;
  const incomingExcerpts = sampleData().excerpts;
  incomingExcerpts[0].note = "新笔记";
  const extraExcerpt = { ...sampleData().excerpts[0], id: "ex-2", text: "Second" };
  incomingExcerpts.push(extraExcerpt);
  const excerpts = mergeExcerpts(localExcerpts, incomingExcerpts);
  expect(excerpts.map((e) => e.id).sort()).toEqual(["ex-1", "ex-2"]);
  expect(excerpts.find((e) => e.id === "ex-1")!.note).toBe("新笔记");

  const localReading = sampleData().reading;
  const incomingReading = sampleData().reading;
  incomingReading.bookmarks = [{ id: "rb-2", episodeId: "ep-2", startSec: 3, quote: "", zh: "", source: "", createdAt: 1 }];
  incomingReading.intensiveProgress = { "ep-2": [false, true, false, false] };
  const reading = mergeReading(localReading, incomingReading);
  expect(reading.bookmarks.map((b) => b.id).sort()).toEqual(["rb-1", "rb-2"]);
  expect(reading.intensiveProgress["ep-1"][0]).toBe(true);
  expect(reading.intensiveProgress["ep-2"][1]).toBe(true);

  const inbox = mergeInbox(
    { auto: true, read: { a: 1, b: 1 }, removed: { c: 1 } },
    { auto: false, read: { b: 2, d: 2 }, removed: { e: 2 } },
  );
  expect(inbox).toEqual({ auto: false, read: { a: 1, b: 2, d: 2 }, removed: { c: 1, e: 2 } });

  const saved = mergeSavedEpisodes(sampleData().library.episodeFavorites, [
    { subId: "sub-1", guid: "ep-1", title: "改名", show: "节目一", artwork: "", durationSec: 120, savedAt: 2 },
  ]);
  expect(saved).toHaveLength(1);
  expect(saved[0].title).toBe("改名");

  const byId = mergeById([{ id: "x", n: 1 }], [{ id: "x", n: 2 }, { id: "y", n: 3 }]);
  expect(byId).toEqual([{ id: "x", n: 2 }, { id: "y", n: 3 }]);
});

test("restore report counts incoming records and summary lists non-empty groups", () => {
  const data = sampleData();
  const report = restoreReportFor(data);
  expect(report.subscriptions).toBe(1);
  expect(report.favorites).toBe(1);
  expect(report.episodeFavorites).toBe(1);
  expect(report.listeningEntries).toBe(1);
  expect(report.vocab).toBe(1);
  expect(report.excerpts).toBe(1);
  expect(report.playbackRecords).toBe(1);
  expect(report.total).toBe(14);
  const text = restoreSummary(report);
  expect(text).toContain("已恢复 14 条");
  expect(text).toContain("播放进度 1");
  expect(text).toContain("订阅 1");
  expect(text).toContain("收藏 2");
  expect(text).toContain("收听 2");
  expect(text).toContain("生词 1");
  expect(text).toContain("摘录 1");
  expect(restoreSummary(restoreReportFor(emptyBackupData()))).toBe("已恢复偏好设置");
});
