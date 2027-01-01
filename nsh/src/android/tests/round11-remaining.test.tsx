// Round 11 remaining gaps: study cards, features sheet, notes external tabs, word hints,
// transcript time bar / live session integration and drag preview state.
import { expect, open, test } from "nsh/test";
import { fallbackMeaning, parseDictionary } from "../../transcript/word";
import { pickStudyCards } from "../study/cards";
import type { Doc } from "../../transcript/document";

const APP = "../../../App.tsx";
const FIXTURE = "./fixtures/round11-pages-fixture.tsx";

async function openMe(app: any): Promise<void> {
  await app.waitFor("id:android-topbar-me");
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-stats");
}

function cue(t: number, en: string, zh = ""): Doc["cues"][number] {
  return { t, end: t + 5, en, zh, words: [], speaker: null };
}

function packWithDual() {
  return {
    version: 1,
    meta: { title: "卡片集", show: "测试节目", date: "2027-01-01" },
    doc: {
      audio_secs: 80,
      speakers: [],
      speaker_inferred: false,
      cues: [
        cue(0, "First card alpha", "第一张卡片"),
        cue(12, "Second card beta", "第二张卡片"),
        cue(24, "Third card gamma", "第三张卡片"),
        cue(36, "Fourth card delta", "第四张卡片"),
        cue(48, "Fifth card epsilon", "第五张卡片"),
      ],
    },
    savedAt: Date.now(),
  };
}

test("round11 word form hints follow legacy fallbackMeaning rules", () => {
  expect(fallbackMeaning("")).toBe("");
  expect(fallbackMeaning("running")).toContain("疑似 -ing 形式");
  expect(fallbackMeaning("ing")).toBe("");
  expect(fallbackMeaning("played")).toContain("疑似 -ed 过去式/过去分词形式");
  expect(fallbackMeaning("books")).toContain("疑似复数或第三人称单数形式");
  expect(fallbackMeaning("class")).toBe("");
  expect(fallbackMeaning("quickly")).toContain("疑似 -ly 副词形式");
  expect(fallbackMeaning("desk")).toBe("");
  const entry = parseDictionary(
    "running",
    JSON.stringify([{ word: "running", phonetic: "rʌnɪŋ", meanings: [{ partOfSpeech: "verb", definitions: [{ definition: "跑" }] }] }]),
  );
  expect(entry.hint).toContain("疑似 -ing 形式");
  expect(entry.senses[0].defs[0]).toBe("跑");
});

test("round11 study card picker evenly picks 4 dual-language lines and falls back when fewer", () => {
  const five = packWithDual().doc.cues;
  const cards = pickStudyCards(five, 4);
  expect(cards.map((c) => c.index)).toEqual([0, 1, 3, 4]);
  expect(cards[0].en).toBe("First card alpha");
  expect(cards[3].en).toBe("Fifth card epsilon");
  // Only dual-language lines are usable.
  const partial = [cue(0, "only en"), cue(2, "both", "都有"), cue(4, "only zh", "只有中"), cue(6, "第三句", "第三句"), cue(8, "第四句", "第四句")];
  expect(pickStudyCards(partial, 4).map((c) => c.index)).toEqual([1, 2, 3, 4]);
  expect(pickStudyCards([cue(0, "en only")], 4)).toEqual([]);
  expect(pickStudyCards(five, 0)).toEqual([]);
});

test("round11 Me notes entries open Notes on the requested initial tab", async () => {
  const app = await open(APP, { platform: "android" });
  await openMe(app);
  // Summary row keeps the legacy default (bookmarks).
  await app.press("id:android-me-notes");
  await app.waitFor("id:android-notes-page");
  await app.waitFor("id:notes-tab-bookmarks");
  await app.waitUntil(() => app.accessibility("id:notes-tab-bookmarks")?.selected === true);
  await app.press("id:header-back");
  await app.waitFor("id:android-me-stats");

  await app.press("id:android-me-excerpts");
  await app.waitFor("id:android-notes-page");
  await app.waitUntil(() => app.accessibility("id:notes-tab-excerpts")?.selected === true);
  await app.press("id:header-back");
  await app.waitFor("id:android-me-stats");

  await app.press("id:android-me-bookmarks");
  await app.waitFor("id:android-notes-page");
  await app.waitUntil(() => app.accessibility("id:notes-tab-bookmarks")?.selected === true);
  await app.press("id:header-back");
  await app.waitFor("id:android-me-stats");

  await app.press("id:android-me-notes-tab");
  await app.waitFor("id:android-notes-page");
  await app.waitUntil(() => app.accessibility("id:notes-tab-notes")?.selected === true);
});

