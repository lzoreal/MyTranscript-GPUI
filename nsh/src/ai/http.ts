// Injectable HTTP transport for model/network adapters (no direct global fetch in pure logic).

export interface HttpRequest {
  method: "GET" | "POST";
  url: string;
  headers?: Record<string, string>;
  body?: string;
}

export interface HttpResponse {
  status: number;
  body: string;
}

export interface HttpTransport {
  request(req: HttpRequest): Promise<HttpResponse>;
}

/** Minimal fetch-backed transport usable in the nsh runtime (tests inject a fake transport). */
export function fetchTransport(): HttpTransport {
  return {
    async request(req) {
      const res = await fetch(req.url, {
        method: req.method,
        headers: req.headers,
        body: req.body,
      });
      const body = await res.text();
      return { status: res.status, body };
    },
  };
}

export function fakeTransport(handler: (req: HttpRequest) => HttpResponse | Promise<HttpResponse>): HttpTransport {
  return { request: async (req) => handler(req) };
}
