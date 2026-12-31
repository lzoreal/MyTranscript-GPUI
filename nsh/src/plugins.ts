// Declarative plugin manifests: validation and slot content resolution.
// The full QuickJS runtime stays on the Rust side (crates/mt-plugin-runtime); nsh hosts declarative manifests natively in TSX.

import type { RadioStation } from "./data/radio";
import type { DeclarativeSlotConfig, PluginManifest } from "./data/content";

export const HOST_API_VERSION = "1";
export const HOST_VERSION = "0.1.1";

const ID_RE = /^[a-z0-9][a-z0-9._-]{1,63}$/;
const VERSION_RE = /^\d+\.\d+\.\d+(?:[-+][0-9A-Za-z.-]+)?$/;
const SLOTS = ["home.picks", "home.headlines"];

export interface PluginValidation {
  ok: boolean;
  errors: string[];
  manifest?: PluginManifest;
}

export function validatePluginManifest(raw: unknown): PluginValidation {
  const errors: string[] = [];
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) {
    return { ok: false, errors: ["清单必须是 JSON 对象"] };
  }
  const m = raw as Record<string, any>;
  if (m.manifestVersion !== 1) errors.push("manifestVersion 必须是 1");
  if (typeof m.id !== "string" || !ID_RE.test(m.id)) errors.push("id 格式非法");
  if (typeof m.name !== "string" || m.name.trim().length === 0) errors.push("name 不能为空");
  if (typeof m.version !== "string" || !VERSION_RE.test(m.version)) errors.push("version 需为语义化版本");
  if (m.apiVersion !== HOST_API_VERSION) errors.push(`apiVersion 需为 ${HOST_API_VERSION}`);
  if (m.runtime !== "declarative" && m.runtime !== "quickjs") errors.push("runtime 只能是 declarative 或 quickjs");
  if (m.permissions !== undefined && (!Array.isArray(m.permissions) || m.permissions.some((p: unknown) => typeof p !== "string"))) {
    errors.push("permissions 必须是字符串数组");
  }
  if (m.runtime === "quickjs") {
    if (typeof m.entry !== "string" || !m.entry.endsWith(".mjs")) errors.push("quickjs 插件需要 .mjs 入口");
  }
  if (m.runtime === "declarative") {
    const d = m.declarative;
    if (!d || typeof d !== "object") {
      errors.push("declarative 插件需要 declarative 配置");
    } else {
      if (!SLOTS.includes(d.slot)) errors.push(`不支持的插槽 ${String(d.slot)}`);
      if (typeof d.title !== "string" || d.title.trim().length === 0) errors.push("declarative.title 不能为空");
      if (d.limit !== undefined && !(typeof d.limit === "number" && d.limit >= 1 && d.limit <= 12)) errors.push("declarative.limit 超出 1..12");
      if (d.categories !== undefined && (!Array.isArray(d.categories) || d.categories.some((c: unknown) => typeof c !== "string"))) {
        errors.push("declarative.categories 必须是字符串数组");
      }
      if (d.subcategories !== undefined && (!Array.isArray(d.subcategories) || d.subcategories.some((c: unknown) => typeof c !== "string"))) {
        errors.push("declarative.subcategories 必须是字符串数组");
      }
    }
  }
  if (errors.length > 0) return { ok: false, errors };
  return { ok: true, errors: [], manifest: JSON.parse(JSON.stringify(raw)) as PluginManifest };
}

export function pickStationsForSlot(config: DeclarativeSlotConfig, stations: readonly RadioStation[]): RadioStation[] {
  const limit = config.limit ?? 4;
  const cats = config.categories ?? [];
  const subs = config.subcategories ?? [];
  const matched = stations.filter((s) => {
    const catOk = cats.length === 0 || cats.some((c) => s.categories.includes(c));
    const subOk = subs.length === 0 || subs.some((c) => s.subcategories.includes(c));
    return catOk && subOk;
  });
  const pool = matched.length >= limit ? matched : stations.filter((s) => cats.length === 0 || cats.some((c) => s.categories.includes(c)));
  const seen = new Set<string>();
  const out: RadioStation[] = [];
  for (const s of pool) {
    if (seen.has(s.name)) continue;
    seen.add(s.name);
    out.push(s);
    if (out.length >= limit) break;
  }
  return out;
}
