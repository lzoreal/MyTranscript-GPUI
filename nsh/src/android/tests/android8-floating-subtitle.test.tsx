import { expect, open, test } from "nsh/test";
import {
  FLOATING_SUBTITLE_DEFAULT_PRIMARY,
  normalizeFloatingSubtitlePayload,
  normalizeOverlayStatus,
  openOverlaySettings,
  overlayStatus,
  resetAdapterStateForTest,
  setFloatingSubtitleEnabled,
  syncFloatingSubtitle,
} from "../../platform/android";
import {
  buildFloatingSubtitlePayload,
  ensureFloatingSubtitleWatcher,
  floatingClock,
  stopFloatingSubtitleWatcherForTest,
  type FloatingSubtitleSnapshot,
} from "../../platform/androidFloatingSubtitle";
import {
  floatingSubtitlePermissionDeniedNotice,
  floatingSubtitlePermissionPromptNotice,
  floatingSubtitleSanitizedNotice,
  floatingSubtitleServiceLabel,
  floatingSubtitleToggleNotice,
  floatingSubtitleUnavailableNotice,
  overlayPermissionDetail,
  overlayPermissionGrantedNotice,
  overlayPermissionLabel,
  overlayPermissionTone,
  overlaySettingsOpenFailureNotice,
  overlaySettingsPromptNotice,
} from "../settings/system";

const APP = "../../../App.tsx";
const HOST_ENV = { android: true, hostAvailable: true };
const NO_HOST_ENV = { android: true, hostAvailable: false };
const NON_ANDROID_ENV = { android: false, hostAvailable: false };

function snapshot(overrides: Partial<FloatingSubtitleSnapshot> = {}): FloatingSubtitleSnapshot {
  return {
    track: {
      title: "第一集：开场",
      subtitle: "示例播客",
      transcript: [
        { time: 0, text: "Good morning everyone.", speaker: "Host" },
        { time: 5, text: "Welcome to the show.", speaker: "Host" },
        { time: 9, text: "Let us begin.", speaker: "Guest" },
      ],
      lyrics: null,
    },
    status: "playing",
    current: 6,
    ...overrides,
  };
}

test("floating subtitle payload: current sentence primary, next sentence secondary, time range footer", () => {
  const playing = buildFloatingSubtitlePayload(snapshot());
  expect(playing.title).toBe("第一集：开场");
  expect(playing.header).toBe("第一集：开场 · 示例播客");
  expect(playing.primary).toBe("Welcome to the show.");
  expect(playing.secondary).toBe("Let us begin.");
  expect(playing.footer).toBe("0:05–0:09");

  // Before the first line starts the opening line is previewed (same 50ms lead as the player).
  const opening = buildFloatingSubtitlePayload(snapshot({ current: 0 }));
  expect(opening.primary).toBe("Good morning everyone.");
  expect(opening.secondary).toBe("Welcome to the show.");
  expect(opening.footer).toBe("0:00–0:05");

  // Last line: no next sentence and the legacy 4s fallback range.
  const last = buildFloatingSubtitlePayload(snapshot({ current: 12 }));
  expect(last.primary).toBe("Let us begin.");
  expect(last.secondary).toBe("");
  expect(last.footer).toBe("0:09–0:13");

  // Lyrics are used when a track has no transcript; transcript wins when both exist.
  const lyricsOnly = buildFloatingSubtitlePayload(
    snapshot({
      track: {
        title: "Song",
        subtitle: "Artist",
        transcript: [],
        lyrics: [
          { time: 1, text: "first lyric" },
          { time: 8, text: "second lyric" },
        ],
      },
      current: 8,
    }),
  );
  expect(lyricsOnly.header).toBe("Song · Artist");
  expect(lyricsOnly.primary).toBe("second lyric");
  expect(lyricsOnly.secondary).toBe("");
  expect(lyricsOnly.footer).toBe("0:08–0:12");

  const both = buildFloatingSubtitlePayload(
    snapshot({
      track: {
        title: "Both",
        subtitle: "",
        transcript: [{ time: 1, text: "transcript wins" }],
        lyrics: [{ time: 1, text: "lyric loses" }],
      },
      current: 2,
    }),
  );
  expect(both.primary).toBe("transcript wins");
  expect(both.header).toBe("Both");
});

