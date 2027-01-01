// 插件清单解析、校验与规范化（新清单 + 旧版 JSON 音源清单自动迁移）。
// 规则对齐 crates/mt-plugin-protocol/src/manifest.rs 与 permission.rs。

import { normalizeAudioSourceSpec } from "./declarative";
import { validatePermissionList } from "./permissions";
import {
  HOST_API_MAJOR,
  HOST_SLOTS,
  HOST_VERSION,
  HOME_SLOT_IDS,
  MAX_MANIFEST_BYTES,
  MAX_MANIFEST_VERSION,
  MAX_TRIGGERS,
  MIN_INTERVAL_TRIGGER_SECONDS,
  type ApiCompatibility,
  type AudioSourceSpec,
  type DeclarativeSlotConfig,
  type ManifestParseResult,
  type PluginCompatibility,
  type PluginManifest,
  type PluginTrigger,
  type PluginUiSpec,
  type PluginValidation,
  type TriggerKind,
} from "./types";
import { apiCompatibility, compareVersions, normalizeVersion } from "./version";

const ID_RE = /^[a-z0-9][a-z0-9._-]*$/;
const PROVIDER_SEGMENT_RE = /^[a-z0-9_-]+$/;
const OVERLAY_RE = /^[a-z._0-9-]{1,40}$/;
const TRIGGER_ID_RE = /^[A-Za-z0-9_.-]+$/;
const MAX_TRIGGER_INTERVAL_SECONDS = 7 * 24 * 3600;

function isObject(value: unknown): value is Record<string, any> {
  return Boolean(value) && typeof value === "object" && !Array.isArray(value);
}

function charLength(text: string): number {
  return Array.from(text).length;
}

export function validPluginId(id: string): boolean {
  const n = id.length;
  if (n < 2 || n > 40) return false;
  if (!ID_RE.test(id)) return false;
  if ([...id].every((c) => c === ".")) return false;
  return true;
}

export function validProviderRole(role: string): boolean {
  if (!role || role.length > 64 || !role.includes(".")) return false;
  return role.split(".").every((segment) => segment.length >= 1 && segment.length <= 24 && PROVIDER_SEGMENT_RE.test(segment));
}

export function validOverlayName(name: string): boolean {
  return OVERLAY_RE.test(name);
}

export function validateEntryPath(entry: string): string | null {
  if (charLength(entry) > 120 || entry.trim().length === 0) return "插件 entry 需为 1–120 个字符";
  if (entry.includes("\\") || entry.startsWith("/")) return "插件 entry 必须是包内相对路径，且不能包含反斜杠";
  const parts = entry.split("/");
  if (parts.length > 4) return "插件 entry 路径过深";
  for (const part of parts) {
    if (!part || part === "." || part === "..") return "插件 entry 不能包含空段、. 或 ..";
    if (!/^[A-Za-z0-9_.-]+$/.test(part)) return "插件 entry 路径包含非法字符";
  }
  const last = parts[parts.length - 1];
  if (!last.endsWith(".js") && !last.endsWith(".mjs")) return "runtime=quickjs 的插件 entry 必须是 .js 或 .mjs 文件";
  return null;
}

function normalizeDeclarativeSlot(raw: unknown, errors: string[]): DeclarativeSlotConfig | undefined {
  if (!isObject(raw)) {
    errors.push("declarative 插件需要 declarative 配置");
    return undefined;
  }
  const slot = raw.slot;
  if (typeof slot !== "string" || !(HOME_SLOT_IDS as readonly string[]).includes(slot)) {
    errors.push(`不支持的插槽 ${String(slot)}`);
  }
  const title = typeof raw.title === "string" ? raw.title.trim() : "";
  if (!title) errors.push("declarative.title 不能为空");
  else if (charLength(title) > 40) errors.push("declarative.title 过长");
  let limit: number | undefined;
  if (raw.limit !== undefined) {
    if (typeof raw.limit !== "number" || !Number.isInteger(raw.limit) || raw.limit < 1 || raw.limit > 12) {
      errors.push("declarative.limit 超出 1..12");
    } else {
      limit = raw.limit;
    }
  }
  const readList = (key: "categories" | "subcategories"): string[] | undefined => {
    const value = raw[key];
    if (value === undefined) return undefined;
    if (!Array.isArray(value) || value.some((x) => typeof x !== "string")) {
      errors.push(`declarative.${key} 必须是字符串数组`);
      return undefined;
    }
    if (value.length > 32) {
      errors.push(`declarative.${key} 数量过多`);
      return undefined;
    }
    return (value as string[]).map((s) => s.trim()).filter((s) => s.length > 0 && s.length <= 40);
  };
  const categories = readList("categories");
  const subcategories = readList("subcategories");
  if (typeof slot !== "string" || !(HOME_SLOT_IDS as readonly string[]).includes(slot)) return undefined;
  const out: DeclarativeSlotConfig = { slot: slot as DeclarativeSlotConfig["slot"], title };
  if (categories !== undefined) out.categories = categories;
  if (subcategories !== undefined) out.subcategories = subcategories;
  if (limit !== undefined) out.limit = limit;
  return out;
}

