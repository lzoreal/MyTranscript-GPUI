// Round 8 workflow 2: WebDAV URL rules, redirect limits, auth/status/limit errors and playback records snapshot compat.
import { expect, test } from "nsh/test";
import { base64Encode, utf8Decode, utf8Encode } from "../../theme/assets";
import { createSnapshot, emptyBackupData, parseSnapshot, serializeSnapshot } from "../settings/backup";
import {
  createWebDavClient,
  maskWebDavUser,
  MAX_WEBDAV_RESPONSE_BYTES,
  normalizeWebDavBase,
  sameWebDavOrigin,
  webDavHostLabel,
  webDavSyncFileUrl,
  WEBDAV_SYNC_FILENAME,
} from "../settings/webdav";

function headerGet(map: Record<string, string>) {
  return (name: string): string | null => {
    const lower = name.toLowerCase();
    const key = Object.keys(map).find((k) => k.toLowerCase() === lower);
    return key ? map[key] : null;
  };
}

function fakeResp(status: number, body?: string | Uint8Array, headers: Record<string, string> = {}): any {
  const bytes = body === undefined ? undefined : typeof body === "string" ? utf8Encode(body) : body;
  return {
    status,
    headers: { get: headerGet(headers) },
    body: null,
    arrayBuffer: async () => {
      if (!bytes) return new ArrayBuffer(0);
      return bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength);
    },
    text: async () => (bytes ? utf8Decode(bytes) : ""),
  };
}

function streamResp(status: number, chunks: Uint8Array[], headers: Record<string, string> = {}): { res: any; cancelled: () => boolean } {
  let cancelled = false;
  let index = 0;
  const res: any = {
    status,
    headers: { get: headerGet(headers) },
    body: {
      getReader() {
        return {
          async read() {
            if (cancelled || index >= chunks.length) return { done: true, value: undefined };
            return { done: false, value: chunks[index++] };
          },
          async cancel() {
            cancelled = true;
          },
        };
      },
    },
  };
  return { res, cancelled: () => cancelled };
}

async function failure(p: Promise<unknown>): Promise<string> {
  let message = "";
  try {
    await p;
  } catch (err: any) {
    message = err && typeof err.message === "string" ? err.message : String(err);
  }
  expect(message.length).toBeGreaterThan(0);
  return message;
}

test("webdav URL validation/normalization matches old rules and fixed sync filename", () => {
  expect(normalizeWebDavBase(" https://dav.example.com/dav ")).toBe("https://dav.example.com/dav/");
  expect(normalizeWebDavBase("https://dav.example.com")).toBe("https://dav.example.com/");
  expect(normalizeWebDavBase("https://dav.example.com/root///")).toBe("https://dav.example.com/root/");
  expect(normalizeWebDavBase("HTTPS://DAV.Example.COM/Root")).toBe("https://dav.example.com/Root/");
  expect(normalizeWebDavBase("https://dav.example.com:8443/dav/")).toBe("https://dav.example.com:8443/dav/");
  const rejected = [
    "",
    "   ",
    "http://dav.example.com/",
    "ftp://dav.example.com/",
    "dav.example.com",
    "https://user:pass@dav.example.com/",
    "https://@dav.example.com/",
    "https://dav.example.com/?a=1",
    "https://dav.example.com/?",
    "https://dav.example.com/#frag",
    "https://dav.example.com/#",
    "https://dav.example.com/da v/",
    "https://dav.example.com/da\nv/",
  ];
  for (const raw of rejected) expect(normalizeWebDavBase(raw)).toBeNull();
  // Like the old Kotlin rule, surrounding whitespace is trimmed before validation.
  expect(normalizeWebDavBase("https://dav.example.com/\n")).toBe("https://dav.example.com/");
  expect(WEBDAV_SYNC_FILENAME).toBe("mytranscript-sync.json");
  expect(webDavSyncFileUrl("https://dav.example.com/root")).toBe("https://dav.example.com/root/mytranscript-sync.json");
  expect(webDavHostLabel("https://dav.example.com/root")).toBe("dav.example.com");
  expect(webDavHostLabel("https://dav.example.com:8443/root")).toBe("dav.example.com:8443");
  expect(maskWebDavUser("alice")).toBe("a***");
  expect(maskWebDavUser("ab")).toBe("**");
  expect(maskWebDavUser("")).toBe("（无）");
  expect(sameWebDavOrigin("https://dav.example.com/a", "https://dav.example.com:443/b")).toBe(true);
  expect(sameWebDavOrigin("https://dav.example.com/a", "https://evil.example.com/a")).toBe(false);
  expect(sameWebDavOrigin("https://dav.example.com/a", "http://dav.example.com/a")).toBe(false);
});

