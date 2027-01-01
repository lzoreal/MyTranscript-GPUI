// Round 10 workflow 3 (Android transcript/study/word/ASR inspection): targeted UI tests for
// search status/clear + chapters, sentence share entries, intensive blind/reset, ASR retry and word sheet.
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

function packWithLines(title = "第一集", show = "测试播客", firstEn = "Alpha beta") {
  return {
    version: 1,
    meta: { title, show, date: "" },
    doc: {
      cues: [
        { t: 1, end: 3, en: firstEn, zh: "阿尔法 贝塔", words: [], speaker: null },
        { t: 3, end: 5, en: "Beta gamma", zh: "贝塔 伽马", words: [], speaker: null },
        { t: 5, end: 7, en: "Delta echo", zh: "德尔塔", words: [], speaker: null },
      ],
      audio_secs: 8,
      speakers: [],
      speaker_inferred: false,
    },
    savedAt: Date.now(),
  };
}

async function openTranscriptFromMe(app: any) {
  await app.waitFor("id:android-topbar-me");
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-transcript");
  await app.press("id:android-me-transcript");
  await app.waitFor("id:tr-tabs-toggle");
}

async function typeText(app: any, testID: string, text: string) {
  for (const ch of text) await app.type(`id:${testID}`, ch);
}

test("round10 transcript search status/clear, real chapters tab, line share and share-card entry", async () => {
  const now = Date.now();
  const library = {
    records: {
      "sub-1|g-1": {
        key: "sub-1|g-1",
        subId: "sub-1",
        guid: "g-1",
        show: "测试播客",
        title: "第一集",
        artwork: "",
        positionSec: 0,
        durationSec: 120,
        finished: false,
        updatedAt: now,
      },
    },
  };
  const app = await open(APP, {
    platform: "android",
    urlScheme: "myt://library",
    storage: {
      "myt.nsh.state.v2": minimalState({
        podcastSubscriptions: [
          sub("sub-1", "测试播客", [
            episode({
              guid: "g-1",
              chapters: [
                { startSec: 0, title: "开场" },
                { startSec: 4, title: "正题" },
              ],
            }),
          ]),
        ],
      }),
      "mt.nsh.android.library.v1": JSON.stringify(library),
      "mt.nsh.transcript": JSON.stringify(packWithLines()),
    },
  });

  // Start a real podcast episode so the transcript chapters tab can read its RSS chapters.
  await app.waitFor("id:android-library-page");
  await app.waitFor("id:lib-continue-card");
  await app.press("id:lib-continue-card");
  await app.waitFor("id:android-episode-page");
  await app.press("id:episode-play");
  await app.press("id:header-back");
  await app.waitFor("id:android-library-page");
  await app.press("id:android-library-me");
  await app.waitFor("id:android-me-transcript");
  await app.press("id:android-me-transcript");
  await app.waitFor("id:tr-tabs-toggle");
  await app.waitUntil(() => app.texts().join(" ").includes("Alpha beta"));

  // Open search from the more sheet; status is always visible like the old Android page.
  await app.press("id:tr-more");
  await app.waitFor("id:more-search");
  await app.press("id:more-search");
  await app.waitFor("id:tr-search-input");
  await app.waitFor("id:tr-search-status");
  expect(app.texts("id:tr-search-status").join(" ")).toBe("输入英文或中文关键词");

  await typeText(app, "tr-search-input", "beta");
  await app.waitUntil(() => app.texts("id:tr-search-status").join(" ").includes("共 2 句匹配"));
  expect(app.texts("id:tr-search-status").join(" ")).toContain("第 1 句");
  await app.waitFor("id:tr-search-clear");
  await app.press("id:tr-search-clear");
  await app.waitUntil(() => app.value("id:tr-search-input") === "");
  await app.waitUntil(() => app.texts("id:tr-search-status").join(" ").includes("输入英文或中文关键词"));

  await typeText(app, "tr-search-input", "zzz");
  await app.waitUntil(() => app.texts("id:tr-search-status").join(" ").includes("没有匹配「zzz」"));
  await app.press("id:tr-search-close");
  await app.waitUntil(() => app.viewStyle("id:tr-search-input") === null);

  // Sentence operations are reachable from More ("当前句操作") and expose per-sentence share.
  await app.press("id:tr-more");
  await app.waitFor("id:more-line");
  await app.press("id:more-line");
  await app.waitFor("id:line-sheet-scroll");
  await app.waitFor("id:line-share");
  await app.press("id:line-share");
  await app.waitUntil(() => app.viewStyle("id:line-sheet-scroll") === null);

  // Real chapters from the currently playing podcast episode's RSS chapters.
  await app.press("id:tr-tabs-toggle");
  await app.waitFor("id:tr-tab-series");
  await app.press("id:tr-tab-series");
  await app.waitFor("id:tr-chapter-0");
  await app.waitFor("id:tr-chapter-1");
  const seriesText = app.texts().join(" ");
  expect(seriesText).toContain("开场");
  expect(seriesText).toContain("正题");
  await app.press("id:tr-chapter-1");
  await app.waitUntil(() => app.viewStyle("id:tr-row-0") !== null);

  // Share card entry opens the real Android share page.
  await app.press("id:tr-more");
  await app.waitFor("id:more-share-card");
  await app.press("id:more-share-card");
  await app.waitUntil(() => app.texts().join(" ").includes("分享文案"));
});

