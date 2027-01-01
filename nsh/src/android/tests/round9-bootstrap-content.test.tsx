// Round 9 workflow 4 (bootstrap-content): app-level library/transcript bootstrap,
// transcript empty-state direct actions and destructive confirmation on downloads/local files.
import { expect, open, test } from "nsh/test";

const APP = "../../../App.tsx";
const EMPTY_TRANSCRIPT_ENTRY = "./fixtures/empty-transcript-entry.tsx";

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

function downloadRecord(key: string, title: string) {
  const now = Date.now();
  return {
    key,
    subId: "sub-d",
    guid: key,
    show: "下载节目",
    title,
    artwork: "",
    audioUrl: "https://example.com/a.mp3",
    durationSec: 60,
    status: "done",
    received: 1024,
    total: 1024,
    bytes: 1024,
    path: `/tmp/${key}.mp3`,
    error: "",
    includeTranscript: false,
    transcriptSaved: false,
    createdAt: now,
    updatedAt: now,
  };
}

function localFileRecord(id: string, name: string) {
  const now = Date.now();
  return {
    id,
    name,
    size: 2048,
    mime: "audio/mpeg",
    kind: "audio",
    path: `/tmp/${id}.mp3`,
    addedAt: now,
    transcribed: false,
  };
}

async function openTranscriptFromMe(app: any) {
  await app.waitFor("id:android-topbar-me");
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-transcript");
  await app.press("id:android-me-transcript");
  await app.waitFor("id:tr-tabs-toggle");
}

test("round9 app startup boots transcript local state on mobile and web phone shells before the page opens", async () => {
  const now = Date.now();
  const pack = {
    version: 1,
    meta: { title: "第一集", show: "测试播客", date: "" },
    doc: {
      cues: [{ t: 5, end: 7, en: "Boot cue", zh: "启动字幕", words: [], speaker: null }],
      audio_secs: 20,
      speakers: [],
      speaker_inferred: false,
    },
    savedAt: now,
  };
  const bookmarks = [
    {
      id: "trbm-boot",
      episodeId: "local:测试播客|第一集|",
      startSec: 5,
      quote: "启动恢复的书签",
      zh: "",
      source: "测试播客",
      createdAt: now,
    },
  ];
  const cases = [
    { platform: "android" as const, modules: undefined },
    { platform: "web" as const, modules: { nsh: { "platform.idiom": "phone" } } },
  ];
  for (const c of cases) {
    const app = await open(APP, {
      platform: c.platform,
      ...(c.modules ? { modules: c.modules } : {}),
      storage: {
        "mt.nsh.transcript": JSON.stringify(pack),
        "mt.android.transcript.bookmarks": JSON.stringify(bookmarks),
      },
    });
    await openTranscriptFromMe(app);
    await app.waitUntil(() => app.texts().join(" ").includes("Boot cue"));
    await app.press("id:tr-tabs-toggle");
    await app.waitFor("id:tr-tab-marks");
    await app.press("id:tr-tab-marks");
    await app.waitFor("id:tr-mark-trbm-boot");
    expect(app.texts().join(" ")).toContain("启动恢复的书签");
  }
});

test("round9 app startup content bootstrap stays harmless on desktop and web desktop shells", async () => {
  for (const platform of ["windows", "web"] as const) {
    const app = await open(APP, {
      platform,
      storage: {
        "mt.nsh.android.library.v1": JSON.stringify({ downloads: [downloadRecord("dl-d", "桌面下载")] }),
        "mt.android.transcript.bookmarks": JSON.stringify([
          { id: "trbm-d", episodeId: "local:Show|Ep|", startSec: 1, quote: "桌面书签", zh: "", source: "Show", createdAt: 1 },
        ]),
      },
    });
    await app.waitFor("id:bottom-tabs");
    expect(app.viewStyle("id:android-shell")).toBeNull();
  }
});

test("round9 transcript empty state exposes real import and offline ASR entries", async () => {
  const pickedFiles: any[] = [];
  const pickCalls: any[] = [];
  const app = await open(EMPTY_TRANSCRIPT_ENTRY, {
    platform: "android",
    host: {
      handlers: {
        "myt.android.files.pick": (data: any) => {
          pickCalls.push(data);
          return { files: pickedFiles };
        },
      },
    },
  });
  await openTranscriptFromMe(app);
  await app.waitFor("id:tr-empty");
  await app.waitFor("id:tr-empty-import-file");
  await app.waitFor("id:tr-empty-import-clipboard");
  await app.waitFor("id:tr-empty-asr");

  // Offline ASR entry opens the existing transcript panel sheet.
  await app.press("id:tr-empty-asr");
  await app.waitFor("id:android-sheet");
  await app.waitFor("id:asr-pick-audio");
  await app.waitFor("id:asr-import-file");
  await app.press("id:android-sheet-close");
  await app.waitUntil(() => app.viewStyle("id:android-sheet") === null);
  await app.waitFor("id:tr-empty");

  // Subtitle import reuses the real picker -> SRT import flow.
  pickedFiles.length = 0;
  pickedFiles.push({ name: "empty-demo.srt", text: "1\n00:00:01,000 --> 00:00:03,000\nHello empty\n你好\n" });
  await app.press("id:tr-empty-import-file");
  await app.waitUntil(() => app.viewStyle("id:tr-empty") === null);
  await app.waitUntil(() => app.texts().join(" ").includes("Hello empty"));
  expect(pickCalls.length).toBe(1);
  expect(pickCalls[0].multiple).toBe(false);
});