test("round11 study cards page renders 4 picked cards; settings toggle hides cards entry", async () => {
  const app = await open(APP, {
    platform: "android",
    storage: { "mt.nsh.transcript": JSON.stringify(packWithDual()) },
  });
  await openMe(app);
  await app.waitFor("id:android-me-cards");
  await app.press("id:android-me-cards");
  await app.waitFor("id:android-cards-page");
  await app.waitFor("id:card-3");
  expect(app.texts("id:cards-head").join(" ")).toContain("卡片集");
  expect(app.texts("id:card-0").join(" ")).toContain("First card alpha");
  expect(app.texts("id:card-0").join(" ")).toContain("第一张卡片");
  expect(app.texts("id:card-3").join(" ")).toContain("Fifth card epsilon");
  expect(app.shows("id:card-4")).toBe(false);
  await app.press("id:header-back");
  await app.waitFor("id:android-me-stats");

  // Settings toggle: turning off removes Me cards entry (legacy cardsEnabled gating).
  await app.press("id:android-me-settings");
  await app.waitFor("id:android-settings-cards");
  await app.press("id:android-settings-cards");
  await app.waitUntil(() => app.accessibility("id:android-settings-cards")?.checked === "false");
  await app.press("id:header-back");
  await app.waitFor("id:android-me-stats");
  await app.waitUntil(() => app.shows("id:android-me-cards") === false);
  // Re-enable so later state is not left disabled for other tests in this isolated app instance.
  await app.press("id:android-me-settings");
  await app.waitFor("id:android-settings-cards");
  await app.press("id:android-settings-cards");
  await app.waitUntil(() => app.accessibility("id:android-settings-cards")?.checked === "true");
});

test("round11 features page exposes shortcuts backed by real routes and sleep toggle", async () => {
  const app = await open(APP, { platform: "android" });
  await openMe(app);
  await app.waitFor("id:android-me-features");
  await app.press("id:android-me-features");
  await app.waitFor("id:android-features-page");
  await app.waitFor("id:features-queue");
  await app.waitFor("id:features-open-player");
  await app.waitFor("id:features-open-notes");
  expect(app.texts("id:features-sleep").join(" ")).toContain("睡眠定时");
  await app.press("id:features-sleep");
  await app.waitUntil(() => app.texts("id:features-sleep").join(" ").includes("定时"));
  expect(app.texts("id:features-sleep").join(" ")).not.toContain("睡眠定时");
  await app.press("id:features-sleep");
  await app.waitUntil(() => app.texts("id:features-sleep").join(" ").includes("睡眠定时"));

  await app.press("id:features-open-notes");
  await app.waitFor("id:android-notes-page");
  await app.press("id:header-back");
  await app.waitFor("id:android-me-stats");
});

