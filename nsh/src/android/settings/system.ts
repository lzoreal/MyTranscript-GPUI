// Pure formatting/mapping for Android system and notification status.
import type {
  AndroidHostStatus,
  AndroidLifecycleState,
  AndroidPermissionState,
} from "../../platform/android";

export type SystemPermissionState = AndroidPermissionState;
export type SystemFocusProtocol = "none" | "legacy" | "focus_v3";
export type SystemLifecycleState = AndroidLifecycleState;
export type SystemValueTone = "ink" | "soft" | "muted" | "accent" | "danger";

export interface SystemEnvironment {
  android: boolean;
  hostAvailable: boolean;
}

export interface SystemLyricsData {
  protocol?: unknown;
  hyperOs?: unknown;
  available?: unknown;
}

export interface SystemStatusData {
  status: AndroidHostStatus | null;
  lyrics: SystemLyricsData | null;
  lifecycle: SystemLifecycleState | null;
}

export type SystemRowKey =
  | "hostVersion"
  | "device"
  | "android"
  | "focusProtocol"
  | "lyricsAvailable"
  | "mediaService"
  | "mediaSession"
  | "lifecycle";

export interface SystemRow {
  key: SystemRowKey;
  label: string;
  value: string;
  testID: string;
}

export interface SystemSummary {
  connected: boolean;
  hostValue: string;
  reason: string;
  rows: SystemRow[];
}

export interface SystemNotice {
  kind: "success" | "info" | "error";
  text: string;
}

const ROW_TEST_IDS: Record<SystemRowKey, string> = {
  hostVersion: "android-settings-system-host-version",
  device: "android-settings-system-device",
  android: "android-settings-system-android",
  focusProtocol: "android-settings-system-focus",
  lyricsAvailable: "android-settings-system-lyrics",
  mediaService: "android-settings-system-media-service",
  mediaSession: "android-settings-system-media-session",
  lifecycle: "android-settings-system-lifecycle",
};

const FOCUS_PROTOCOL_LABELS: Record<SystemFocusProtocol, string> = {
  none: "无",
  legacy: "旧版焦点通知（HyperOS 1）",
  focus_v3: "焦点通知 V3（HyperOS 2+）",
};

function cleanText(raw: unknown): string {
  if (typeof raw !== "string") return "";
  return raw.replace(/\s+/g, " ").trim();
}

export function normalizePermissionState(raw: unknown): SystemPermissionState {
  const value = typeof raw === "string" ? raw.trim() : "";
  if (value === "granted" || value === "denied" || value === "prompt") return value;
  return "unavailable";
}

export function permissionLabel(raw: unknown): string {
  switch (normalizePermissionState(raw)) {
    case "granted":
      return "已授予";
    case "denied":
      return "已拒绝";
    case "prompt":
      return "待授权";
    default:
      return "不可用";
  }
}

export function permissionTone(raw: unknown): SystemValueTone {
  switch (normalizePermissionState(raw)) {
    case "granted":
      return "accent";
    case "denied":
      return "danger";
    case "prompt":
      return "soft";
    default:
      return "muted";
  }
}

export function permissionDetail(raw: unknown, env: SystemEnvironment): string {
  switch (normalizePermissionState(raw)) {
    case "granted":
      return "";
    case "denied":
      return "系统通知权限被拒绝，请在系统设置中开启";
    case "prompt":
      return "尚未授予系统通知权限";
    default:
      if (!env.android) return "当前环境非 Android";
      if (!env.hostAvailable) return "未连接宿主";
      return "宿主未返回通知权限状态";
  }
}

export function errorText(error: unknown): string {
  if (error instanceof Error) {
    const message = cleanText(error.message);
    if (message) return message;
  }
  if (typeof error === "string") {
    const message = cleanText(error);
    if (message) return message;
  }
  return "未知错误";
}

export function permissionRequestNotice(raw: unknown, env: SystemEnvironment): SystemNotice {
  switch (normalizePermissionState(raw)) {
    case "granted":
      return { kind: "success", text: "通知权限已授予" };
    case "denied":
      return { kind: "error", text: "通知权限被拒绝，系统通知不会显示" };
    case "prompt":
      return { kind: "info", text: "系统未完成授权，通知权限仍为待授权" };
    default:
      return { kind: "error", text: `无法申请通知权限：${permissionDetail("unavailable", env)}` };
  }
}

export function permissionRequestFailureNotice(error: unknown): SystemNotice {
  return { kind: "error", text: `申请通知权限失败：${errorText(error)}` };
}

// ---------- floating subtitle overlay (system overlay permission + switch) ----------

