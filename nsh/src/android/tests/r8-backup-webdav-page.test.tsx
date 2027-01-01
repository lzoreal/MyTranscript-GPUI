// Round 8 workflow 2: settings WebDAV section, credential isolation, upload/download merge and playback restore.
import { expect, open, test } from "nsh/test";
import { base64Encode, utf8Encode } from "../../theme/assets";
import { createSnapshot, emptyBackupData, parseSnapshot, serializeSnapshot } from "../settings/backup";
import { resetWebDavStateForTest, WEBDAV_CONFIG_KEY } from "../settings/webdavActions";

const APP = "../../../App.tsx";
const SYNC_URL = "https://dav.example.com/root/mytranscript-sync.json";

const STATION = {
  a: "ed7af691-a497-47bc-8514-748a3faa5f91",
  b: "8cf69c8e-0d32-4f6c-ac83-2e7c3acf4349",
  c: "83b0ce00-c868-42af-8b92-7dba6c9a05fc",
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
      chapters: [],
      chaptersUrl: null,
      imageUrl: "",
      persons: [],
      alternates: [],
    },
  ],
};

function storedState(overrides: Record<string, unknown> = {}) {
  return JSON.stringify({
    schemaVersion: 2,
    appearance: "dark",
    a11y: { highContrast: false, eink: false, reduceMotion: false, fontScale: 1 },
    activeThemeId: "default",
    playerStyleSlot: null,
    lyricStyleSlot: null,
    customThemes: [],
    followed: [STATION.a],
    favorites: [STATION.b],
    history: [STATION.f],
    plugins: [],
    radioSort: "default",
    radioGroup: "none",
    radioCatalogVersion: "",
    podcastSubscriptions: [SUB_ONE],
    playbackRate: 1,
    ...overrides,
  });
}

function recordsMap() {
  return {
    "sub-1|ep-1": {
      key: "sub-1|ep-1",
      subId: "sub-1",
      guid: "ep-1",
      show: "节目一",
      title: "第一集",
      artwork: "",
      positionSec: 30,
      durationSec: 120,
      finished: false,
      updatedAt: 1000,
    },
  };
}

function baseSeed(extra: Record<string, string> = {}): Record<string, string> {
  return {
    "myt.nsh.state.v2": storedState(),
    "mt.nsh.android.library.v1": JSON.stringify({
      favorites: [],
      bookmarks: [],
      notes: [],
      records: recordsMap(),
      dismissed: {},
      inbox: { auto: true, read: {}, removed: {} },
      downloads: [],
      downloadPrefs: { includeTranscript: false, wifiOnly: false },
      localFiles: [],
    }),
    ...extra,
  };
}

async function openSettings(app: any): Promise<void> {
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-stats");
  await app.press("id:android-me-settings");
  await app.waitFor("id:android-settings-backup-section");
  await app.waitFor("id:android-settings-webdav-section");
}

function headerOf(req: any, name: string): string | undefined {
  const lower = name.toLowerCase();
  for (const key of Object.keys(req.headers ?? {})) {
    if (key.toLowerCase() === lower) return req.headers[key];
  }
  return undefined;
}

