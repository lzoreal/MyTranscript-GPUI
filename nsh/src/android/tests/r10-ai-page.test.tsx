// Round 10 workflow 1: Android AI cancellation / debounce regressions.
// - Empty local retrieval shows the old Android notice and never calls the model.
// - Debounced local retrieval coalesces rapid typing, immediate search cancels the timer.
// - Editing the query / switching episode / leaving the page aborts the in-flight request.
import { expect, open, test } from "nsh/test";

const FIXTURE = "./r9-ai-page-fixture.tsx";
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

function chatBody(content: string): any {
  return { choices: [{ message: { content } }] };
}

function openFixture(network: any = {}, storage: any = READY_STORAGE) {
  return open(FIXTURE, {
    platform: "android",
    clock: { time: T0 },
    storage,
    network,
  });
}

/** The controlled PillInput keeps one settled keystroke per call; type character by character. */
async function typeText(app: any, id: string, text: string) {
  for (const ch of Array.from(text)) await app.type(id, ch);
}

test("r10 ai page: empty retrieval shows the notice and makes no model request", async () => {
  let calls = 0;
  const network = {
    [CHAT]: () => {
      calls += 1;
      return { body: chatBody("不应出现") };
    },
  };
  const app = await openFixture(network);
  await app.waitFor("id:android-ai-page");
  await app.press("fixture-switch-a");
  await app.waitUntil(() => app.texts("id:ai-overview-line")[0] === "Alpha first line about vision");
  await app.press("id:ai-tab-ask");
  await app.waitFor("id:ai-ask-input");

  // Debounced local retrieval reports no match without touching the model.
  await typeText(app, "id:ai-ask-input", "zzzz");
  await app.clock!.runFor(360);
  await app.waitFor("id:ai-ask-nomatch");
  expect(app.texts("id:ai-ask-nomatch")[0]).toBe("没有找到相关原话");
  expect(calls).toBe(0);

  // Submitting asks the model only if there is context; here it must stay local.
  await app.press("id:ai-ask-send");
  await app.waitFor("id:ai-ask-nohits");
  expect(app.texts("id:ai-ask-nohits")[0]).toBe("文字稿里没有检索到相关原话，换个关键词再试");
  expect(app.viewStyle("id:ai-ask-answer")).toBeNull();
  expect(app.viewStyle("id:ai-ask-error")).toBeNull();
  expect(app.viewStyle("id:ai-ask-retry")).toBeNull();
  expect(app.viewStyle("id:ai-ask-busy")).toBeNull();
  expect(calls).toBe(0);
  expect(app.requests().length).toBe(0);
  app.dispose();
});

test("r10 ai page: ask retrieval debounces typing and the immediate search cancels the timer", async () => {
  const network = {
    [CHAT]: () => ({ body: chatBody("不应出现") }),
  };
  const app = await openFixture(network);
  await app.waitFor("id:android-ai-page");
  await app.press("fixture-switch-a");
  await app.waitUntil(() => app.texts("id:ai-overview-line")[0] === "Alpha first line about vision");
  await app.press("id:ai-tab-ask");
  await app.waitFor("id:ai-ask-input");

  // Typing does not search immediately; the first query's timer is restarted by the next edit.
  await typeText(app, "id:ai-ask-input", "Beta");
  await app.clock!.runFor(200);
  expect(app.viewStyle("id:ai-ask-nomatch")).toBeNull();
  expect(app.viewStyle("id:ai-ask-hits")).toBeNull();
  await typeText(app, "id:ai-ask-input", ",Alpha");
  expect(app.value("id:ai-ask-input")).toBe("Beta,Alpha");
  // At t=360 the cancelled Beta timer would have fired (350ms); the restarted one
  // (200+350ms) has not, so neither its no-match nor the new hits are showing yet.
  await app.clock!.runFor(160);
  expect(app.viewStyle("id:ai-ask-nomatch")).toBeNull();
  expect(app.viewStyle("id:ai-ask-hits")).toBeNull();
  await app.clock!.runFor(200);
  expect(app.texts()).toContain("命中 2 条");
  expect(app.viewStyle("id:ai-ask-hits")).not.toBeNull();
  expect(app.texts("id:ai-ask-hits").join(" ")).toContain("命中 2 条");
  expect(app.texts("id:ai-ask-hit-0").join(" ")).toContain("Alpha");

  // "检索原话" runs right away and drops the pending debounce.
  await app.press("fixture-switch-b");
  await app.waitUntil(() => app.value("id:ai-ask-input") === "");
  await typeText(app, "id:ai-ask-input", "Beta");
  expect(app.value("id:ai-ask-input")).toBe("Beta");
  await app.press("id:ai-ask-search");
  expect(app.texts()).toContain("命中 2 条");
  await app.waitFor("id:ai-ask-hits");
  expect(app.texts("id:ai-ask-hit-0").join(" ")).toContain("Beta first line about focus");
  await app.clock!.runFor(500);
  expect(app.viewStyle("id:ai-ask-hits")).not.toBeNull();
  expect(app.texts("id:ai-ask-hits").join(" ")).toContain("命中 2 条");
  app.dispose();
});

