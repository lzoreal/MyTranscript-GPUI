// Reactive state and real bridge wiring for the Android settings system section.
import { signal } from "nsh";
import {
  appLifecycleState,
  getSystemInfo,
  hostAvailable,
  isAndroid,
  lyricsState,
  notificationPermission,
  onLifecycle,
  openOverlaySettings,
  overlayStatus,
  probeHost,
  requestNotificationPermission,
  setFloatingSubtitleEnabled,
  type AndroidHostStatus,
  type AndroidLifecycleState,
  type AndroidLyricsState,
  type AndroidOverlayStatus,
} from "../../platform/android";
import { ensureFloatingSubtitleWatcher } from "../../platform/androidFloatingSubtitle";
import {
  errorText,
  floatingSubtitlePermissionDeniedNotice,
  floatingSubtitlePermissionPromptNotice,
  floatingSubtitleSanitizedNotice,
  floatingSubtitleToggleNotice,
  floatingSubtitleUnavailableNotice,
  mergeHostStatus,
  normalizePermissionState,
  overlayPermissionGrantedNotice,
  overlaySettingsOpenFailureNotice,
  overlaySettingsPromptNotice,
  permissionRequestFailureNotice,
  permissionRequestNotice,
  type SystemEnvironment,
  type SystemNotice,
  type SystemPermissionState,
} from "./system";

function currentEnvironment(): SystemEnvironment {
  try {
    return { android: isAndroid(), hostAvailable: hostAvailable() };
  } catch {
    return { android: false, hostAvailable: false };
  }
}

export const systemEnvironment = signal<SystemEnvironment>(currentEnvironment());
export const systemLoading = signal<boolean>(true);
export const systemLoaded = signal<boolean>(false);
export const systemStatus = signal<AndroidHostStatus | null>(null);
export const systemLyrics = signal<AndroidLyricsState | null>(null);
export const systemLifecycle = signal<AndroidLifecycleState | null>(null);
export const systemPermission = signal<SystemPermissionState>("unavailable");
export const systemPermissionLoaded = signal<boolean>(false);
export const systemRequestingPermission = signal<boolean>(false);
export const systemError = signal<string | null>(null);
export const systemNotice = signal<SystemNotice | null>(null);

export interface SystemFloatingSubtitleState {
  loaded: boolean;
  enabled: boolean;
  serviceRunning: boolean;
  permission: SystemPermissionState;
  busy: boolean;
}

/** Real overlay switch/permission/service state read from the native host (never faked). */
export const systemFloatingSubtitle = signal<SystemFloatingSubtitleState>({
  loaded: false,
  enabled: false,
  serviceRunning: false,
  permission: "unavailable",
  busy: false,
});

let refreshSeq = 0;
let requestSeq = 0;
let permissionVersion = 0;
let noticeVersion = 0;

