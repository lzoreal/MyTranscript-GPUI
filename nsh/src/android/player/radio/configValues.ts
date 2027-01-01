// Value lookup / condition / artwork helpers for the declarative
// `now_playing_config` protocol. Kept standalone so ./config can import them
// without creating a runtime cycle with ./nowplaying.

import { decodeHtmlEntities } from "../../../content/radio";

export type JsonObject = Record<string, any>;

export function hasOwn(obj: object, key: string): boolean {
  return Object.prototype.hasOwnProperty.call(obj, key);
}

export function plainObject(value: unknown): value is JsonObject {
  return (
    value !== null &&
    typeof value === "object" &&
    !Array.isArray(value) &&
    !(value instanceof Map) &&
    !(value instanceof Date)
  );
}

export function optObject(obj: JsonObject, key: string): JsonObject | null {
  if (!hasOwn(obj, key)) return null;
  const value = obj[key];
  return plainObject(value) ? value : null;
}

export function optString(obj: JsonObject, key: string, fallback = ""): string {
  if (!hasOwn(obj, key)) return fallback;
  const value = obj[key];
  if (value === null || value === undefined) return fallback;
  if (typeof value === "string") return value;
  if (typeof value === "number" || typeof value === "boolean") return String(value);
  return fallback;
}

export function optNumber(obj: JsonObject, key: string, fallback = 0): number {
  if (!hasOwn(obj, key)) return fallback;
  const value = obj[key];
  if (typeof value === "number" && Number.isFinite(value)) return value;
  if (typeof value === "string" && value.trim() !== "") {
    const n = Number(value);
    if (Number.isFinite(n)) return n;
  }
  return fallback;
}

export function optBoolean(obj: JsonObject, key: string, fallback = false): boolean {
  if (!hasOwn(obj, key)) return fallback;
  const value = obj[key];
  if (typeof value === "boolean") return value;
  if (typeof value === "string") {
    const lower = value.trim().toLowerCase();
    if (lower === "true") return true;
    if (lower === "false") return false;
  }
  return fallback;
}

export function resolvePath(root: unknown, path: string): unknown {
  if (path.trim() === "") return root;
  let cur: unknown = root;
  for (const rawPart of path.split(".")) {
    const part = rawPart.trim();
    if (part === "" || cur === null || cur === undefined) return null;
    if (plainObject(cur)) {
      cur = hasOwn(cur, part) && cur[part] !== null && cur[part] !== undefined ? cur[part] : null;
    } else if (Array.isArray(cur)) {
      if (!/^-?\d+$/.test(part)) return null;
      const index = Number(part);
      cur = index >= 0 && index < cur.length ? cur[index] : null;
    } else if (cur instanceof Map) {
      const found = cur.get(part.toLowerCase());
      cur = found === undefined ? null : found;
    } else {
      return null;
    }
  }
  return cur ?? null;
}

export function valueAt(item: unknown, path: string): unknown {
  if (path.trim() === "") return undefined;
  if (item instanceof Map) {
    const parts = path.trim().split(".");
    const last = (parts[parts.length - 1] ?? "").toLowerCase();
    return item.get(last);
  }
  return resolvePath(item, path);
}

export function textAt(item: unknown, path: string): string {
  if (path === "") return "";
  const v = valueAt(item, path);
  if (v === null || v === undefined) return "";
  if (typeof v === "string") return v;
  if (typeof v === "number" || typeof v === "boolean") return String(v);
  return "";
}

export function numericAt(item: unknown, path: string): number | null {
  const v = valueAt(item, path);
  if (v === null || v === undefined) return null;
  if (typeof v === "number") return Number.isFinite(v) ? v : null;
  if (typeof v === "string" && v.trim() !== "") {
    const n = Number(v.trim());
    return Number.isFinite(n) ? n : null;
  }
  return null;
}

export function asList(value: unknown): unknown[] {
  if (value === null || value === undefined) return [];
  if (Array.isArray(value)) return value.slice();
  if (plainObject(value) || value instanceof Map) return [value];
  return [value];
}

