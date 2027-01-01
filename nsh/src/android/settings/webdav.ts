// Pure WebDAV sync rules and minimal GET/PUT client for the fixed remote sync file.
// Mirrors the old Android WebDavRules/WebDavClient: https only, no embedded credentials/query/fragment,
// same-origin manual redirects (max 3), 2 MB response cap and Basic auth built in memory per request.
// No nsh / Storage imports here so every rule is unit-testable; wiring lives in webdavActions.ts.

import { base64Encode, utf8Decode, utf8Encode } from "../../theme/assets";

export const WEBDAV_SYNC_FILENAME = "mytranscript-sync.json";
export const MAX_WEBDAV_RESPONSE_BYTES = 2 * 1024 * 1024;
export const MAX_WEBDAV_REDIRECTS = 3;
export const WEBDAV_TIMEOUT_MS = 30_000;

const REDIRECT_CODES = new Set([301, 302, 303, 307, 308]);
const METHOD_CHANGING_REDIRECTS = new Set([301, 302, 303]);

export class WebDavError extends Error {
  constructor(message: string) {
    super(message);
    this.name = "WebDavError";
    Object.setPrototypeOf(this, WebDavError.prototype);
  }
}

/**
 * Normalizes a WebDAV directory URL: https only, host required, no embedded credentials,
 * no query/fragment (not even an empty trailing `?`/`#`), trailing slash guaranteed.
 * Returns null when the input is not acceptable.
 */
export function normalizeWebDavBase(raw: string): string | null {
  if (typeof raw !== "string") return null;
  const text = raw.trim();
  if (text.length === 0) return null;
  if (/[\s\u0000-\u001f\u007f]/.test(text)) return null;
  if (text.includes("?") || text.includes("#")) return null;
  let parsed: URL;
  try {
    parsed = new URL(text);
  } catch {
    return null;
  }
  if (parsed.protocol !== "https:") return null;
  if (!parsed.hostname) return null;
  if (parsed.username.length > 0 || parsed.password.length > 0) return null;
  // Reject a bare userinfo marker such as `https://@host/` too, even when URL leaves username empty.
  const schemeEnd = text.indexOf("://");
  if (schemeEnd < 0) return null;
  const authorityEnd = text.slice(schemeEnd + 3).search(/[/]/);
  const authority = authorityEnd >= 0 ? text.slice(schemeEnd + 3, schemeEnd + 3 + authorityEnd) : text.slice(schemeEnd + 3);
  if (authority.includes("@")) return null;
  let path = parsed.pathname || "/";
  if (!path.startsWith("/")) path = `/${path}`;
  path = path.replace(/\/+$/, "") + "/";
  return `${parsed.origin}${path}`;
}

export function webDavSyncFileUrl(base: string): string {
  const normalized = normalizeWebDavBase(base);
  if (!normalized) throw new WebDavError("WebDAV 地址无效：仅支持 https 且不能内嵌账号密码、查询参数或片段");
  return normalized + WEBDAV_SYNC_FILENAME;
}

/** Whether two URLs share scheme, host and effective port (used to bound redirect hops). */
export function sameWebDavOrigin(a: string, b: string): boolean {
  let ua: URL;
  let ub: URL;
  try {
    ua = new URL(a);
    ub = new URL(b);
  } catch {
    return false;
  }
  if (ua.protocol.toLowerCase() !== ub.protocol.toLowerCase()) return false;
  if (ua.hostname.toLowerCase() !== ub.hostname.toLowerCase()) return false;
  const portA = ua.port || (ua.protocol === "https:" ? "443" : ua.protocol === "http:" ? "80" : "");
  const portB = ub.port || (ub.protocol === "https:" ? "443" : ub.protocol === "http:" ? "80" : "");
  return portA === portB;
}

/** Display label: host plus an explicit non-default port. */
export function webDavHostLabel(base: string): string {
  const normalized = normalizeWebDavBase(base);
  if (!normalized) return "";
  try {
    const u = new URL(normalized);
    return u.port ? `${u.hostname}:${u.port}` : u.hostname;
  } catch {
    return "";
  }
}

/** UI mask for the username: keep the first character only (same as old WebDavRules.maskUser). */
export function maskWebDavUser(user: string): string {
  const text = (user ?? "").trim();
  if (text.length === 0) return "（无）";
  return text.length <= 2 ? "**" : `${text[0]}***`;
}

