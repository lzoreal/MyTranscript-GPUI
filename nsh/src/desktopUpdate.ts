// In-app update orchestration on top of `nsh/updater`.
//
// Every state reported here comes from the native module: a build without an
// update source says so, a failed check keeps its error, and installing only
// claims success when the native installer actually takes over. On desktop
// `installAndRestart` restarts the process and settles only on failure, so a
// resolved call is reported as "did not restart" rather than as installed.

import { openUrl, signal } from "nsh";
import {
  checkForUpdate,
  downloadUpdate,
  installAndRestart,
  installOnQuit,
  promptForUpdate,
  shellInfo,
  type AppUpdate,
  type UpdateProgress,
} from "nsh/updater";
import { showToast } from "./store";
import {
  UPDATE_UNAVAILABLE_TEXT,
  classifyUpdateError,
  initialUpdateState,
  type UpdateInfo,
  type UpdateState,
} from "./desktopUpdateState";

export const updateState = signal<UpdateState>(initialUpdateState());

/** Whether this build was packaged with an update source (false in dev/web). */
export function updateSourceConfigured(): boolean {
  try {
    const info = shellInfo();
    return Boolean(info && info.version);
  } catch {
    return false;
  }
}

function toInfo(found: AppUpdate): UpdateInfo {
  return {
    version: found.version,
    notes: found.notes ?? null,
    url: found.url,
    canInstall: Boolean(found.canInstall),
    shell: Boolean(found.shell),
  };
}

export async function checkAppUpdate(): Promise<void> {
  const cur = updateState();
  if (cur.phase === "checking" || cur.phase === "downloading" || cur.phase === "installing") return;
  if (!updateSourceConfigured()) {
    updateState.set({ ...initialUpdateState(), phase: "unavailable" });
    return;
  }
  updateState.set({ ...cur, phase: "checking", error: null, failedAt: null });
  try {
    const found = await checkForUpdate({ locale: "zh-CN" });
    const now = Date.now();
    if (found) {
      updateState.set({
        phase: "available",
        available: toInfo(found),
        downloaded: false,
        received: 0,
        total: null,
        error: null,
        failedAt: null,
        checkedAt: now,
      });
    } else {
      updateState.set({
        phase: "up-to-date",
        available: null,
        downloaded: false,
        received: 0,
        total: null,
        error: null,
        failedAt: null,
        checkedAt: now,
      });
    }
  } catch (err) {
    const failure = classifyUpdateError(err, "check");
    updateState.set({
      ...initialUpdateState(),
      phase: "error",
      error: failure.message,
      failedAt: "check",
      checkedAt: Date.now(),
    });
  }
}

export async function downloadAppUpdate(): Promise<void> {
  const cur = updateState();
  const info = cur.available;
  if (!info) return;
  if (cur.phase === "downloading" || cur.phase === "installing" || cur.phase === "checking") return;
  if (!info.canInstall) {
    updateState.update((s) => ({
      ...s,
      error: "下载失败：当前构建不支持应用内安装，请从发布页手动下载",
      failedAt: "download",
    }));
    return;
  }
  updateState.update((s) => ({
    ...s,
    phase: "downloading",
    downloaded: false,
    received: 0,
    total: null,
    error: null,
    failedAt: null,
  }));
  try {
    await downloadUpdate((progress: UpdateProgress) => {
      updateState.update((s) =>
        s.phase === "downloading" ? { ...s, received: progress.received, total: progress.total ?? s.total } : s,
      );
    });
    updateState.update((s) => ({
      ...s,
      phase: "downloaded",
      downloaded: true,
      error: null,
      failedAt: null,
    }));
  } catch (err) {
    const failure = classifyUpdateError(err, "download");
    if (failure.cancelled) {
      updateState.update((s) => ({
        ...s,
        phase: "available",
        downloaded: false,
        error: null,
        failedAt: null,
      }));
    } else {
      updateState.update((s) => ({
        ...s,
        phase: "available",
        downloaded: false,
        error: failure.message,
        failedAt: "download",
      }));
    }
  }
}

export async function installUpdateAndRestart(): Promise<void> {
  const cur = updateState();
  const info = cur.available;
  if (!info || !cur.downloaded) return;
  if (cur.phase === "installing" || cur.phase === "downloading" || cur.phase === "checking") return;
  if (!info.canInstall) {
    updateState.update((s) => ({ ...s, error: "安装失败：当前构建不支持应用内安装", failedAt: "install" }));
    return;
  }
  updateState.update((s) => ({ ...s, phase: "installing", error: null, failedAt: null }));
  try {
    await installAndRestart();
    updateState.update((s) => ({
      ...s,
      phase: "downloaded",
      downloaded: true,
      error: "安装未完成：应用没有重启",
      failedAt: "install",
    }));
  } catch (err) {
    const failure = classifyUpdateError(err, "install");
    updateState.update((s) => ({
      ...s,
      phase: "downloaded",
      downloaded: true,
      error: failure.message,
      failedAt: "install",
    }));
  }
}

export async function installUpdateOnQuit(): Promise<void> {
  const cur = updateState();
  const info = cur.available;
  if (!info || !cur.downloaded) return;
  if (cur.phase === "installing" || cur.phase === "downloading" || cur.phase === "checking") return;
  if (!info.canInstall) {
    updateState.update((s) => ({ ...s, error: "安装失败：当前构建不支持应用内安装", failedAt: "install" }));
    return;
  }
  try {
    await installOnQuit();
    updateState.update((s) => ({ ...s, phase: "install-on-quit", error: null, failedAt: null }));
  } catch (err) {
    const failure = classifyUpdateError(err, "install");
    updateState.update((s) => ({
      ...s,
      phase: "downloaded",
      downloaded: true,
      error: failure.message,
      failedAt: "install",
    }));
  }
}

export async function openUpdatePage(): Promise<void> {
  const url = updateState().available?.url;
  if (!url) return;
  try {
    const result = await openUrl(url);
    if (!result.opened) {
      updateState.update((s) => ({ ...s, error: "下载失败：无法打开更新页面", failedAt: "download" }));
    }
  } catch {
    updateState.update((s) => ({ ...s, error: "下载失败：无法打开更新页面", failedAt: "download" }));
  }
}

/** Help → 检查更新…: NSH's built-in prompt when packaged; clear degrade otherwise. */
export function promptForAppUpdate(): void {
  if (!updateSourceConfigured()) {
    showToast(UPDATE_UNAVAILABLE_TEXT);
    return;
  }
  try {
    void promptForUpdate({ locale: "zh-CN" }).catch(() => {});
  } catch (err) {
    console.warn("update prompt unavailable", err);
    showToast("当前构建未启用应用内更新（未配置更新源或开发环境）");
  }
}
