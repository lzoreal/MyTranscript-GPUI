// Round 5 workflow 3: Android native AI assistant, AI settings, smart rules and about pages.
import { expect, open, test } from "nsh/test";
import { UPDATE_UNAVAILABLE_TEXT } from "../../desktopUpdateState";
import { AndroidAiPage } from "../ai/AndroidAiPage";
import { AndroidAiSettingsPage } from "../ai/AndroidAiSettingsPage";
import { AndroidRulesPage } from "../ai/AndroidRulesPage";
import { AndroidAboutPage } from "../ai/AndroidAboutPage";
import { renderAndroidRoute } from "../shell/routes";

const APP = "../../../App.tsx";
const AI_PREVIEW = "../ai/AiPreview.tsx";

test("android routes: ai, ai-settings, rules and about map to the native Android pages", () => {
  const shape = (el: any) => String(el).replace(/\s+/g, " ").trim();
  expect(shape(renderAndroidRoute("ai"))).toBe(shape(<AndroidAiPage />));
  expect(shape(renderAndroidRoute("ai-settings"))).toBe(shape(<AndroidAiSettingsPage />));
  expect(shape(renderAndroidRoute("rules"))).toBe(shape(<AndroidRulesPage />));
  expect(shape(renderAndroidRoute("about"))).toBe(shape(<AndroidAboutPage />));
});

async function openSettings(app: any): Promise<void> {
  await app.waitFor("id:android-topbar-me");
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-stats");
  await app.press("id:android-me-settings");
  await app.waitFor("id:android-settings-ai");
}

test("android AI page: native tabs, local overview, mindmap, unconfigured ask and empty library entry", async () => {
  const app = await open(AI_PREVIEW, { platform: "android" });
  await app.waitFor("id:android-ai-page");
  await app.waitFor("id:ai-overview-line");
  expect(app.texts("id:ai-overview-source")[0]).toBe("本地提炼");
  expect(app.texts("id:ai-overview-line")[0].length).toBeGreaterThan(0);
  expect(app.viewStyle("id:ai-overview-config")).not.toBeNull();

  await app.press("id:ai-tab-mindmap");
  await app.waitFor("id:ai-mindmap-title");
  expect(app.viewStyle("id:ai-mindmap-branch-0")).not.toBeNull();
  expect(app.viewStyle("id:ai-mindmap-copy-md")).not.toBeNull();
  expect(app.viewStyle("id:ai-mindmap-copy-svg")).not.toBeNull();

  await app.press("id:ai-tab-ask");
  await app.waitFor("id:ai-ask-unconfigured");
  expect(app.texts()).toContain("未配置 AI 模型");
  await app.press("id:ai-ask-open-settings");
  await app.waitFor("id:android-ai-settings-page");
});

test("android AI page: library empty state opens the transcript page", async () => {
  const app = await open(AI_PREVIEW, { platform: "android" });
  await app.waitFor("id:android-ai-page");
  await app.press("id:ai-tab-library");
  await app.waitFor("id:ai-lib-empty");
  expect(app.texts()).toContain("资料库还没有转写");
  await app.press("id:ai-lib-open-transcript");
  await app.waitFor("id:tr-lines-scroll");
});

test("android AI page: configured model asks a question and shows answer citations", async () => {
  const app = await open(AI_PREVIEW, {
    platform: "android",
    storage: {
      "mt.nsh.ai.config": JSON.stringify({
        llm: { provider: "openai", endpoint: "https://api.openai.com/v1", key: "sk-test", model: "gpt-4o-mini" },
        translate: {},
        lang: "简体中文",
        studyTarget: "简体中文",
      }),
    },
    network: {
      "POST https://api.openai.com/v1/chat/completions": {
        body: { choices: [{ message: { content: "核心观点是保持好奇 [0:02]" } }] },
      },
    },
  });
  await app.waitFor("id:android-ai-page");
  await app.press("id:ai-tab-ask");
  await app.waitFor("id:ai-ask-input");
  expect(app.viewStyle("id:ai-ask-unconfigured")).toBeNull();
  for (const ch of ["夜", "航"]) await app.type("id:ai-ask-input", ch);
  await app.press("id:ai-ask-send");
  await app.waitFor("id:ai-ask-answer");
  expect(app.texts("id:ai-ask-answer").join(" ")).toContain("核心观点是保持好奇");
  expect(app.texts("id:ai-ask-answer").join(" ")).toContain("[0:02]");
});

