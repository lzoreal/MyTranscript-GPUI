// Cross-platform adaptation layer for MyTranscript on nsh.
//
// One TSX bundle ships to Windows, macOS, Linux, iOS, Android and the web. nsh exposes the same
// primitives everywhere (Menu, Tray, FileDialog, MediaSession, Picker, UrlScheme, Notifications),
// but what actually works differs per OS. This module keeps those differences in one place as a
// data-driven capability matrix plus small guarded helpers, so pages and the desktop/Android
// bridges can ask "does this platform support X, and how" instead of scattering platform.os
// checks. Pure functions take an `AppOs`, which keeps the matrix testable headlessly.

import { Notifications, Storage, UrlScheme, platform, signal } from "nsh";

export type AppOs = "windows" | "macos" | "linux" | "ios" | "android" | "web" | "unknown";

export interface PlatformProfile {
  os: AppOs;
  desktop: boolean;
  mobile: boolean;
  web: boolean;
}

/** Maps nsh's `platform.os` (and common aliases) to the small set this app branches on. */
export function normalizeOs(raw: unknown): AppOs {
  if (typeof raw !== "string") return "unknown";
  switch (raw.trim().toLowerCase()) {
    case "windows":
    case "win32":
      return "windows";
    case "macos":
    case "darwin":
    case "osx":
      return "macos";
    case "linux":
      return "linux";
    case "ios":
    case "ipados":
      return "ios";
    case "android":
      return "android";
    case "web":
    case "browser":
      return "web";
    default:
      return "unknown";
  }
}

/** The OS this bundle is running on; `"unknown"` if nsh's platform probe is unavailable. */
export function currentOs(): AppOs {
  try {
    return normalizeOs(platform?.os);
  } catch {
    return "unknown";
  }
}

export function profileFor(os: AppOs): PlatformProfile {
  return {
    os,
    desktop: os === "windows" || os === "macos" || os === "linux",
    mobile: os === "ios" || os === "android",
    web: os === "web",
  };
}

export function currentProfile(): PlatformProfile {
  return profileFor(currentOs());
}

/**
 * Which 界面壳 (interface shell) to render: the mobile shell (Android/iOS pages under
 * `src/android/**`) or the desktop shell (sidebar, top-level tabs, desktop host bridge).
 *
 * This is deliberately separate from `currentOs()`: the shell decides layout only, while every
 * capability (MediaSession ownership, Android host bridge, dialogs, notifications, menus) stays
 * keyed on the real OS so a phone browser gets the mobile layout with web capabilities.
 *
 * Rules:
 * - Android / iOS native builds always use the mobile shell.
 * - Windows / macOS / Linux native builds always use the desktop shell.
 * - The web picks per visit: `?shell=mobile|desktop` wins; else a choice saved from an earlier
 *   `?shell=` visit; else the browser's idiom (`platform.idiom` phone/pad/tv, or a phone user
 *   agent) means mobile; else `platform.desktop === false` means mobile; else desktop.
 */
export type UiShell = "mobile" | "desktop";

export interface UiShellSignals {
  /** nsh `platform.desktop`: true in the desktop idiom (a mouse and a wide viewport) or a desktop OS. */
  desktop?: boolean | null;
  /** nsh `platform.idiom`: "phone" | "pad" | "tv" | "desktop" | "terminal" | "mac". */
  idiom?: string | null;
  /** The browser's `navigator.userAgent`, when the host has one. */
  userAgent?: string | null;
  /** `?shell=` from the page address: "mobile" | "desktop" pick a shell, "auto" clears, else ignored. */
  override?: string | null;
}

const MOBILE_IDIOMS = new Set(["phone", "pad", "tv"]);
// iPadOS Safari asking for the desktop site sends a Macintosh UA, so "Macintosh" stays desktop.
const MOBILE_UA = /Android|iPhone|iPod|iPad|Windows Phone|IEMobile|Opera Mini|HarmonyOS|OpenHarmony|Mobile/i;