/** Re-reads host/system info, lyrics, lifecycle and notification permission; never throws. */
export async function refreshSystemStatus(): Promise<void> {
  const seq = ++refreshSeq;
  const env = currentEnvironment();
  const readPermissionVersion = permissionVersion;
  systemEnvironment.set(env);
  systemLoading.set(true);
  systemError.set(null);
  noticeVersion++;
  const noticeAtStart = noticeVersion;
  systemNotice.set(null);

  try {
    const settled = await Promise.allSettled([
      getSystemInfo(),
      env.hostAvailable ? probeHost() : Promise.resolve(null),
      lyricsState(),
      appLifecycleState(),
      notificationPermission(),
      env.hostAvailable ? overlayStatus() : Promise.resolve(null),
    ]);
    if (seq !== refreshSeq) return;

    const infoResult = settled[0] as PromiseSettledResult<AndroidHostStatus | null>;
    const probeResult = settled[1] as PromiseSettledResult<AndroidHostStatus | null>;
    const lyricsResult = settled[2] as PromiseSettledResult<AndroidLyricsState | null>;
    const lifecycleResult = settled[3] as PromiseSettledResult<AndroidLifecycleState | null>;
    const permissionResult = settled[4] as PromiseSettledResult<SystemPermissionState>;
    const overlayResult = settled[5] as PromiseSettledResult<AndroidOverlayStatus | null>;

    const failed: string[] = [];
    for (const result of settled) {
      if (result.status === "rejected") failed.push(errorText(result.reason));
    }

    const info = infoResult.status === "fulfilled" ? infoResult.value : null;
    const probed = probeResult.status === "fulfilled" ? probeResult.value : null;
    const lyrics = lyricsResult.status === "fulfilled" ? lyricsResult.value : null;
    const lifecycle = lifecycleResult.status === "fulfilled" ? lifecycleResult.value : null;
    const overlay = overlayResult.status === "fulfilled" ? overlayResult.value : null;

    systemStatus.set(mergeHostStatus(info, probed));
    systemLyrics.set(lyrics && typeof lyrics === "object" ? lyrics : null);
    systemLifecycle.set(lifecycle === "foreground" || lifecycle === "background" ? lifecycle : null);
    const overlaySanitized = applyOverlayStatus(overlay);
    if (overlay) ensureFloatingSubtitleWatcher();

    if (permissionVersion === readPermissionVersion && !systemRequestingPermission()) {
      if (permissionResult.status === "fulfilled") {
        systemPermission.set(normalizePermissionState(permissionResult.value));
        systemPermissionLoaded.set(true);
      } else if (!systemPermissionLoaded()) {
        systemPermission.set("unavailable");
        systemPermissionLoaded.set(true);
      }
    }

    const firstError = failed.length > 0 ? failed[0] : null;
    systemError.set(firstError);
    if (firstError && noticeVersion === noticeAtStart) {
      noticeVersion++;
      systemNotice.set({ kind: "error", text: `刷新系统状态失败：${firstError}` });
    } else if (overlaySanitized && noticeVersion === noticeAtStart) {
      noticeVersion++;
      systemNotice.set(floatingSubtitleSanitizedNotice());
    }
    systemLoaded.set(true);
  } catch (error) {
    if (seq !== refreshSeq) return;
    const message = errorText(error);
    systemError.set(message);
    if (!systemLoaded()) systemLoaded.set(true);
    if (noticeVersion === noticeAtStart) {
      noticeVersion++;
      systemNotice.set({ kind: "error", text: `刷新系统状态失败：${message}` });
    }
  } finally {
    if (seq === refreshSeq) systemLoading.set(false);
  }
}

/** Shows the real notification permission prompt and updates from its resolved state. */
export async function requestSystemNotificationPermission(): Promise<void> {
  if (systemRequestingPermission()) return;
  const seq = ++requestSeq;
  const env = currentEnvironment();
  permissionVersion++;
  systemEnvironment.set(env);
  systemRequestingPermission.set(true);
  noticeVersion++;
  systemNotice.set(null);

  try {
    const raw = await requestNotificationPermission();
    if (seq !== requestSeq) return;
    const next = normalizePermissionState(raw);
    systemPermission.set(next);
    systemPermissionLoaded.set(true);
    noticeVersion++;
    systemNotice.set(permissionRequestNotice(next, env));
  } catch (error) {
    if (seq !== requestSeq) return;
    noticeVersion++;
    systemNotice.set(permissionRequestFailureNotice(error));
  } finally {
    if (seq === requestSeq) {
      permissionVersion++;
      systemRequestingPermission.set(false);
    }
  }
}

function applyOverlayStatus(raw: AndroidOverlayStatus | null): boolean {
  const prev = systemFloatingSubtitle();
  if (!raw) {
    systemFloatingSubtitle.set({
      loaded: true,
      enabled: false,
      serviceRunning: false,
      permission: "unavailable",
      busy: prev.busy,
    });
    return false;
  }
  systemFloatingSubtitle.set({
    loaded: true,
    enabled: raw.enabled === true,
    serviceRunning: raw.serviceRunning === true,
    permission: normalizePermissionState(raw.permission),
    busy: prev.busy,
  });
  return raw.sanitized === true;
}

let overlayReturnOff: (() => void) | null = null;
let overlayEnableOnReturn = false;
let overlayReturnSeq = 0;

function watchOverlayReturn(enableOnReturn: boolean): void {
  overlayEnableOnReturn = enableOnReturn;
  if (overlayReturnOff) return;
  try {
    overlayReturnOff = onLifecycle((event) => {
      if (event.state !== "foreground") return;
      void resolveOverlayReturn();
    });
  } catch {
    overlayReturnOff = null;
  }
}

function cancelOverlayReturnWatch(): void {
  overlayEnableOnReturn = false;
  const off = overlayReturnOff;
  overlayReturnOff = null;
  if (off) {
    try {
      off();
    } catch {
      /* ignored */
    }
  }
}

