// Round 9 workflow 1: Android AI assistant page episode scoping, stale request guards and
// empty / unconfigured / loading / error / retry states.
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

test("r9 ai page: episode switch clears ask state and a late answer cannot overwrite the new episode", async () => {
  let calls = 0;
  const network = {
    [CHAT]: () => {
      calls += 1;
      if (calls === 1) return { delay: 60000, body: chatBody("旧单集的晚到回答 [0:02]") };
      return { body: chatBody("新单集回答 [0:06]") };
    },
  };
  const app = await openFixture(network);
  await app.waitFor("id:android-ai-page");
  await app.waitFor("id:ai-overview-line");

  await app.press("id:ai-tab-ask");
  await app.waitFor("id:ai-ask-input");
  for (const ch of ["夜", "航"]) await app.type("id:ai-ask-input", ch);
  await app.press("id:ai-ask-send");
  await app.waitFor("id:ai-ask-busy");
  expect(app.texts("id:ai-ask-busy")[0]).toBe("正在组织回答…");
  expect(app.viewStyle("id:ai-ask-answer")).toBeNull();
  expect(app.value("id:ai-ask-input")).toBe("夜航");
  expect(calls).toBe(1);

  // Episode changes while the first request is still in flight.
  await app.press("fixture-switch-b");
  await app.waitUntil(() => app.value("id:ai-ask-input") === "");
  expect(app.viewStyle("id:ai-ask-busy")).toBeNull();
  expect(app.viewStyle("id:ai-ask-answer")).toBeNull();
  expect(app.viewStyle("id:ai-ask-error")).toBeNull();
  expect(app.accessibility("id:ai-tab-ask")!.selected).toBe(true);

  // New episode asks successfully while the old request is still pending.
  for (const ch of ["B", "e", "t", "a"]) await app.type("id:ai-ask-input", ch);
  await app.press("id:ai-ask-send");
  await app.waitUntil(() => app.viewStyle("id:ai-ask-answer") !== null);
  expect(app.texts("id:ai-ask-answer").join(" ")).toContain("新单集回答");
  expect(app.texts("id:ai-ask-answer").join(" ")).not.toContain("旧单集");
  expect(calls).toBe(2);

  // The old response arrives after the new one: it must be ignored.
  await app.clock!.runFor(61000);
  expect(app.texts("id:ai-ask-answer").join(" ")).toContain("新单集回答");
  expect(app.texts("id:ai-ask-answer").join(" ")).not.toContain("旧单集");
  expect(app.viewStyle("id:ai-ask-busy")).toBeNull();

  // Same episode id but a replaced transcript document also clears ask state.
  await app.press("fixture-switch-b2");
  await app.waitUntil(() => app.value("id:ai-ask-input") === "");
  expect(app.viewStyle("id:ai-ask-answer")).toBeNull();
  expect(app.viewStyle("id:ai-ask-error")).toBeNull();
  expect(calls).toBe(2);
  app.dispose();
});