test("webdav section validates URL, isolates credentials from backup/storage, uploads, and clears credentials", async () => {
  resetWebDavStateForTest();
  const saved: any[] = [];
  const app = await open(APP, {
    platform: "android",
    storage: baseSeed(),
    host: {
      handlers: {
        "myt.android.files.save": (data: any) => {
          saved.push(data);
          return { saved: true, name: data.name };
        },
      },
    },
    network: {
      [`PUT ${SYNC_URL}`]: { status: 201, body: "" },
    },
  });
  await app.waitFor("id:android-topbar-me");
  await openSettings(app);
  await app.waitUntil(() => app.texts("id:android-settings-webdav-status")[0] === "未配置");

  // Reject non-https and persist nothing.
  await app.type("id:android-settings-webdav-url", "http://dav.example.com/root");
  await app.press("id:android-settings-webdav-save");
  await app.waitUntil(() => app.texts("id:android-settings-webdav-notice")[0]?.includes("WebDAV 地址无效"));
  expect(app.texts("id:android-settings-webdav-notice")[0]).toBe("WebDAV 地址无效：需要 https 目录，不能内嵌账号密码或带查询参数/片段");
  expect(app.storage()[WEBDAV_CONFIG_KEY]).toBeUndefined();

  // Reject embedded credentials and query strings too.
  await app.clear("id:android-settings-webdav-url");
  await app.type("id:android-settings-webdav-url", "https://alice:pw@dav.example.com/root");
  await app.press("id:android-settings-webdav-save");
  await app.waitUntil(() => app.texts("id:android-settings-webdav-notice")[0]?.includes("WebDAV 地址无效"));
  expect(app.storage()[WEBDAV_CONFIG_KEY]).toBeUndefined();

  await app.clear("id:android-settings-webdav-url");
  await app.type("id:android-settings-webdav-url", "https://dav.example.com/root?x=1");
  await app.press("id:android-settings-webdav-save");
  await app.waitUntil(() => app.texts("id:android-settings-webdav-notice")[0]?.includes("WebDAV 地址无效"));
  expect(app.storage()[WEBDAV_CONFIG_KEY]).toBeUndefined();

  // Save valid config: normalized URL + username persisted, password kept only in memory and input cleared.
  await app.clear("id:android-settings-webdav-url");
  await app.type("id:android-settings-webdav-url", "https://dav.example.com/root");
  await app.type("id:android-settings-webdav-user", "alice");
  await app.type("id:android-settings-webdav-password", "secret-pass");
  await app.press("id:android-settings-webdav-save");
  await app.waitUntil(() => app.texts("id:android-settings-webdav-notice")[0]?.startsWith("已保存 WebDAV 配置"));
  expect(app.texts("id:android-settings-webdav-notice")[0]).toBe("已保存 WebDAV 配置 · dav.example.com");
  expect(app.value("id:android-settings-webdav-url")).toBe("https://dav.example.com/root/");
  expect(app.value("id:android-settings-webdav-password")).toBe("");
  expect(app.texts("id:android-settings-webdav-status")[0]).toBe("dav.example.com · a*** · 密码已输入");
  const stored = app.storage()[WEBDAV_CONFIG_KEY];
  expect(stored).toBe(JSON.stringify({ url: "https://dav.example.com/root/", user: "alice" }));
  expect(stored).not.toContain("secret-pass");

  // Exported local backup never includes WebDAV credentials.
  await app.press("id:android-settings-backup-export");
  await app.waitUntil(() => app.texts("id:android-settings-backup-notice")[0]?.startsWith("已导出备份"));
  expect(saved.length).toBeGreaterThan(0);
  const exported: string = saved[saved.length - 1].text;
  expect(exported).not.toContain("secret-pass");
  expect(exported).not.toContain("dav.example.com");
  expect(exported).not.toContain("alice");
  const exportedSnapshot = parseSnapshot(exported);
  expect(exportedSnapshot.ok).toBe(true);
  if (exportedSnapshot.ok) {
    expect(exportedSnapshot.snapshot.skipped).toContain("settings.webdav（WebDAV 地址、用户名与密码）");
    expect(exportedSnapshot.snapshot.data.library.records).toHaveLength(1);
  }
  expect(app.storage()[WEBDAV_CONFIG_KEY]).not.toContain("secret-pass");

  // Upload: fixed filename, Basic auth built per request, sanitized JSON body.
  await app.press("id:android-settings-webdav-upload");
  await app.waitUntil(() => app.texts("id:android-settings-webdav-notice")[0]?.startsWith("已上传备份到 WebDAV"));
  expect(app.texts("id:android-settings-webdav-notice")[0]).toBe("已上传备份到 WebDAV · dav.example.com");
  const put = app.requests().find((r: any) => r.method === "PUT");
  expect(put).toBeDefined();
  expect(put!.url).toBe(SYNC_URL);
  expect(headerOf(put!, "Authorization")).toBe(`Basic ${base64Encode(utf8Encode("alice:secret-pass"))}`);
  expect(headerOf(put!, "Content-Type")).toContain("application/json");
  expect(put!.body ?? "").not.toContain("secret-pass");
  expect(put!.body ?? "").not.toContain("dav.example.com");
  const uploaded = parseSnapshot(put!.body ?? "");
  expect(uploaded.ok).toBe(true);
  if (uploaded.ok) {
    expect(uploaded.snapshot.data.library.records).toHaveLength(1);
    expect(uploaded.snapshot.data.library.records[0].positionSec).toBe(30);
  }

  // Clear credentials wipes storage, inputs and in-memory password.
  await app.press("id:android-settings-webdav-clear");
  await app.waitUntil(() => app.texts("id:android-settings-webdav-notice")[0] === "已清除 WebDAV 凭据");
  expect(app.storage()[WEBDAV_CONFIG_KEY]).toBeUndefined();
  expect(app.value("id:android-settings-webdav-url")).toBe("");
  expect(app.value("id:android-settings-webdav-user")).toBe("");
  expect(app.texts("id:android-settings-webdav-status")[0]).toBe("未配置");
  await app.press("id:android-settings-webdav-upload");
  await app.waitUntil(() => app.texts("id:android-settings-webdav-notice")[0]?.includes("请先配置并保存"));
  expect(app.texts("id:android-settings-webdav-notice")[0]).toBe("请先配置并保存 WebDAV 地址与账号");
});

