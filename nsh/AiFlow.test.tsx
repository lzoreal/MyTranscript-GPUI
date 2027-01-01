import { expect, open, test } from "nsh/test";

test("AI assistant: local overview, mindmap and unconfigured ask state", async () => {
  const app = await open("./App.tsx", { platform: "windows" });
  await app.press("id:nav-me");
  await app.waitFor("id:row-ai");
  await app.press("id:row-ai");
  await app.waitFor("id:ai-overview-line");
  expect(app.texts("id:ai-overview-source")[0]).toBe("本地提炼");
  expect(app.texts("id:ai-overview-line")[0].length).toBeGreaterThan(0);

  await app.press("id:ai-tab-mindmap");
  await app.waitFor("id:ai-mindmap-title");
  expect(app.viewStyle("id:ai-mindmap-branch-0")).not.toBeNull();

  await app.press("id:ai-tab-ask");
  await app.waitFor("id:ai-ask-unconfigured");
  expect(app.texts()).toContain("未配置 AI 模型");

  await app.press("id:ai-ask-open-settings");
  await app.waitFor("id:ai-settings-save");
  await app.type("id:ai-settings-key", "sk-test-key");
  await app.press("id:ai-settings-save");
  await app.waitFor("text:已保存");
  expect(app.texts()).toContain("已保存");
});

test("AI library: empty state without real transcripts and entry to transcript page", async () => {
  const app = await open("./App.tsx", { platform: "windows" });
  await app.press("id:nav-me");
  await app.waitFor("id:row-ai");
  await app.press("id:row-ai");
  await app.waitFor("id:ai-tab-library");
  await app.press("id:ai-tab-library");
  await app.waitFor("id:ai-lib-empty");
  expect(app.texts()).toContain("资料库还没有转写");
  await app.press("id:ai-lib-open-transcript");
  await app.waitFor("id:transcript-title");
  expect(app.texts("id:transcript-title")[0]).toBe("夜航");
});

test("smart rules page: list, toggle, priority and applied effect controls", async () => {
  const app = await open("./App.tsx", { platform: "windows" });
  await app.press("id:nav-me");
  await app.waitFor("id:row-rules");
  await app.press("id:row-rules");
  await app.waitFor("id:rule-row-0");
  expect(app.texts("id:rule-name-0")[0]).toBe("最近未听");
  expect(app.texts("id:rule-summary-0")[0]).toContain("近 30 天");
  expect(app.texts("id:rule-applied-0")[0]).toContain("命中");
  await app.press("id:rule-down-0");
  expect(app.texts("id:rule-name-0")[0]).toBe("短集优先");
  await app.press("id:rule-toggle-0");
  expect(app.texts("id:rule-off-0")[0]).toBe("未启用");
  await app.press("id:rule-sort-1");
  expect(app.texts("id:rule-summary-1")[0]).toContain("最早优先");
  await app.press("id:rules-add");
  await app.waitFor("id:rule-row-2");
  expect(app.texts("id:rule-name-2")[0]).toBe("规则 3");
});

test("AI settings page shows persisted config loaded after bootstrap", async () => {
  const app = await open("./App.tsx", {
    platform: "windows",
    storage: {
      "mt.nsh.ai.config": JSON.stringify({
        llm: { provider: "deepseek", endpoint: "https://api.deepseek.com/v1", key: "sk-seeded", model: "deepseek-chat" },
        translate: {},
        lang: "简体中文",
        studyTarget: "简体中文",
      }),
    },
  });
  await app.press("id:nav-me");
  await app.waitFor("id:row-ai-settings");
  await app.press("id:row-ai-settings");
  await app.waitFor("id:ai-settings-key");
  expect(app.value("id:ai-settings-key")).toBe("sk-seeded");
  expect(app.value("id:ai-settings-model")).toBe("deepseek-chat");
  expect(app.accessibility("id:ai-settings-provider-deepseek")?.selected).toBe(true);
});

