import { expect, test } from "nsh/test";
import {
  APP_LINK_SCHEME,
  capabilitiesFor,
  capabilitiesForCurrentOs,
  currentOs,
  currentProfile,
  fontStacksFor,
  normalizeOs,
  normalizePermissionState,
  notificationPlanFor,
  profileFor,
  requestNotificationPermissionFor,
  type AppOs,
  type SystemNotificationBridge,
} from "./adaptation";

const ALL_OSES: AppOs[] = ["windows", "macos", "linux", "ios", "android", "web", "unknown"];

test("normalizeOs maps nsh platform names and common aliases", () => {
  expect(normalizeOs("windows")).toBe("windows");
  expect(normalizeOs("win32")).toBe("windows");
  expect(normalizeOs("macos")).toBe("macos");
  expect(normalizeOs("darwin")).toBe("macos");
  expect(normalizeOs("linux")).toBe("linux");
  expect(normalizeOs("ios")).toBe("ios");
  expect(normalizeOs("ipados")).toBe("ios");
  expect(normalizeOs("android")).toBe("android");
  expect(normalizeOs("web")).toBe("web");
  expect(normalizeOs("browser")).toBe("web");
  expect(normalizeOs("  Windows ")).toBe("windows");
  expect(normalizeOs("miniprogram")).toBe("unknown");
  expect(normalizeOs(undefined)).toBe("unknown");
  expect(normalizeOs(42)).toBe("unknown");
});

test("profileFor classifies desktop, mobile and web targets", () => {
  expect(profileFor("windows")).toEqual({ os: "windows", desktop: true, mobile: false, web: false });
  expect(profileFor("macos")).toEqual({ os: "macos", desktop: true, mobile: false, web: false });
  expect(profileFor("linux")).toEqual({ os: "linux", desktop: true, mobile: false, web: false });
  expect(profileFor("ios")).toEqual({ os: "ios", desktop: false, mobile: true, web: false });
  expect(profileFor("android")).toEqual({ os: "android", desktop: false, mobile: true, web: false });
  expect(profileFor("web")).toEqual({ os: "web", desktop: false, mobile: false, web: true });
  expect(profileFor("unknown")).toEqual({ os: "unknown", desktop: false, mobile: false, web: false });
});

test("currentOs and currentProfile stay inside the supported set on any host", () => {
  expect(ALL_OSES.includes(currentOs())).toBe(true);
  expect(currentProfile().os).toBe(currentOs());
  const caps = capabilitiesForCurrentOs();
  for (const key of Object.keys(caps) as Array<keyof typeof caps>) {
    expect(["native", "partial", "requires-config", "unavailable", "unknown"].includes(caps[key].level)).toBe(true);
    expect(caps[key].detail.length).toBeGreaterThan(0);
  }
});

test("capability matrix documents menus, file dialogs, media controls, background playback and deep links", () => {
  const win = capabilitiesFor("windows");
  expect(win.menu.level).toBe("native");
  expect(win.fileDialog.level).toBe("native");
  expect(win.mediaControls.level).toBe("native");
  expect(win.backgroundPlayback.level).toBe("native");
  expect(win.deepLinks.level).toBe("requires-config");
  expect(win.deepLinks.detail).toContain("schemes");

  const mac = capabilitiesFor("macos");
  expect(mac.menu.level).toBe("native");
  expect(mac.notifications.level).toBe("partial");
  expect(mac.backgroundPlayback.level).toBe("native");

  const linux = capabilitiesFor("linux");
  expect(linux.menu.level).toBe("partial");
  expect(linux.menu.detail).toContain("缺口");
  expect(linux.tray.level).toBe("partial");
  expect(linux.globalShortcuts.level).toBe("partial");
  expect(linux.mediaControls.level).toBe("native");
  expect(linux.fileDialog.level).toBe("native");

  const ios = capabilitiesFor("ios");
  expect(ios.menu.level).toBe("native");
  expect(ios.fileDialog.level).toBe("unavailable");
  expect(ios.filePicker.level).toBe("native");
  expect(ios.backgroundPlayback.level).toBe("requires-config");
  expect(ios.backgroundPlayback.detail).toContain("UIBackgroundModes");
  expect(ios.deepLinks.level).toBe("requires-config");
  expect(ios.safeArea.level).toBe("native");

  const android = capabilitiesFor("android");
  expect(android.menu.level).toBe("unavailable");
  expect(android.fileDialog.level).toBe("unavailable");
  expect(android.mediaControls.level).toBe("native");
  expect(android.backgroundPlayback.level).toBe("native");
  expect(android.deepLinks.level).toBe("native");
  expect(android.filePicker.detail).toContain("HostPickerActivity");

  const web = capabilitiesFor("web");
  expect(web.menu.level).toBe("unavailable");
  expect(web.filePicker.level).toBe("native");
  expect(web.backgroundPlayback.level).toBe("partial");
  expect(web.deepLinks.level).toBe("partial");
  expect(web.mediaControls.level).toBe("native");

  const unknown = capabilitiesFor("unknown");
  expect(unknown.menu.level).toBe("unknown");
  expect(APP_LINK_SCHEME).toBe("myt");
});