test("android AI settings: loads seeded config, edits translation, checks local ASR and validates endpoints", async () => {
  const app = await open(APP, {
    platform: "android",
    storage: {
      "mt.nsh.ai.config": JSON.stringify({
        llm: { provider: "deepseek", endpoint: "https://api.deepseek.com/v1", key: "sk-seeded", model: "deepseek-chat" },
        translate: {},
        lang: "简体中文",
        studyTarget: "简体中文",
      }),
    },
  });
  await app.waitFor("id:android-dock-home");
  await openSettings(app);
  await app.press("id:android-settings-ai");
  await app.waitFor("id:android-ai-settings-page");
  expect(app.value("id:ai-settings-key")).toBe("sk-seeded");
  expect(app.value("id:ai-settings-model")).toBe("deepseek-chat");
  expect(app.accessibility("id:ai-settings-provider-deepseek")?.selected).toBe(true);

  await app.press("id:ai-settings-translate-google");
  expect(app.accessibility("id:ai-settings-translate-google")?.selected).toBe(true);
  await app.press("id:ai-settings-translate-microsoft");
  await app.waitFor("id:ai-settings-translate-region");
  await app.press("id:ai-settings-lang-English");
  expect(app.accessibility("id:ai-settings-lang-English")?.selected).toBe(true);
  await app.press("id:ai-settings-study-日本語");
  expect(app.accessibility("id:ai-settings-study-日本語")?.selected).toBe(true);

  await app.press("id:ai-settings-save");
  await app.waitFor("text:已保存");
  expect(app.texts()).toContain("已保存");

  await app.press("id:ai-settings-asr-check");
  await app.waitFor("id:ai-settings-asr-status");
  expect(app.texts("id:ai-settings-asr-status")[0].length).toBeGreaterThan(0);
  expect(app.texts("id:ai-settings-asr-status")[0]).not.toBe("正在检测转写引擎…");

  await app.press("id:ai-settings-reset");
  expect(app.value("id:ai-settings-key")).toBe("");
  expect(app.accessibility("id:ai-settings-provider-openai")?.selected).toBe(true);
});

test("android AI settings: rejects non-HTTPS endpoint with a real error instead of saving", async () => {
  const app = await open(APP, { platform: "android" });
  await app.waitFor("id:android-dock-home");
  await openSettings(app);
  await app.press("id:android-settings-ai");
  await app.waitFor("id:android-ai-settings-page");
  await app.type("id:ai-settings-endpoint", "http://example.com/v1");
  await app.press("id:ai-settings-save");
  await app.waitFor("id:ai-settings-error");
  expect(app.texts("id:ai-settings-error")[0]).toContain("接口地址只允许 https://");
  expect(app.texts()).not.toContain("已保存");
});

test("android smart rules: list, priority, toggle, add and delete confirm", async () => {
  const app = await open(APP, { platform: "android" });
  await app.waitFor("id:android-dock-home");
  await openSettings(app);
  await app.press("id:android-settings-rules");
  await app.waitFor("id:android-rules-page");
  await app.waitFor("id:rule-row-0");
  expect(app.texts("id:rule-name-0")[0]).toBe("最近未听");
  expect(app.texts("id:rule-summary-0")[0]).toContain("近 30 天");
  expect(app.texts("id:rule-applied-0")[0]).toContain("命中");
  expect(app.viewStyle("id:rules-no-episodes")).not.toBeNull();

  await app.press("id:rule-down-0");
  expect(app.texts("id:rule-name-0")[0]).toBe("短集优先");
  await app.press("id:rule-toggle-0");
  expect(app.texts("id:rule-off-0")[0]).toBe("未启用");
  await app.press("id:rule-sort-1");
  expect(app.texts("id:rule-summary-1")[0]).toContain("最早优先");

  await app.press("id:rules-add");
  await app.waitFor("id:rule-row-2");
  expect(app.texts("id:rule-name-2")[0]).toBe("规则 3");

  await app.press("id:rule-delete-2");
  await app.waitFor("id:rule-delete-dialog");
  await app.press("id:rule-delete-dialog-cancel");
  expect(app.viewStyle("id:rule-row-2")).not.toBeNull();
  await app.press("id:rule-delete-2");
  await app.waitFor("id:rule-delete-dialog");
  await app.press("id:rule-delete-dialog-confirm");
  expect(app.viewStyle("id:rule-row-2")).toBeNull();
  expect(app.viewStyle("id:rule-row-0")).not.toBeNull();
});

