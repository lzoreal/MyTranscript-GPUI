import { expect, open, test, type App } from "nsh/test";
import { UPDATE_UNAVAILABLE_TEXT } from "./src/desktopUpdateState";
import { DESKTOP_SHORTCUTS, buildAppMenu, buildTrayMenu } from "./src/desktop";

function submenuOf(menu: any[], top: string): any[] {
  const entry = menu.find((i) => i && i.label === top);
  return (entry?.submenu ?? []) as any[];
}

function menuLabels(menu: any[], top: string): string[] {
  return submenuOf(menu, top)
    .map((i) => i?.label)
    .filter((l): l is string => typeof l === "string");
}

function menuItem(menu: any[], top: string, label: string): any {
  return submenuOf(menu, top).find((i) => i && i.label === label);
}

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

test("desktop shell: menu, tray and shortcut table keep existing entries and add mark/excerpt/captions", () => {
  expect(DESKTOP_SHORTCUTS.map((s) => s.id)).toEqual([
    "toggle-window",
    "play-pause",
    "previous",
    "next",
    "seek-back",
    "seek-fwd",
    "mark-moment",
    "excerpt-now",
    "toggle-captions",
  ]);
  const accelerators = Object.fromEntries(DESKTOP_SHORTCUTS.map((s) => [s.id, s.accelerator]));
  expect(accelerators["toggle-window"]).toBe("mod+alt+w");
  expect(accelerators["play-pause"]).toBe("mod+alt+space");
  expect(accelerators["mark-moment"]).toBe("mod+alt+m");
  expect(accelerators["excerpt-now"]).toBe("mod+alt+e");
  expect(accelerators["toggle-captions"]).toBe("mod+alt+h");

  const appMenu = buildAppMenu() as any[];
  // Existing menus stay intact.
  expect(menuLabels(appMenu, "文件")).toContain("隐藏到后台");
  const playLabels = menuLabels(appMenu, "播放");
  for (const label of ["播放 / 暂停", "上一首", "下一首", "后退 15 秒", "前进 30 秒", "停止"]) {
    expect(playLabels).toContain(label);
  }
  const viewLabels = menuLabels(appMenu, "视图");
  for (const label of ["首页", "电台", "资料库", "我的", "播放器", "主题", "插件", "外观"]) {
    expect(viewLabels).toContain(label);
  }
  const helpLabels = menuLabels(appMenu, "帮助");
  expect(helpLabels).toContain("检查更新…");
  expect(helpLabels).toContain("关于 MyTranscript");
  // New desktop actions with their accelerators.
  expect(menuItem(appMenu, "播放", "标记此刻")?.shortcut).toBe("mod+alt+m");
  expect(menuItem(appMenu, "播放", "摘录当前句")?.shortcut).toBe("mod+alt+e");
  expect(menuItem(appMenu, "视图", "悬浮字幕窗")?.shortcut).toBe("mod+alt+h");
  expect(menuItem(appMenu, "帮助", "检查更新…")?.shortcut).toBe("mod+shift+u");

  const tray = buildTrayMenu() as any[];
  const trayLabels = tray.map((i) => i?.label).filter((l): l is string => typeof l === "string");
  for (const label of ["显示主窗口", "播放 / 暂停", "上一首", "下一首", "首页", "电台", "资料库", "设置", "检查更新…", "退出 MyTranscript"]) {
    expect(trayLabels).toContain(label);
  }
  for (const label of ["标记此刻", "摘录当前句", "悬浮字幕窗"]) {
    expect(trayLabels).toContain(label);
  }
});

test("desktop shell: registers all global shortcuts and reports their status", async () => {
  const registered: string[] = [];
  const app = await open("./App.tsx", {
    platform: "windows",
    modules: {
      "nsh/desktop": {
        "GlobalShortcut.register": (accelerator: string) => {
          registered.push(accelerator);
          return true;
        },
      },
    },
  });
  await app.waitUntil(() => registered.length >= DESKTOP_SHORTCUTS.length);
  for (const s of DESKTOP_SHORTCUTS) expect(registered).toContain(s.accelerator);
  expect(registered).toContain("mod+alt+m");
  expect(registered).toContain("mod+alt+e");
  expect(registered).toContain("mod+alt+h");

  await openAbout(app);
  expect(app.texts("id:about-shortcut-toggle-window")[0]).toBe("Ctrl + Alt + W · 已生效");
  expect(app.texts("id:about-shortcut-mark-moment")[0]).toBe("Ctrl + Alt + M · 已生效");
  expect(app.texts("id:about-shortcut-excerpt-now")[0]).toBe("Ctrl + Alt + E · 已生效");
  expect(app.texts("id:about-shortcut-toggle-captions")[0]).toBe("Ctrl + Alt + H · 已生效");
});

test("desktop shortcuts: Ctrl+Alt+M marks now, Ctrl+Alt+E excerpts current line, Ctrl+Alt+H toggles floating captions", async () => {
  const app = await open("./App.tsx", { platform: "windows" });
  expect(app.windowIds()).toEqual(["main"]);
  await app.press("id:hero-play");
  await app.waitFor("id:player-title");
  await app.press("id:player-tab-transcript");
  await app.waitFor("id:transcript-line-0");

  // Ctrl+Alt+M: mark the sentence at the playhead into the excerpt book.
  await app.keyboard.press("mod+alt+m");
  await app.waitFor("id:toast");
  expect(app.texts("id:toast")[0]).toBe("已标记此刻 · 0:00");
  // The same moment is de-duplicated, not counted twice.
  await app.keyboard.press("mod+alt+m");
  await app.waitUntil(() => app.texts("id:toast")[0] === "已在摘录中");
  expect(app.texts("id:toast")[0]).toBe("已在摘录中");

  // Ctrl+Alt+E: after seeking to another line it adds a second, different excerpt.
  await app.press("id:transcript-line-4");
  await app.waitFor("id:transcript-active");
  await app.keyboard.press("mod+alt+e");
  await app.waitUntil(() => app.texts("id:toast")[0] === "已加入摘录");

  // Ctrl+Alt+H: floating caption overlay opens and closes through the same toggle.
  expect(app.windowIds()).toEqual(["main"]);
  await app.keyboard.press("mod+alt+h");
  await app.waitUntil(() => app.windowIds().includes("floating-captions"));
  expect(app.window("floating-captions").state()).not.toBeNull();
  await app.keyboard.press("mod+alt+h");
  await app.waitUntil(() => !app.windowIds().includes("floating-captions"));
  expect(app.windowIds()).toEqual(["main"]);

  // Both captures landed in the study excerpt book.
  await app.press("id:header-back");
  await app.waitFor("id:mini-player");
  await app.press("id:nav-me");
  await app.waitFor("id:row-study");
  expect(app.texts("id:row-study")[0]).toContain("2 摘录");
});

test("about: floating captions toggle opens and closes the overlay window", async () => {
  const app = await open("./App.tsx", { platform: "windows" });
  await openAbout(app);
  await app.waitFor("id:float-window-toggle");
  expect(app.texts("id:float-window-toggle")[0]).toBe("打开悬浮字幕窗");
  await app.press("id:float-window-toggle");
  await app.waitUntil(() => app.windowIds().includes("floating-captions"));
  expect(app.texts("id:float-window-toggle")[0]).toBe("关闭悬浮字幕窗");
  expect(app.window("floating-captions").state()).not.toBeNull();
  await app.press("id:float-window-toggle");
  await app.waitUntil(() => !app.windowIds().includes("floating-captions"));
  expect(app.texts("id:float-window-toggle")[0]).toBe("打开悬浮字幕窗");
});