export function collectByKey(node: unknown, key: string, out: JsonObject[]): void {
  if (Array.isArray(node)) {
    for (const item of node) collectByKey(item, key, out);
    return;
  }
  if (!plainObject(node)) return;
  if (hasOwn(node, key) && node[key] !== null && node[key] !== undefined) out.push(node);
  for (const childKey of Object.keys(node)) {
    if (childKey === key) continue;
    collectByKey(node[childKey], key, out);
  }
}

export function valuesEqual(actual: unknown, expected: unknown): boolean {
  const a = actual === undefined || actual === null ? null : actual;
  const e = expected === undefined || expected === null ? null : expected;
  if (a === null || e === null) return a === e;
  if (typeof a === "number" && typeof e === "number") return a === e;
  if (typeof a === "boolean" || typeof e === "boolean") return String(a) === String(e);
  return String(a) === String(e);
}

export function conditionMatches(cond: JsonObject, target: unknown): boolean {
  const path = optString(cond, "path").trim();
  const actual = path === "" ? undefined : valueAt(target, path);
  if (hasOwn(cond, "equals")) return valuesEqual(actual, cond.equals);
  if (hasOwn(cond, "not_equals")) return !valuesEqual(actual, cond.not_equals);
  return true;
}

// ---------- Artwork recipes ----------

function cleanForUrl(raw: string): string {
  return (raw ?? "")
    .replace(/\u0000/g, " ")
    .replace(/[\u0001-\u0008\u000B\u000C\u000E-\u001F\u007F-\u009F]/g, " ")
    .replace(/\s+/g, " ")
    .trim();
}

function isHttps(raw: string): boolean {
  const t = (raw ?? "").trim();
  if (!t.startsWith("https://") || t.length <= 8) return false;
  return !/[\s\u0000-\u001F]/.test(t);
}

function expandReplacement(groups: string[], replacement: string): string {
  const groupCount = groups.length;
  let out = "";
  let i = 0;
  while (i < replacement.length) {
    const c = replacement[i]!;
    if (c === "$" && i + 1 < replacement.length && replacement[i + 1]! >= "0" && replacement[i + 1]! <= "9") {
      let j = i + 1;
      while (j < replacement.length && replacement[j]! >= "0" && replacement[j]! <= "9") j++;
      let digits = replacement.slice(i + 1, j);
      let consumed = digits.length;
      let num = Number(digits);
      // Java/JS 语义：$1 后紧跟数字（如 $1500$2）时回退到已存在的捕获组。
      while (consumed > 1 && num > groupCount) {
        consumed--;
        digits = digits.slice(0, consumed);
        num = Number(digits);
      }
      if (num >= 1 && num <= groupCount) {
        out += groups[num - 1] ?? "";
        out += replacement.slice(i + 1 + consumed, j);
      } else {
        out += replacement.slice(i, j);
      }
      i = j;
    } else {
      out += c;
      i++;
    }
  }
  return out;
}

export function applyRegexReplace(input: string, pattern: string, replacement: string): string {
  let re: RegExp;
  try {
    re = new RegExp(pattern, "g");
  } catch {
    return input;
  }
  return input.replace(re, (...args: any[]) => {
    const groups = args.slice(1, args.length - 2).map((v) => (v === undefined || v === null ? "" : String(v)));
    return expandReplacement(groups, replacement);
  });
}

function extractArtworkObject(obj: JsonObject, item: unknown): string {
  const path = optString(obj, "path").trim();
  let url = path ? textAt(item, path).trim() : "";
  if (!url) return "";
  const ignore = obj.ignore;
  if (Array.isArray(ignore)) {
    for (const rawToken of ignore) {
      const token =
        typeof rawToken === "string" ? rawToken.trim() : rawToken === null || rawToken === undefined ? "" : String(rawToken).trim();
      if (token && url.includes(token)) return "";
    }
  }
  const regexReplace = optObject(obj, "regex_replace");
  if (regexReplace) {
    const pattern = optString(regexReplace, "pattern");
    const replacement = optString(regexReplace, "replacement");
    if (pattern.trim()) url = applyRegexReplace(url, pattern, replacement);
  }
  const replace = optObject(obj, "replace");
  if (replace) {
    for (const key of Object.keys(replace)) {
      const value = optString(replace, key);
      if (key) url = url.split(key).join(value);
    }
  }
  if (hasOwn(obj, "iheart_size")) {
    const size = Math.trunc(optNumber(obj, "iheart_size", 0));
    if (size > 0) {
      const widthRe = /([?&](?:width|w)=)\d+/;
      if (widthRe.test(url)) {
        url = url.replace(widthRe, (_m, prefix: string) => `${prefix}${size}`);
      } else if (url.includes("?")) {
        url = `${url}&width=${size}`;
      } else {
        url = `${url}?width=${size}`;
      }
    }
  }
  if (optBoolean(obj, "upgrade_https", false) && url.startsWith("http://")) {
    url = `https://${url.slice("http://".length)}`;
  }
  return url;
}