/** `?shell=mobile|desktop` (case-insensitive); anything else is not a shell name. */
export function normalizeUiShell(raw: unknown): UiShell | null {
  if (typeof raw !== "string") return null;
  const value = raw.trim().toLowerCase();
  if (value === "mobile") return "mobile";
  if (value === "desktop") return "desktop";
  return null;
}

/** Whether a user-agent string looks like a phone or tablet browser; empty or desktop UAs are false. */
export function isMobileUserAgent(ua: unknown): boolean {
  return typeof ua === "string" && MOBILE_UA.test(ua);
}

/** What a page address's `shell=` parameter asks for. */
export type ShellOverride = { kind: "shell"; shell: UiShell } | { kind: "auto" };

function safeDecode(raw: string): string {
  try {
    return decodeURIComponent(raw.replace(/\+/g, " "));
  } catch {
    return raw;
  }
}

/**
 * Reads `shell=` from a page address (`https://host/path?shell=mobile#/x`): `mobile` / `desktop`
 * pick a shell, `auto` (or an empty value) forgets a saved pick. Unknown values, a bare `shell`
 * without `=`, a `#shell=` fragment and addresses without the parameter all return `null`.
 */
export function shellOverrideFromQuery(address: unknown): ShellOverride | null {
  if (typeof address !== "string" || address.length === 0) return null;
  const hash = address.indexOf("#");
  const beforeHash = hash < 0 ? address : address.slice(0, hash);
  const start = beforeHash.indexOf("?");
  if (start < 0) return null;
  for (const part of beforeHash.slice(start + 1).split("&")) {
    if (!part) continue;
    const eq = part.indexOf("=");
    if (eq < 0) continue;
    if (safeDecode(part.slice(0, eq)).trim().toLowerCase() !== "shell") continue;
    const value = safeDecode(part.slice(eq + 1)).trim().toLowerCase();
    if (value === "mobile" || value === "desktop") return { kind: "shell", shell: value };
    if (value === "auto" || value === "default" || value === "") return { kind: "auto" };
    return null;
  }
  return null;
}

/**
 * Pure shell decision; `signals` are only consulted for the web. Native Android/iOS and
 * Windows/macOS/Linux ignore them (and any `?shell=` override), so a page address or deep link
 * cannot change a native build's shell.
 */
export function uiShellFor(os: AppOs, signals: UiShellSignals = {}): UiShell {
  if (os === "android" || os === "ios") return "mobile";
  if (os === "windows" || os === "macos" || os === "linux") return "desktop";
  if (os !== "web") return "desktop";
  const override = normalizeUiShell(signals.override);
  if (override) return override;
  const idiom = typeof signals.idiom === "string" ? signals.idiom.trim().toLowerCase() : "";
  if (MOBILE_IDIOMS.has(idiom)) return "mobile";
  if (isMobileUserAgent(signals.userAgent)) return "mobile";
  if (signals.desktop === false) return "mobile";
  return "desktop";
}

/** Storage key for a web shell choice made with `?shell=`; native builds never touch it. */
export const UI_SHELL_STORAGE_KEY = "mt.nsh.ui.shell";

/** The web shell chosen earlier with `?shell=mobile|desktop` (reactive; `null` when none). */
export const savedWebShell = signal<UiShell | null>(null);

let webShellBoot: Promise<void> | null = null;

function readAddress(): string | null {
  try {
    const url = UrlScheme.url();
    return typeof url === "string" ? url : null;
  } catch {
    return null;
  }
}

function readPlatform(): { desktop: boolean | null; idiom: string | null } {
  try {
    const info = platform as Partial<typeof platform> | undefined;
    return {
      desktop: typeof info?.desktop === "boolean" ? info.desktop : null,
      idiom: typeof info?.idiom === "string" ? info.idiom : null,
    };
  } catch {
    return { desktop: null, idiom: null };
  }
}

