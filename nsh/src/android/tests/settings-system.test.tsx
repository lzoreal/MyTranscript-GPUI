import { expect, open, test } from "nsh/test";
import type { AndroidHostStatus } from "../../platform/android";
import {
  buildSystemRows,
  buildSystemSummary,
  focusProtocolLabel,
  formatAndroidVersion,
  formatDeviceModel,
  mergeHostStatus,
  normalizeFocusProtocol,
  normalizePermissionState,
  permissionDetail,
  permissionLabel,
  permissionRequestFailureNotice,
  permissionRequestNotice,
  permissionTone,
} from "../settings/system";

const HOST_ENV = { android: true, hostAvailable: true };
const NO_HOST_ENV = { android: true, hostAvailable: false };
const NON_ANDROID_ENV = { android: false, hostAvailable: false };
const DISCONNECTED = { status: null, lyrics: null, lifecycle: null };

test("notification permission states map to labels, tones, details and truthful request notices", () => {
  expect(normalizePermissionState("granted")).toBe("granted");
  expect(normalizePermissionState("denied")).toBe("denied");
  expect(normalizePermissionState("prompt")).toBe("prompt");
  expect(normalizePermissionState("unavailable")).toBe("unavailable");
  expect(normalizePermissionState("weird")).toBe("unavailable");
  expect(normalizePermissionState(null)).toBe("unavailable");

  expect(permissionLabel("granted")).toBe("已授予");
  expect(permissionLabel("denied")).toBe("已拒绝");
  expect(permissionLabel("prompt")).toBe("待授权");
  expect(permissionLabel("unavailable")).toBe("不可用");

  expect(permissionTone("granted")).toBe("accent");
  expect(permissionTone("denied")).toBe("danger");
  expect(permissionTone("prompt")).toBe("soft");
  expect(permissionTone("unavailable")).toBe("muted");

  expect(permissionDetail("granted", HOST_ENV)).toBe("");
  expect(permissionDetail("denied", HOST_ENV)).toContain("系统设置");
  expect(permissionDetail("prompt", HOST_ENV)).toContain("尚未授予");
  expect(permissionDetail("unavailable", HOST_ENV)).toContain("宿主未返回");
  expect(permissionDetail("unavailable", NO_HOST_ENV)).toBe("未连接宿主");
  expect(permissionDetail("unavailable", NON_ANDROID_ENV)).toBe("当前环境非 Android");

  expect(permissionRequestNotice("granted", HOST_ENV)).toEqual({ kind: "success", text: "通知权限已授予" });
  const denied = permissionRequestNotice("denied", HOST_ENV);
  expect(denied.kind).toBe("error");
  expect(denied.text).toContain("通知权限被拒绝");
  expect(denied.text).not.toContain("已授予");
  const prompt = permissionRequestNotice("prompt", HOST_ENV);
  expect(prompt.kind).toBe("info");
  expect(prompt.text).toContain("待授权");
  const unavailable = permissionRequestNotice("unavailable", NO_HOST_ENV);
  expect(unavailable.kind).toBe("error");
  expect(unavailable.text).toContain("未连接宿主");
  expect(unavailable.text).not.toContain("已授予");
  expect(permissionRequestFailureNotice(new Error("permission_request_in_progress")).text).toContain(
    "permission_request_in_progress",
  );
});

test("device, Android version and protocol formatting never invent missing values", () => {
  expect(formatDeviceModel({ manufacturer: "Xiaomi", model: "Redmi K40" })).toBe("Xiaomi Redmi K40");
  expect(formatDeviceModel({ manufacturer: "Redmi", model: "Redmi K40" })).toBe("Redmi K40");
  expect(formatDeviceModel({ manufacturer: "Xiaomi", brand: "Redmi", model: "   " })).toBe("");
  expect(formatDeviceModel(null)).toBe("");

  expect(formatAndroidVersion({ androidRelease: "14", sdkInt: 34 })).toBe("Android 14 · API 34");
  expect(formatAndroidVersion({ androidRelease: "Android 14", sdkInt: 34 })).toBe("Android 14 · API 34");
  expect(formatAndroidVersion({ sdkInt: 33 })).toBe("API 33");
  expect(formatAndroidVersion({ androidRelease: "13" })).toBe("Android 13");
  expect(formatAndroidVersion({ androidRelease: "", sdkInt: 0 })).toBe("");

  expect(normalizeFocusProtocol("none")).toBe("none");
  expect(normalizeFocusProtocol("legacy")).toBe("legacy");
  expect(normalizeFocusProtocol("focus_v3")).toBe("focus_v3");
  expect(normalizeFocusProtocol("future")).toBeNull();
  const protocols: Array<[string, string]> = [
    ["none", "无"],
    ["legacy", "旧版焦点通知（HyperOS 1）"],
    ["focus_v3", "焦点通知 V3（HyperOS 2+）"],
  ];
  for (const [raw, label] of protocols) {
    const protocol = normalizeFocusProtocol(raw);
    expect(protocol).not.toBeNull();
    if (protocol) expect(focusProtocolLabel(protocol)).toBe(label);
  }
});