test("floating subtitle payload never fabricates lines for idle/no-caption tracks", () => {
  expect(buildFloatingSubtitlePayload({ track: null, status: "idle", current: 0 })).toEqual({
    title: "",
    header: "",
    primary: "还没有正在播放的单集",
    secondary: "",
    footer: "",
  });
  const empty = buildFloatingSubtitlePayload(
    snapshot({
      track: { title: "空单集", subtitle: "", transcript: [{ time: 0, text: "   " }], lyrics: [] },
    }),
  );
  expect(empty.title).toBe("空单集");
  expect(empty.primary).toBe("暂无字幕");
  expect(empty.secondary).toBe("");
  expect(empty.footer).toBe("");
});

test("floating clock and payload normalization trim, cap and keep a placeholder primary", () => {
  expect(floatingClock(-1)).toBe("0:00");
  expect(floatingClock(59.9)).toBe("0:59");
  expect(floatingClock(65)).toBe("1:05");
  expect(floatingClock(Number.NaN)).toBe("0:00");

  const clean = normalizeFloatingSubtitlePayload({
    title: "  Show  ",
    header: "  a \n b  ",
    primary: "   ",
    secondary: " next   line ",
    footer: "0:01–0:05",
  });
  expect(clean.title).toBe("Show");
  expect(clean.header).toBe("a b");
  expect(clean.primary).toBe(FLOATING_SUBTITLE_DEFAULT_PRIMARY);
  expect(clean.secondary).toBe("next line");

  const capped = normalizeFloatingSubtitlePayload({
    title: "t".repeat(400),
    header: "h".repeat(400),
    primary: "p".repeat(400),
    secondary: "s".repeat(400),
    footer: "f".repeat(100),
  });
  expect(capped.title.length).toBe(160);
  expect(capped.header.length).toBe(120);
  expect(capped.primary.length).toBe(240);
  expect(capped.secondary.length).toBe(200);
  expect(capped.footer.length).toBe(48);
});

test("overlay status normalization keeps permission/switch truthful and rejects malformed replies", () => {
  expect(normalizeOverlayStatus(null)).toBeNull();
  expect(normalizeOverlayStatus("granted")).toBeNull();
  expect(normalizeOverlayStatus({})).toBeNull();
  expect(normalizeOverlayStatus({ errorCode: "host_error" })).toBeNull();

  expect(normalizeOverlayStatus({ ok: true, overlay: "granted", canDrawOverlays: true, enabled: true, serviceRunning: true })).toEqual({
    permission: "granted",
    canDrawOverlays: true,
    enabled: true,
    serviceRunning: true,
  });
  expect(
    normalizeOverlayStatus({ ok: true, overlay: "denied", canDrawOverlays: false, enabled: false, serviceRunning: false }),
  ).toEqual({ permission: "denied", canDrawOverlays: false, enabled: false, serviceRunning: false });
  expect(
    normalizeOverlayStatus({
      ok: false,
      errorCode: "overlay_permission_missing",
      overlay: "denied",
      canDrawOverlays: false,
      enabled: false,
      serviceRunning: false,
    }),
  ).toEqual({
    permission: "denied",
    canDrawOverlays: false,
    enabled: false,
    serviceRunning: false,
    errorCode: "overlay_permission_missing",
  });
  expect(
    normalizeOverlayStatus({ ok: true, overlay: "denied", enabled: false, serviceRunning: false, sanitized: true })?.sanitized,
  ).toBe(true);
});

test("android overlay bridge degrades safely without a native host and never throws", async () => {
  resetAdapterStateForTest();
  expect(await overlayStatus()).toBeNull();
  expect(await openOverlaySettings()).toBe(false);
  expect(await setFloatingSubtitleEnabled(true)).toBeNull();
  expect(await setFloatingSubtitleEnabled(false)).toBeNull();
  expect(() => syncFloatingSubtitle({ title: "t", header: "h", primary: "p", secondary: "s", footer: "f" })).not.toThrow();
  expect(() => ensureFloatingSubtitleWatcher()).not.toThrow();
  stopFloatingSubtitleWatcherForTest();
});