function browserUserAgent(): string | null {
  try {
    const nav = (globalThis as { navigator?: { userAgent?: unknown } } | undefined)?.navigator;
    return typeof nav?.userAgent === "string" ? nav.userAgent : null;
  } catch {
    return null;
  }
}

/**
 * Records the web shell choice once at startup: `?shell=mobile|desktop` is saved so it survives
 * reloads without the parameter, `?shell=auto` forgets a saved choice, and without either the
 * saved choice (if any) becomes active. Native platforms read and write nothing.
 */
export function bootstrapWebShell(): Promise<void> {
  if (webShellBoot) return webShellBoot;
  webShellBoot = (async () => {
    if (currentOs() !== "web") return;
    const parsed = shellOverrideFromQuery(readAddress());
    if (parsed?.kind === "auto") {
      if (savedWebShell() !== null) savedWebShell.set(null);
      await Storage.removeItem(UI_SHELL_STORAGE_KEY).catch(() => {});
      return;
    }
    if (parsed?.kind === "shell") {
      if (savedWebShell() !== parsed.shell) savedWebShell.set(parsed.shell);
      await Storage.setItem(UI_SHELL_STORAGE_KEY, parsed.shell).catch(() => {});
      return;
    }
    const saved = normalizeUiShell(await Storage.getItem(UI_SHELL_STORAGE_KEY).catch(() => null));
    if (saved && savedWebShell() === null) savedWebShell.set(saved);
  })().catch(() => {});
  return webShellBoot;
}

/**
 * The web shell from a page address, a previously saved choice and the browser's platform
 * signals: the address's `?shell=` wins, `?shell=auto` ignores the saved choice, and otherwise
 * the saved choice (if any) replaces auto-detection. Pure, so the whole precedence is testable.
 */
export function webUiShellFor(address: unknown, saved: UiShell | null, signals: UiShellSignals = {}): UiShell {
  const parsed = shellOverrideFromQuery(address);
  const override = parsed ? (parsed.kind === "shell" ? parsed.shell : null) : saved;
  return uiShellFor("web", { ...signals, override });
}

/** The 界面壳 this build should render right now; see {@link uiShellFor}. */
export function currentUiShell(): UiShell {
  const os = currentOs();
  if (os !== "web") return uiShellFor(os);
  const { desktop, idiom } = readPlatform();
  return webUiShellFor(readAddress(), savedWebShell(), { desktop, idiom, userAgent: browserUserAgent() });
}

export type SupportLevel = "native" | "partial" | "requires-config" | "unavailable" | "unknown";

export interface CapabilitySupport {
  level: SupportLevel;
  /** How the capability is provided, or which nsh / native API is still missing. */
  detail: string;
}

export interface FontStacks {
  sans: string;
  serif: string;
  mono: string;
}

export interface PlatformCapabilities {
  menu: CapabilitySupport;
  tray: CapabilitySupport;
  globalShortcuts: CapabilitySupport;
  fileDialog: CapabilitySupport;
  filePicker: CapabilitySupport;
  mediaControls: CapabilitySupport;
  backgroundPlayback: CapabilitySupport;
  notifications: CapabilitySupport;
  deepLinks: CapabilitySupport;
  safeArea: CapabilitySupport;
}

export const APP_LINK_SCHEME = "myt";

const OK = (detail: string): CapabilitySupport => ({ level: "native", detail });
const PARTIAL = (detail: string): CapabilitySupport => ({ level: "partial", detail });
const NEEDS_CONFIG = (detail: string): CapabilitySupport => ({ level: "requires-config", detail });
const NONE = (detail: string): CapabilitySupport => ({ level: "unavailable", detail });

/**
 * What nsh 0.12 provides on each OS for the platform features MyTranscript relies on. The details
 * are the contract documented in `docs/nsh-rewrite/packaging.md`; when nsh adds an API the
 * entries here and the gaps list are what to update.
 */
