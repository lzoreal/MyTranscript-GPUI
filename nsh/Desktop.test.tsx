import { expect, open, test, type App } from "nsh/test";
import { UPDATE_UNAVAILABLE_TEXT } from "./src/desktopUpdateState";

async function openAbout(app: App): Promise<void> {
  await app.press("id:nav-me");
  await app.waitFor("id:row-about");
  await app.press("id:row-about");
  await app.waitFor("id:about-platform");
}

const PACKAGED_SHELL = { version: "0.1.1", build: 2, nshVersion: "0.12.0", packages: false };

test("about: updater degrades clearly when the build has no update source", async () => {
  const app = await open("./App.tsx", {
    platform: "windows",
    modules: {
      "nsh/updater": {
        shellInfo: { version: null, build: null, nshVersion: "0.12.0", packages: false },
      },
    },
  });
  await openAbout(app);
  await app.waitFor("id:update-status");
  expect(app.texts("id:update-status")[0]).toBe(UPDATE_UNAVAILABLE_TEXT);
  expect(app.viewStyle("id:update-check")).toBeNull();
  expect(app.viewStyle("id:update-download")).toBeNull();

  // Help → 检查更新… reports the same missing-source state instead of claiming success.
  await app.keyboard.press("mod+shift+u");
  await app.waitFor("id:toast");
  expect(app.texts("id:toast")[0]).toBe(UPDATE_UNAVAILABLE_TEXT);
});

test("about: updater goes check → download → install-on-quit → restarting with real states", async () => {
  const calls = { check: 0, download: 0, restart: 0, quit: 0, prompt: 0 };
  const app = await open("./App.tsx", {
    platform: "windows",
    modules: {
      "nsh/updater": {
        shellInfo: PACKAGED_SHELL,
        checkForUpdate: () => {
          calls.check += 1;
          return { version: "0.2.0", notes: "新版本说明", url: "https://example.com/dl", canInstall: true, shell: false };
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
        promptForUpdate: () => {
          calls.prompt += 1;
        },
      },
    },
  });
  await openAbout(app);
  await app.waitFor("id:update-check");
  expect(app.texts("id:update-status")[0]).toBe("尚未检查");

  await app.press("id:update-check");
  await app.waitFor("text:发现新版本 v0.2.0");
  expect(app.texts("id:update-notes")[0]).toBe("新版本说明");
  expect(app.viewStyle("id:update-download")).not.toBeNull();

  await app.press("id:update-download");
  await app.waitFor("text:v0.2.0 已下载，可安装");
  expect(app.viewStyle("id:update-install-restart")).not.toBeNull();
  expect(app.viewStyle("id:update-install-on-quit")).not.toBeNull();

  await app.press("id:update-install-on-quit");
  await app.waitFor("text:v0.2.0 将在退出时安装");
  expect(app.accessibility("id:update-install-on-quit")?.selected).toBe(true);

  // A desktop restart that returns without exiting is reported as not installed, never as success.
  await app.press("id:update-install-restart");
  await app.waitFor("text:安装未完成：应用没有重启");
  expect(app.texts("id:update-status")[0]).toBe("v0.2.0 已下载，可安装");
  expect(calls.check).toBe(1);
  expect(calls.download).toBe(1);
  expect(calls.quit).toBe(1);
  expect(calls.restart).toBe(1);

  // Help → 检查更新… hands over to NSH's built-in prompt when a source is configured.
  await app.keyboard.press("mod+shift+u");
  await app.waitUntil(() => calls.prompt === 1);
  expect(calls.prompt).toBe(1);
});

test("about: updater surfaces check and download failures and can retry", async () => {
  let checks = 0;
  let downloads = 0;
  const app = await open("./App.tsx", {
    platform: "windows",
    modules: {
      "nsh/updater": {
        shellInfo: PACKAGED_SHELL,
        checkForUpdate: () => {
          checks += 1;
          if (checks === 1) throw Object.assign(new Error("Failed to fetch"), { name: "TypeError" });
          return { version: "0.3.0", notes: null, url: "https://example.com/dl", canInstall: true, shell: false };
        },
        downloadUpdate: () => {
          downloads += 1;
          if (downloads === 1) throw new Error("socket closed");
        },
      },
    },
  });
  await openAbout(app);

  await app.press("id:update-check");
  await app.waitFor("text:检查失败：无法连接更新服务器");
  expect(app.accessibility("id:update-check")?.label).toBe("重试");

  await app.press("id:update-check");
  await app.waitFor("text:发现新版本 v0.3.0");

  await app.press("id:update-download");
  await app.waitFor("id:update-error");
  expect(app.texts("id:update-error")[0]).toBe("下载失败：socket closed");
  expect(app.texts("id:update-status")[0]).toBe("发现新版本 v0.3.0");
  expect(app.accessibility("id:update-download")?.label).toBe("重试下载");

  await app.press("id:update-download");
  await app.waitFor("text:v0.3.0 已下载，可安装");
  expect(app.viewStyle("id:update-error")).toBeNull();
  expect(checks).toBe(2);
  expect(downloads).toBe(2);
});

test("about: updater without in-app install opens the release page", async () => {
  const app = await open("./App.tsx", {
    platform: "windows",
    modules: {
      "nsh/updater": {
        shellInfo: PACKAGED_SHELL,
        checkForUpdate: () => ({
          version: "0.4.0",
          notes: null,
          url: "https://example.com/releases/0.4.0",
          canInstall: false,
          shell: false,
        }),
      },
    },
  });
  await openAbout(app);
  await app.press("id:update-check");
  await app.waitFor("text:发现新版本 v0.4.0");
  expect(app.viewStyle("id:update-download")).toBeNull();
  expect(app.viewStyle("id:update-open-url")).not.toBeNull();
  await app.press("id:update-open-url");
  await app.waitUntil(() => app.openedUrls().includes("https://example.com/releases/0.4.0"));
  expect(app.openedUrls()).toContain("https://example.com/releases/0.4.0");
});