test("android about: version, info, licenses, homepage and no desktop-only entries", async () => {
  const app = await open(APP, {
    platform: "android",
    urlScheme: "myt://about",
    modules: {
      "nsh/updater": {
        shellInfo: { version: null, build: null, nshVersion: "0.12.0", packages: false },
      },
    },
  });
  await app.waitFor("id:android-about-page");
  expect(app.texts("id:about-version")[0]).toMatch(/\d/);
  expect(app.texts("id:about-platform")[0]).toContain("android");
  expect(app.texts("id:update-status")[0]).toBe(UPDATE_UNAVAILABLE_TEXT);
  expect(app.viewStyle("id:update-check")).toBeNull();
  expect(app.viewStyle("id:update-download")).toBeNull();
  const all = app.texts().join(" ");
  expect(all).not.toContain("桌面集成");
  expect(all).not.toContain("悬浮字幕窗");
  expect(app.viewStyle("id:about-desktop")).toBeNull();

  await app.press("id:about-licenses");
  await app.waitFor("id:about-license-mit");
  expect(app.texts("id:about-license-mit")[0]).toContain("MIT License");
  expect(app.texts("id:about-license-third-party")[0]).toContain("Native Shell");
  await app.press("id:about-licenses");
  expect(app.viewStyle("id:about-license-mit")).toBeNull();

  await app.press("id:about-homepage");
  await app.waitUntil(() => app.openedUrls().includes("https://github.com/lzoreal/MyTranscript-GPUI"));
});

test("android about: updater surfaces real check, download, install and install-on-quit states", async () => {
  const calls = { check: 0, download: 0, restart: 0, quit: 0 };
  let failFirst = true;
  const app = await open(APP, {
    platform: "android",
    urlScheme: "myt://about",
    modules: {
      "nsh/updater": {
        shellInfo: { version: "0.1.1", build: 2, nshVersion: "0.12.0", packages: false },
        checkForUpdate: () => {
          calls.check += 1;
          if (failFirst) {
            failFirst = false;
            throw Object.assign(new Error("Failed to fetch"), { name: "TypeError" });
          }
          return { version: "0.2.0", notes: "修复若干问题", url: "https://example.com/dl", canInstall: true, shell: false };
        },
        downloadUpdate: () => {
          calls.download += 1;
        },
        installOnQuit: () => {
          calls.quit += 1;
        },
        installAndRestart: () => {
          calls.restart += 1;
        },
        promptForUpdate: () => {},
      },
    },
  });
  await app.waitFor("id:update-check");
  expect(app.texts("id:update-status")[0]).toBe("尚未检查");

  await app.press("id:update-check");
  await app.waitFor("text:检查失败：无法连接更新服务器");
  expect(app.accessibility("id:update-check")?.label).toBe("重试");
  expect(app.viewStyle("id:update-error")).toBeNull();

  await app.press("id:update-check");
  await app.waitFor("text:发现新版本 v0.2.0");
  expect(app.texts("id:update-notes")[0]).toBe("修复若干问题");
  expect(app.viewStyle("id:update-download")).not.toBeNull();

  await app.press("id:update-download");
  await app.waitFor("text:v0.2.0 已下载，可安装");
  expect(app.viewStyle("id:update-install-restart")).not.toBeNull();
  // Desktop-only install-on-quit is intentionally not offered on Android.
  expect(app.viewStyle("id:update-install-on-quit")).toBeNull();
  expect(calls.download).toBe(1);

  await app.press("id:update-install-restart");
  await app.waitFor("id:update-error");
  expect(app.texts("id:update-error")[0]).toBe("安装未完成：应用没有重启");
  expect(calls.restart).toBe(1);
  expect(calls.quit).toBe(0);
});

test("android about: updater without in-app install opens the release page", async () => {
  const app = await open(APP, {
    platform: "android",
    urlScheme: "myt://about",
    modules: {
      "nsh/updater": {
        shellInfo: { version: "0.1.1", build: 2, nshVersion: "0.12.0", packages: false },
        checkForUpdate: () => ({
          version: "0.3.0",
          notes: null,
          url: "https://example.com/releases/0.3.0",
          canInstall: false,
          shell: false,
        }),
      },
    },
  });
  await app.waitFor("id:update-check");
  await app.press("id:update-check");
  await app.waitFor("id:update-open-url");
  expect(app.viewStyle("id:update-download")).toBeNull();
  await app.press("id:update-open-url");
  await app.waitUntil(() => app.openedUrls().includes("https://example.com/releases/0.3.0"));
});