export function capabilitiesFor(os: AppOs): PlatformCapabilities {
  switch (os) {
    case "windows":
      return {
        menu: OK("nsh/desktop Menu.setApplicationMenu：每个普通窗口的原生菜单栏（隐藏标题栏/全屏时不显示）"),
        tray: OK("Windows 通知区域托盘图标（Tray）"),
        globalShortcuts: OK("GlobalShortcut.register 原生全局快捷键"),
        fileDialog: OK("FileDialog 原生打开/保存对话框"),
        filePicker: OK("Picker.pickFiles（桌面即文件打开对话框）"),
        mediaControls: OK("nsh MediaSession → SMTC 系统媒体控件与耳机媒体键"),
        backgroundPlayback: OK("桌面进程在窗口隐藏/最小化后继续播放；托盘隐藏保活"),
        notifications: OK("nsh Notifications（系统通知中心）"),
        deepLinks: NEEDS_CONFIG("nsh UrlScheme：nsh.json \"schemes\" 声明 myt，经 App.tsx onDeepLink 路由"),
        safeArea: OK("桌面无系统安全区；env(safe-area-inset-*) 为 0"),
      };
    case "macos":
      return {
        menu: OK("nsh/desktop Menu：系统菜单栏与 Dock 菜单"),
        tray: OK("菜单栏状态图标（Tray）与文字标题"),
        globalShortcuts: OK("GlobalShortcut.register 原生全局快捷键"),
        fileDialog: OK("FileDialog 原生打开/保存对话框"),
        filePicker: OK("Picker.pickFiles（桌面即文件打开对话框）"),
        mediaControls: OK("nsh MediaSession → Now Playing / 控制中心"),
        backgroundPlayback: OK("桌面进程继续播放；菜单栏托盘保持应用存活"),
        notifications: PARTIAL("nsh Notifications：未签名 .app 返回 unavailable；需签名 bundle"),
        deepLinks: NEEDS_CONFIG("nsh UrlScheme：nsh.json \"schemes\" 声明 myt，由系统按 CFBundleURLTypes 交给应用"),
        safeArea: OK("桌面无系统安全区；env(safe-area-inset-*) 为 0"),
      };
    case "linux":
      return {
        menu: PARTIAL("nsh 0.12 的 GTK 后端不显示应用菜单栏（快捷键仍生效）；导航由应用自绘侧栏/底栏承担，GTK 应用内菜单是 nsh API 缺口"),
        tray: PARTIAL("StatusNotifierItem；GNOME 需安装 AppIndicator 扩展才显示"),
        globalShortcuts: PARTIAL("经 xdg-desktop-portal GlobalShortcuts，需要桌面确认；Hyprland 需在配置中绑定"),
        fileDialog: OK("FileDialog 原生 GTK 打开/保存对话框"),
        filePicker: OK("Picker.pickFiles（桌面即文件打开对话框）"),
        mediaControls: OK("nsh MediaSession → MPRIS"),
        backgroundPlayback: PARTIAL("桌面进程继续播放；托盘可用性取决于桌面环境（见 tray）"),
        notifications: OK("nsh Notifications（取决于桌面通知服务）"),
        deepLinks: NEEDS_CONFIG("nsh UrlScheme：nsh.json \"schemes\" 声明 myt，桌面文件注册 myt:// 处理器"),
        safeArea: OK("桌面无系统安全区；env(safe-area-inset-*) 为 0"),
      };
    case "ios":
      return {
        menu: OK("iPadOS 主菜单或按住 Command 的硬件键盘快捷键（nsh/desktop Menu）"),
        tray: NONE("iOS 无托盘/状态栏图标"),
        globalShortcuts: NONE("iOS 无全局快捷键"),
        fileDialog: NONE("FileDialog 仅桌面；读取走 Picker.pickFiles，保存走剪贴板/分享回退"),
        filePicker: OK("Picker.pickFiles → 系统文稿选择器"),
        mediaControls: OK("nsh MediaSession → 锁屏/控制中心 Now Playing"),
        backgroundPlayback: NEEDS_CONFIG("需 Info.plist UIBackgroundModes=audio（nsh.json ios.infoPlist 写入）并依赖 nsh 音频后端配置 AVAudioSession playback；真机后台播放未在本机验证"),
        notifications: OK("nsh Notifications；首次播放时请求授权"),
        deepLinks: NEEDS_CONFIG("nsh UrlScheme：nsh.json \"schemes\" 声明 myt，系统按 CFBundleURLTypes 投递"),
        safeArea: OK("env(safe-area-inset-*) 已应用于根容器"),
      };
    case "android":
      return {
        menu: NONE("Android 无应用菜单；使用底栏与页面内控件"),
        tray: NONE("Android 无托盘；由前台服务通知承担常驻入口"),
        globalShortcuts: NONE("Android 无全局快捷键"),
        fileDialog: NONE("Android 无 nsh FileDialog；读取走原生宿主 HostPickerActivity/Picker，保存走 HostSaveActivity（saveFile，ACTION_CREATE_DOCUMENT）或分享/剪贴板"),
        filePicker: OK("原生宿主 HostPickerActivity（文本/base64）→ 回退 Picker.pickFiles 文稿选择器"),
        mediaControls: OK("原生宿主 PlaybackService：MediaSession + 通知栏播控 + 耳机键 + 桌面小组件"),
        backgroundPlayback: OK("Kotlin 宿主 PlaybackService 前台服务（mediaPlayback）保活并发布媒体会话"),
        notifications: OK("原生宿主 POST_NOTIFICATIONS 权限请求（android.ts）；无宿主构建回退 nsh Notifications"),
        deepLinks: OK("原生宿主 DeepLinkActivity（myt:// intent-filter）；nsh UrlScheme 同时监听"),
        safeArea: OK("env(safe-area-inset-*) 已应用于根容器；宿主提供 insets 状态"),
      };
    case "web":
      return {
        menu: NONE("Web 无原生菜单；使用页面内控件与浏览器菜单"),
        tray: NONE("Web 无托盘"),
        globalShortcuts: NONE("Web 无全局快捷键"),
        fileDialog: NONE("FileDialog 仅桌面；读取走 Picker.pickFiles（file input），保存走下载/剪贴板回退"),
        filePicker: OK("Picker.pickFiles → <input type=file>"),
        mediaControls: OK("nsh MediaSession → navigator.mediaSession（浏览器支持时）"),
        backgroundPlayback: PARTIAL("后台标签页是否继续播放由浏览器策略决定；关闭页面即停止"),
        notifications: PARTIAL("Web Notifications 需用户手势触发授权"),
        deepLinks: PARTIAL("无自定义 scheme；仅页面 URL/查询参数"),
        safeArea: OK("CSS env(safe-area-inset-*) 在 iOS Safari 等浏览器生效"),
      };
    default:
      return {
        menu: { level: "unknown", detail: "未知运行时；nsh/desktop 可用时按桌面处理" },
        tray: { level: "unknown", detail: "未知运行时" },
        globalShortcuts: { level: "unknown", detail: "未知运行时" },
        fileDialog: { level: "unknown", detail: "未知运行时" },
        filePicker: { level: "unknown", detail: "未知运行时" },
        mediaControls: { level: "unknown", detail: "未知运行时" },
        backgroundPlayback: { level: "unknown", detail: "未知运行时" },
        notifications: { level: "unknown", detail: "未知运行时" },
        deepLinks: { level: "unknown", detail: "未知运行时" },
        safeArea: { level: "unknown", detail: "未知运行时" },
      };
  }
}

