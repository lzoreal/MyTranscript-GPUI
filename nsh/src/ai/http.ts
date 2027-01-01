// Injectable HTTP transport for model/network adapters (no direct global fetch in pure logic).
// Supports a real AbortSignal end to end: the signal is handed to `fetch` (so the underlying
// request is actually cancelled) and also races the transport promise (so a transport that
// ignores the signal still settles on abort instead of leaving the caller busy forever).

export interface HttpRequest {
  method: "GET" | "POST";
  url: string;
  headers?: Record<string, string>;
  body?: string;
  signal?: AbortSignal;
}

export interface HttpResponse {
  status: number;
  body: string;
}

export interface HttpTransport {
  request(req: HttpRequest): Promise<HttpResponse>;
}

/** AbortError from the signal's reason, or a fresh DOMException/Error with name `AbortError`. */
export function abortError(signal?: AbortSignal | null): any {
  const reason = signal?.reason;
  if (reason !== undefined && reason !== null) return reason;
  try {
    return new DOMException("The operation was aborted", "AbortError");
  } catch {
    const err: any = new Error("The operation was aborted");
    err.name = "AbortError";
    return err;
  }
}

export function isAbortError(err: any): boolean {
  if (!err) return false;
  return err.name === "AbortError" || err.code === 20 || err.code === "ABORT_ERR";
}

/** Throw the abort reason when the signal is already aborted (no-op without a signal). */
export function throwIfAborted(signal?: AbortSignal | null): void {
  if (signal?.aborted) throw abortError(signal);
}

/**
 * Send `req` through `transport` with cancellation: rejects at once with an AbortError when
 * `signal` aborts, even while the transport awaits a response or does not observe the signal.
 */
export function requestWithAbort(transport: HttpTransport, req: HttpRequest, signal?: AbortSignal | null): Promise<HttpResponse> {
  if (!signal) return transport.request(req);
  if (signal.aborted) return Promise.reject(abortError(signal));
  return new Promise<HttpResponse>((resolve, reject) => {
    let settled = false;
    const finish = (fn: () => void) => {
      if (settled) return;
      settled = true;
      signal.removeEventListener("abort", onAbort);
      fn();
    };
    const onAbort = () => finish(() => reject(abortError(signal)));
    signal.addEventListener("abort", onAbort);
    let pending: Promise<HttpResponse>;
    try {
      pending = transport.request({ ...req, signal });
    } catch (e) {
      finish(() => reject(e));
      return;
    }
    pending.then(
      (res) => finish(() => resolve(res)),
      (err) => finish(() => reject(err)),
    );
  });
}

/** Minimal fetch-backed transport usable in the nsh runtime (tests inject a fake transport). */
export function fetchTransport(): HttpTransport {
  return {
    async request(req) {
      throwIfAborted(req.signal);
      const init: any = {
        method: req.method,
        headers: req.headers,
        body: req.body,
      };
      if (req.signal) init.signal = req.signal;
      const res = await fetch(req.url, init);
      throwIfAborted(req.signal);
      const body = await res.text();
      throwIfAborted(req.signal);
      return { status: res.status, body };
    },
  };
}

export function fakeTransport(handler: (req: HttpRequest) => HttpResponse | Promise<HttpResponse>): HttpTransport {
  return { request: async (req) => handler(req) };
}