export interface FloatingSubtitleToggleResult {
  enabled?: unknown;
  serviceRunning?: unknown;
  permission?: unknown;
  errorCode?: unknown;
}

/** Overlay permission is granted by the system settings toggle, not a runtime dialog. */
export function overlayPermissionLabel(raw: unknown): string {
  switch (normalizePermissionState(raw)) {
    case "granted":
      return "已授权";
    case "denied":
      return "未授权";
    case "prompt":
      return "待授权";
    default:
      return "不可用";
  }
}

export function overlayPermissionTone(raw: unknown): SystemValueTone {
  switch (normalizePermissionState(raw)) {
    case "granted":
      return "accent";
    case "denied":
    case "prompt":
      return "soft";
    default:
      return "muted";
  }
}

export function overlayPermissionDetail(raw: unknown, env: SystemEnvironment): string {
  switch (normalizePermissionState(raw)) {
    case "granted":
      return "";
    case "denied":
    case "prompt":
      return "未授予“显示在其他应用上层”权限，悬浮字幕无法显示";
    default:
      if (!env.android) return "当前环境非 Android";
      if (!env.hostAvailable) return "未连接宿主";
      return "宿主未返回悬浮窗权限状态";
  }
}

export function floatingSubtitleServiceLabel(running: unknown): string {
  return running === true ? "运行中" : "未运行";
}

export function floatingSubtitlePermissionPromptNotice(): SystemNotice {
  return { kind: "info", text: "请允许“显示在其他应用上层”以显示悬浮字幕" };
}

export function floatingSubtitlePermissionDeniedNotice(): SystemNotice {
  return { kind: "error", text: "未授予“显示在其他应用上层”权限，悬浮字幕未开启" };
}

export function floatingSubtitleSanitizedNotice(): SystemNotice {
  return { kind: "info", text: "未授予“显示在其他应用上层”权限，悬浮字幕已关闭" };
}

export function overlayPermissionGrantedNotice(): SystemNotice {
  return { kind: "success", text: "已授予“显示在其他应用上层”权限" };
}

export function overlaySettingsPromptNotice(): SystemNotice {
  return { kind: "info", text: "请在系统设置中允许“显示在其他应用上层”" };
}

export function overlaySettingsOpenFailureNotice(): SystemNotice {
  return { kind: "error", text: "无法打开系统悬浮窗权限设置" };
}

export function floatingSubtitleUnavailableNotice(env: SystemEnvironment): SystemNotice {
  if (!env.android) return { kind: "error", text: "当前环境非 Android，悬浮字幕不可用" };
  return { kind: "error", text: "未连接 Android 宿主，悬浮字幕不可用" };
}

/** Message for the result of flipping the overlay switch; null result = host did not answer. */
export function floatingSubtitleToggleNotice(
  action: "enable" | "disable",
  result: FloatingSubtitleToggleResult | null | undefined,
): SystemNotice {
  if (!result || typeof result !== "object") {
    return { kind: "error", text: "悬浮字幕操作失败：宿主未响应" };
  }
  const enabled = result.enabled === true;
  if (action === "disable") {
    return enabled ? { kind: "error", text: "悬浮字幕未关闭，请重试" } : { kind: "success", text: "悬浮字幕已关闭" };
  }
  if (enabled) {
    return { kind: "success", text: "悬浮字幕已开启：开始播放后显示悬浮窗，暂停时自动收起" };
  }
  if (result.errorCode === "overlay_permission_missing" || normalizePermissionState(result.permission) !== "granted") {
    return floatingSubtitlePermissionDeniedNotice();
  }
  return { kind: "error", text: "悬浮字幕未开启，请重试" };
}

export function normalizeFocusProtocol(raw: unknown): SystemFocusProtocol | null {
  if (raw === "none" || raw === "legacy" || raw === "focus_v3") return raw;
  return null;
}

export function focusProtocolLabel(protocol: SystemFocusProtocol): string {
  return FOCUS_PROTOCOL_LABELS[protocol];
}

function normalizeLifecycle(raw: unknown): SystemLifecycleState | null {
  if (raw === "foreground" || raw === "background") return raw;
  return null;
}

function lifecycleLabel(state: SystemLifecycleState): string {
  return state === "foreground" ? "前台" : "后台";
}

function meaningful(value: unknown): boolean {
  if (value === undefined || value === null) return false;
  if (typeof value === "string") return value.trim().length > 0;
  return true;
}

/**
 * Combines a fresh `getSystemInfo` response with the cached `probeHost` response.
 * Fresh fields win, while blank/missing fields keep the fallback value.
 */