test("r9 ai page: overview state resets on episode and document change and ignores a late overview", async () => {
  let calls = 0;
  const overview = (line: string) => JSON.stringify({ one_line: line, points: [{ at: "0:00", text: "要点" }], mentions: [] });
  const network = {
    [CHAT]: () => {
      calls += 1;
      if (calls === 1) return { delay: 60000, body: chatBody(overview("旧集概览")) };
      return { body: chatBody(overview("新集概览")) };
    },
  };
  const app = await openFixture(network);
  await app.waitFor("id:android-ai-page");
  await app.waitFor("id:ai-overview-generate");
  await app.waitFor("id:ai-overview-line");
  expect(app.texts("id:ai-overview-source")[0]).toBe("本地提炼");

  await app.press("id:ai-overview-generate");
  await app.waitFor("id:ai-overview-busy");
  expect(app.texts("id:ai-overview-busy")[0]).toBe("正在生成概览…");
  expect(calls).toBe(1);

  await app.press("fixture-switch-a");
  await app.waitUntil(() => app.texts("id:ai-overview-line")[0] === "Alpha first line about vision");
  expect(app.texts("id:ai-overview-source")[0]).toBe("本地提炼");
  expect(app.viewStyle("id:ai-overview-busy")).toBeNull();

  // Late overview for the previous episode must not replace the local overview of the new one.
  await app.clock!.runFor(61000);
  expect(app.texts("id:ai-overview-source")[0]).toBe("本地提炼");
  expect(app.texts("id:ai-overview-line")[0]).toBe("Alpha first line about vision");

  await app.press("id:ai-overview-generate");
  await app.waitUntil(() => app.texts("id:ai-overview-source")[0] === "AI 概览");
  expect(app.texts("id:ai-overview-line")[0]).toBe("新集概览");
  expect(calls).toBe(2);

  // Same meta (same episode id), different doc object: overview falls back to the new local one.
  await app.press("fixture-switch-a2");
  await app.waitUntil(() => app.texts("id:ai-overview-line")[0] === "Alpha document two first line");
  expect(app.texts("id:ai-overview-source")[0]).toBe("本地提炼");
  expect(app.viewStyle("id:ai-overview-busy")).toBeNull();
  app.dispose();
});

test("r9 ai page: library hits and answer reset on episode switch and ignore a late reply", async () => {
  let calls = 0;
  const network = {
    [CHAT]: () => {
      calls += 1;
      if (calls === 1) return { delay: 60000, body: chatBody("旧资料库回答 [测试节目 0:00]") };
      return { body: chatBody("新资料库回答 [另一节目 0:00]") };
    },
  };
  const app = await openFixture(network);
  await app.waitFor("id:android-ai-page");
  await app.press("fixture-switch-a");
  await app.waitUntil(() => app.texts("id:ai-overview-line")[0] === "Alpha first line about vision");

  await app.press("id:ai-tab-library");
  await app.waitFor("id:ai-lib-count");
  expect(app.texts("id:ai-lib-count")[0]).toContain("资料库");
  await app.waitFor("id:ai-lib-input");
  await app.type("id:ai-lib-input", "Alpha");
  await app.press("id:ai-lib-send");
  await app.waitFor("id:ai-lib-busy");
  await app.waitFor("id:ai-lib-hits");
  expect(calls).toBe(1);

  await app.press("fixture-switch-b");
  await app.waitUntil(() => app.value("id:ai-lib-input") === "");
  expect(app.viewStyle("id:ai-lib-busy")).toBeNull();
  expect(app.viewStyle("id:ai-lib-hits")).toBeNull();
  expect(app.viewStyle("id:ai-lib-answer")).toBeNull();
  expect(app.viewStyle("id:ai-lib-nomatch")).toBeNull();

  await app.type("id:ai-lib-input", "Beta");
  await app.press("id:ai-lib-send");
  await app.waitUntil(() => app.viewStyle("id:ai-lib-answer") !== null);
  expect(app.texts("id:ai-lib-answer").join(" ")).toContain("新资料库回答");
  expect(calls).toBe(2);

  await app.clock!.runFor(61000);
  expect(app.texts("id:ai-lib-answer").join(" ")).toContain("新资料库回答");
  expect(app.texts("id:ai-lib-answer").join(" ")).not.toContain("旧资料库回答");
  expect(app.viewStyle("id:ai-lib-busy")).toBeNull();
  app.dispose();
});