async function resolveOverlayReturn(): Promise<void> {
  const seq = ++overlayReturnSeq;
  const shouldEnable = overlayEnableOnReturn;
  cancelOverlayReturnWatch();
  const before = systemFloatingSubtitle().permission;
  const raw = await overlayStatus();
  if (seq !== overlayReturnSeq) return;
  applyOverlayStatus(raw);
  const after = systemFloatingSubtitle();
  if (shouldEnable) {
    if (raw && after.permission === "granted") {
      systemFloatingSubtitle.set({ ...after, busy: true });
      try {
        const next = await setFloatingSubtitleEnabled(true);
        if (seq !== overlayReturnSeq) return;
        applyOverlayStatus(next);
        ensureFloatingSubtitleWatcher();
        noticeVersion++;
        systemNotice.set(floatingSubtitleToggleNotice("enable", next));
      } finally {
        if (seq === overlayReturnSeq) {
          systemFloatingSubtitle.set({ ...systemFloatingSubtitle(), busy: false });
        }
      }
    } else {
      noticeVersion++;
      systemNotice.set(floatingSubtitlePermissionDeniedNotice());
    }
    return;
  }
  if (raw && before !== "granted" && after.permission === "granted") {
    noticeVersion++;
    systemNotice.set(overlayPermissionGrantedNotice());
  }
}

/** Flips the real floating subtitle switch; requests overlay permission first when missing. */
export async function toggleSystemFloatingSubtitle(want: boolean): Promise<void> {
  const env = currentEnvironment();
  systemEnvironment.set(env);
  const current = systemFloatingSubtitle();
  if (current.busy) return;
  noticeVersion++;
  systemNotice.set(null);
  if (!env.android || !env.hostAvailable) {
    systemNotice.set(floatingSubtitleUnavailableNotice(env));
    return;
  }
  systemFloatingSubtitle.set({ ...current, busy: true });
  try {
    if (want) {
      if (current.permission !== "granted") {
        const opened = await openOverlaySettings();
        if (opened) watchOverlayReturn(true);
        noticeVersion++;
        systemNotice.set(opened ? floatingSubtitlePermissionPromptNotice() : overlaySettingsOpenFailureNotice());
        return;
      }
      const next = await setFloatingSubtitleEnabled(true);
      applyOverlayStatus(next);
      if (next && next.enabled) ensureFloatingSubtitleWatcher();
      noticeVersion++;
      systemNotice.set(floatingSubtitleToggleNotice("enable", next));
    } else {
      const next = await setFloatingSubtitleEnabled(false);
      applyOverlayStatus(next);
      noticeVersion++;
      systemNotice.set(floatingSubtitleToggleNotice("disable", next));
    }
  } catch (error) {
    noticeVersion++;
    systemNotice.set({ kind: "error", text: `悬浮字幕操作失败：${errorText(error)}` });
  } finally {
    systemFloatingSubtitle.set({ ...systemFloatingSubtitle(), busy: false });
  }
}

/** Opens the system overlay-permission screen and refreshes status when the app returns. */
export async function requestSystemOverlayPermission(): Promise<void> {
  const env = currentEnvironment();
  systemEnvironment.set(env);
  const current = systemFloatingSubtitle();
  if (current.busy) return;
  noticeVersion++;
  systemNotice.set(null);
  if (!env.android || !env.hostAvailable) {
    systemNotice.set(floatingSubtitleUnavailableNotice(env));
    return;
  }
  systemFloatingSubtitle.set({ ...current, busy: true });
  try {
    const opened = await openOverlaySettings();
    if (opened) watchOverlayReturn(false);
    noticeVersion++;
    systemNotice.set(opened ? overlaySettingsPromptNotice() : overlaySettingsOpenFailureNotice());
  } catch (error) {
    noticeVersion++;
    systemNotice.set({ kind: "error", text: `无法打开系统悬浮窗权限设置：${errorText(error)}` });
  } finally {
    systemFloatingSubtitle.set({ ...systemFloatingSubtitle(), busy: false });
  }
}

/** Drops in-flight results when the settings page unmounts. */
export function invalidateSystemStatus(): void {
  refreshSeq++;
  requestSeq++;
  permissionVersion++;
  systemLoading.set(false);
  systemRequestingPermission.set(false);
}