test("basic auth is built in memory per request and never leaks into URL or errors", async () => {
  const captured: Array<{ url: string; init: any }> = [];
  const client = createWebDavClient({
    baseUrl: "https://dav.example.com/root",
    username: "alice",
    password: "p@ss word",
    fetchImpl: async (url, init) => {
      captured.push({ url, init });
      return fakeResp(200, "{}");
    },
  });
  expect(await client.get()).toBe("{}");
  expect(captured.length).toBe(1);
  expect(captured[0].url).toBe("https://dav.example.com/root/mytranscript-sync.json");
  expect(captured[0].url).not.toContain("alice");
  expect(captured[0].url).not.toContain("p@ss");
  expect(captured[0].init.redirect).toBe("manual");
  expect(captured[0].init.headers["Authorization"]).toBe(`Basic ${base64Encode(utf8Encode("alice:p@ss word"))}`);

  // No credentials -> no Authorization header.
  const anonCalls: any[] = [];
  const anon = createWebDavClient({
    baseUrl: "https://dav.example.com/root",
    fetchImpl: async (_url, init) => {
      anonCalls.push(init);
      return fakeResp(200, "{}");
    },
  });
  await anon.get();
  expect(anonCalls[0].headers["Authorization"]).toBeUndefined();

  // Network failure echoing the password is redacted; auth token never appears in errors.
  const leaky = createWebDavClient({
    baseUrl: "https://dav.example.com/root",
    username: "alice",
    password: "super-secret",
    fetchImpl: async () => {
      throw new Error("connect failed for super-secret / Basic c3VwZXItc2VjcmV0");
    },
  });
  const netMsg = await failure(leaky.get());
  expect(netMsg).toContain("WebDAV 网络请求失败");
  expect(netMsg).not.toContain("super-secret");
  expect(netMsg).not.toContain("c3VwZXItc2VjcmV0");

  // Server error body echoing the auth token is redacted too.
  const echo = createWebDavClient({
    baseUrl: "https://dav.example.com/root",
    username: "alice",
    password: "super-secret",
    fetchImpl: async () => fakeResp(500, "rejected Basic c3VwZXItc2VjcmV0"),
  });
  const echoMsg = await failure(echo.get());
  expect(echoMsg).toContain("HTTP 500");
  expect(echoMsg).not.toContain("c3VwZXItc2VjcmV0");
});

test("same-origin redirects follow at most 3 hops and never forward credentials cross-origin", async () => {
  const calls: string[] = [];
  const auths: string[] = [];
  const responses = [
    fakeResp(302, "", { location: "/dav/r1" }),
    fakeResp(307, "", { location: "https://dav.example.com/dav/r2" }),
    fakeResp(308, "", { location: "r3/mytranscript-sync.json" }),
    fakeResp(200, "remote-ok"),
  ];
  const client = createWebDavClient({
    baseUrl: "https://dav.example.com/root",
    username: "alice",
    password: "secret",
    fetchImpl: async (url, init) => {
      calls.push(url);
      auths.push((init.headers as Record<string, string>)["Authorization"]);
      const next = responses.shift();
      if (!next) throw new Error("unexpected extra request");
      return next;
    },
  });
  expect(await client.get()).toBe("remote-ok");
  expect(calls.length).toBe(4);
  expect(calls[0]).toBe("https://dav.example.com/root/mytranscript-sync.json");
  expect(calls[1]).toBe("https://dav.example.com/dav/r1");
  expect(calls[2]).toBe("https://dav.example.com/dav/r2");
  expect(calls[3]).toBe("https://dav.example.com/dav/r3/mytranscript-sync.json");
  for (const auth of auths) expect(auth).toBe(`Basic ${base64Encode(utf8Encode("alice:secret"))}`);

  // A 4th redirect is rejected after 4 requests.
  const tooManyCalls: string[] = [];
  const tooMany = createWebDavClient({
    baseUrl: "https://dav.example.com/root",
    fetchImpl: async (url) => {
      tooManyCalls.push(url);
      return fakeResp(302, "", { location: "/loop" });
    },
  });
  const tooManyMsg = await failure(tooMany.get());
  expect(tooManyMsg).toContain("重定向次数过多");
  expect(tooManyCalls.length).toBe(4);

  // Cross-origin redirect is rejected before sending the second request.
  const crossCalls: string[] = [];
  const cross = createWebDavClient({
    baseUrl: "https://dav.example.com/root",
    username: "alice",
    password: "secret",
    fetchImpl: async (url) => {
      crossCalls.push(url);
      return fakeResp(302, "", { location: "https://evil.example.com/steal" });
    },
  });
  const crossMsg = await failure(cross.get());
  expect(crossMsg).toContain("不允许跨主机转发凭据");
  expect(crossCalls.length).toBe(1);

  // Missing or malformed Location is a clear error.
  const missing = createWebDavClient({
    baseUrl: "https://dav.example.com/root",
    fetchImpl: async () => fakeResp(302, ""),
  });
  expect(await failure(missing.get())).toContain("重定向缺少 Location");
  const bad = createWebDavClient({
    baseUrl: "https://dav.example.com/root",
    fetchImpl: async () => fakeResp(302, "", { location: "http://[bad" }),
  });
  expect(await failure(bad.get())).toContain("重定向地址无效");

  // PUT may follow 307/308 but rejects 301/302/303 (method-changing).
  const putCalls: any[] = [];
  const putOk = createWebDavClient({
    baseUrl: "https://dav.example.com/root",
    fetchImpl: async (url, init) => {
      putCalls.push({ url, init });
      return putCalls.length === 1 ? fakeResp(308, "", { location: "/dav/moved" }) : fakeResp(201, "");
    },
  });
  await putOk.put('{"ok":true}');
  expect(putCalls.length).toBe(2);
  expect(putCalls[0].init.method).toBe("PUT");
  expect(putCalls[0].init.body).toBe('{"ok":true}');
  expect(putCalls[0].init.headers["Content-Type"]).toContain("application/json");
  expect(putCalls[1].init.method).toBe("PUT");
  expect(putCalls[1].init.body).toBe('{"ok":true}');
  const put302 = createWebDavClient({
    baseUrl: "https://dav.example.com/root",
    fetchImpl: async () => fakeResp(302, "", { location: "/elsewhere" }),
  });
  expect(await failure(put302.put("{}"))).toContain("会改变请求方法");
});