function normalizeUiSpec(raw: unknown, permissions: string[], errors: string[]): PluginUiSpec {
  const out: PluginUiSpec = { slots: [], overlays: [] };
  if (raw === undefined || raw === null) return out;
  if (!isObject(raw)) {
    errors.push("ui 必须是对象");
    return out;
  }
  if (raw.slots !== undefined) {
    if (!Array.isArray(raw.slots) || raw.slots.some((s) => typeof s !== "string")) {
      errors.push("ui.slots 必须是字符串数组");
    } else {
      const slots = raw.slots as string[];
      if (slots.length > HOST_SLOTS.length) errors.push(`插件 ui.slots 不能超过 ${HOST_SLOTS.length} 条`);
      const seen = new Set<string>();
      for (const slot of slots) {
        if (!(HOST_SLOTS as readonly string[]).includes(slot)) {
          errors.push(`未知宿主插槽：${slot}（可选：${HOST_SLOTS.join("、")}）`);
          continue;
        }
        if (seen.has(slot)) {
          errors.push(`插件 ui.slots 重复声明：${slot}`);
          continue;
        }
        seen.add(slot);
        out.slots.push(slot);
      }
      if (out.slots.length > 0 && !permissions.includes("ui.slots")) {
        errors.push("声明 ui.slots 的插件必须申请 ui.slots 权限");
      }
    }
  }
  if (raw.overlays !== undefined) {
    if (!Array.isArray(raw.overlays) || raw.overlays.some((s) => typeof s !== "string")) {
      errors.push("ui.overlays 必须是字符串数组");
    } else {
      const overlays = raw.overlays as string[];
      if (overlays.length > 4) errors.push("插件 ui.overlays 不能超过 4 条");
      const seen = new Set<string>();
      for (const overlay of overlays) {
        if (!validOverlayName(overlay)) {
          errors.push(`浮层标识无效：${overlay}（需为 1–40 位小写字母、数字、点、横线或下划线）`);
          continue;
        }
        if (seen.has(overlay)) {
          errors.push(`插件 ui.overlays 重复声明：${overlay}`);
          continue;
        }
        seen.add(overlay);
        out.overlays.push(overlay);
      }
      if (out.overlays.length > 0 && !permissions.includes("ui.overlay")) {
        errors.push("声明 ui.overlays 的插件必须申请 ui.overlay 权限");
      }
    }
  }
  return out;
}

function normalizeTriggers(raw: unknown, permissions: string[], errors: string[]): PluginTrigger[] {
  const out: PluginTrigger[] = [];
  if (raw === undefined || raw === null) return out;
  if (!Array.isArray(raw)) {
    errors.push("triggers 必须是数组");
    return out;
  }
  const list = raw as unknown[];
  if (list.length > 0 && !permissions.includes("background")) {
    errors.push("声明 triggers 的插件必须申请 background 权限");
  }
  if (list.length > MAX_TRIGGERS) errors.push(`插件 triggers 不能超过 ${MAX_TRIGGERS} 条`);
  const seen = new Set<string>();
  for (const item of list) {
    if (!isObject(item)) {
      errors.push("trigger 必须是对象");
      continue;
    }
    const id = typeof item.id === "string" ? item.id : "";
    if (charLength(id) < 1 || charLength(id) > 40) errors.push("trigger id 需为 1–40 个字符");
    else if (!TRIGGER_ID_RE.test(id)) errors.push(`trigger id 包含非法字符：${id}`);
    else if (seen.has(id)) errors.push(`trigger id 重复：${id}`);
    else seen.add(id);
    const type = item.type;
    if (type !== "startup" && type !== "interval" && type !== "event") {
      errors.push(`trigger 类型无效：${String(type)}`);
      continue;
    }
    const kind = type as TriggerKind;
    const hasInterval = item.intervalSeconds !== undefined && item.intervalSeconds !== null;
    const hasEvent = item.event !== undefined && item.event !== null;
    const trigger: PluginTrigger = { id, type: kind };
    if (kind === "startup") {
      if (hasInterval || hasEvent) errors.push(`startup trigger \`${id}\` 不能声明 intervalSeconds/event`);
    } else if (kind === "interval") {
      const secs = item.intervalSeconds;
      if (typeof secs !== "number" || !Number.isFinite(secs)) {
        errors.push(`interval trigger \`${id}\` 缺少 intervalSeconds`);
      } else if (secs < MIN_INTERVAL_TRIGGER_SECONDS) {
        errors.push(`interval trigger \`${id}\` 的 intervalSeconds 不能小于 ${MIN_INTERVAL_TRIGGER_SECONDS} 秒`);
      } else if (secs > MAX_TRIGGER_INTERVAL_SECONDS) {
        errors.push(`interval trigger \`${id}\` 的 intervalSeconds 过大`);
      } else {
        trigger.intervalSeconds = secs;
      }
      if (hasEvent) errors.push(`interval trigger \`${id}\` 不能声明 event`);
    } else {
      const event = typeof item.event === "string" ? item.event.trim() : "";
      if (!event || event.length > 120) {
        errors.push(`event trigger \`${id}\` 的 event 需为 1–120 字节`);
      } else {
        trigger.event = event;
      }
      if (hasInterval) errors.push(`event trigger \`${id}\` 不能声明 intervalSeconds`);
    }
    out.push(trigger);
  }
  return out;
}