export function mergeHostStatus(
  primary: AndroidHostStatus | null | undefined,
  fallback: AndroidHostStatus | null | undefined,
): AndroidHostStatus | null {
  const out: Record<string, unknown> = {};
  const apply = (source: AndroidHostStatus | null | undefined) => {
    if (!source || typeof source !== "object" || Array.isArray(source)) return;
    for (const [key, value] of Object.entries(source)) {
      if (meaningful(value)) out[key] = value;
    }
  };
  apply(fallback);
  apply(primary);
  return Object.keys(out).length > 0 ? (out as AndroidHostStatus) : null;
}

export function formatDeviceModel(status: AndroidHostStatus | null | undefined): string {
  const model = cleanText(status?.model);
  if (!model) return "";
  const manufacturer = cleanText(status?.manufacturer);
  if (!manufacturer) return model;
  if (model.toLowerCase().includes(manufacturer.toLowerCase())) return model;
  return `${manufacturer} ${model}`;
}

export function formatAndroidVersion(status: AndroidHostStatus | null | undefined): string {
  const release = cleanText(status?.androidRelease);
  const sdk =
    typeof status?.sdkInt === "number" && Number.isFinite(status.sdkInt) && status.sdkInt > 0
      ? Math.round(status.sdkInt)
      : null;
  if (release) {
    const version = /^android\b/i.test(release) ? release : `Android ${release}`;
    return sdk ? `${version} · API ${sdk}` : version;
  }
  return sdk ? `API ${sdk}` : "";
}

function hasLyricsData(raw: SystemLyricsData | null | undefined): raw is SystemLyricsData {
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) return false;
  return (
    normalizeFocusProtocol(raw.protocol) !== null ||
    typeof raw.available === "boolean" ||
    typeof raw.hyperOs === "boolean"
  );
}

export function buildSystemRows(data: SystemStatusData): SystemRow[] {
  const rows: SystemRow[] = [];
  const status = mergeHostStatus(data.status, null);
  const lyrics: SystemLyricsData | null = hasLyricsData(data.lyrics) ? data.lyrics : null;
  const ride = (key: SystemRowKey, label: string, value: string) => {
    rows.push({ key, label, value, testID: ROW_TEST_IDS[key] });
  };

  const hostVersion = cleanText(status?.hostVersion);
  if (hostVersion) ride("hostVersion", "宿主版本", hostVersion);

  const device = formatDeviceModel(status);
  if (device) ride("device", "设备型号", device);

  const android = formatAndroidVersion(status);
  if (android) ride("android", "Android 版本", android);

  const protocol = normalizeFocusProtocol(status?.focusProtocol) ?? normalizeFocusProtocol(lyrics?.protocol);
  if (protocol) ride("focusProtocol", "焦点通知协议", focusProtocolLabel(protocol));

  const lyricsAvailable =
    typeof status?.lyricsAvailable === "boolean"
      ? status.lyricsAvailable
      : typeof lyrics?.available === "boolean"
        ? lyrics.available
        : null;
  if (lyricsAvailable !== null) ride("lyricsAvailable", "歌词通知", lyricsAvailable ? "可用" : "不可用");

  if (typeof status?.mediaServiceRunning === "boolean") {
    ride("mediaService", "媒体服务", status.mediaServiceRunning ? "运行中" : "未运行");
  }
  if (typeof status?.mediaSessionActive === "boolean") {
    ride("mediaSession", "MediaSession", status.mediaSessionActive ? "活跃" : "未激活");
  }

  const lifecycle = normalizeLifecycle(data.lifecycle) ?? normalizeLifecycle(status?.lifecycle);
  if (lifecycle) ride("lifecycle", "前后台", lifecycleLabel(lifecycle));

  return rows;
}

export function buildSystemSummary(data: SystemStatusData, env: SystemEnvironment, error?: string | null): SystemSummary {
  const status = mergeHostStatus(data.status, null);
  const lyrics: SystemLyricsData | null = hasLyricsData(data.lyrics) ? data.lyrics : null;
  const lifecycle = normalizeLifecycle(data.lifecycle) ?? normalizeLifecycle(status?.lifecycle);
  const rows = buildSystemRows({ status, lyrics, lifecycle });
  const connected = status !== null || lyrics !== null || lifecycle !== null;
  if (connected) {
    return { connected: true, hostValue: "已连接", reason: "", rows };
  }
  let reason: string;
  if (!env.android) {
    reason = "当前环境非 Android";
  } else if (!env.hostAvailable) {
    reason = "未检测到 Android 宿主";
  } else {
    const message = cleanText(error);
    reason = message ? `读取失败：${message}` : "读取失败：未获取到宿主系统信息";
  }
  return { connected: false, hostValue: "未连接宿主", reason, rows: [] };
}