test("GET 404 means no remote data; 401/403 auth failures and other statuses are distinct", async () => {
  const clientWith = (status: number, body = "") =>
    createWebDavClient({
      baseUrl: "https://dav.example.com/root",
      fetchImpl: async () => fakeResp(status, body),
    });
  expect(await clientWith(404, "not found").get()).toBeNull();
  expect(await failure(clientWith(401).get())).toContain("WebDAV 认证失败（HTTP 401");
  expect(await failure(clientWith(403).get())).toContain("WebDAV 认证失败（HTTP 403");
  expect(await failure(clientWith(500, "server exploded").get())).toContain("WebDAV 下载失败（HTTP 500）：server exploded");
  expect(await failure(clientWith(401).put("{}"))).toContain("WebDAV 认证失败（HTTP 401");
  expect(await failure(clientWith(403).put("{}"))).toContain("WebDAV 认证失败（HTTP 403");
  expect(await failure(clientWith(507, "no space").put("{}"))).toContain("WebDAV 上传失败（HTTP 507）：no space");
});

test("response body cap rejects data over 2 MB, streaming and buffered paths, and oversized PUT", async () => {
  const chunk = new Uint8Array(1024 * 1024);
  chunk.fill(65);
  const over = streamResp(200, [chunk, chunk, new Uint8Array([66])]);
  const streamClient = createWebDavClient({
    baseUrl: "https://dav.example.com/root",
    fetchImpl: async () => over.res,
  });
  expect(await failure(streamClient.get())).toContain("超过 2 MB");
  expect(over.cancelled()).toBe(true);

  // Exactly 2 MB of ASCII is accepted.
  const exactChunk = new Uint8Array(1024 * 1024);
  exactChunk.fill(32);
  const exactOk = streamResp(200, [exactChunk, exactChunk]);
  const exactClient = createWebDavClient({
    baseUrl: "https://dav.example.com/root",
    fetchImpl: async () => exactOk.res,
  });
  const text = await exactClient.get();
  expect(utf8Encode(text!).byteLength).toBe(MAX_WEBDAV_RESPONSE_BYTES);

  const declared = createWebDavClient({
    baseUrl: "https://dav.example.com/root",
    fetchImpl: async () => fakeResp(200, "small", { "Content-Length": String(MAX_WEBDAV_RESPONSE_BYTES + 1) }),
  });
  expect(await failure(declared.get())).toContain("超过 2 MB");

  let putCalled = false;
  const putClient = createWebDavClient({
    baseUrl: "https://dav.example.com/root",
    fetchImpl: async () => {
      putCalled = true;
      return fakeResp(201, "");
    },
  });
  expect(await failure(putClient.put("a".repeat(MAX_WEBDAV_RESPONSE_BYTES + 1)))).toContain("超过 2 MB");
  expect(putCalled).toBe(false);
});

test("old snapshots without library.records still parse; missing field defaults to empty list", () => {
  const snapshot = createSnapshot(emptyBackupData(), Date.UTC(2027, 0, 1, 1, 5, 0));
  const root = JSON.parse(serializeSnapshot(snapshot));
  delete root.data.library.records;
  const res = parseSnapshot(JSON.stringify(root));
  expect(res.ok).toBe(true);
  if (res.ok) expect(res.snapshot.data.library.records).toEqual([]);
});