interface ValidatedFields {
  manifest?: PluginManifest;
  compatibility?: ApiCompatibility;
  errors: string[];
}

function validateNewManifest(raw: Record<string, any>, hostApiMajor: number): ValidatedFields {
  const errors: string[] = [];
  const manifestVersion = raw.manifestVersion === undefined ? MAX_MANIFEST_VERSION : raw.manifestVersion;
  if (manifestVersion !== MAX_MANIFEST_VERSION) {
    errors.push(`不支持的 manifestVersion：${String(manifestVersion)}（当前只支持 ${MAX_MANIFEST_VERSION}）`);
  }
  const id = typeof raw.id === "string" ? raw.id : "";
  if (!validPluginId(id)) errors.push("插件 id 需为 2–40 位小写字母、数字、点、横线或下划线");
  const name = typeof raw.name === "string" ? raw.name.trim() : "";
  const nameLen = charLength(name);
  if (nameLen === 0 || nameLen > 40) errors.push("插件名称需为 1–40 个字符");
  let version = "";
  if (typeof raw.version !== "string" || raw.version.trim().length === 0) {
    errors.push("插件版本需为 1–20 个字符");
  } else {
    const normalized = normalizeVersion(raw.version);
    if (!normalized) {
      const len = raw.version.trim().length;
      errors.push(len === 0 || len > 20 ? "插件版本需为 1–20 个字符" : "插件版本需为语义化版本");
    } else {
      version = normalized;
    }
  }
  const apiVersion = typeof raw.apiVersion === "string" ? raw.apiVersion.trim() : "";
  let compatibility: ApiCompatibility;
  if (typeof raw.apiVersion !== "string" || raw.apiVersion.trim().length === 0) {
    compatibility = { status: "unsupported", reason: "apiVersion 长度需为 1–20 个字符" };
    errors.push("apiVersion 长度需为 1–20 个字符");
  } else {
    compatibility = apiCompatibility(apiVersion, hostApiMajor);
    if (compatibility.status === "unsupported") errors.push(compatibility.reason);
  }
  let runtime: "declarative" | "quickjs" = "declarative";
  if (raw.runtime !== undefined) {
    if (raw.runtime !== "declarative" && raw.runtime !== "quickjs") {
      errors.push("runtime 只能是 declarative 或 quickjs");
    } else {
      runtime = raw.runtime;
    }
  }
  const permissions = validatePermissionList(raw.permissions, errors);

  let compatOut: PluginCompatibility = {};
  if (raw.compatibility !== undefined && raw.compatibility !== null) {
    if (!isObject(raw.compatibility)) {
      errors.push("compatibility 必须是对象");
    } else {
      const c = raw.compatibility;
      if (c.minHostVersion !== undefined && c.minHostVersion !== null) {
        if (typeof c.minHostVersion !== "string") {
          errors.push("compatibility.minHostVersion 需为 1–20 个字符");
        } else {
          const trimmed = c.minHostVersion.trim();
          if (trimmed.length === 0 || trimmed.length > 20) {
            errors.push("compatibility.minHostVersion 需为 1–20 个字符");
          } else {
            const normalized = normalizeVersion(trimmed);
            if (!normalized) {
              errors.push("compatibility.minHostVersion 需为语义化版本");
            } else {
              if (compareVersions(HOST_VERSION, normalized) < 0) {
                errors.push(`插件需要宿主版本 ≥ ${normalized}（当前 ${HOST_VERSION}）`);
              }
              compatOut.minHostVersion = normalized;
            }
          }
        }
      }
      if (c.lx !== undefined && typeof c.lx !== "boolean") errors.push("compatibility.lx 必须是布尔值");
      if (c.musicfree !== undefined && typeof c.musicfree !== "boolean") errors.push("compatibility.musicfree 必须是布尔值");
      if (c.lx === true) compatOut.lx = true;
      if (c.musicfree === true) compatOut.musicfree = true;
      if (compatOut.lx && compatOut.musicfree) {
        errors.push("compatibility.lx 与 compatibility.musicfree 不能同时启用");
      }
      for (const label of ["lx", "musicfree"] as const) {
        if (!compatOut[label]) continue;
        if (runtime !== "quickjs") errors.push(`compatibility.${label} 仅支持 runtime=quickjs`);
        if (!permissions.includes("network.http")) errors.push(`compatibility.${label} 需要申请 network.http 权限`);
        if (!permissions.includes("audio.music") && !permissions.includes("audio.audiobook")) {
          errors.push(`compatibility.${label} 需要申请 audio.music 或 audio.audiobook 权限`);
        }
      }
    }
  }

  let entry: string | undefined;
  let audioSource: AudioSourceSpec | undefined;
  let declarative: DeclarativeSlotConfig | undefined;
  if (runtime === "quickjs") {
    if (raw.audioSource !== undefined && raw.audioSource !== null) {
      errors.push("runtime=quickjs 的插件不能同时声明 audioSource");
    }
    if (raw.declarative !== undefined && raw.declarative !== null) {
      errors.push("declarative 配置仅支持 runtime=declarative");
    }
    if (typeof raw.entry !== "string" || raw.entry.trim().length === 0) {
      errors.push("runtime=quickjs 的插件必须声明 entry");
    } else {
      const entryError = validateEntryPath(raw.entry);
      if (entryError) errors.push(entryError);
      else entry = raw.entry;
    }
  } else {
    if (typeof raw.entry === "string" && raw.entry.trim().length > 0) {
      errors.push("runtime=declarative 的插件不能声明 entry");
    }
    if (raw.audioSource !== undefined && raw.audioSource !== null) {
      audioSource = normalizeAudioSourceSpec(raw.audioSource, errors);
      if (audioSource) {
        const need = audioSource.media === "music" ? "audio.music" : "audio.audiobook";
        if (!permissions.includes(need)) errors.push(`音源插件需声明 ${need} 能力`);
        if (!permissions.includes("network.http")) errors.push("音源插件需声明 network.http 能力");
      }
    }
    if (raw.declarative !== undefined && raw.declarative !== null) {
      declarative = normalizeDeclarativeSlot(raw.declarative, errors);
    }
    if (audioSource === undefined && (raw.audioSource === undefined || raw.audioSource === null) && raw.declarative === undefined) {
      errors.push("runtime=declarative 的插件必须声明 audioSource 或 declarative 插槽");
    }
  }

  const provides: string[] = [];
  if (raw.provides !== undefined && raw.provides !== null) {
    if (!Array.isArray(raw.provides) || raw.provides.some((r) => typeof r !== "string")) {
      errors.push("provides 必须是字符串数组");
    } else {
      const seen = new Set<string>();
      for (const role of raw.provides as string[]) {
        if (runtime !== "quickjs") {
          if (!(HOME_SLOT_IDS as readonly string[]).includes(role) || !declarative || declarative.slot !== role) {
            errors.push("声明 provides 仅支持 runtime=quickjs");
            break;
          }
        } else if (!validProviderRole(role)) {
          errors.push(`provides 角色无效：${role}（格式如 media.home，每段为小写字母、数字、横线或下划线）`);
          continue;
        }
        if (seen.has(role)) {
          errors.push(`provides 角色重复声明：${role}`);
          continue;
        }
        seen.add(role);
        provides.push(role);
      }
    }
  }

  const triggers = normalizeTriggers(raw.triggers, permissions, errors);
  const ui = normalizeUiSpec(raw.ui, permissions, errors);

  if (errors.length > 0) return { errors, compatibility };
  const manifest: PluginManifest = {
    manifestVersion: 1,
    id,
    name,
    version,
    apiVersion,
    runtime,
    permissions,
    compatibility: compatOut,
    ui,
    provides,
    triggers,
    author: typeof raw.author === "string" ? raw.author.trim().slice(0, 80) : "",
    description: typeof raw.description === "string" ? raw.description.trim().slice(0, 500) : "",
  };
  if (entry !== undefined) manifest.entry = entry;
  if (audioSource !== undefined) manifest.audioSource = audioSource;
  if (declarative !== undefined) manifest.declarative = declarative;
  return { manifest, compatibility, errors: [] };
}