test("round10 intensive entry guards an empty transcript and step 3 clears blind mode with reset feedback", async () => {
  const empty = await open(EMPTY_TRANSCRIPT_ENTRY, { platform: "android" });
  await openTranscriptFromMe(empty);
  await empty.waitFor("id:tr-empty");
  await empty.press("id:tr-more");
  await empty.waitFor("id:more-intensive");
  await empty.press("id:more-intensive");
  await empty.waitUntil(() => empty.texts().join(" ").includes("先播放一集，载入文字稿后再用精听四步。"));
  expect(empty.viewStyle("id:intensive-panel")).toBeNull();

  const app = await open(APP, {
    platform: "android",
    storage: { "mt.nsh.transcript": JSON.stringify(packWithLines()) },
  });
  await openTranscriptFromMe(app);
  await app.waitUntil(() => app.texts().join(" ").includes("Alpha beta"));
  await app.press("id:tr-more");
  await app.waitFor("id:more-intensive");
  await app.press("id:more-intensive");
  await app.waitFor("id:intensive-panel");
  await app.press("id:intensive-step-0");
  await app.waitFor("id:intensive-blind-hint");
  // Jumping straight to 复述 must also lift blind mode (old NotesController step 3 behaviour).
  await app.press("id:intensive-step-3");
  await app.waitUntil(() => app.viewStyle("id:intensive-blind-hint") === null);

  await app.press("id:intensive-reset");
  await app.waitUntil(() => app.texts().join(" ").includes("这集的精听进度已清空。"));
  expect(app.value("id:intensive-note-input") || "").toBe("");
  expect(app.texts().join(" ")).toContain("0/4");
});

test("round10 ASR panel detects engine, shows failure and retries the same audio to completion", async () => {
  const pickedFiles = [
    { name: "retry.wav", base64: "AQIDBA==", size: 4, mime: "audio/wav", tooLarge: false },
  ];
  let starts = 0;
  const app = await open(EMPTY_TRANSCRIPT_ENTRY, {
    platform: "android",
    host: {
      handlers: {
        "myt.android.files.pick": () => ({ files: pickedFiles }),
        "myt.android.asr.status": () => ({ ok: true, backend: "android-speech", version: "test" }),
        "myt.android.asr.start": () => {
          starts += 1;
          if (starts === 1) return { ok: false, errorCode: "engine_unavailable", error: "模拟转写失败" };
          return { ok: true, jobId: "job-1" };
        },
        "myt.android.asr.poll": () => ({
          jobId: "job-1",
          state: "done",
          phase: "done",
          pct: 100,
          atSecs: 2,
          durationSecs: 2,
          segments: [{ t: 0, end: 2, text: "Retry works" }],
          model: "small.en",
          language: "en",
        }),
        "myt.android.asr.cancel": () => ({ ok: true, cancelled: true }),
      },
    },
  });
  await openTranscriptFromMe(app);
  await app.waitFor("id:tr-empty");
  await app.press("id:tr-empty-asr");
  await app.waitFor("id:android-sheet");
  await app.waitFor("id:asr-pick-audio");
  await app.waitFor("id:asr-redetect");
  await app.waitUntil(() => app.texts("id:asr-engine-status").join(" ").includes("已就绪"));
  await app.press("id:asr-pick-audio");
  await app.waitUntil(() => app.texts("id:asr-error").join(" ").includes("模拟转写失败"));
  await app.waitFor("id:asr-retry");
  await app.press("id:asr-retry");
  await app.waitUntil(() => app.viewStyle("id:android-sheet") === null);
  await app.waitUntil(() => app.texts().join(" ").includes("Retry works"));
  expect(starts).toBe(2);
});

test("round10 word sheet exposes form hint + web dictionary and updates saved vocab meaning", async () => {
  const now = Date.now();
  const study = {
    vocab: [
      {
        word: "running",
        phonetic: "",
        meaning: "旧的释义",
        example: "",
        example_zh: "",
        source: "手动",
        at: now,
        status: "learning",
        ease: 2.5,
        interval: 0,
        reps: 0,
        lapses: 0,
        due: now,
        last_review: 0,
        start: 0,
        end: 0,
        episode_id: "",
        show_slug: "",
        episode_title: "",
        root_breakdown: "",
        root_meaning: "",
        same_root: [],
        memory_hook: "",
      },
    ],
    status: { running: "learning" },
  };
  const app = await open(APP, {
    platform: "android",
    storage: {
      "mt.nsh.transcript": JSON.stringify(packWithLines("第一集", "测试播客", "Running keeps us healthy")),
      "mt.nsh.study": JSON.stringify(study),
    },
  });
  await openTranscriptFromMe(app);
  await app.waitUntil(() => app.texts().join(" ").includes("Running"));
  await app.press("id:tr-more");
  await app.waitFor("id:more-lookup");
  await app.press("id:more-lookup");
  await app.waitFor("id:tr-word-0-0");
  await app.press("id:tr-word-0-0");
  await app.waitFor("id:word-sheet-scroll");
  await app.waitFor("id:word-form-hint");
  expect(app.texts("id:word-form-hint").join(" ")).toContain("-ing");
  await app.waitFor("id:word-web-dict");
  await app.waitFor("id:word-meaning-input");
  await typeText(app, "word-meaning-input", "被修改");
  expect(app.value("id:word-meaning-input")).toContain("被修改");
  await app.press("id:word-save");
  await app.waitUntil(() => app.texts().join(" ").includes("已更新释义"));
});