test("webdav download handles 404/401/403/invalid payload, then merges and restores playback progress", async () => {
  resetWebDavStateForTest();
  const remoteData = emptyBackupData();
  remoteData.library.favorites = [STATION.c];
  remoteData.library.records = [
    {
      key: "sub-1|ep-1",
      subId: "sub-1",
      guid: "ep-1",
      show: "节目一",
      title: "第一集",
      artwork: "",
      positionSec: 60,
      durationSec: 120,
      finished: false,
      updatedAt: 2000,
    },
    {
      key: "sub-remote|ep-remote",
      subId: "sub-remote",
      guid: "ep-remote",
      show: "远端节目",
      title: "远端集",
      artwork: "",
      positionSec: 88.5,
      durationSec: 120,
      finished: false,
      updatedAt: 2000,
    },
  ];
  remoteData.preferences.appearance = "light";
  const remoteText = serializeSnapshot(createSnapshot(remoteData, 2000));
  let mode: "404" | "401" | "403" | "bad" | "200" = "404";
  const app = await open(APP, {
    platform: "android",
    storage: baseSeed({
      [WEBDAV_CONFIG_KEY]: JSON.stringify({ url: "https://dav.example.com/root/", user: "alice" }),
    }),
    network: {
      [`GET ${SYNC_URL}`]: () => {
        if (mode === "404") return { status: 404, body: "" };
        if (mode === "401") return { status: 401, body: "" };
        if (mode === "403") return { status: 403, body: "" };
        if (mode === "bad") return { status: 200, headers: { "content-type": "application/json" }, body: '{"nope":1}' };
        return { status: 200, headers: { "content-type": "application/json" }, body: remoteText };
      },
    },
  });
  await app.waitFor("id:android-topbar-me");
  await openSettings(app);
  await app.waitUntil(() => app.value("id:android-settings-webdav-url") === "https://dav.example.com/root/");
  expect(app.value("id:android-settings-webdav-user")).toBe("alice");
  expect(app.texts("id:android-settings-webdav-status")[0]).toBe("dav.example.com · a***");
  await app.waitUntil(() => app.texts("id:android-settings-backup-playback")[0] === "1 集");

  // Persisted config loads URL/user; password still has to be entered for this run.
  await app.press("id:android-settings-webdav-download");
  await app.waitUntil(() => app.texts("id:android-settings-webdav-notice")[0] === "请先输入 WebDAV 密码并保存配置");

  await app.type("id:android-settings-webdav-password", "secret-pass");
  await app.press("id:android-settings-webdav-save");
  await app.waitUntil(() => app.texts("id:android-settings-webdav-notice")[0]?.startsWith("已保存 WebDAV 配置"));

  mode = "404";
  await app.press("id:android-settings-webdav-download");
  await app.waitUntil(() => app.texts("id:android-settings-webdav-notice")[0] === "远端暂无同步数据");
  expect(app.texts("id:android-settings-backup-playback")[0]).toBe("1 集");

  mode = "401";
  await app.press("id:android-settings-webdav-download");
  await app.waitUntil(() => app.texts("id:android-settings-webdav-notice")[0]?.includes("WebDAV 认证失败（HTTP 401"));
  expect(app.texts("id:android-settings-webdav-notice")[0]).toBe("下载失败：WebDAV 认证失败（HTTP 401，请检查用户名与应用密码）");
  expect(app.texts("id:android-settings-backup-playback")[0]).toBe("1 集");

  mode = "403";
  await app.press("id:android-settings-webdav-download");
  await app.waitUntil(() => app.texts("id:android-settings-webdav-notice")[0]?.includes("WebDAV 认证失败（HTTP 403"));
  expect(app.texts("id:android-settings-backup-playback")[0]).toBe("1 集");

  mode = "bad";
  await app.press("id:android-settings-webdav-download");
  await app.waitUntil(() => app.texts("id:android-settings-webdav-notice")[0]?.startsWith("下载失败："));
  expect(app.texts("id:android-settings-webdav-notice")[0]).toContain("缺少备份格式版本（schemaVersion）");
  expect(app.texts("id:android-settings-backup-playback")[0]).toBe("1 集");

  // Successful download merges: local-only data stays, remote favorites are unioned, larger progress wins.
  mode = "200";
  await app.press("id:android-settings-webdav-download");
  await app.waitUntil(() => app.texts("id:android-settings-webdav-notice")[0]?.startsWith("下载成功："));
  const notice = app.texts("id:android-settings-webdav-notice")[0];
  expect(notice).toContain("已恢复");
  expect(notice).toContain("播放进度 2");
  await app.waitUntil(() => app.texts("id:android-settings-backup-playback")[0] === "2 集");
  expect(app.texts("id:android-settings-backup-favorites")[0]).toBe("1 / 2");
  expect(app.texts("id:android-settings-backup-history")[0]).toBe("1 条");
  await app.waitUntil(() => {
    const raw = app.storage()["mt.nsh.android.library.v1"];
    if (!raw) return false;
    try {
      const parsed = JSON.parse(raw);
      return parsed.records?.["sub-remote|ep-remote"]?.positionSec === 88.5;
    } catch {
      return false;
    }
  });
  const lib = JSON.parse(app.storage()["mt.nsh.android.library.v1"]);
  expect(lib.records["sub-1|ep-1"].positionSec).toBe(60);
  expect(lib.records["sub-remote|ep-remote"].positionSec).toBe(88.5);
  expect(lib.records["sub-1|ep-1"].updatedAt).toBe(2000);
});