export function capabilitiesForCurrentOs(): PlatformCapabilities {
  return capabilitiesFor(currentOs());
}

/**
 * System font stacks per OS. The theme's typography uses these as fallbacks behind custom theme
 * fonts (registered via registerFont), so CJK text picks a font the OS actually ships.
 */
export function fontStacksFor(os: AppOs): FontStacks {
  switch (os) {
    case "windows":
      return {
        sans: "'Segoe UI', 'Microsoft YaHei', 'Noto Sans SC', 'PingFang SC', sans-serif",
        serif: "Georgia, 'Songti SC', 'SimSun', 'Noto Serif SC', serif",
        mono: "Consolas, 'Cascadia Mono', 'SFMono-Regular', monospace",
      };
    case "macos":
    case "ios":
      return {
        sans: "'PingFang SC', 'Helvetica Neue', 'Hiragino Sans GB', 'Noto Sans SC', sans-serif",
        serif: "Georgia, 'Songti SC', 'STSong', 'Noto Serif SC', serif",
        mono: "'SFMono-Regular', Menlo, 'PingFang SC', monospace",
      };
    case "linux":
      return {
        sans: "'Noto Sans SC', 'Noto Sans CJK SC', 'WenQuanYi Micro Hei', 'DejaVu Sans', sans-serif",
        serif: "'Noto Serif SC', 'Noto Serif CJK SC', 'Source Han Serif SC', Georgia, serif",
        mono: "'DejaVu Sans Mono', 'Noto Sans Mono', 'Liberation Mono', monospace",
      };
    case "android":
      return {
        sans: "Roboto, 'Noto Sans CJK SC', 'Noto Sans SC', sans-serif",
        serif: "'Noto Serif CJK SC', 'Noto Serif', Georgia, serif",
        mono: "'Roboto Mono', 'Droid Sans Mono', monospace",
      };
    case "web":
      return {
        sans: "'Segoe UI', 'PingFang SC', 'Noto Sans SC', 'Microsoft YaHei', system-ui, sans-serif",
        serif: "Georgia, 'Songti SC', 'Noto Serif SC', serif",
        mono: "'SFMono-Regular', Consolas, 'Cascadia Mono', 'DejaVu Sans Mono', monospace",
      };
    default:
      return {
        sans: "'Segoe UI', 'PingFang SC', 'Noto Sans SC', 'Microsoft YaHei', sans-serif",
        serif: "Georgia, 'Songti SC', 'Noto Serif SC', serif",
        mono: "Consolas, 'Cascadia Mono', 'SFMono-Regular', monospace",
      };
  }
}