test("r9 ai page: leaving and re-entering resets the tab and all ask/overview results", async () => {
  const network = {
    [CHAT]: (request: any) => {
      const body = String(request.body ?? "");
      if (body.includes("资深播客编辑")) {
        return { body: chatBody(JSON.stringify({ one_line: "上次的概览", points: [], mentions: [] })) };
      }
      return { body: chatBody("上次的回答 [0:02]") };
    },
  };
  const app = await openFixture(network);
  await app.waitFor("id:android-ai-page");
  await app.waitFor("id:ai-overview-generate");
  await app.waitFor("id:ai-overview-line");

  await app.press("id:ai-overview-generate");
  await app.waitUntil(() => app.texts("id:ai-overview-source")[0] === "AI 概览");
  await app.press("id:ai-tab-ask");
  await app.waitFor("id:ai-ask-input");
  for (const ch of ["夜", "航"]) await app.type("id:ai-ask-input", ch);
  await app.press("id:ai-ask-send");
  await app.waitFor("id:ai-ask-answer");
  expect(app.texts("id:ai-ask-answer").join(" ")).toContain("上次的回答");

  // Leave the AI page (the fixture swaps in the settings page, unmounting AndroidAiPage).
  await app.press("fixture-leave");
  await app.waitFor("id:android-ai-settings-page");
  await app.press("id:header-back");
  await app.waitFor("id:android-ai-page");
  await app.waitFor("id:ai-overview-line");

  expect(app.accessibility("id:ai-tab-overview")!.selected).toBe(true);
  expect(app.texts("id:ai-overview-source")[0]).toBe("本地提炼");
  expect(app.texts("id:ai-overview-line")[0]).not.toBe("上次的概览");

  await app.press("id:ai-tab-ask");
  await app.waitFor("id:ai-ask-input");
  expect(app.value("id:ai-ask-input")).toBe("");
  expect(app.viewStyle("id:ai-ask-answer")).toBeNull();
  expect(app.viewStyle("id:ai-ask-busy")).toBeNull();
  expect(app.viewStyle("id:ai-ask-error")).toBeNull();
  app.dispose();
});

test("r9 ai page: empty transcript has honest empty states and makes no model request", async () => {
  let calls = 0;
  const network = {
    [CHAT]: () => {
      calls += 1;
      return { body: chatBody("不应出现") };
    },
  };
  const app = await openFixture(network);
  await app.waitFor("id:android-ai-page");
  await app.press("fixture-switch-empty");
  await app.waitFor("id:ai-overview-empty");
  expect(app.texts("id:ai-overview-empty")[0]).toBe("文字稿尚未加载");
  expect(app.viewStyle("id:ai-overview-line")).toBeNull();

  await app.press("id:ai-tab-mindmap");
  await app.waitFor("id:ai-mindmap-empty");
  expect(app.texts("id:ai-mindmap-empty")[0]).toBe("文字稿尚未加载");
  expect(app.viewStyle("id:ai-mindmap-copy-md")).toBeNull();

  await app.press("id:ai-tab-ask");
  await app.waitFor("id:ai-ask-empty");
  expect(app.texts("id:ai-ask-empty")[0]).toBe("文字稿加载后可用");
  await app.press("id:ai-ask-suggestion-0");
  await app.waitFor("id:ai-ask-error");
  expect(app.texts("id:ai-ask-error")[0]).toBe("这一集还没有可用文字稿，无法让 AI 回答");
  expect(app.viewStyle("id:ai-ask-retry")).toBeNull();
  expect(app.viewStyle("id:ai-ask-busy")).toBeNull();

  await app.press("id:ai-tab-library");
  await app.waitFor("id:ai-lib-empty");
  expect(app.texts("id:ai-lib-empty")[0]).toBe("资料库还没有转写");
  expect(calls).toBe(0);
  app.dispose();
});

test("r9 ai page: unconfigured library still shows local hits without calling a model", async () => {
  let calls = 0;
  const network = {
    [CHAT]: () => {
      calls += 1;
      return { body: chatBody("不应出现") };
    },
  };
  const app = await openFixture(network, {});
  await app.waitFor("id:android-ai-page");
  await app.press("fixture-switch-a");
  await app.waitUntil(() => app.texts("id:ai-overview-line")[0] === "Alpha first line about vision");
  await app.press("id:ai-tab-library");
  await app.waitFor("id:ai-lib-unconfigured");
  await app.waitFor("id:ai-lib-input");
  expect(app.texts("id:ai-lib-unconfigured")[0]).toBe("未配置 AI 模型，仅显示检索来源");
  await app.type("id:ai-lib-input", "Alpha");
  await app.press("id:ai-lib-send");
  await app.waitFor("id:ai-lib-hits");
  expect(app.viewStyle("id:ai-lib-answer")).toBeNull();
  expect(app.viewStyle("id:ai-lib-error")).toBeNull();
  expect(calls).toBe(0);
  app.dispose();
});

