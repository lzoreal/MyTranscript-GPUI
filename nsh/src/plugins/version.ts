// 版本规范化与比较：清单版本号、apiVersion 兼容窗口与 minHostVersion。

import { HOST_API_MAJOR, type ApiCompatibility } from "./types";

export interface ParsedVersion {
  major: number;
  minor: number;
  patch: number;
  prerelease: string[];
}

const CORE_RE = /^(\d+)(?:\.(\d+))?(?:\.(\d+))?(?:-([0-9A-Za-z.-]+))?$/;
const MAX_VERSION_CHARS = 20;

function parseCore(text: string): ParsedVersion | null {
  const match = CORE_RE.exec(text);
  if (!match) return null;
  const major = Number(match[1]);
  const minor = match[2] === undefined ? 0 : Number(match[2]);
  const patch = match[3] === undefined ? 0 : Number(match[3]);
  if (![major, minor, patch].every((n) => Number.isSafeInteger(n) && n >= 0)) return null;
  const prerelease = match[4]
    ? match[4].split(".").filter((part) => part.length > 0)
    : [];
  if (match[4] && prerelease.length === 0) return null;
  return { major, minor, patch, prerelease };
}

/**
 * 规范化版本号：去空白、去前导 v、补全缺省的 minor/patch（`v1.2` → `1.2.0`）、
 * 去掉数字段前导零、丢弃构建元数据。非法或超过 20 个字符返回 `null`。
 */
export function normalizeVersion(input: string): string | null {
  if (typeof input !== "string") return null;
  let text = input.trim();
  if (text.startsWith("v") || text.startsWith("V")) text = text.slice(1).trim();
  const plus = text.indexOf("+");
  if (plus >= 0) text = text.slice(0, plus);
  const parsed = parseCore(text);
  if (!parsed) return null;
  const core = `${parsed.major}.${parsed.minor}.${parsed.patch}`;
  const out = parsed.prerelease.length > 0 ? `${core}-${parsed.prerelease.join(".")}` : core;
  if (out.length === 0 || out.length > MAX_VERSION_CHARS) return null;
  return out;
}

export function parseVersion(input: string): ParsedVersion | null {
  const normalized = normalizeVersion(input);
  if (!normalized) return null;
  return parseCore(normalized);
}

function comparePrerelease(a: string[], b: string[]): number {
  if (a.length === 0 && b.length === 0) return 0;
  if (a.length === 0) return 1;
  if (b.length === 0) return -1;
  const len = Math.max(a.length, b.length);
  for (let i = 0; i < len; i++) {
    const x = a[i];
    const y = b[i];
    if (x === undefined) return -1;
    if (y === undefined) return 1;
    const xn = /^\d+$/.test(x);
    const yn = /^\d+$/.test(y);
    if (xn && yn) {
      const diff = Number(x) - Number(y);
      if (diff !== 0) return diff < 0 ? -1 : 1;
    } else if (xn !== yn) {
      return xn ? -1 : 1;
    } else if (x !== y) {
      return x < y ? -1 : 1;
    }
  }
  return 0;
}

/** 语义化版本比较：a < b 返回负数，a == b 返回 0，a > b 返回正数。非法版本视为最小。 */
export function compareVersions(a: string, b: string): number {
  const pa = parseVersion(a);
  const pb = parseVersion(b);
  if (!pa && !pb) return 0;
  if (!pa) return -1;
  if (!pb) return 1;
  if (pa.major !== pb.major) return pa.major < pb.major ? -1 : 1;
  if (pa.minor !== pb.minor) return pa.minor < pb.minor ? -1 : 1;
  if (pa.patch !== pb.patch) return pa.patch < pb.patch ? -1 : 1;
  return comparePrerelease(pa.prerelease, pb.prerelease);
}

export function isNewerVersion(candidate: string, current: string): boolean {
  return compareVersions(candidate, current) > 0;
}

function parseApiMajor(apiVersion: string): { ok: true; major: number } | { ok: false; reason: string } {
  const text = apiVersion.trim();
  if (text.length === 0 || text.length > 20) {
    return { ok: false, reason: "apiVersion 长度需为 1–20 个字符" };
  }
  const head = text.startsWith("v") || text.startsWith("V") ? text.slice(1).split(".")[0] : text.split(".")[0];
  if (!head || !/^\d+$/.test(head)) {
    return { ok: false, reason: `apiVersion 必须是数字大版本或 semver：${apiVersion}` };
  }
  const major = Number(head);
  if (!Number.isSafeInteger(major)) {
    return { ok: false, reason: `apiVersion 大版本无效：${apiVersion}` };
  }
  return { ok: true, major };
}

/** 宿主支持当前与上一大版本；与 Rust `api_compatibility` 行为一致。 */
export function apiCompatibility(apiVersion: string, hostMajor: number = HOST_API_MAJOR): ApiCompatibility {
  const parsed = parseApiMajor(apiVersion);
  if (!parsed.ok) return { status: "unsupported", reason: parsed.reason };
  if (parsed.major < 1) {
    return { status: "unsupported", reason: `apiVersion 大版本必须从 1 开始：${apiVersion}` };
  }
  if (hostMajor < parsed.major) {
    return {
      status: "unsupported",
      reason: `插件需要 apiVersion ${parsed.major}，当前宿主只支持到 ${hostMajor}`,
    };
  }
  const diff = hostMajor - parsed.major;
  if (diff === 0) return { status: "supported" };
  if (diff === 1) return { status: "deprecated", pluginMajor: parsed.major, hostMajor };
  return {
    status: "unsupported",
    reason: `插件 apiVersion ${parsed.major} 超出宿主兼容窗口（当前 ${hostMajor}，仅支持当前与上一大版本）`,
  };
}

export function isApiDeprecated(compat: ApiCompatibility | undefined): boolean {
  return compat?.status === "deprecated";
}
