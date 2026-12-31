// 权限模型：与 Rust mt-plugin-protocol::permission 对齐的 20 项能力，按域分组并标记高危项。

import type { InstalledPlugin } from "./types";

export type PermissionId =
  | "network.http"
  | "storage"
  | "credentials"
  | "background"
  | "audio.music"
  | "audio.audiobook"
  | "library.read"
  | "library.write"
  | "transcript.read"
  | "transcript.write"
  | "player.read"
  | "player.control"
  | "settings.read"
  | "settings.write"
  | "ui.slots"
  | "ui.overlay"
  | "commands"
  | "events.subscribe"
  | "files.userSelected"
  | "notes.read";

export type PermissionGroup = "basic" | "data" | "extension" | "files";

export interface PermissionInfo {
  id: PermissionId;
  group: PermissionGroup;
  label: string;
  highRisk: boolean;
}

export const PERMISSIONS: readonly PermissionInfo[] = [
  { id: "network.http", group: "basic", label: "网络请求", highRisk: false },
  { id: "storage", group: "basic", label: "插件存储", highRisk: false },
  { id: "credentials", group: "basic", label: "插件凭据", highRisk: true },
  { id: "background", group: "basic", label: "后台运行", highRisk: true },
  { id: "audio.music", group: "basic", label: "音乐音源", highRisk: false },
  { id: "audio.audiobook", group: "basic", label: "有声书音源", highRisk: false },
  { id: "library.read", group: "data", label: "读取书库", highRisk: false },
  { id: "library.write", group: "data", label: "修改书库", highRisk: true },
  { id: "transcript.read", group: "data", label: "读取转写", highRisk: false },
  { id: "transcript.write", group: "data", label: "修改转写", highRisk: true },
  { id: "player.read", group: "data", label: "读取播放状态", highRisk: false },
  { id: "player.control", group: "data", label: "控制播放", highRisk: true },
  { id: "settings.read", group: "data", label: "读取设置", highRisk: false },
  { id: "settings.write", group: "data", label: "修改设置", highRisk: true },
  { id: "ui.slots", group: "extension", label: "宿主插槽", highRisk: false },
  { id: "ui.overlay", group: "extension", label: "全局浮层", highRisk: true },
  { id: "commands", group: "extension", label: "注册命令", highRisk: false },
  { id: "events.subscribe", group: "extension", label: "订阅事件", highRisk: false },
  { id: "files.userSelected", group: "files", label: "用户选定文件", highRisk: true },
  { id: "notes.read", group: "data", label: "读取笔记", highRisk: false },
];

const BY_ID = new Map<string, PermissionInfo>(PERMISSIONS.map((p) => [p.id, p]));

export function isKnownPermission(value: string): value is PermissionId {
  return BY_ID.has(value);
}

export function permissionInfo(value: string): PermissionInfo | null {
  return BY_ID.get(value) ?? null;
}

export function permissionLabel(value: string): string {
  return BY_ID.get(value)?.label ?? value;
}

export function isHighRiskPermission(value: string): boolean {
  return BY_ID.get(value)?.highRisk === true;
}

export function highRiskPermissions(): PermissionId[] {
  return PERMISSIONS.filter((p) => p.highRisk).map((p) => p.id);
}

export function permissionGroup(value: string): PermissionGroup {
  return BY_ID.get(value)?.group ?? "basic";
}

/** 校验清单 permissions：字符串数组、去重、全部为已知权限。 */
export function validatePermissionList(raw: unknown, errors: string[]): string[] {
  if (raw === undefined) return [];
  if (!Array.isArray(raw) || raw.some((p) => typeof p !== "string")) {
    errors.push("permissions 必须是字符串数组");
    return [];
  }
  const out: string[] = [];
  const seen = new Set<string>();
  for (const item of raw as string[]) {
    const text = item.trim();
    if (!isKnownPermission(text)) {
      errors.push(`未知权限：${text}`);
      continue;
    }
    if (seen.has(text)) {
      errors.push(`权限重复声明：${text}`);
      continue;
    }
    seen.add(text);
    out.push(text);
  }
  return out;
}

/** 已确认授权集合，总是过滤成清单声明权限的子集。 */
export function sanitizeGranted(declared: readonly string[], granted: readonly string[] | undefined): string[] {
  const set = new Set(granted ?? []);
  return declared.filter((p) => set.has(p));
}

export function missingPermissions(declared: readonly string[], granted: readonly string[] | undefined): string[] {
  const set = new Set(sanitizeGranted(declared, granted));
  return declared.filter((p) => !set.has(p));
}

/** 按权限组排序（高危在前），用于授权确认界面。 */
export function sortPermissionsForConfirm(list: readonly string[]): string[] {
  return [...list].sort((a, b) => {
    const ha = isHighRiskPermission(a) ? 0 : 1;
    const hb = isHighRiskPermission(b) ? 0 : 1;
    if (ha !== hb) return ha - hb;
    return list.indexOf(a) - list.indexOf(b);
  });
}

/** 插件是否已声明并确认授予该权限。 */
export function pluginHasGranted(plugin: InstalledPlugin, permission: string): boolean {
  if (!plugin.manifest.permissions.includes(permission)) return false;
  return (plugin.grantedPermissions ?? []).includes(permission);
}
