// Reactive state and real bridge wiring for the Android settings system section.
import { signal } from "nsh";
import {
  appLifecycleState,
  getSystemInfo,
  hostAvailable,
  isAndroid,
  lyricsState,
  notificationPermission,
  probeHost,
  requestNotificationPermission,
  type AndroidHostStatus,
  type AndroidLifecycleState,
  type AndroidLyricsState,
} from "../../platform/android";
import {
  errorText,
  mergeHostStatus,
  normalizePermissionState,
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
    ]);
    if (seq !== refreshSeq) return;

    const infoResult = settled[0] as PromiseSettledResult<AndroidHostStatus | null>;
    const probeResult = settled[1] as PromiseSettledResult<AndroidHostStatus | null>;
    const lyricsResult = settled[2] as PromiseSettledResult<AndroidLyricsState | null>;
    const lifecycleResult = settled[3] as PromiseSettledResult<AndroidLifecycleState | null>;
    const permissionResult = settled[4] as PromiseSettledResult<SystemPermissionState>;

    const failed: string[] = [];
    for (const result of settled) {
      if (result.status === "rejected") failed.push(errorText(result.reason));
    }

    const info = infoResult.status === "fulfilled" ? infoResult.value : null;
    const probed = probeResult.status === "fulfilled" ? probeResult.value : null;
    const lyrics = lyricsResult.status === "fulfilled" ? lyricsResult.value : null;
    const lifecycle = lifecycleResult.status === "fulfilled" ? lifecycleResult.value : null;

    systemStatus.set(mergeHostStatus(info, probed));
    systemLyrics.set(lyrics && typeof lyrics === "object" ? lyrics : null);
    systemLifecycle.set(lifecycle === "foreground" || lifecycle === "background" ? lifecycle : null);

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

/** Drops in-flight results when the settings page unmounts. */
export function invalidateSystemStatus(): void {
  refreshSeq++;
  requestSeq++;
  permissionVersion++;
  systemLoading.set(false);
  systemRequestingPermission.set(false);
}
