// Theme package import/export: theme.json or theme package ZIP (theme.json + assets/*).

import type { ThemeAsset, ThemeSpec } from "./types";
import { validateThemeSpec } from "./runtime";
import {
  base64Decode,
  buildStoredAsset,
  MAX_THEME_ASSET_TOTAL,
  utf8Decode,
  utf8Encode,
  type StoredAsset,
  type ThemeAssetMap,
} from "./assets";
import { isZipBytes, readZip, writeZip, type ZipEntry } from "./zip";

export type ThemeImportResult =
  | { ok: true; spec: ThemeSpec; assets: ThemeAssetMap; warnings: string[] }
  | { ok: false; error: string; warnings?: string[] };

function parseThemeJsonBytes(bytes: Uint8Array): ThemeImportResult {
  let raw: unknown;
  try {
    raw = JSON.parse(utf8Decode(bytes));
  } catch {
    return { ok: false, error: "主题 JSON 解析失败" };
  }
  const res = validateThemeSpec(raw);
  if (!res.ok || !res.spec) {
    return { ok: false, error: res.errors[0] ?? "主题校验失败", warnings: res.warnings };
  }
  if ((res.spec.assets ?? []).length > 0) {
    return { ok: false, error: "主题包含资源，请导入主题包 ZIP", warnings: res.warnings };
  }
  return { ok: true, spec: res.spec, assets: {}, warnings: res.warnings };
}

function parseThemeZipBytes(bytes: Uint8Array): ThemeImportResult {
  let entries: ZipEntry[];
  try {
    entries = readZip(bytes);
  } catch (err) {
    return { ok: false, error: err instanceof Error ? err.message : "主题包损坏" };
  }
  const candidates = entries.filter((e) => e.path === "theme.json" || /^[^/]+\/theme\.json$/.test(e.path));
  if (candidates.length === 0) return { ok: false, error: "主题包缺少 theme.json" };
  if (candidates.length > 1) return { ok: false, error: "主题包包含多个 theme.json" };
  const themeEntry = candidates[0];
  const prefix = themeEntry.path === "theme.json" ? "" : themeEntry.path.slice(0, themeEntry.path.lastIndexOf("/") + 1);
  let raw: unknown;
  try {
    raw = JSON.parse(utf8Decode(themeEntry.data));
  } catch {
    return { ok: false, error: "主题 JSON 解析失败" };
  }
  const res = validateThemeSpec(raw);
  if (!res.ok || !res.spec) {
    return { ok: false, error: res.errors[0] ?? "主题校验失败", warnings: res.warnings };
  }
  const spec = res.spec;
  const byPath = new Map<string, Uint8Array>();
  for (const e of entries) {
    if (!e.path.startsWith(prefix + "assets/")) continue;
    byPath.set(e.path.slice(prefix.length + "assets/".length), e.data);
  }
  const assets: ThemeAssetMap = {};
  let total = 0;
  for (const decl of spec.assets ?? []) {
    const data = byPath.get(decl.path);
    if (!data) return { ok: false, error: `缺少资源：assets/${decl.path}`, warnings: res.warnings };
    total += data.length;
    if (total > MAX_THEME_ASSET_TOTAL) return { ok: false, error: "主题包资源总大小超过限制", warnings: res.warnings };
    const built = buildStoredAsset(decl, data);
    if (!built.ok) return { ok: false, error: built.error, warnings: res.warnings };
    assets[decl.id] = built.asset.stored;
  }
  return { ok: true, spec, assets, warnings: res.warnings };
}

/** Imports a theme from raw file bytes: ZIP package or plain theme.json. */
export function parseThemeFile(bytes: Uint8Array): ThemeImportResult {
  if (bytes.length > MAX_THEME_ASSET_TOTAL + 1024 * 1024) {
    return { ok: false, error: "主题文件过大" };
  }
  if (isZipBytes(bytes)) return parseThemeZipBytes(bytes);
  return parseThemeJsonBytes(bytes);
}

/** Imports pasted/typed JSON text. */
export function parseThemeText(text: string): ThemeImportResult {
  return parseThemeJsonBytes(utf8Encode(text));
}

/** Builds a portable theme package ZIP with declared assets; bytes/sha256 are filled in. */
export function buildThemePackage(
  spec: ThemeSpec,
  assets: ThemeAssetMap,
): { ok: true; bytes: Uint8Array; spec: ThemeSpec } | { ok: false; error: string } {
  const decls: ThemeAsset[] = [];
  const zipEntries: ZipEntry[] = [];
  for (const decl of spec.assets ?? []) {
    const stored = assets[decl.id];
    if (!stored) return { ok: false, error: `缺少资源：${decl.path}` };
    if (stored.path !== decl.path) return { ok: false, error: `资源路径不一致：${decl.path}` };
    let data: Uint8Array;
    try {
      data = base64Decode(stored.data);
    } catch {
      return { ok: false, error: `资源已损坏：${decl.path}` };
    }
    decls.push({ id: decl.id, kind: decl.kind, path: decl.path, bytes: stored.bytes, sha256: stored.sha256 });
    zipEntries.push({ path: `assets/${decl.path}`, data });
  }
  const outSpec: ThemeSpec = { ...spec, assets: decls.length > 0 ? decls : undefined };
  if (!outSpec.assets) delete outSpec.assets;
  zipEntries.unshift({ path: "theme.json", data: utf8Encode(JSON.stringify(outSpec, null, 2) + "\n") });
  return { ok: true, bytes: writeZip(zipEntries), spec: outSpec };
}

/** Serializes a theme for plain JSON export (declarations only, no asset bytes). */
export function serializeThemeJson(spec: ThemeSpec): string {
  return JSON.stringify(spec, null, 2);
}

/** One declared asset's view of persisted bytes. */
export function storedAssetOf(assets: ThemeAssetMap, id: string): StoredAsset | undefined {
  return assets[id];
}
