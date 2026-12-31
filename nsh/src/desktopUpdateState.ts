// Pure state, formatting and error classification for in-app updates.
// No native imports: unit tests cover this without an app engine.

export type UpdatePhase =
  | "idle"
  | "checking"
  | "up-to-date"
  | "available"
  | "downloading"
  | "downloaded"
  | "installing"
  | "install-on-quit"
  | "unavailable"
  | "error";

export type UpdateFailPoint = "check" | "download" | "install";

export interface UpdateInfo {
  version: string;
  notes?: string | null;
  url: string;
  canInstall: boolean;
  shell: boolean;
}

export interface UpdateState {
  phase: UpdatePhase;
  available: UpdateInfo | null;
  downloaded: boolean;
  received: number;
  total: number | null;
  error: string | null;
  failedAt: UpdateFailPoint | null;
  checkedAt: number | null;
}

/** Shown when the build has no update source or runs where apps do not update (dev/web). */
export const UPDATE_UNAVAILABLE_TEXT = "当前构建未启用应用内更新（未配置更新源或开发环境）";

export function initialUpdateState(): UpdateState {
  return {
    phase: "idle",
    available: null,
    downloaded: false,
    received: 0,
    total: null,
    error: null,
    failedAt: null,
    checkedAt: null,
  };
}

export function bytesLabel(bytes: number): string {
  const n = Number.isFinite(bytes) && bytes > 0 ? bytes : 0;
  if (n < 1024) return `${Math.round(n)} B`;
  const units = ["KB", "MB", "GB"];
  let value = n / 1024;
  let unit = 0;
  while (value >= 1024 && unit < units.length - 1) {
    value /= 1024;
    unit += 1;
  }
  return `${value.toFixed(1)} ${units[unit]}`;
}

/** Whole percent 0..100, or null when the total size is unknown. */
export function downloadPercent(received: number, total: number | null): number | null {
  if (total === null || !Number.isFinite(total) || total <= 0) return null;
  const r = Number.isFinite(received) && received > 0 ? received : 0;
  return Math.max(0, Math.min(100, Math.round((r / total) * 100)));
}

export function formatUpdateProgress(received: number, total: number | null): string {
  const pct = downloadPercent(received, total);
  if (pct === null || total === null) return `正在下载 ${bytesLabel(received)}`;
  return `正在下载 ${pct}% · ${bytesLabel(received)} / ${bytesLabel(total)}`;
}

export interface UpdateFailure {
  message: string;
  cancelled: boolean;
}

/** Turns an updater error into a user-facing line; never reports success. */
export function classifyUpdateError(err: unknown, point: UpdateFailPoint): UpdateFailure {
  const raw = (err ?? {}) as { name?: unknown; code?: unknown; message?: unknown };
  const name = typeof raw.name === "string" ? raw.name : "";
  const code = typeof raw.code === "string" ? raw.code : "";
  if (name === "AbortError" || code === "ABORT_ERR") {
    return { message: "已取消下载", cancelled: true };
  }
  let detail: string;
  switch (code) {
    case "ERR_NSH_UPDATE_NOT_DOWNLOADED":
      detail = "更新尚未下载完成";
      break;
    case "ERR_NSH_UPDATE_PERMISSION_REQUIRED":
      detail = "需要允许安装未知来源应用";
      break;
    case "ERR_FEATURE_UNAVAILABLE_ON_PLATFORM":
      detail = "当前构建不支持应用内安装";
      break;
    case "ERR_ACCESS_DENIED":
      detail = "系统拒绝了更新操作";
      break;
    default: {
      const text = typeof raw.message === "string" ? raw.message.trim() : typeof err === "string" ? err.trim() : "";
      if (/network|fetch|connect|offline|timeout|timed out/i.test(text)) detail = "无法连接更新服务器";
      else if (text) detail = text;
      else detail = point === "check" ? "检查更新失败" : point === "download" ? "下载更新失败" : "安装更新失败";
    }
  }
  const prefix = point === "check" ? "检查失败" : point === "download" ? "下载失败" : "安装失败";
  return { message: `${prefix}：${detail}`, cancelled: false };
}

/** The one-line status shown in the about page for the current state. */
export function updateStatusText(state: UpdateState, configured: boolean): string {
  if (!configured && (state.phase === "idle" || state.phase === "unavailable")) {
    return UPDATE_UNAVAILABLE_TEXT;
  }
  switch (state.phase) {
    case "idle":
      return "尚未检查";
    case "checking":
      return "正在检查更新…";
    case "up-to-date":
      return "已是最新版本";
    case "available":
      return state.available ? `发现新版本 v${state.available.version}` : "发现新版本";
    case "downloading":
      return formatUpdateProgress(state.received, state.total);
    case "downloaded":
      return state.available ? `v${state.available.version} 已下载，可安装` : "更新已下载，可安装";
    case "installing":
      return state.available ? `正在安装 v${state.available.version}…` : "正在安装…";
    case "install-on-quit":
      return state.available ? `v${state.available.version} 将在退出时安装` : "将在退出时安装";
    case "unavailable":
      return UPDATE_UNAVAILABLE_TEXT;
    case "error":
      return state.error || "检查更新失败";
    default:
      return UPDATE_UNAVAILABLE_TEXT;
  }
}