test("overlay permission labels, tones, details and switch notices cover permission and bridge states", () => {
  expect(overlayPermissionLabel("granted")).toBe("已授权");
  expect(overlayPermissionLabel("denied")).toBe("未授权");
  expect(overlayPermissionLabel("prompt")).toBe("待授权");
  expect(overlayPermissionLabel("unavailable")).toBe("不可用");

  expect(overlayPermissionTone("granted")).toBe("accent");
  expect(overlayPermissionTone("denied")).toBe("soft");
  expect(overlayPermissionTone("unavailable")).toBe("muted");

  expect(overlayPermissionDetail("granted", HOST_ENV)).toBe("");
  expect(overlayPermissionDetail("denied", HOST_ENV)).toBe("未授予“显示在其他应用上层”权限，悬浮字幕无法显示");
  expect(overlayPermissionDetail("unavailable", HOST_ENV)).toBe("宿主未返回悬浮窗权限状态");
  expect(overlayPermissionDetail("unavailable", NO_HOST_ENV)).toBe("未连接宿主");
  expect(overlayPermissionDetail("unavailable", NON_ANDROID_ENV)).toBe("当前环境非 Android");

  expect(floatingSubtitleServiceLabel(true)).toBe("运行中");
  expect(floatingSubtitleServiceLabel(false)).toBe("未运行");
  expect(floatingSubtitleServiceLabel("true")).toBe("未运行");

  expect(floatingSubtitlePermissionPromptNotice()).toEqual({ kind: "info", text: "请允许“显示在其他应用上层”以显示悬浮字幕" });
  expect(floatingSubtitlePermissionDeniedNotice()).toEqual({
    kind: "error",
    text: "未授予“显示在其他应用上层”权限，悬浮字幕未开启",
  });
  expect(floatingSubtitleSanitizedNotice()).toEqual({
    kind: "info",
    text: "未授予“显示在其他应用上层”权限，悬浮字幕已关闭",
  });
  expect(overlayPermissionGrantedNotice()).toEqual({ kind: "success", text: "已授予“显示在其他应用上层”权限" });
  expect(overlaySettingsPromptNotice()).toEqual({ kind: "info", text: "请在系统设置中允许“显示在其他应用上层”" });
  expect(overlaySettingsOpenFailureNotice()).toEqual({ kind: "error", text: "无法打开系统悬浮窗权限设置" });
  expect(floatingSubtitleUnavailableNotice(NO_HOST_ENV)).toEqual({ kind: "error", text: "未连接 Android 宿主，悬浮字幕不可用" });
  expect(floatingSubtitleUnavailableNotice(NON_ANDROID_ENV)).toEqual({
    kind: "error",
    text: "当前环境非 Android，悬浮字幕不可用",
  });

  expect(floatingSubtitleToggleNotice("enable", null)).toEqual({ kind: "error", text: "悬浮字幕操作失败：宿主未响应" });
  expect(
    floatingSubtitleToggleNotice("enable", { enabled: true, serviceRunning: true, permission: "granted" }),
  ).toEqual({ kind: "success", text: "悬浮字幕已开启：开始播放后显示悬浮窗，暂停时自动收起" });
  expect(
    floatingSubtitleToggleNotice("enable", {
      enabled: false,
      serviceRunning: false,
      permission: "denied",
      errorCode: "overlay_permission_missing",
    }),
  ).toEqual({ kind: "error", text: "未授予“显示在其他应用上层”权限，悬浮字幕未开启" });
  expect(floatingSubtitleToggleNotice("enable", { enabled: false, permission: "granted" })).toEqual({
    kind: "error",
    text: "悬浮字幕未开启，请重试",
  });
  expect(floatingSubtitleToggleNotice("disable", { enabled: false })).toEqual({ kind: "success", text: "悬浮字幕已关闭" });
  expect(floatingSubtitleToggleNotice("disable", { enabled: true })).toEqual({ kind: "error", text: "悬浮字幕未关闭，请重试" });
});

test("settings system section floating subtitle rows stay truthful without a native host", async () => {
  const app = await open(APP, { platform: "android" });
  await app.waitFor("id:android-topbar-me");
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-settings");
  await app.press("id:android-me-settings");
  await app.waitFor("id:android-settings-floating-subtitle");
  await app.waitUntil(() => app.texts("id:android-settings-overlay-permission").join(" ") === "不可用");

  expect(app.texts("id:android-settings-overlay-permission").join(" ")).toBe("不可用");
  expect(app.texts("id:android-settings-overlay-permission-detail").join(" ")).toBe("未连接宿主");
  expect(app.accessibility("id:android-settings-floating-subtitle-toggle")!.checked).toBe("false");
  expect(app.shows("id:android-settings-floating-subtitle-service")).toBe(false);

  await app.press("id:android-settings-floating-subtitle-toggle");
  await app.waitUntil(() => (app.texts("id:android-settings-system-notice")[0] ?? "").includes("悬浮字幕不可用"));
  expect(app.texts("id:android-settings-system-notice").join(" ")).toBe("未连接 Android 宿主，悬浮字幕不可用");
  expect(app.accessibility("id:android-settings-floating-subtitle-toggle")!.checked).toBe("false");

  await app.press("id:android-settings-overlay-open-settings");
  await app.waitUntil(() => app.texts("id:android-settings-system-notice").join(" ") === "未连接 Android 宿主，悬浮字幕不可用");
});