test("changing webdav endpoint requires re-entering the password before saving or syncing", async () => {
  resetWebDavStateForTest();
  const app = await open(APP, {
    platform: "android",
    storage: baseSeed({
      [WEBDAV_CONFIG_KEY]: JSON.stringify({ url: "https://dav.example.com/root/", user: "alice" }),
    }),
  });
  await app.waitFor("id:android-topbar-me");
  await openSettings(app);
  await app.waitUntil(() => app.value("id:android-settings-webdav-url") === "https://dav.example.com/root/");
  await app.type("id:android-settings-webdav-password", "old-pass");
  await app.press("id:android-settings-webdav-save");
  await app.waitUntil(() => app.texts("id:android-settings-webdav-notice")[0]?.startsWith("已保存 WebDAV 配置"));
  expect(app.texts("id:android-settings-webdav-status")[0]).toContain("密码已输入");

  await app.clear("id:android-settings-webdav-url");
  await app.type("id:android-settings-webdav-url", "https://dav2.example.com/root");
  await app.press("id:android-settings-webdav-save");
  await app.waitUntil(() => app.texts("id:android-settings-webdav-notice")[0]?.includes("请重新输入应用密码"));
  expect(app.texts("id:android-settings-webdav-notice")[0]).toBe("WebDAV 地址或用户名已变更，请重新输入应用密码后保存");
  expect(app.texts("id:android-settings-webdav-status")[0]).not.toContain("密码已输入");
  expect(JSON.parse(app.storage()[WEBDAV_CONFIG_KEY]).url).toBe("https://dav.example.com/root/");

  await app.press("id:android-settings-webdav-upload");
  await app.waitUntil(() => app.texts("id:android-settings-webdav-notice")[0]?.includes("请先输入 WebDAV 密码"));
  expect(app.texts("id:android-settings-webdav-notice")[0]).toBe("请先输入 WebDAV 密码并保存配置");

  await app.type("id:android-settings-webdav-password", "new-pass");
  await app.press("id:android-settings-webdav-save");
  await app.waitUntil(() => app.texts("id:android-settings-webdav-notice")[0]?.startsWith("已保存 WebDAV 配置"));
  expect(app.texts("id:android-settings-webdav-notice")[0]).toBe("已保存 WebDAV 配置 · dav2.example.com");
  expect(app.texts("id:android-settings-webdav-status")[0]).toContain("dav2.example.com");
  const stored = app.storage()[WEBDAV_CONFIG_KEY];
  expect(JSON.parse(stored).url).toBe("https://dav2.example.com/root/");
  expect(stored).not.toContain("new-pass");
  expect(stored).not.toContain("old-pass");
});