test("r10 ai page: editing the query aborts the in-flight ask and drops the late reply", async () => {
  let calls = 0;
  const network = {
    [CHAT]: () => {
      calls += 1;
      if (calls === 1) return { delay: 60000, body: chatBody("旧回答 [0:02]") };
      return { body: chatBody("新回答 [0:02]") };
    },
  };
  const app = await openFixture(network);
  await app.waitFor("id:android-ai-page");
  await app.waitFor("id:ai-overview-line");
  await app.press("id:ai-tab-ask");
  await app.waitFor("id:ai-ask-input");
  await typeText(app, "id:ai-ask-input", "夜航");
  await app.press("id:ai-ask-send");
  await app.waitFor("id:ai-ask-busy");
  expect(calls).toBe(1);

  // Typing another character cancels the active answer immediately (old Android onAskQueryChange).
  await app.type("id:ai-ask-input", "吗");
  expect(app.value("id:ai-ask-input")).toBe("夜航吗");
  expect(app.viewStyle("id:ai-ask-busy")).toBeNull();
  expect(app.viewStyle("id:ai-ask-answer")).toBeNull();
  expect(app.viewStyle("id:ai-ask-error")).toBeNull();

  // Even after the aborted request's original delay elapses, the old answer never lands.
  await app.clock!.runFor(61000);
  expect(app.viewStyle("id:ai-ask-answer")).toBeNull();
  expect(app.viewStyle("id:ai-ask-error")).toBeNull();
  expect(app.viewStyle("id:ai-ask-busy")).toBeNull();
  expect(calls).toBe(1);

  // The page is not stuck: asking again after editing still works.
  await app.press("id:ai-ask-send");
  await app.waitUntil(() => app.viewStyle("id:ai-ask-answer") !== null);
  expect(app.texts("id:ai-ask-answer").join(" ")).toContain("新回答");
  expect(calls).toBe(2);
  app.dispose();
});

test("r10 ai page: leaving the page aborts the in-flight ask and re-entry stays clean", async () => {
  let calls = 0;
  const network = {
    [CHAT]: () => {
      calls += 1;
      if (calls === 1) return { delay: 60000, body: chatBody("离开前的旧回答 [0:02]") };
      return { body: chatBody("回来后回答 [0:02]") };
    },
  };
  const app = await openFixture(network);
  await app.waitFor("id:android-ai-page");
  await app.waitFor("id:ai-overview-line");
  await app.press("id:ai-tab-ask");
  await app.waitFor("id:ai-ask-input");
  await typeText(app, "id:ai-ask-input", "夜航");
  await app.press("id:ai-ask-send");
  await app.waitFor("id:ai-ask-busy");
  expect(calls).toBe(1);

  // Unmounting the AI page must abort the request instead of letting it finish in the background.
  await app.press("fixture-leave");
  await app.waitFor("id:android-ai-settings-page");
  await app.clock!.runFor(61000);
  await app.press("id:header-back");
  await app.waitFor("id:android-ai-page");
  await app.waitFor("id:ai-overview-line");
  expect(app.accessibility("id:ai-tab-overview")!.selected).toBe(true);
  expect(app.texts("id:ai-overview-source")[0]).toBe("本地提炼");

  await app.press("id:ai-tab-ask");
  await app.waitFor("id:ai-ask-input");
  expect(app.value("id:ai-ask-input")).toBe("");
  expect(app.viewStyle("id:ai-ask-busy")).toBeNull();
  expect(app.viewStyle("id:ai-ask-answer")).toBeNull();
  expect(app.viewStyle("id:ai-ask-error")).toBeNull();
  expect(calls).toBe(1);

  await typeText(app, "id:ai-ask-input", "夜航");
  await app.press("id:ai-ask-send");
  await app.waitUntil(() => app.viewStyle("id:ai-ask-answer") !== null);
  expect(app.texts("id:ai-ask-answer").join(" ")).toContain("回来后回答");
  expect(app.texts("id:ai-ask-answer").join(" ")).not.toContain("离开前");
  expect(calls).toBe(2);
  app.dispose();
});

test("r10 ai page: switching episodes aborts the in-flight ask before starting the next one", async () => {
  let calls = 0;
  const network = {
    [CHAT]: () => {
      calls += 1;
      if (calls === 1) return { delay: 60000, body: chatBody("第一集的旧回答 [0:00]") };
      return { body: chatBody("第二集回答 [0:00]") };
    },
  };
  const app = await openFixture(network);
  await app.waitFor("id:android-ai-page");
  await app.press("fixture-switch-a");
  await app.waitUntil(() => app.texts("id:ai-overview-line")[0] === "Alpha first line about vision");
  await app.press("id:ai-tab-ask");
  await app.waitFor("id:ai-ask-input");
  await typeText(app, "id:ai-ask-input", "Alpha");
  await app.press("id:ai-ask-send");
  await app.waitFor("id:ai-ask-busy");
  expect(calls).toBe(1);

  await app.press("fixture-switch-b");
  await app.waitUntil(() => app.value("id:ai-ask-input") === "");
  expect(app.viewStyle("id:ai-ask-busy")).toBeNull();

  await typeText(app, "id:ai-ask-input", "Beta");
  await app.press("id:ai-ask-send");
  await app.waitUntil(() => app.viewStyle("id:ai-ask-answer") !== null);
  expect(app.texts("id:ai-ask-answer").join(" ")).toContain("第二集回答");
  expect(calls).toBe(2);
  await app.clock!.runFor(61000);
  expect(app.texts("id:ai-ask-answer").join(" ")).toContain("第二集回答");
  expect(app.texts("id:ai-ask-answer").join(" ")).not.toContain("第一集");
  app.dispose();
});