test("settings system section drives the real host overlay switch, permission prompt and service state", async () => {
  let granted = false;
  let enabled = false;
  let serviceRunning = false;
  const settingsCalls: string[] = [];
  const setEnabledCalls: Array<{ enabled: boolean }> = [];

  const baseHandlers: Record<string, (data: any) => any> = {
    "myt.android.status": () => ({
      hostVersion: "r8-test",
      manufacturer: "Xiaomi",
      model: "Redmi K40",
      androidRelease: "14",
      sdkInt: 34,
      focusProtocol: "none",
      lyricsAvailable: true,
      mediaServiceRunning: false,
      mediaSessionActive: false,
    }),
    "myt.android.system.info": () => ({
      hostVersion: "r8-test",
      manufacturer: "Xiaomi",
      model: "Redmi K40",
      androidRelease: "14",
      sdkInt: 34,
      focusProtocol: "none",
      lyricsAvailable: true,
      mediaServiceRunning: false,
      mediaSessionActive: false,
    }),
    "myt.android.lyrics.state": () => ({ protocol: "none", hyperOs: false, available: false }),
    "myt.android.lifecycle.state": () => ({ state: "foreground" }),
    "myt.android.permissions.status": () => ({ name: "notifications", status: "granted", notificationsEnabled: true }),
    "myt.android.overlay.status": () => {
      settingsCalls.push("status");
      return {
        ok: true,
        enabled,
        serviceRunning,
        overlay: granted ? "granted" : "denied",
        canDrawOverlays: granted,
      };
    },
    "myt.android.overlay.settings": () => {
      settingsCalls.push("settings");
      return { ok: true, opened: true };
    },
    "myt.android.overlay.setEnabled": (data: any) => {
      setEnabledCalls.push(data);
      if (data.enabled) {
        if (!granted) {
          return {
            ok: false,
            errorCode: "overlay_permission_missing",
            enabled: false,
            serviceRunning: false,
            overlay: "denied",
            canDrawOverlays: false,
          };
        }
        enabled = true;
        serviceRunning = true;
      } else {
        enabled = false;
        serviceRunning = false;
      }
      return {
        ok: true,
        enabled,
        serviceRunning,
        overlay: granted ? "granted" : "denied",
        canDrawOverlays: granted,
      };
    },
    "myt.android.overlay.update": () => ({ ok: true, stored: true, visible: serviceRunning }),
  };

  const app = await open(APP, {
    platform: "android",
    host: { handlers: baseHandlers },
  });
  await app.waitFor("id:android-topbar-me");
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-settings");
  await app.press("id:android-me-settings");
  await app.waitFor("id:android-settings-floating-subtitle");
  await app.waitUntil(() => app.texts("id:android-settings-overlay-permission").join(" ") === "未授权");

  expect(app.texts("id:android-settings-overlay-permission").join(" ")).toBe("未授权");
  expect(app.texts("id:android-settings-overlay-permission-detail").join(" ")).toContain("显示在其他应用上层");
  expect(app.texts("id:android-settings-floating-subtitle-service").join(" ")).toBe("未运行");
  expect(app.accessibility("id:android-settings-floating-subtitle-toggle")!.checked).toBe("false");

  // Toggling on without permission asks for permission, opens system settings and keeps the switch off.
  await app.press("id:android-settings-floating-subtitle-toggle");
  await app.waitUntil(() => settingsCalls.includes("settings"));
  await app.waitUntil(() => (app.texts("id:android-settings-system-notice")[0] ?? "").includes("请允许“显示在其他应用上层”"));
  expect(setEnabledCalls.length).toBe(0);
  expect(app.accessibility("id:android-settings-floating-subtitle-toggle")!.checked).toBe("false");

  // After the user grants overlay permission in system settings, refresh reflects it truthfully.
  granted = true;
  await app.press("id:android-settings-system-refresh");
  await app.waitUntil(() => app.texts("id:android-settings-overlay-permission").join(" ") === "已授权");
  expect(app.texts("id:android-settings-overlay-permission-detail").join(" ")).toBe("");
  expect(app.texts("id:android-settings-overlay-open-settings").join(" ")).toBe("权限设置");
  expect(app.accessibility("id:android-settings-floating-subtitle-toggle")!.checked).toBe("false");

  // Toggle on now flips the host switch and shows the running service.
  await app.press("id:android-settings-floating-subtitle-toggle");
  await app.waitUntil(() => setEnabledCalls.length === 1);
  expect(setEnabledCalls[0]).toEqual({ enabled: true });
  await app.waitUntil(() => app.accessibility("id:android-settings-floating-subtitle-toggle")!.checked === "true");
  await app.waitUntil(() => app.texts("id:android-settings-floating-subtitle-service").join(" ") === "运行中");
  await app.waitUntil(() => (app.texts("id:android-settings-system-notice")[0] ?? "").startsWith("悬浮字幕已开启"));

  // Toggle off stops the service and clears the overlay frame.
  await app.press("id:android-settings-floating-subtitle-toggle");
  await app.waitUntil(() => setEnabledCalls.length === 2);
  expect(setEnabledCalls[1]).toEqual({ enabled: false });
  await app.waitUntil(() => app.accessibility("id:android-settings-floating-subtitle-toggle")!.checked === "false");
  await app.waitUntil(() => app.texts("id:android-settings-floating-subtitle-service").join(" ") === "未运行");
  await app.waitUntil(() => app.texts("id:android-settings-system-notice").join(" ") === "悬浮字幕已关闭");
});