export type NotificationPlan = "android-host" | "system-prompt" | "browser-prompt" | "skip-desktop";

/** How (and whether) to ask for notification permission on each OS for playback controls. */
export function notificationPlanFor(os: AppOs, androidHost: boolean): NotificationPlan {
  if (os === "android") return androidHost ? "android-host" : "system-prompt";
  if (os === "ios") return "system-prompt";
  if (os === "web") return "browser-prompt";
  return "skip-desktop";
}

export type NotificationPermissionState = "granted" | "denied" | "prompt" | "unavailable" | "skipped";

export function normalizePermissionState(raw: unknown): NotificationPermissionState {
  return raw === "granted" || raw === "denied" || raw === "prompt" ? raw : "unavailable";
}

export interface SystemNotificationBridge {
  permission(): Promise<string>;
  request(): Promise<string>;
}

/** nsh's own Notifications module, used where the Android native host is not the owner. */
export function systemNotificationBridge(): SystemNotificationBridge {
  return {
    permission: () => Notifications.permission(),
    request: () => Notifications.requestPermission(),
  };
}

/**
 * Asks for notification permission once when playback starts, on the OSes where the system
 * requires it (iOS, Android without the native host, web). Desktops skip the prompt and the
 * Android native host keeps its own path in `android.ts`.
 */
export async function requestNotificationPermissionFor(
  os: AppOs,
  androidHost: boolean,
  bridge: SystemNotificationBridge,
): Promise<NotificationPermissionState> {
  const plan = notificationPlanFor(os, androidHost);
  if (plan !== "system-prompt" && plan !== "browser-prompt") return "skipped";
  try {
    const before = normalizePermissionState(await bridge.permission());
    if (before === "granted" || before === "denied" || before === "unavailable") return before;
    return normalizePermissionState(await bridge.request());
  } catch {
    return "unavailable";
  }
}
