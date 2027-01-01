// Android 音源状态共享规则：只读取插件清单与授权状态，不提供独立音源模型或插件市场。
import {
  hasAnyProviderImplementation,
  hasSourceImplementation,
  missingPermissions,
  permissionLabel,
  type InstalledPlugin,
} from "../../plugins";

export interface AudioSourceStatus {
  label: string;
  ready: boolean;
  note?: string;
}

export function isAudioPlugin(pl: InstalledPlugin): boolean {
  const m = pl.manifest;
  return Boolean(m.audioSource) || m.provides.includes("media.home") || m.provides.some((r) => r.startsWith("audio"));
}

export function sourceKind(pl: InstalledPlugin): string {
  const m = pl.manifest;
  if (m.audioSource) return m.audioSource.media === "audiobook" ? "有声书音源 · 声明式" : "音乐音源 · 声明式";
  if (m.provides.includes("media.home")) return "音乐 Provider";
  if (m.provides.some((r) => r.startsWith("audio"))) return `音源 · ${m.provides.filter((r) => r.startsWith("audio")).join(" / ")}`;
  return "插件能力";
}

export function sourceStatus(pl: InstalledPlugin, qjsReady: boolean): AudioSourceStatus {
  const m = pl.manifest;
  const runtimeReady = m.runtime === "declarative" || qjsReady;
  const missing = missingPermissions(m.permissions, pl.grantedPermissions);
  if (!runtimeReady) {
    return { label: "需 QuickJS 运行时", ready: false, note: "当前宿主未提供 QuickJS 运行时" };
  }
  if (!pl.enabled) return { label: "未启用", ready: false };
  if (missing.length > 0) {
    return { label: "缺少权限", ready: false, note: `缺少：${missing.map(permissionLabel).join("、")}` };
  }
  if (m.runtime === "quickjs" && !hasSourceImplementation(m.id) && !hasAnyProviderImplementation(m.id)) {
    return { label: "未注册实现", ready: false, note: "插件已启用，但音源实现尚未注册" };
  }
  return { label: "可用", ready: true };
}