const LEGACY_CAPABILITY_MAP: Record<string, string> = {
  "network.fetch": "network.http",
  "audio.music": "audio.music",
  "audio.audiobook": "audio.audiobook",
  "ui.page": "ui.slots",
  "library.read": "library.read",
  "transcript.read": "transcript.read",
  "player.read": "player.read",
  "notes.read": "notes.read",
};

function migrateLegacyObject(raw: Record<string, any>, hostApiMajor: number): ValidatedFields & { migrated: boolean } {
  const errors: string[] = [];
  const mapped: string[] = [];
  if (raw.capabilities !== undefined && !Array.isArray(raw.capabilities)) {
    errors.push("capabilities 必须是字符串数组");
  } else {
    for (const cap of (raw.capabilities as unknown[] | undefined) ?? []) {
      if (typeof cap !== "string" || !(cap in LEGACY_CAPABILITY_MAP)) {
        errors.push(`旧版插件清单包含未知能力：${String(cap)}`);
        continue;
      }
      const permission = LEGACY_CAPABILITY_MAP[cap];
      if (!mapped.includes(permission)) mapped.push(permission);
    }
  }
  if (raw.audioSource === undefined || raw.audioSource === null) {
    errors.push("旧版插件清单缺少 audioSource");
  }
  if (errors.length > 0) return { errors, migrated: true };
  const next: Record<string, any> = {
    manifestVersion: 1,
    id: raw.id,
    name: raw.name,
    version: raw.version,
    apiVersion: String(HOST_API_MAJOR),
    runtime: "declarative",
    permissions: mapped,
    compatibility: {},
    ui: { slots: [], overlays: [] },
    provides: [],
    audioSource: raw.audioSource,
    triggers: [],
    author: typeof raw.author === "string" ? raw.author : "",
    description: typeof raw.description === "string" ? raw.description : "",
  };
  const result = validateNewManifest(next, hostApiMajor);
  return { ...result, migrated: true };
}

