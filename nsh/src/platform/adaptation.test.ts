import { expect, test } from "nsh/test";
import {
  APP_LINK_SCHEME,
  UI_SHELL_STORAGE_KEY,
  capabilitiesFor,
  capabilitiesForCurrentOs,
  currentOs,
  currentProfile,
  currentUiShell,
  fontStacksFor,
  isMobileUserAgent,
  normalizeOs,
  normalizePermissionState,
  normalizeUiShell,
  notificationPlanFor,
  profileFor,
  requestNotificationPermissionFor,
  savedWebShell,
  shellOverrideFromQuery,
  uiShellFor,
  webUiShellFor,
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

// ---------- 界面壳 (mobile / desktop shell) ----------

const DESKTOP_WINDOWS_UA =
  "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36";
const DESKTOP_MAC_UA =
  "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.6 Safari/605.1.15";
const IPHONE_UA =
  "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1";
const ANDROID_PHONE_UA =
  "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36";
const IPAD_UA =
  "Mozilla/5.0 (iPad; CPU OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1";
const HARMONY_PHONE_UA =
  "Mozilla/5.0 (Phone; OpenHarmony 5.0) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/114.0.0.0 Safari/537.36 ArkWeb/4.1.6.1 Mobile";
const WINDOWS_PHONE_UA =
  "Mozilla/5.0 (Windows Phone 10.0; Android 6.0.1; Microsoft; Lumia 950) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/52.0.2743.116 Mobile Safari/537.36 Edge/15.15063";

// What nsh reports for a browser: a desktop one (wide viewport + mouse) and a phone one.
const DESKTOP_WEB = { desktop: true, idiom: "desktop", userAgent: DESKTOP_WINDOWS_UA };
const PHONE_WEB = { desktop: false, idiom: "phone", userAgent: IPHONE_UA };

test("normalizeUiShell accepts only mobile and desktop, ignoring case and surrounding space", () => {
  expect(normalizeUiShell("mobile")).toBe("mobile");
  expect(normalizeUiShell(" MOBILE ")).toBe("mobile");
  expect(normalizeUiShell("desktop")).toBe("desktop");
  expect(normalizeUiShell("\tDesktop\n")).toBe("desktop");
  for (const raw of ["", "auto", "default", "tablet", "phone", "web", "1", null, undefined, 42, {}]) {
    expect(normalizeUiShell(raw)).toBeNull();
  }
});

test("isMobileUserAgent recognises phone UAs and leaves desktop browsers alone", () => {
  for (const ua of [IPHONE_UA, ANDROID_PHONE_UA, IPAD_UA, HARMONY_PHONE_UA, WINDOWS_PHONE_UA, "Generic Mobile Safari"]) {
    expect(isMobileUserAgent(ua)).toBe(true);
  }
  for (const ua of [DESKTOP_WINDOWS_UA, DESKTOP_MAC_UA, "Mozilla/5.0 (X11; Linux x86_64)", "", "curl/8.0", null, undefined, 42]) {
    expect(isMobileUserAgent(ua)).toBe(false);
  }
});

test("uiShellFor fixes native shells: Android/iOS mobile, Windows/macOS/Linux desktop", () => {
  const forceDesktop = { desktop: true, idiom: "desktop", userAgent: DESKTOP_WINDOWS_UA, override: "desktop" };
  const forceMobile = { desktop: false, idiom: "phone", userAgent: IPHONE_UA, override: "mobile" };

  expect(uiShellFor("android")).toBe("mobile");
  expect(uiShellFor("android", forceDesktop)).toBe("mobile");
  expect(uiShellFor("android", { ...forceDesktop, override: "mobile" })).toBe("mobile");
  expect(uiShellFor("ios")).toBe("mobile");
  expect(uiShellFor("ios", forceDesktop)).toBe("mobile");
  expect(uiShellFor("ios", { ...forceMobile, override: "desktop" })).toBe("mobile");

  expect(uiShellFor("windows")).toBe("desktop");
  expect(uiShellFor("windows", forceMobile)).toBe("desktop");
  expect(uiShellFor("windows", { ...forceMobile, override: "mobile" })).toBe("desktop");
  expect(uiShellFor("macos")).toBe("desktop");
  expect(uiShellFor("macos", forceMobile)).toBe("desktop");
  expect(uiShellFor("linux")).toBe("desktop");
  expect(uiShellFor("linux", forceMobile)).toBe("desktop");

  // A platform outside the supported set has no mobile shell of its own: desktop, never overridden.
  expect(uiShellFor("unknown", forceDesktop)).toBe("desktop");
  expect(uiShellFor("unknown", forceMobile)).toBe("desktop");
});

test("uiShellFor picks the web shell by idiom, phone UA, desktop flag, then desktop", () => {
  // No signals at all: desktop.
  expect(uiShellFor("web")).toBe("desktop");
  expect(uiShellFor("web", {})).toBe("desktop");
  expect(uiShellFor("web", DESKTOP_WEB)).toBe("desktop");
  expect(uiShellFor("web", { desktop: true, idiom: "terminal", userAgent: null })).toBe("desktop");
  // A Macintosh UA (including iPadOS asking for the desktop site) stays desktop.
  expect(uiShellFor("web", { desktop: true, idiom: "desktop", userAgent: DESKTOP_MAC_UA })).toBe("desktop");

  // platform.idiom phone/pad/tv wins even over a desktop UA and a true desktop flag.
  for (const idiom of ["phone", "pad", "tv", " PHONE "]) {
    expect(uiShellFor("web", { desktop: true, idiom, userAgent: DESKTOP_WINDOWS_UA })).toBe("mobile");
  }
  // A phone UA is mobile even when the idiom says desktop.
  for (const userAgent of [IPHONE_UA, ANDROID_PHONE_UA, IPAD_UA, HARMONY_PHONE_UA, WINDOWS_PHONE_UA]) {
    expect(uiShellFor("web", { desktop: true, idiom: "desktop", userAgent })).toBe("mobile");
  }
  // platform.desktop === false is mobile when nothing else decided.
  expect(uiShellFor("web", { desktop: false })).toBe("mobile");
  expect(uiShellFor("web", { desktop: false, idiom: "desktop", userAgent: DESKTOP_WINDOWS_UA })).toBe("mobile");
  // A missing desktop flag does not make the web mobile on its own.
  expect(uiShellFor("web", { desktop: null, idiom: null, userAgent: null })).toBe("desktop");
  expect(uiShellFor("web", { desktop: undefined, idiom: "", userAgent: "" })).toBe("desktop");
});

test("uiShellFor lets ?shell= override the web pick in both directions", () => {
  expect(uiShellFor("web", { ...DESKTOP_WEB, override: "mobile" })).toBe("mobile");
  expect(uiShellFor("web", { ...DESKTOP_WEB, override: " MOBILE " })).toBe("mobile");
  expect(uiShellFor("web", { ...PHONE_WEB, override: "desktop" })).toBe("desktop");
  expect(uiShellFor("web", { ...PHONE_WEB, override: "Desktop" })).toBe("desktop");
  // "auto", empty or unknown values fall back to auto-detection.
  expect(uiShellFor("web", { ...DESKTOP_WEB, override: "auto" })).toBe("desktop");
  expect(uiShellFor("web", { ...PHONE_WEB, override: "auto" })).toBe("mobile");
  expect(uiShellFor("web", { ...PHONE_WEB, override: "" })).toBe("mobile");
  expect(uiShellFor("web", { ...PHONE_WEB, override: "tablet" })).toBe("mobile");
  expect(uiShellFor("web", { ...DESKTOP_WEB, override: "tablet" })).toBe("desktop");
  expect(uiShellFor("web", { ...DESKTOP_WEB, override: null })).toBe("desktop");
  expect(uiShellFor("web", { ...PHONE_WEB, override: undefined })).toBe("mobile");
});

test("shellOverrideFromQuery reads shell= before any fragment", () => {
  expect(shellOverrideFromQuery(null)).toBeNull();
  expect(shellOverrideFromQuery(undefined)).toBeNull();
  expect(shellOverrideFromQuery(42)).toBeNull();
  expect(shellOverrideFromQuery("")).toBeNull();
  expect(shellOverrideFromQuery("https://myt.example/")).toBeNull();
  expect(shellOverrideFromQuery("https://myt.example/#shell=mobile")).toBeNull();
  expect(shellOverrideFromQuery("https://myt.example/?shell")).toBeNull();
  expect(shellOverrideFromQuery("https://myt.example/?shell=tablet")).toBeNull();
  expect(shellOverrideFromQuery("https://myt.example/?other=mobile")).toBeNull();

  expect(shellOverrideFromQuery("https://myt.example/?shell=mobile")).toEqual({ kind: "shell", shell: "mobile" });
  expect(shellOverrideFromQuery("https://myt.example/?a=1&shell=desktop&b=2")).toEqual({ kind: "shell", shell: "desktop" });
  expect(shellOverrideFromQuery("https://myt.example/?shell=MOBILE")).toEqual({ kind: "shell", shell: "mobile" });
  expect(shellOverrideFromQuery("https://myt.example/?Shell=Desktop")).toEqual({ kind: "shell", shell: "desktop" });
  expect(shellOverrideFromQuery("https://myt.example/?shell=%6Dobile")).toEqual({ kind: "shell", shell: "mobile" });
  expect(shellOverrideFromQuery("https://myt.example/?shell=mobile+")).toEqual({ kind: "shell", shell: "mobile" });
  expect(shellOverrideFromQuery("https://myt.example/?sh%65ll=mobile")).toEqual({ kind: "shell", shell: "mobile" });
  expect(shellOverrideFromQuery("https://myt.example/?shell=mobile#/player?shell=desktop")).toEqual({
    kind: "shell",
    shell: "mobile",
  });

  for (const address of [
    "https://myt.example/?shell=auto",
    "https://myt.example/?a=1&shell=default",
    "https://myt.example/?shell=",
    "https://myt.example/?shell=auto#/me",
  ]) {
    expect(shellOverrideFromQuery(address)).toEqual({ kind: "auto" });
  }
  // Malformed escapes never throw; the value is simply not a shell name.
  expect(shellOverrideFromQuery("https://myt.example/?shell=%E0%A4%A")).toBeNull();
});

test("webUiShellFor: address override beats saved choice beats detection; auto ignores the saved choice", () => {
  // No address, no saved choice: detection.
  expect(webUiShellFor(null, null, DESKTOP_WEB)).toBe("desktop");
  expect(webUiShellFor(null, null, PHONE_WEB)).toBe("mobile");
  expect(webUiShellFor("https://myt.example/", null, PHONE_WEB)).toBe("mobile");

  // A saved choice applies when the address has no shell= (or an unknown one).
  expect(webUiShellFor(null, "mobile", DESKTOP_WEB)).toBe("mobile");
  expect(webUiShellFor("https://myt.example/", "mobile", DESKTOP_WEB)).toBe("mobile");
  expect(webUiShellFor("https://myt.example/?shell=tablet", "mobile", DESKTOP_WEB)).toBe("mobile");
  expect(webUiShellFor(null, "desktop", PHONE_WEB)).toBe("desktop");

  // ?shell= wins over the saved choice and over detection.
  expect(webUiShellFor("https://myt.example/?shell=mobile", "desktop", DESKTOP_WEB)).toBe("mobile");
  expect(webUiShellFor("https://myt.example/?shell=desktop", "mobile", PHONE_WEB)).toBe("desktop");

  // ?shell=auto clears the saved choice and goes back to detection.
  expect(webUiShellFor("https://myt.example/?shell=auto", "mobile", DESKTOP_WEB)).toBe("desktop");
  expect(webUiShellFor("https://myt.example/?shell=auto", "desktop", PHONE_WEB)).toBe("mobile");
});

test("web shell choice storage key and saved signal start empty", () => {
  expect(UI_SHELL_STORAGE_KEY).toBe("mt.nsh.ui.shell");
  expect(savedWebShell()).toBeNull();
});

test("currentUiShell returns a valid shell on the host running the tests", () => {
  const os = currentOs();
  const shell = currentUiShell();
  expect(shell === "mobile" || shell === "desktop").toBe(true);
  if (os === "android" || os === "ios") expect(shell).toBe("mobile");
  if (os === "windows" || os === "macos" || os === "linux") expect(shell).toBe("desktop");
  if (os !== "web") expect(shell).toBe(uiShellFor(os));
});