function basicAuthHeader(username: string, password: string): string | null {
  if (username.length === 0 && password.length === 0) return null;
  return `Basic ${base64Encode(utf8Encode(`${username}:${password}`))}`;
}

export type WebDavFetch = (input: string, init: RequestInit) => Promise<Response>;

export interface WebDavClientOptions {
  baseUrl: string;
  username?: string;
  password?: string;
  fetchImpl?: WebDavFetch;
  timeoutMs?: number;
}

export interface WebDavClient {
  get(): Promise<string | null>;
  put(text: string): Promise<void>;
}

function headerValue(res: Response, name: string): string | null {
  const headers: any = (res as any)?.headers;
  if (!headers) return null;
  if (typeof headers.get === "function") return headers.get(name) ?? null;
  const lower = name.toLowerCase();
  for (const key of Object.keys(headers)) {
    if (key.toLowerCase() === lower) {
      const value = headers[key];
      return value === undefined || value === null ? null : String(value);
    }
  }
  return null;
}

function cancelBody(res: Response): void {
  try {
    const body: any = (res as any)?.body;
    if (body && typeof body.cancel === "function") {
      const pending = body.cancel();
      if (pending && typeof pending.catch === "function") pending.catch(() => {});
    }
  } catch {
    /* the response is being discarded anyway */
  }
}

async function readBounded(res: Response, limit: number): Promise<Uint8Array | null> {
  const lengthHeader = headerValue(res, "content-length");
  if (lengthHeader) {
    const declared = Number(lengthHeader);
    if (Number.isFinite(declared) && declared > limit) return null;
  }
  const body: any = (res as any)?.body;
  if (body && typeof body.getReader === "function") {
    const reader = body.getReader();
    const chunks: Uint8Array[] = [];
    let total = 0;
    try {
      while (true) {
        const { done, value } = await reader.read();
        if (done) break;
        const chunk = value instanceof Uint8Array ? value : typeof value === "string" ? utf8Encode(value) : new Uint8Array(value ?? []);
        total += chunk.byteLength;
        if (total > limit) {
          try {
            await reader.cancel();
          } catch {
            /* ignore cancel failure */
          }
          return null;
        }
        chunks.push(chunk);
      }
    } catch (err) {
      try {
        await reader.cancel();
      } catch {
        /* ignore cancel failure */
      }
      throw err;
    }
    const out = new Uint8Array(total);
    let offset = 0;
    for (const chunk of chunks) {
      out.set(chunk, offset);
      offset += chunk.byteLength;
    }
    return out;
  }
  if (typeof (res as any).arrayBuffer === "function") {
    const buf = await res.arrayBuffer();
    const bytes = new Uint8Array(buf);
    if (bytes.byteLength > limit) return null;
    return bytes;
  }
  const text = await res.text();
  const bytes = utf8Encode(text);
  if (bytes.byteLength > limit) return null;
  return bytes;
}

function errorText(err: unknown): string {
  if (err instanceof Error && err.message) return err.message;
  if (typeof err === "string" && err.trim()) return err;
  if (err && typeof err === "object" && "message" in err) {
    const msg = String((err as { message?: unknown }).message ?? "").trim();
    if (msg) return msg;
  }
  return "连接失败";
}