test("round9 downloads single delete and clear all confirm, cancel and reset armed state across visits", async () => {
  const library = { downloads: [downloadRecord("dl-1", "第一集"), downloadRecord("dl-2", "第二集")] };
  const app = await open(APP, {
    platform: "android",
    urlScheme: "myt://me",
    storage: { "mt.nsh.android.library.v1": JSON.stringify(library) },
  });
  await app.waitFor("id:android-me-downloads");
  await app.press("id:android-me-downloads");
  await app.waitFor("id:android-downloads-page");
  await app.waitFor("id:download-row-dl-1");
  await app.waitFor("id:download-row-dl-2");

  // First press arms per-row confirmation; cancel leaves the row intact.
  await app.press("id:download-delete-dl-1");
  await app.waitFor("id:download-delete-confirm-dl-1");
  await app.waitFor("id:download-delete-cancel-dl-1");
  expect(app.viewStyle("id:download-row-dl-1")).not.toBeNull();
  await app.press("id:download-delete-cancel-dl-1");
  await app.waitUntil(() => app.viewStyle("id:download-delete-confirm-dl-1") === null);
  expect(app.viewStyle("id:download-row-dl-1")).not.toBeNull();

  // Armed state resets after leaving and re-entering the page.
  await app.press("id:download-delete-dl-1");
  await app.waitFor("id:download-delete-confirm-dl-1");
  await app.press("id:header-back");
  await app.waitFor("id:android-me-downloads");
  await app.press("id:android-me-downloads");
  await app.waitFor("id:download-row-dl-1");
  expect(app.viewStyle("id:download-delete-confirm-dl-1")).toBeNull();
  await app.waitFor("id:download-delete-dl-1");

  // Confirm removes only the armed row and clears its confirmation state.
  await app.press("id:download-delete-dl-1");
  await app.waitFor("id:download-delete-confirm-dl-1");
  await app.press("id:download-delete-confirm-dl-1");
  await app.waitUntil(() => app.viewStyle("id:download-row-dl-1") === null);
  expect(app.viewStyle("id:download-delete-confirm-dl-1")).toBeNull();
  expect(app.viewStyle("id:download-row-dl-2")).not.toBeNull();

  // Clear-all confirmation also resets across visits, then clears on confirm.
  await app.press("id:downloads-clear");
  await app.waitFor("id:downloads-clear-confirm");
  await app.press("id:header-back");
  await app.waitFor("id:android-me-downloads");
  await app.press("id:android-me-downloads");
  await app.waitFor("id:download-row-dl-2");
  expect(app.viewStyle("id:downloads-clear-confirm")).toBeNull();
  await app.press("id:downloads-clear");
  await app.waitFor("id:downloads-clear-confirm");
  await app.press("id:downloads-clear-confirm");
  await app.waitFor("id:downloads-empty");
});

test("round9 local file remove confirms, cancels and resets armed state across visits", async () => {
  const library = { localFiles: [localFileRecord("lf-1", "audio.mp3"), localFileRecord("lf-2", "second.mp3")] };
  const app = await open(APP, {
    platform: "android",
    urlScheme: "myt://me",
    storage: { "mt.nsh.android.library.v1": JSON.stringify(library) },
  });
  await app.waitFor("id:android-me-localfiles");
  await app.press("id:android-me-localfiles");
  await app.waitFor("id:android-localfiles-page");
  await app.waitFor("id:localfile-row-lf-1");
  await app.waitFor("id:localfile-row-lf-2");

  await app.press("id:localfile-remove-lf-1");
  await app.waitFor("id:localfile-remove-confirm-lf-1");
  expect(app.viewStyle("id:localfile-row-lf-1")).not.toBeNull();
  await app.press("id:localfile-remove-cancel-lf-1");
  await app.waitUntil(() => app.viewStyle("id:localfile-remove-confirm-lf-1") === null);
  expect(app.viewStyle("id:localfile-row-lf-1")).not.toBeNull();

  await app.press("id:localfile-remove-lf-1");
  await app.waitFor("id:localfile-remove-confirm-lf-1");
  await app.press("id:header-back");
  await app.waitFor("id:android-me-localfiles");
  await app.press("id:android-me-localfiles");
  await app.waitFor("id:localfile-row-lf-1");
  expect(app.viewStyle("id:localfile-remove-confirm-lf-1")).toBeNull();

  await app.press("id:localfile-remove-lf-1");
  await app.waitFor("id:localfile-remove-confirm-lf-1");
  await app.press("id:localfile-remove-confirm-lf-1");
  await app.waitUntil(() => app.viewStyle("id:localfile-row-lf-1") === null);
  expect(app.viewStyle("id:localfile-remove-confirm-lf-1")).toBeNull();
  expect(app.viewStyle("id:localfile-row-lf-2")).not.toBeNull();
});