export function extractArtwork(config: JsonObject, item: unknown, requestUrl: string): string {
  if (!hasOwn(config, "artwork") || config.artwork === null || config.artwork === undefined) return "";
  const art = config.artwork;
  let raw = "";
  if (typeof art === "string") raw = textAt(item, art.trim());
  else if (plainObject(art)) raw = extractArtworkObject(art, item);
  raw = raw.trim();
  if (!raw) return "";
  if (raw.startsWith("//")) raw = `https:${raw}`;
  if (raw.startsWith("/")) {
    try {
      const u = new URL(requestUrl);
      raw = `${u.protocol}//${u.host}${raw}`;
    } catch {
      /* keep raw */
    }
  }
  raw = raw.replace(/ /g, "%20");
  return isHttps(raw) ? raw : "";
}

// ---------- Lenient JSON / flat XML ----------

export function parseJsonLenient(raw: string): unknown {
  let s = (raw ?? "").trim().replace(/^\uFEFF/, "");
  if (!s) return null;
  const openBrace = s.indexOf("{");
  const openBracket = s.indexOf("[");
  let start = -1;
  if (openBrace >= 0 && openBracket >= 0) start = Math.min(openBrace, openBracket);
  else start = Math.max(openBrace, openBracket);
  if (start < 0) return null;
  const end = Math.max(s.lastIndexOf("}"), s.lastIndexOf("]"));
  if (end <= start) return null;
  s = s.slice(start, end + 1);
  try {
    return JSON.parse(s);
  } catch {
    return null;
  }
}

function decodeEntities(raw: string): string {
  if (!raw.includes("&")) return raw;
  let s = raw;
  s = s.replace(/&#x([0-9a-fA-F]+);/g, (m, hex: string) => {
    try {
      const code = Number.parseInt(hex, 16);
      return code > 0 && code <= 0x10ffff ? String.fromCodePoint(code) : m;
    } catch {
      return m;
    }
  });
  s = s.replace(/&#(\d+);/g, (m, digits: string) => {
    try {
      const code = Number.parseInt(digits, 10);
      return code > 0 && code <= 0x10ffff ? String.fromCodePoint(code) : m;
    } catch {
      return m;
    }
  });
  s = decodeHtmlEntities(s);
  const named: Array<[string, string]> = [
    ["&ndash;", "–"],
    ["&mdash;", "—"],
    ["&hellip;", "…"],
    ["&lsquo;", "‘"],
    ["&rsquo;", "’"],
    ["&ldquo;", "“"],
    ["&rdquo;", "”"],
    ["&auml;", "ä"],
    ["&ouml;", "ö"],
    ["&uuml;", "ü"],
    ["&Auml;", "Ä"],
    ["&Ouml;", "Ö"],
    ["&Uuml;", "Ü"],
    ["&szlig;", "ß"],
  ];
  for (const [k, v] of named) s = s.split(k).join(v);
  return s;
}

export function parseXmlFlat(raw: string): Map<string, string> {
  const out = new Map<string, string>();
  const re = /<([A-Za-z_][\w:.-]*)(?:\s[^>]*)?>([^<]*)<\/\1>/gis;
  let m: RegExpExecArray | null;
  while ((m = re.exec(raw ?? "")) !== null) {
    const key = (m[1] ?? "").toLowerCase();
    const value = cleanForUrl(decodeEntities(m[2] ?? ""));
    if (key && value) out.set(key, value);
  }
  return out;
}