export function createWebDavClient(options: WebDavClientOptions): WebDavClient {
  const fileUrl = webDavSyncFileUrl(options.baseUrl);
  const username = options.username ?? "";
  const password = options.password ?? "";
  const fetchImpl: WebDavFetch = options.fetchImpl ?? ((input, init) => fetch(input, init));
  const timeoutMs = options.timeoutMs ?? WEBDAV_TIMEOUT_MS;

  function redact(text: string): string {
    let out = text;
    if (password.length > 0) out = out.split(password).join("***");
    if (username.length > 0) out = out.split(username).join("***");
    return out.replace(/Basic\s+[A-Za-z0-9+/=]+/gi, "Basic ***").slice(0, 200);
  }

  function failNetwork(err: unknown): WebDavError {
    return new WebDavError(`WebDAV 网络请求失败（请检查网络连接）：${redact(errorText(err))}`);
  }

  async function open(method: "GET" | "PUT", body?: string): Promise<Response> {
    let current: URL;
    try {
      current = new URL(fileUrl);
    } catch {
      throw new WebDavError("WebDAV 地址无效：仅支持 https 且不能内嵌账号密码、查询参数或片段");
    }
    for (let hop = 0; hop <= MAX_WEBDAV_REDIRECTS; hop++) {
      const headers: Record<string, string> = { Accept: "application/json, text/plain, */*" };
      if (method === "PUT") headers["Content-Type"] = "application/json; charset=utf-8";
      const auth = basicAuthHeader(username, password);
      if (auth) headers["Authorization"] = auth;
      const controller = typeof AbortController !== "undefined" ? new AbortController() : null;
      let timer: ReturnType<typeof setTimeout> | undefined;
      let res: Response;
      try {
        const request = fetchImpl(current.toString(), {
          method,
          headers,
          body,
          redirect: "manual",
          signal: controller ? controller.signal : undefined,
        });
        const timeout = new Promise<never>((_, reject) => {
          timer = setTimeout(() => {
            try {
              controller?.abort();
            } catch {
              /* ignore abort failure */
            }
            reject(new WebDavError("WebDAV 请求超时"));
          }, timeoutMs);
        });
        res = await Promise.race([request, timeout]);
      } catch (err) {
        if (err instanceof WebDavError) throw err;
        throw failNetwork(err);
      } finally {
        if (timer !== undefined) clearTimeout(timer);
      }
      if (!res || typeof res.status !== "number") throw new WebDavError("WebDAV 响应无效");
      const status = res.status;
      if (REDIRECT_CODES.has(status)) {
        if (method !== "GET" && METHOD_CHANGING_REDIRECTS.has(status)) {
          cancelBody(res);
          throw new WebDavError(`WebDAV 上传重定向被拒绝（HTTP ${status} 会改变请求方法）`);
        }
        const location = headerValue(res, "location");
        cancelBody(res);
        if (!location || location.trim().length === 0) throw new WebDavError("WebDAV 重定向缺少 Location");
        let next: URL;
        try {
          next = new URL(location.trim(), current);
        } catch {
          throw new WebDavError("WebDAV 重定向地址无效");
        }
        if (!sameWebDavOrigin(current.toString(), next.toString())) {
          throw new WebDavError("WebDAV 重定向被拒绝：不允许跨主机转发凭据");
        }
        if (hop >= MAX_WEBDAV_REDIRECTS) throw new WebDavError("WebDAV 重定向次数过多");
        current = next;
        continue;
      }
      return res;
    }
    throw new WebDavError("WebDAV 重定向次数过多");
  }

  async function readErrorDetail(res: Response): Promise<string> {
    try {
      const bytes = await readBounded(res, MAX_WEBDAV_RESPONSE_BYTES);
      if (!bytes) return "";
      return redact(utf8Decode(bytes)).trim().slice(0, 200);
    } catch {
      return "";
    }
  }

  return {
    async get(): Promise<string | null> {
      const res = await open("GET");
      const status = res.status;
      if (status === 404) {
        cancelBody(res);
        return null;
      }
      if (status === 401 || status === 403) {
        cancelBody(res);
        throw new WebDavError(`WebDAV 认证失败（HTTP ${status}，请检查用户名与应用密码）`);
      }
      if (status < 200 || status >= 300) {
        const detail = await readErrorDetail(res);
        throw new WebDavError(`WebDAV 下载失败（HTTP ${status}）${detail ? `：${detail}` : ""}`);
      }
      let bytes: Uint8Array | null;
      try {
        bytes = await readBounded(res, MAX_WEBDAV_RESPONSE_BYTES);
      } catch (err) {
        throw failNetwork(err);
      }
      if (!bytes) throw new WebDavError("远端同步文件超过 2 MB，已拒绝读取");
      return utf8Decode(bytes);
    },

    async put(text: string): Promise<void> {
      const bytes = utf8Encode(text);
      if (bytes.byteLength > MAX_WEBDAV_RESPONSE_BYTES) {
        throw new WebDavError("同步内容超过 2 MB 上限，未上传");
      }
      const res = await open("PUT", text);
      const status = res.status;
      if (status === 401 || status === 403) {
        cancelBody(res);
        throw new WebDavError(`WebDAV 认证失败（HTTP ${status}，请检查用户名与应用密码）`);
      }
      if (status < 200 || status >= 300) {
        const detail = await readErrorDetail(res);
        throw new WebDavError(`WebDAV 上传失败（HTTP ${status}）${detail ? `：${detail}` : ""}`);
      }
      cancelBody(res);
    },
  };
}
