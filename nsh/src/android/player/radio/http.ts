// Small fetch helper with a per-request timeout and parent abort propagation.
// Real network outcome is reported as a value, never swallowed: callers show
// failed / timed out / aborted states truthfully instead of fabricating data.

export type HttpFailureKind = "timeout" | "http" | "network" | "invalid";

export type HttpTextResult =
  | { ok: true; status: number; text: string }
  | { ok: false; aborted: true }
  | { ok: false; aborted: false; kind: HttpFailureKind; message: string };

export interface FetchTextOptions {
  method?: string;
  headers?: Record<string, string>;
  body?: string | null;
  signal?: AbortSignal;
  timeoutMs?: number;
  fetchImpl?: typeof fetch;
}

function validHttpUrl(raw: string): boolean {
  const url = raw.trim();
  if (!url) return false;
  try {
    const parsed = new URL(url);
    return parsed.protocol === "http:" || parsed.protocol === "https:";
  } catch {
    return false;
  }
}

function errorMessage(err: unknown): string {
  if (err && typeof err === "object" && "message" in err) {
    const message = String((err as any).message ?? "").trim();
    if (message) return message;
  }
  return "网络请求失败";
}

/**
 * GET/POST a text response. A timeout aborts the underlying fetch and returns
 * `kind: "timeout"`; aborting `signal` returns `aborted: true` without reporting
 * a failure (the caller cancels because the station/page/track changed).
 */
export async function fetchText(url: string, options: FetchTextOptions = {}): Promise<HttpTextResult> {
  const parent = options.signal;
  if (parent?.aborted) return { ok: false, aborted: true };
  const trimmed = url.trim();
  if (!validHttpUrl(trimmed)) {
    return { ok: false, aborted: false, kind: "invalid", message: "请求地址无效" };
  }
  const timeoutMs = Math.max(1, options.timeoutMs ?? 12_000);
  const controller = new AbortController();
  let timedOut = false;
  let settled = false;
  const onParentAbort = () => {
    if (!settled) controller.abort();
  };
  parent?.addEventListener("abort", onParentAbort, { once: true });
  const timer = setTimeout(() => {
    if (settled) return;
    timedOut = true;
    controller.abort();
  }, timeoutMs);
  try {
    const method = (options.method || "GET").trim().toUpperCase() || "GET";
    const fetchImpl = options.fetchImpl ?? fetch;
    const response = await fetchImpl(trimmed, {
      method,
      headers: options.headers,
      body: method === "POST" ? options.body ?? undefined : undefined,
      signal: controller.signal,
    });
    if (!response.ok) {
      return { ok: false, aborted: false, kind: "http", message: `HTTP ${response.status}` };
    }
    const text = await response.text();
    return { ok: true, status: response.status, text };
  } catch (err) {
    if (parent?.aborted) return { ok: false, aborted: true };
    if (timedOut) return { ok: false, aborted: false, kind: "timeout", message: "请求超时" };
    if (controller.signal.aborted) return { ok: false, aborted: true };
    return { ok: false, aborted: false, kind: "network", message: errorMessage(err) };
  } finally {
    settled = true;
    clearTimeout(timer);
    parent?.removeEventListener("abort", onParentAbort);
  }
}
