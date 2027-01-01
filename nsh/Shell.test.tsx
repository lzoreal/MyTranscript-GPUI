import { expect, open, test } from "nsh/test";

const APP = "./App.tsx";

const DESKTOP_PLATFORMS = ["windows", "macos", "linux"] as const;
const MOBILE_PLATFORMS = ["android", "ios"] as const;

test("Android and iOS native builds always render the mobile shell (AndroidShell)", async () => {
  for (const platform of MOBILE_PLATFORMS) {
    const app = await open(APP, { platform });
    await app.waitFor("id:android-shell");
    expect(app.viewStyle("id:android-shell")).not.toBeNull();
    expect(app.viewStyle("id:android-content")).not.toBeNull();
    expect(app.viewStyle("id:android-dock")).not.toBeNull();
    expect(app.viewStyle("id:android-dock-home")).not.toBeNull();
    expect(app.viewStyle("id:android-home-scroll")).not.toBeNull();

    // Desktop chrome never mounts on the mobile shell.
    expect(app.viewStyle("id:bottom-tabs")).toBeNull();
    expect(app.viewStyle("id:sidebar-theme")).toBeNull();
    expect(app.viewStyle("id:home-hero")).toBeNull();
    expect(app.viewStyle("id:nav-radio")).toBeNull();
  }
});

test("Windows, macOS and Linux native builds always render the desktop shell", async () => {
  for (const platform of DESKTOP_PLATFORMS) {
    const app = await open(APP, { platform });
    await app.waitFor("id:bottom-tabs");
    expect(app.viewStyle("id:android-shell")).toBeNull();
    expect(app.viewStyle("id:android-dock")).toBeNull();
    expect(app.viewStyle("id:home-hero")).not.toBeNull();
    expect(app.viewStyle("id:bottom-tabs")).not.toBeNull();
    expect(app.viewStyle("id:sidebar-theme")).toBeNull();

    // A wide window swaps the bottom tabs for the sidebar, still without any mobile chrome.
    await app.setViewport(1200, 800);
    await app.waitFor("id:sidebar-theme");
    expect(app.viewStyle("id:sidebar-theme")).not.toBeNull();
    expect(app.viewStyle("id:bottom-tabs")).toBeNull();
    expect(app.viewStyle("id:android-shell")).toBeNull();
  }
});

test("web in the desktop idiom renders the desktop shell at both widths", async () => {
  const app = await open(APP, { platform: "web" });
  await app.waitFor("id:bottom-tabs");
  expect(app.viewStyle("id:android-shell")).toBeNull();
  expect(app.viewStyle("id:home-hero")).not.toBeNull();
  expect(app.viewStyle("id:bottom-tabs")).not.toBeNull();

  await app.setViewport(1200, 800);
  await app.waitFor("id:sidebar-theme");
  expect(app.viewStyle("id:sidebar-theme")).not.toBeNull();
  expect(app.viewStyle("id:bottom-tabs")).toBeNull();
  expect(app.viewStyle("id:android-shell")).toBeNull();
});

test("web in the phone idiom renders the mobile shell without touching Android host capabilities", async () => {
  const app = await open(APP, { platform: "web", modules: { nsh: { "platform.idiom": "phone" } } });
  await app.waitFor("id:android-shell");
  expect(app.viewStyle("id:android-shell")).not.toBeNull();
  expect(app.viewStyle("id:android-dock")).not.toBeNull();
  expect(app.viewStyle("id:android-home-scroll")).not.toBeNull();
  expect(app.viewStyle("id:bottom-tabs")).toBeNull();
  expect(app.viewStyle("id:sidebar-theme")).toBeNull();
  expect(app.viewStyle("id:home-hero")).toBeNull();

  // The dock drives the same mobile pages on the web.
  await app.press("id:android-dock-radio");
  await app.waitFor("id:android-radio-page");
  expect(app.accessibility("id:android-dock-radio")!.selected).toBe(true);
  await app.press("id:android-dock-home");
  await app.waitFor("id:android-home-scroll");
  expect(app.accessibility("id:android-dock-home")!.selected).toBe(true);

  // Android host-only capabilities stay off: the system section reports no Android host.
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-settings");
  await app.press("id:android-me-settings");
  await app.waitFor("id:android-settings-system-section");
  await app.waitUntil(() => app.texts("id:android-settings-system-host-reason").join(" ").includes("当前环境非 Android"));
  expect(app.texts("id:android-settings-system-host").join(" ")).toContain("未连接宿主");
});

test("web with platform.desktop === false also renders the mobile shell", async () => {
  const app = await open(APP, { platform: "web", modules: { nsh: { "platform.desktop": false } } });
  await app.waitFor("id:android-shell");
  expect(app.viewStyle("id:android-dock")).not.toBeNull();
  expect(app.viewStyle("id:bottom-tabs")).toBeNull();
});

test("web keeps a shell chosen with ?shell= in storage; native builds ignore that stored choice", async () => {
  const stored = await open(APP, { platform: "web", storage: { "mt.nsh.ui.shell": "mobile" } });
  await stored.waitFor("id:android-shell");
  expect(stored.viewStyle("id:android-dock")).not.toBeNull();
  expect(stored.viewStyle("id:bottom-tabs")).toBeNull();
  expect(stored.storage()["mt.nsh.ui.shell"]).toBe("mobile");

  // The same key on a native desktop build: the desktop shell is fixed, the key is left alone.
  const desktop = await open(APP, { platform: "windows", storage: { "mt.nsh.ui.shell": "mobile" } });
  await desktop.waitFor("id:bottom-tabs");
  expect(desktop.viewStyle("id:android-shell")).toBeNull();
  expect(desktop.viewStyle("id:home-hero")).not.toBeNull();
  expect(desktop.storage()["mt.nsh.ui.shell"]).toBe("mobile");
});