test("r9 ai page: overview, ask and library errors show retry and succeed on retry", async () => {
  const counts = { overview: 0, ask: 0, library: 0 };
  const network = {
    [CHAT]: (request: any) => {
      const body = String(request.body ?? "");
      if (body.includes("资深播客编辑")) {
        counts.overview += 1;
        if (counts.overview === 1) return { status: 500, body: "overview boom" };
        return { body: chatBody(JSON.stringify({ one_line: "重试成功的概览", points: [], mentions: [] })) };
      }
      if (body.includes("跨节目播客文字稿")) {
        counts.library += 1;
        if (counts.library === 1) return { status: 500, body: "library boom" };
        return { body: chatBody("资料库重试成功 [测试节目 0:00]") };
      }
      counts.ask += 1;
      if (counts.ask === 1) return { status: 500, body: "ask boom" };
      return { body: chatBody("问答重试成功 [0:02]") };
    },
  };
  const app = await openFixture(network);
  await app.waitFor("id:android-ai-page");
  await app.waitFor("id:ai-overview-generate");
  await app.press("fixture-switch-a");
  await app.waitUntil(() => app.texts("id:ai-overview-line")[0] === "Alpha first line about vision");

  // Overview: error keeps the local preview, switches the action to retry, and retry replaces it.
  await app.press("id:ai-overview-generate");
  await app.waitFor("id:ai-overview-error");
  expect(app.texts("id:ai-overview-error")[0]).toContain("500");
  expect(app.texts("id:ai-overview-generate").join("")).toBe("重试");
  expect(app.texts("id:ai-overview-source")[0]).toBe("本地提炼");
  await app.press("id:ai-overview-generate");
  await app.waitUntil(() => app.texts("id:ai-overview-source")[0] === "AI 概览");
  expect(app.texts("id:ai-overview-line")[0]).toBe("重试成功的概览");
  expect(app.viewStyle("id:ai-overview-error")).toBeNull();
  expect(counts.overview).toBe(2);

  // Ask: error shows reload chip; retry asks again and shows the answer.
  await app.press("id:ai-tab-ask");
  await app.waitFor("id:ai-ask-input");
  for (const ch of ["A", "l", "p", "h", "a"]) await app.type("id:ai-ask-input", ch);
  await app.press("id:ai-ask-send");
  await app.waitFor("id:ai-ask-error");
  expect(app.texts("id:ai-ask-error")[0]).toContain("500");
  await app.waitFor("id:ai-ask-retry");
  expect(app.viewStyle("id:ai-ask-answer")).toBeNull();
  await app.press("id:ai-ask-retry");
  await app.waitUntil(() => app.viewStyle("id:ai-ask-answer") !== null);
  expect(app.texts("id:ai-ask-answer").join(" ")).toContain("问答重试成功");
  expect(app.viewStyle("id:ai-ask-error")).toBeNull();
  expect(counts.ask).toBe(2);

  // Library: local hits survive the failed answer, error shows retry, retry succeeds.
  await app.press("id:ai-tab-library");
  await app.waitFor("id:ai-lib-input");
  await app.type("id:ai-lib-input", "Alpha");
  await app.press("id:ai-lib-send");
  await app.waitFor("id:ai-lib-error");
  expect(app.texts("id:ai-lib-error")[0]).toContain("500");
  expect(app.viewStyle("id:ai-lib-hits")).not.toBeNull();
  await app.waitFor("id:ai-lib-retry");
  expect(app.viewStyle("id:ai-lib-answer")).toBeNull();
  await app.press("id:ai-lib-retry");
  await app.waitUntil(() => app.viewStyle("id:ai-lib-answer") !== null);
  expect(app.texts("id:ai-lib-answer").join(" ")).toContain("资料库重试成功");
  expect(app.viewStyle("id:ai-lib-error")).toBeNull();
  expect(counts.library).toBe(2);
  app.dispose();
});