test("transcript & share card pages: stats, export actions and preview", async () => {
  const app = await open("./App.tsx", { platform: "windows" });
  await app.press("id:nav-me");
  await app.waitFor("id:row-transcript");
  await app.press("id:row-transcript");
  await app.waitFor("id:transcript-stats");
  expect(app.texts("id:transcript-stats")[0]).toContain("6 句");
  expect(app.texts("id:transcript-title")[0]).toBe("夜航");
  expect(app.viewStyle("id:transcript-row-0")).not.toBeNull();
  expect(app.viewStyle("id:transcript-pick-file")).not.toBeNull();
  expect(app.viewStyle("id:transcript-speakers")).not.toBeNull();
  await app.type("id:speaker-input-0", "阿杰");
  await app.submit("id:speaker-input-0");
  expect(app.texts("id:transcript-speaker-0")[0]).toBe("主持人阿杰");

  await app.press("id:transcript-copy-srt");
  await app.press("id:transcript-copy-text");
  await app.press("id:transcript-share");
  await app.waitFor("id:share-preview");
  expect(app.texts()).toContain("分享卡片");
  expect(app.texts("id:share-meta")[0]).toContain("MyTranscript Studio");
  await app.press("id:share-kind-quote");
  await app.waitFor("id:share-save-svg");
  expect(app.viewStyle("id:share-copy-text")).not.toBeNull();
  await app.press("id:share-save-png");
  await app.waitFor("id:share-png-note");
  expect(app.texts("id:share-png-note")[0]).toContain("SVG");
});

test("study page: add vocab, practice and CSV action", async () => {
  const app = await open("./App.tsx", { platform: "windows" });
  await app.press("id:nav-me");
  await app.waitFor("id:row-study");
  await app.press("id:row-study");
  await app.waitFor("id:study-word-input");
  await app.type("id:study-word-input", "resilient");
  expect(app.value("id:study-word-input")).toBe("resilient");
  await app.press("id:study-word-add");
  await app.waitFor("id:study-vocab-resilient");
  expect(app.texts("id:study-stats")[0]).toContain("生词 1");
  expect(app.viewStyle("id:study-due-word")).not.toBeNull();
  expect(app.viewStyle("id:study-export-kb")).not.toBeNull();
  await app.press("id:study-vocab-open-resilient");
  await app.waitFor("id:word-panel-title");
  expect(app.texts("id:word-panel-title")[0]).toBe("resilient");
  await app.press("id:word-panel-close");

  await app.press("id:study-tab-practice");
  await app.waitFor("id:study-practice-cloze");
  expect(app.viewStyle("id:study-practice-input")).not.toBeNull();
  await app.type("id:study-practice-input", "wrong-answer");
  await app.press("id:study-practice-check");
  await app.waitFor("text:再试一次");
  await app.press("id:study-practice-next");
  await app.type("id:study-dictation-input", "a");
  await app.press("id:study-dictation-check");
  await app.waitFor("id:study-dictation-result");

  await app.press("id:study-tab-excerpts");
  await app.waitFor("id:study-excerpt-empty");
});

test("year review uses labelled sample data and exposes copy actions", async () => {
  const app = await open("./App.tsx", { platform: "windows" });
  await app.press("id:nav-me");
  await app.waitFor("id:row-year-end");
  await app.press("id:row-year-end");
  await app.waitFor("id:year-summary");
  expect(app.texts("id:year-sample")[0]).toBe("示例数据");
  expect(app.texts("id:year-title")[0]).toContain("2026");
  expect(app.texts("id:year-summary")[0]).toContain("2026");
  expect(app.viewStyle("id:year-months")).not.toBeNull();
  await app.press("id:year-copy-share");
  await app.press("id:year-copy-md");
  expect(app.texts()).toContain("年度回顾");
});

test("player transcript wires excerpt capture into study excerpts", async () => {
  const app = await open("./App.tsx", { platform: "windows" });
  await app.press("id:hero-play");
  await app.waitFor("id:player-title");
  await app.press("id:player-tab-transcript");
  await app.waitFor("id:transcript-line-0");
  expect(app.viewStyle("id:transcript-open-ai")).not.toBeNull();
  expect(app.viewStyle("id:transcript-open-study")).not.toBeNull();
  await app.waitFor("id:ad-summary");
  expect(app.texts("id:ad-summary")[0]).toBe("未检测到广告");
  expect(app.viewStyle("id:transcript-ad-tag-0")).toBeNull();
  expect(app.viewStyle("id:ad-level")).toBeNull();
  await app.press("id:ad-toggle-auto");
  await app.waitFor("id:ad-level");
  expect(app.texts("id:ad-level")[0]).toBe("仅广告");
  await app.press("id:ad-toggle-auto");
  expect(app.viewStyle("id:ad-level")).toBeNull();
  await app.press("id:ad-toggle-mark");
  await app.press("id:transcript-excerpt-0");
  expect(app.viewStyle("id:transcript-excerpt-1")).not.toBeNull();

  await app.press("id:header-back");
  await app.waitFor("id:mini-player");
  await app.press("id:nav-me");
  await app.waitFor("id:row-study");
  expect(app.texts("id:row-study")[0]).toContain("1 摘录");
  await app.press("id:row-study");
  await app.press("id:study-tab-excerpts");
  await app.waitFor("text:摘录 1 条");
  expect(app.texts()).toContain("摘录 1 条");
});