test("round11 desktop AI page: local empty-retrieval guard and abort on query edit", async () => {
  const CHAT = "POST https://api.openai.com/v1/chat/completions";
  const T0 = new Date("2027-01-01T00:00:00Z");
  const READY_STORAGE = {
    "mt.nsh.ai.config": JSON.stringify({
      llm: { provider: "openai", endpoint: "https://api.openai.com/v1", key: "sk-test", model: "gpt-4o-mini" },
      translate: {},
      lang: "简体中文",
      studyTarget: "简体中文",
    }),
  };
  async function typeText(app: any, text: string) {
    for (const ch of Array.from(text)) await app.type("id:ai-ask-input", ch);
  }
  async function openDesktopAi(network: any) {
    const app = await open(APP, { platform: "windows", clock: { time: T0 }, storage: READY_STORAGE, network });
    await app.press("id:nav-me");
    await app.waitFor("id:row-ai");
    await app.press("id:row-ai");
    await app.waitFor("id:ai-overview-line");
    await app.press("id:ai-tab-ask");
    await app.waitFor("id:ai-ask-input");
    return app;
  }

  let calls = 0;
  const app = await openDesktopAi({
    [CHAT]: () => {
      calls += 1;
      return { body: { choices: [{ message: { content: "不应出现" } }] } };
    },
  });
  await typeText(app, "zzzz");
  await app.clock!.runFor(360);
  await app.waitFor("id:ai-ask-nomatch");
  expect(app.texts("id:ai-ask-nomatch")[0]).toBe("没有找到相关原话");
  await app.press("id:ai-ask-send");
  await app.waitFor("id:ai-ask-nohits");
  expect(app.texts("id:ai-ask-nohits")[0]).toBe("文字稿里没有检索到相关原话，换个关键词再试");
  expect(calls).toBe(0);
  expect(app.requests().length).toBe(0);
  app.dispose();

  let busyCalls = 0;
  const app2 = await openDesktopAi({
    [CHAT]: () => {
      busyCalls += 1;
      return { delay: 60000, body: { choices: [{ message: { content: "旧回答 [0:00]" } }] } };
    },
  });
  await typeText(app2, "深夜");
  await app2.press("id:ai-ask-send");
  await app2.waitFor("id:ai-ask-busy");
  expect(busyCalls).toBe(1);
  await app2.type("id:ai-ask-input", "吗");
  expect(app2.viewStyle("id:ai-ask-busy")).toBeNull();
  expect(app2.viewStyle("id:ai-ask-answer")).toBeNull();
  await app2.clock!.runFor(60500);
  expect(app2.viewStyle("id:ai-ask-answer")).toBeNull();
  expect(app2.viewStyle("id:ai-ask-error")).toBeNull();
  expect(busyCalls).toBe(1);
});

test("round11 transcript live session row, hidden study tools, live empty/error states and time bar", async () => {
  const app = await open(FIXTURE, { platform: "android" });
  await app.waitFor("id:round11-fixture");
  await app.press("id:fx-demo");
  await app.press("id:fx-live-follow");
  await app.waitFor("id:tr-live-row");
  await app.waitFor("id:tr-live-status");
  expect(app.texts("id:tr-live-status").join(" ")).toContain("字幕跟随");
  expect(app.texts("id:tr-live-notice").join(" ")).toContain("实时音频采集未接入");
  await app.waitFor("id:tr-timebar-slider");

  // Live mode hides search/lookup/intensive in More sheet.
  await app.press("id:tr-more");
  await app.waitFor("id:more-reload");
  expect(app.shows("id:more-search")).toBe(false);
  expect(app.shows("id:more-lookup")).toBe(false);
  expect(app.shows("id:more-intensive")).toBe(false);
  await app.press("id:android-sheet-close");

  // Empty transcript + live error / starting states show the legacy messages and retry action.
  await app.press("id:fx-live-error-empty");
  await app.waitFor("id:tr-live-empty");
  expect(app.texts("id:tr-live-empty").join(" ")).toBe("实时识别不可用");
  await app.waitFor("id:tr-live-retry");
  await app.press("id:fx-live-starting");
  await app.waitUntil(() => app.texts("id:tr-live-empty").join(" ").includes("实时识别中"));

  // Stopping live returns to normal tools and enables the real time bar slider.
  await app.press("id:fx-live-off");
  await app.waitUntil(() => app.viewStyle("id:tr-live-row") === null);
  await app.waitFor("id:tr-timebar");
  await app.waitFor("id:tr-timebar-slider");
  expect(app.accessibility("id:tr-timebar-slider")?.disabled !== true).toBe(true);
  await app.press("id:tr-more");
  await app.waitFor("id:more-search");
  expect(app.shows("id:more-search")).toBe(true);
});