/** 校验一个已解析的 JSON 值（对象）；自动识别旧版 JSON 音源清单。 */
export function parseManifestObject(raw: unknown, hostApiMajor: number = HOST_API_MAJOR): ManifestParseResult {
  if (!isObject(raw)) return { ok: false, errors: ["清单必须是 JSON 对象"] };
  const isLegacy = raw.runtime === undefined && raw.apiVersion === undefined;
  if (isLegacy) {
    const migrated = migrateLegacyObject(raw, hostApiMajor);
    if (migrated.errors.length > 0 || !migrated.manifest) {
      return { ok: false, errors: migrated.errors, migrated: true };
    }
    return { ok: true, errors: [], manifest: migrated.manifest, compatibility: migrated.compatibility, migrated: true };
  }
  const result = validateNewManifest(raw, hostApiMajor);
  if (result.errors.length > 0 || !result.manifest) return { ok: false, errors: result.errors };
  return { ok: true, errors: [], manifest: result.manifest, compatibility: result.compatibility };
}

/** 解析清单文本（支持 BOM，限制 64 KB）。 */
export function parseManifestText(text: string, hostApiMajor: number = HOST_API_MAJOR): ManifestParseResult {
  if (typeof text !== "string") return { ok: false, errors: ["插件清单不是有效的 JSON"] };
  const bytes = new TextEncoder().encode(text).length;
  if (bytes > MAX_MANIFEST_BYTES) return { ok: false, errors: ["插件清单超过 64 KB"] };
  let value: unknown;
  try {
    value = JSON.parse(text.replace(/^\uFEFF/, ""));
  } catch (err) {
    return { ok: false, errors: [`插件清单不是有效的 JSON：${err instanceof Error ? err.message : String(err)}`] };
  }
  return parseManifestObject(value, hostApiMajor);
}

/** 兼容旧调用方的对象校验入口。 */
export function validatePluginManifest(raw: unknown, hostApiMajor: number = HOST_API_MAJOR): PluginValidation {
  const result = parseManifestObject(raw, hostApiMajor);
  const out: PluginValidation = { ok: result.ok, errors: result.errors };
  if (result.manifest) out.manifest = result.manifest;
  if (result.compatibility) out.compatibility = result.compatibility;
  return out;
}