test("font stacks pick CJK-capable families per OS", () => {
  expect(fontStacksFor("windows").sans).toContain("'Segoe UI'");
  expect(fontStacksFor("windows").sans).toContain("'Microsoft YaHei'");
  expect(fontStacksFor("macos").sans).toContain("'PingFang SC'");
  expect(fontStacksFor("ios").serif).toContain("'Songti SC'");
  expect(fontStacksFor("linux").sans).toContain("'Noto Sans CJK SC'");
  expect(fontStacksFor("linux").mono).toContain("'DejaVu Sans Mono'");
  expect(fontStacksFor("android").sans).toContain("Roboto");
  expect(fontStacksFor("android").sans).toContain("'Noto Sans CJK SC'");
  expect(fontStacksFor("web").sans).toContain("system-ui");
  for (const os of ALL_OSES) {
    const stacks = fontStacksFor(os);
    expect(stacks.sans.endsWith("sans-serif")).toBe(true);
    expect(stacks.serif.endsWith("serif")).toBe(true);
    expect(stacks.mono.endsWith("monospace")).toBe(true);
  }
});

test("notification plan asks mobile and web once, skips desktop, defers to the Android host", () => {
  expect(notificationPlanFor("android", true)).toBe("android-host");
  expect(notificationPlanFor("android", false)).toBe("system-prompt");
  expect(notificationPlanFor("ios", false)).toBe("system-prompt");
  expect(notificationPlanFor("web", false)).toBe("browser-prompt");
  expect(notificationPlanFor("windows", false)).toBe("skip-desktop");
  expect(notificationPlanFor("macos", false)).toBe("skip-desktop");
  expect(notificationPlanFor("linux", false)).toBe("skip-desktop");
});

test("requestNotificationPermissionFor honors each permission state and never throws", async () => {
  const calls: string[] = [];
  const bridge = (permission: string, request: string, fail = false): SystemNotificationBridge => ({
    async permission() {
      calls.push("permission");
      if (fail) throw new Error("denied by test");
      return permission;
    },
    async request() {
      calls.push("request");
      if (fail) throw new Error("denied by test");
      return request;
    },
  });

  expect(await requestNotificationPermissionFor("windows", false, bridge("prompt", "granted"))).toBe("skipped");
  expect(await requestNotificationPermissionFor("android", true, bridge("prompt", "granted"))).toBe("skipped");
  expect(calls.length).toBe(0);

  expect(await requestNotificationPermissionFor("ios", false, bridge("prompt", "granted"))).toBe("granted");
  expect(await requestNotificationPermissionFor("ios", false, bridge("granted", "denied"))).toBe("granted");
  expect(await requestNotificationPermissionFor("web", false, bridge("denied", "granted"))).toBe("denied");
  expect(await requestNotificationPermissionFor("android", false, bridge("prompt", "denied"))).toBe("denied");
  expect(await requestNotificationPermissionFor("ios", false, bridge("prompt", "weird"))).toBe("unavailable");
  expect(await requestNotificationPermissionFor("ios", false, bridge("prompt", "granted", true))).toBe("unavailable");
  expect(normalizePermissionState("prompt")).toBe("prompt");
  expect(normalizePermissionState("whatever")).toBe("unavailable");
});