test("revoked overlay permission sanitizes the persisted switch and explains it", async () => {
  let statusCalls = 0;
  const app = await open(APP, {
    platform: "android",
    host: {
      handlers: {
        "myt.android.status": () => ({
          hostVersion: "r8-test",
          manufacturer: "Xiaomi",
          model: "Redmi K40",
          androidRelease: "14",
          sdkInt: 34,
          focusProtocol: "none",
          lyricsAvailable: true,
          mediaServiceRunning: false,
          mediaSessionActive: false,
        }),
        "myt.android.system.info": () => ({ hostVersion: "r8-test", focusProtocol: "none", lyricsAvailable: true }),
        "myt.android.lyrics.state": () => ({ protocol: "none", hyperOs: false, available: false }),
        "myt.android.lifecycle.state": () => ({ state: "foreground" }),
        "myt.android.permissions.status": () => ({ name: "notifications", status: "granted", notificationsEnabled: true }),
        "myt.android.overlay.status": () => {
          statusCalls++;
          return {
            ok: true,
            enabled: false,
            serviceRunning: false,
            overlay: "denied",
            canDrawOverlays: false,
            sanitized: true,
          };
        },
        "myt.android.overlay.settings": () => ({ ok: true, opened: true }),
        "myt.android.overlay.setEnabled": () => ({ ok: false, errorCode: "overlay_permission_missing", enabled: false }),
      },
    },
  });
  await app.waitFor("id:android-topbar-me");
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-settings");
  await app.press("id:android-me-settings");
  await app.waitFor("id:android-settings-floating-subtitle");
  await app.waitUntil(() => (app.texts("id:android-settings-system-notice")[0] ?? "").includes("悬浮字幕已关闭"));
  expect(statusCalls).toBeGreaterThan(0);
  expect(app.texts("id:android-settings-system-notice").join(" ")).toBe("未授予“显示在其他应用上层”权限，悬浮字幕已关闭");
  expect(app.texts("id:android-settings-overlay-permission").join(" ")).toBe("未授权");
  expect(app.accessibility("id:android-settings-floating-subtitle-toggle")!.checked).toBe("false");
  expect(app.texts("id:android-settings-overlay-open-settings").join(" ")).toBe("去授权");

  // The permission button opens the system overlay screen even while unauthorized.
  await app.press("id:android-settings-overlay-open-settings");
  await app.waitUntil(() => app.texts("id:android-settings-system-notice").join(" ") === "请在系统设置中允许“显示在其他应用上层”");
});