test("system rows reflect full host status, partial fields and lyrics/lifecycle fallbacks", () => {
  const full: AndroidHostStatus = {
    hostVersion: "1.0",
    manufacturer: "Xiaomi",
    model: "Redmi K40",
    androidRelease: "14",
    sdkInt: 34,
    focusProtocol: "focus_v3",
    lyricsAvailable: true,
    mediaServiceRunning: true,
    mediaSessionActive: false,
    lifecycle: "background",
  };
  const rows = buildSystemRows({ status: full, lyrics: null, lifecycle: null });
  expect(rows.map((r) => [r.key, r.value])).toEqual([
    ["hostVersion", "1.0"],
    ["device", "Xiaomi Redmi K40"],
    ["android", "Android 14 · API 34"],
    ["focusProtocol", "焦点通知 V3（HyperOS 2+）"],
    ["lyricsAvailable", "可用"],
    ["mediaService", "运行中"],
    ["mediaSession", "未激活"],
    ["lifecycle", "后台"],
  ]);
  expect(rows[0].testID).toBe("android-settings-system-host-version");
  expect(rows[4].testID).toBe("android-settings-system-lyrics");

  const merged = mergeHostStatus(
    { hostVersion: "1.0", model: "" },
    { hostVersion: "0.9", model: "K40", mediaServiceRunning: false },
  );
  expect(merged).toEqual({ hostVersion: "1.0", model: "K40", mediaServiceRunning: false });
  expect(mergeHostStatus(null, null)).toBeNull();
  expect(mergeHostStatus({}, { hostVersion: "0.9" })).toEqual({ hostVersion: "0.9" });
  expect(mergeHostStatus({}, null)).toBeNull();

  const partialRows = buildSystemRows({ status: { hostVersion: "1.0" }, lyrics: null, lifecycle: null });
  expect(partialRows.map((r) => r.key)).toEqual(["hostVersion"]);

  const summary = buildSystemSummary(
    {
      status: { mediaServiceRunning: false, lifecycle: "background" },
      lyrics: { protocol: "legacy", hyperOs: true, available: true },
      lifecycle: "foreground",
    },
    HOST_ENV,
  );
  expect(summary.connected).toBe(true);
  expect(summary.hostValue).toBe("已连接");
  expect(summary.reason).toBe("");
  expect(summary.rows.map((r) => [r.key, r.value])).toEqual([
    ["focusProtocol", "旧版焦点通知（HyperOS 1）"],
    ["lyricsAvailable", "可用"],
    ["mediaService", "未运行"],
    ["lifecycle", "前台"],
  ]);
});

test("disconnected, non-Android and failed system summaries degrade without fabricated rows", () => {
  const noHost = buildSystemSummary(DISCONNECTED, NO_HOST_ENV);
  expect(noHost.connected).toBe(false);
  expect(noHost.hostValue).toBe("未连接宿主");
  expect(noHost.reason).toBe("未检测到 Android 宿主");
  expect(noHost.rows).toEqual([]);

  const nonAndroid = buildSystemSummary(DISCONNECTED, NON_ANDROID_ENV);
  expect(nonAndroid.hostValue).toBe("未连接宿主");
  expect(nonAndroid.reason).toBe("当前环境非 Android");

  const failed = buildSystemSummary(DISCONNECTED, HOST_ENV, "timeout");
  expect(failed.connected).toBe(false);
  expect(failed.reason).toBe("读取失败：timeout");
  expect(failed.rows).toEqual([]);

  const empty = buildSystemSummary(DISCONNECTED, HOST_ENV);
  expect(empty.reason).toBe("读取失败：未获取到宿主系统信息");

  const emptyStatus = buildSystemSummary({ status: {}, lyrics: {}, lifecycle: null }, HOST_ENV);
  expect(emptyStatus.connected).toBe(false);
  expect(emptyStatus.hostValue).toBe("未连接宿主");
  expect(emptyStatus.rows).toEqual([]);
});

test("Android settings system section stays usable when the native host is unavailable", async () => {
  const app = await open("../../../App.tsx", { platform: "android" });
  await app.waitFor("id:android-topbar-me");
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-settings");
  await app.press("id:android-me-settings");
  await app.waitFor("id:android-settings-system-section");
  await app.waitFor("id:android-settings-system-host-reason");

  expect(app.texts("id:android-settings-system-host").join(" ")).toContain("未连接宿主");
  expect(app.texts("id:android-settings-system-host-reason").join(" ")).toContain("未检测到 Android 宿主");
  expect(app.texts("id:android-settings-system-permission").join(" ")).toBe("不可用");
  expect(app.texts("id:android-settings-system-permission-detail").join(" ")).toBe("未连接宿主");
  expect(app.viewStyle("id:android-settings-system-refresh")).not.toBeNull();
  expect(app.texts().join(" ")).not.toContain("焦点通知 V3");

  await app.press("id:android-settings-system-request-notification");
  await app.waitFor("id:android-settings-system-notice");
  const notice = app.texts("id:android-settings-system-notice").join(" ");
  expect(notice).toContain("无法申请通知权限");
  expect(notice).toContain("未连接宿主");
  expect(notice).not.toContain("已授予");
});
