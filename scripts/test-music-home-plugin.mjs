import assert from "node:assert/strict";
import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const pluginPath = path.resolve(__dirname, "../assets/plugin-samples/music-home/main.mjs");

function loadPlugin(httpMock, options = {}) {
  let source = fs.readFileSync(pluginPath, "utf8");
  source = source.replace(/^import\s+.*?from\s+["']mytranscript["'];?\s*$/m, "");
  source = source.replace(/export\s+const\s+__test\s*=/, "const __test =");
  source = source.replace(/export\s+default\s*\{[\s\S]*\}\s*;?\s*$/, "");
  const storageMap = options.storageMap || new Map();
  const credentialMap = options.credentialMap || new Map();
  const storage = {
    get(key) {
      const value = storageMap.get(key);
      return value === undefined ? null : value;
    },
    set(key, value) {
      if (value === null || value === undefined) storageMap.delete(key);
      else storageMap.set(key, typeof value === "string" ? value : JSON.stringify(value));
    },
    remove(key) { storageMap.delete(key); },
  };
  const credentials = {
    get(key) {
      const value = credentialMap.get(key);
      return value === undefined ? null : value;
    },
    set(key, value) { credentialMap.set(key, typeof value === "string" ? value : JSON.stringify(value)); },
    delete(key) { credentialMap.delete(key); },
  };
  const music = {
    def: null,
    register(def) { this.def = def; },
  };
  const factory = new Function("http", "credentials", "storage", "music", `${source}\nreturn { __test, register: music.def };`);
  const loaded = factory(httpMock, credentials, storage, music);
  return { ...loaded, storageMap, credentialMap, music };
}

function jsonResponse(body, headers = {}, status = 200) {
  return { status, headers, body: JSON.stringify(body) };
}

function textResponse(body, headers = {}, status = 200) {
  return { status, headers, body: String(body) };
}

function makeRouter(handler) {
  const calls = [];
  return {
    calls,
    http: {
      async request(req) {
        calls.push(req);
        return await handler(req, calls.length);
      },
    },
  };
}

function assertCrypto(t) {
  const plain = JSON.stringify({ type: 1, noCheckToken: true, key: "qrcode-key", text: "网易云音乐" });
  const key = t.utf8Bytes("0CoJUm6Qyw8W8jud");
  const iv = t.utf8Bytes("0102030405060708");
  const encrypted = t.aesCbcPkcs7(t.utf8Bytes(plain), key, iv);
  const cipher = crypto.createCipheriv("aes-128-cbc", Buffer.from(key), Buffer.from(iv));
  const expected = Buffer.concat([cipher.update(Buffer.from(plain, "utf8")), cipher.final()]);
  assert.equal(Buffer.from(encrypted).toString("hex"), expected.toString("hex"));
  assert.equal(t.base64FromBytes(encrypted), expected.toString("base64"));

  const secret = "abcdefghijklmnop";
  const modulusHex = "00e0b509f6259df8642dbc35662901477df22677ec152b5ff68ace615bb7b725152b3ab17a876aea8a5aa76d2e417629ec4ee341f56135fccf695280104e0312ecbda92557c93870114af6c9d05c4f7f0c3685b7a46bee255932575cce10b424d813cfe4875d3e82047b97ddef52741d546b8e289dc6935b3ece0462db0a22b8e7";
  const publicKey = crypto.createPublicKey({
    key: {
      kty: "RSA",
      n: Buffer.from(modulusHex.slice(2), "hex").toString("base64url"),
      e: Buffer.from([0x01, 0x00, 0x01]).toString("base64url"),
    },
    format: "jwk",
  });
  const rsaInput = Buffer.alloc(128);
  Buffer.from(secret.split("").reverse().join(""), "utf8").copy(rsaInput, 128 - secret.length);
  const rsaExpected = crypto.publicEncrypt({ key: publicKey, padding: crypto.constants.RSA_NO_PADDING }, rsaInput);
  assert.equal(t.weapiRsaEncrypt(secret), rsaExpected.toString("hex").padStart(256, "0"));

  const payload = t.weapiEncrypt({ type: 1, noCheckToken: true });
  assert.match(payload.params, /^[A-Za-z0-9+/]+=*$/);
  assert.match(payload.encSecKey, /^[0-9a-f]{256}$/);

  for (const text of ["", "abc", "nobody/api/use{}md5forencrypt", "网易云音乐 EAPI 测试"]) {
    const expectedMd5 = crypto.createHash("md5").update(text, "utf8").digest("hex");
    assert.equal(t.md5Hex(text), expectedMd5, `md5 mismatch for ${text}`);
  }
  const eapiPath = "/eapi/login/qrcode/unikey";
  const eapiPayload = { type: 3, header: { os: "pc", deviceId: "A".repeat(52), requestId: "1_0001" } };
  const apiPath = eapiPath.replace("/eapi", "/api");
  const eapiData = JSON.stringify(eapiPayload);
  const eapiDigest = crypto.createHash("md5").update(`nobody${apiPath}use${eapiData}md5forencrypt`, "utf8").digest("hex");
  const eapiMessage = `${apiPath}-36cd479b6b5-${eapiData}-36cd479b6b5-${eapiDigest}`;
  const eapiCipher = crypto.createCipheriv("aes-128-ecb", Buffer.from("e82ckenh8dichen8", "utf8"), null);
  const expectedEapi = Buffer.concat([eapiCipher.update(eapiMessage, "utf8"), eapiCipher.final()]).toString("hex").toUpperCase();
  assert.equal(t.eapiEncrypt(eapiPath, eapiPayload), expectedEapi);
}

async function testNeteaseQr() {
  let state = "801";
  const router = makeRouter(async (req, n) => {
    if (req.url === "https://interface.music.163.com/eapi/login/qrcode/unikey") {
      assert.match(req.body, /^params=[0-9A-F]+$/);
      assert.match(req.headers.Cookie || "", /deviceId=[0-9A-F]{52}/);
      assert.match(req.headers.Cookie || "", /appver=3\.1\.17\.204416/);
      return jsonResponse({ code: 200, unikey: "NE-KEY-1" }, { "set-cookie": "NMTID=abc; Path=/" });
    }
    if (req.url === "https://interface.music.163.com/eapi/login/qrcode/client/login") {
      assert.match(req.body, /^params=[0-9A-F]+$/);
      assert.match(req.headers.Cookie || "", /deviceId=[0-9A-F]{52}/);
      assert.match(req.headers.Cookie || "", /NMTID=(?:abc|scan)/);
      if (state === "801") return jsonResponse({ code: 801, message: "等待扫码" });
      if (state === "802") return jsonResponse({ code: 802, message: "已扫描" }, { "set-cookie": "NMTID=scan; Path=/\n__csrf=scan-csrf; Path=/" });
      if (state === "803") {
        return jsonResponse({ code: 803 }, { "set-cookie": "MUSIC_U=music-token; Path=/\n__csrf=csrf-token; Path=/" });
      }
      if (state === "803-no-u") return jsonResponse({ code: 803, message: "确认" });
      if (state === "803-header") return jsonResponse({ code: 803 }, { "x-refresh-token": "header-token" });
      if (state === "reject") return jsonResponse({ code: -462, message: "风控" });
      if (state === "unknown") return jsonResponse({ code: 999 });
      return jsonResponse({ code: 801 });
    }
    if (req.url.includes("/weapi/w/nuser/account/get")) {
      assert.match(req.body, /^params=/);
      assert.match(req.body, /encSecKey=/);
      assert.match(req.headers.Cookie || "", /MUSIC_U=/);
      if ((req.headers.Cookie || "").includes("__csrf=csrf-token")) {
        assert.match(req.url, /csrf_token=csrf-token/);
      }
      return jsonResponse(
        { account: { id: 424242 }, profile: { nickname: "测试云村", avatarUrl: "https://example.com/a.jpg" } },
        { "set-cookie": "NMTID=verified; Path=/" },
      );
    }
    throw new Error("unexpected request " + req.method + " " + req.url);
  });
  const plugin = loadPlugin(router.http);
  const t = plugin.__test;
  assertCrypto(t);

  const qr = await plugin.register.loginQr({ provider: "netease" });
  assert.equal(qr.kind, "url");
  assert.equal(qr.key, "NE-KEY-1");
  assert.match(qr.imageUrl, /api\.qrserver\.com/);
  const pending = JSON.parse(plugin.storageMap.get("login.netease"));
  assert.equal(pending.channel, "app");
  assert.match(pending.deviceId, /^[0-9A-F]{52}$/);
  assert.equal(pending.jar.NMTID, "abc");

  assert.equal((await plugin.register.loginPoll({ provider: "netease", key: "other" })).state, "stale");
  assert.equal((await plugin.register.loginPoll({ provider: "netease", key: "NE-KEY-1" })).state, "waiting");
  state = "802";
  assert.equal((await plugin.register.loginPoll({ provider: "netease", key: "NE-KEY-1" })).state, "scanned");
  assert.equal(JSON.parse(plugin.storageMap.get("login.netease")).jar.NMTID, "scan");
  assert.equal(JSON.parse(plugin.storageMap.get("login.netease")).jar.__csrf, "scan-csrf");
  state = "803-no-u";
  let res;
  for (let i = 0; i < 7; i++) {
    res = await plugin.register.loginPoll({ provider: "netease", key: "NE-KEY-1" });
    assert.equal(res.state, "scanned");
    assert.match(res.message, /凭据/);
  }
  res = await plugin.register.loginPoll({ provider: "netease", key: "NE-KEY-1" });
  assert.equal(res.state, "error");
  assert.equal(plugin.storageMap.has("login.netease"), false);

  // fresh QR for header refresh token path
  await plugin.register.loginQr({ provider: "netease" });
  state = "803-header";
  res = await plugin.register.loginPoll({ provider: "netease", key: "NE-KEY-1" });
  assert.equal(res.state, "success");
  // 803 落盘不等待账号接口，资料由 accounts 单独补全
  assert.equal(res.account.nickname, "网易云音乐用户");
  assert.match(t.getAuth("netease").cookie, /MUSIC_U=header-token/);
  let accounts = await plugin.register.accounts();
  let ne = accounts.accounts.find((a) => a.provider === "netease");
  assert.equal(ne.uid, "424242");
  assert.equal(ne.nickname, "测试云村");
  assert.equal(t.getAuth("netease").uid, "424242");
  assert.match(t.getAuth("netease").cookie, /MUSIC_U=header-token/);

  // fresh QR for normal 803 and account verification
  await plugin.register.loginQr({ provider: "netease" });
  state = "803";
  res = await plugin.register.loginPoll({ provider: "netease", key: "NE-KEY-1" });
  assert.equal(res.state, "success");
  assert.equal(res.account.nickname, "网易云音乐用户");
  assert.match(t.getAuth("netease").cookie, /MUSIC_U=music-token/);
  assert.match(t.getAuth("netease").cookie, /os=pc/);
  assert.doesNotMatch(t.getAuth("netease").cookie, /deviceId=/);
  assert.equal(t.getAuth("netease").jar.deviceId, undefined);
  accounts = await plugin.register.accounts();
  ne = accounts.accounts.find((a) => a.provider === "netease");
  assert.equal(ne.nickname, "测试云村");
  assert.match(t.getAuth("netease").cookie, /__csrf=csrf-token/);
  assert.match(t.getAuth("netease").cookie, /NMTID=verified/);
  assert.doesNotMatch(t.getAuth("netease").cookie, /deviceId=/);
  assert.equal(t.getAuth("netease").jar.deviceId, undefined);
  // 803 已落盘但宿主丢了响应时，下一次 poll 不能刷新二维码
  const noPending = await plugin.register.loginPoll({ provider: "netease", key: "NE-KEY-1" });
  assert.equal(noPending.state, "success");
  assert.equal(noPending.account.nickname, "测试云村");

  // rejected code clears pending
  await plugin.register.loginQr({ provider: "netease" });
  state = "reject";
  res = await plugin.register.loginPoll({ provider: "netease", key: "NE-KEY-1" });
  assert.equal(res.state, "error");
  assert.equal(plugin.storageMap.has("login.netease"), false);

  // transient network error returns retry and keeps pending
  const failingRouter = makeRouter(async (req) => {
    if (req.url.includes("/api/login/qrcode/unikey")) return jsonResponse({ code: 200, unikey: "NE-KEY-API" }, { "set-cookie": "NMTID=api; Path=/" });
    if (req.url.includes("/api/login/qrcode/client/login")) throw new Error("network down");
    throw new Error("unexpected " + req.url);
  });
  const plugin2 = loadPlugin(failingRouter.http);
  const qr2 = await plugin2.register.loginQr({ provider: "netease" });
  assert.equal(qr2.key, "NE-KEY-API");
  assert.equal(JSON.parse(plugin2.storageMap.get("login.netease")).channel, "api");
  // network failure on API poll retries
  let apiFail = true;
  const plugin3 = loadPlugin({
    request: async (req) => {
      if (req.url.includes("/api/login/qrcode/unikey")) return jsonResponse({ code: 200, unikey: "NE-KEY-API" }, { "set-cookie": "NMTID=api; Path=/" });
      if (req.url.includes("/api/login/qrcode/client/login")) {
        if (apiFail) { apiFail = false; throw new Error("network down"); }
        return jsonResponse({ code: 801 });
      }
      throw new Error("unexpected " + req.url);
    },
  });
  await plugin3.register.loginQr({ provider: "netease" });
  res = await plugin3.register.loginPoll({ provider: "netease", key: "NE-KEY-API" });
  assert.equal(res.state, "retry");
  assert.equal(plugin3.storageMap.has("login.netease"), true);
  res = await plugin3.register.loginPoll({ provider: "netease", key: "NE-KEY-API" });
  assert.equal(res.state, "waiting");

  // weapi create fails -> fallback legacy API succeeds
  const fallbackRouter = makeRouter(async (req) => {
    if (req.url.includes("/weapi/login/qrcode/unikey")) throw new Error("weapi blocked");
    if (req.url.includes("/api/login/qrcode/unikey")) return jsonResponse({ code: 200, unikey: "NE-KEY-API" }, { "set-cookie": "NMTID=api; Path=/" });
    throw new Error("unexpected " + req.url);
  });
  const plugin4 = loadPlugin(fallbackRouter.http);
  const qr4 = await plugin4.register.loginQr({ provider: "netease" });
  assert.equal(qr4.key, "NE-KEY-API");
  assert.equal(JSON.parse(plugin4.storageMap.get("login.netease")).channel, "api");

  // EAPI fails -> weapi web channel succeeds and polls through weapi
  const webRouter = makeRouter(async (req) => {
    if (req.url.includes("/eapi/login/qrcode/unikey")) throw new Error("eapi blocked");
    if (req.url.includes("/weapi/login/qrcode/unikey")) return jsonResponse({ code: 200, unikey: "NE-KEY-WEB" }, { "set-cookie": "NMTID=web; Path=/" });
    if (req.url.includes("/weapi/login/qrcode/client/login")) {
      assert.match(req.body, /encSecKey=/);
      assert.equal(req.headers["x-loginmethod"], "QrCode");
      assert.match(req.headers["x-login-chain-id"] || "", /^v1_.+_web_login_\d+$/);
      return jsonResponse({ code: 801 });
    }
    throw new Error("unexpected " + req.url);
  });
  const plugin5 = loadPlugin(webRouter.http);
  const qr5 = await plugin5.register.loginQr({ provider: "netease" });
  assert.equal(qr5.key, "NE-KEY-WEB");
  assert.equal(JSON.parse(plugin5.storageMap.get("login.netease")).channel, "weapi");
  res = await plugin5.register.loginPoll({ provider: "netease", key: "NE-KEY-WEB" });
  assert.equal(res.state, "waiting");
}

async function testQqQr() {
  let ptCode = "66";
  let omitOauthToken = false;
  let afterRefresh = false;
  const gtkOf = (value) => {
    let hash = 5381;
    for (let i = 0; i < value.length; i++) hash = (hash + ((hash << 5) & 0xffffffff) + value.charCodeAt(i)) & 0x7fffffff;
    return hash;
  };
  const router = makeRouter(async (req) => {
    if (req.url.startsWith("https://xui.ptlogin2.qq.com/ssl/ptqrshow?")) {
      assert.match(req.url, /appid=716027609/);
      assert.match(req.url, /pt_3rd_aid=100497308/);
      assert.match(req.url, /u1=https%3A%2F%2Fgraph\.qq\.com%2Foauth2\.0%2Flogin_jump/);
      return {
        status: 200,
        headers: { "set-cookie": "qrsig=qqrsig123; Path=/; Domain=ptlogin2.qq.com; Secure;" },
        bodyBase64: "iVBORw0KGgo=",
        body: "",
      };
    }
    if (req.url.startsWith("https://xui.ptlogin2.qq.com/ssl/ptqrlogin")) {
      assert.match(req.url, /ptqrtoken=/);
      assert.match(req.url, /aid=716027609/);
      assert.match(req.url, /pt_3rd_aid=100497308/);
      assert.equal(req.headers.Cookie, "qrsig=qqrsig123");
      if (ptCode === "66") return textResponse("ptuiCB('66','0','','0','二维码未失效。', '');");
      if (ptCode === "67") return textResponse("ptuiCB('67','0','','0','二维码认证中。', '');");
      if (ptCode === "65") return textResponse("ptuiCB('65','0','','0','二维码已失效。', '');");
      if (ptCode === "other") return textResponse("ptuiCB('99','0','','0','系统繁忙', '');");
      return textResponse("ptuiCB('0','0','https://ssl.ptlogin2.graph.qq.com/check_sig?pttype=1&uin=12345&service=ptqrlogin&nodirect=0&ptsigx=abc&s_url=https%3A%2F%2Fgraph.qq.com%2Foauth2.0%2Flogin_jump','0','登录成功！','测试QQ');");
    }
    if (req.url.startsWith("https://ssl.ptlogin2.graph.qq.com/check_sig")) {
      assert.equal(req.followRedirects, false);
      const cookies = ["p_uin=o12345; Domain=graph.qq.com; Path=/", "p_skey=psk-abc; Domain=graph.qq.com; Path=/"];
      if (!omitOauthToken) cookies.push("pt_oauth_token=oauth-1; Domain=graph.qq.com; Path=/");
      return textResponse("", {
        location: "https://graph.qq.com/oauth2.0/login_jump?code=abc",
        "set-cookie": cookies.join("\n"),
      }, 302);
    }
    if (req.url.startsWith("https://graph.qq.com/oauth2.0/login_jump")) {
      return textResponse("ok", {}, 200);
    }
    if (req.url === "https://graph.qq.com/oauth2.0/authorize") {
      assert.equal(req.followRedirects, false);
      assert.equal(req.headers.Cookie, "p_uin=o12345; p_skey=psk-abc; pt_oauth_token=oauth-1");
      const form = Object.fromEntries(new URLSearchParams(req.body));
      assert.equal(form.client_id, "100497308");
      assert.equal(form.response_type, "code");
      assert.equal(form.redirect_uri, "https://y.qq.com/portal/wx_redirect.html?login_type=1&surl=https%3A%2F%2Fy.qq.com%2F");
      assert.equal(form.g_tk, String(gtkOf("psk-abc")));
      assert.match(form.state, /^[0-9a-f]{32}$/);
      assert.match(form.auth_time, /^\d{13}$/);
      assert.match(form.ui, /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
      return textResponse("", {
        location: "https://y.qq.com/portal/wx_redirect.html?login_type=1&surl=https%3A%2F%2Fy.qq.com%2F&code=0123456789ABCDEF0123456789ABCDEF&state=" + form.state,
      }, 302);
    }
    if (req.url.includes("u.y.qq.com/cgi-bin/musicu.fcg")) {
      const body = JSON.parse(req.body);
      if (body.req && body.req.module === "music.login.LoginServer" && body.req.method === "Login") {
        assert.equal(body.req.param.refresh_key, "RKEY");
        assert.equal(body.req.param.loginMode, 2);
        afterRefresh = true;
        return jsonResponse({ code: 0, req: { code: 0, data: { musickey: "NEW-MKEY", refresh_key: "RKEY2", refresh_token: "RTOKEN2", keyExpiresIn: 259200, musickeyCreateTime: Math.floor(Date.now() / 1000) } } });
      }
      assert.equal(body.comm.g_tk, 5381);
      assert.equal(body.comm.platform, "yqq");
      assert.equal(body.comm.ct, 24);
      assert.equal(body.comm.cv, 0);
      assert.equal(body.req.module, "QQConnectLogin.LoginServer");
      assert.equal(body.req.method, "QQLogin");
      assert.equal(body.req.param.code, "0123456789ABCDEF0123456789ABCDEF");
      return jsonResponse({
        code: 0,
        req: {
          code: 0,
          data: {
            musicid: "12345",
            str_musicid: "12345",
            musickey: "MKEY-1",
            refresh_key: "RKEY",
            refresh_token: "RTOKEN",
            encryptUin: "EUIN-1",
            loginType: 2,
            musickeyCreateTime: Math.floor(Date.now() / 1000),
            keyExpiresIn: 259200,
            openid: "OPENID",
            unionid: "UNIONID",
          },
        },
      }, { "set-cookie": "qm_keyst=MKEY-1; Path=/" });
    }
    throw new Error("unexpected request " + req.method + " " + req.url);
  });
  const plugin = loadPlugin(router.http);
  const t = plugin.__test;
  const qr = await plugin.register.loginQr({ provider: "qq" });
  assert.equal(qr.kind, "image");
  assert.equal(qr.key, String(t.hash33("qqrsig123")));
  const pending = JSON.parse(plugin.storageMap.get("login.qq"));
  assert.equal(pending.qrsig, "qqrsig123");
  assert.equal(pending.ptqrtoken, t.hash33("qqrsig123"));
  assert.equal((await plugin.register.loginPoll({ provider: "qq", key: "wrong" })).state, "stale");
  assert.equal((await plugin.register.loginPoll({ provider: "qq", key: qr.key })).state, "waiting");
  ptCode = "67";
  assert.equal((await plugin.register.loginPoll({ provider: "qq", key: qr.key })).state, "scanned");
  ptCode = "0";
  const res = await plugin.register.loginPoll({ provider: "qq", key: qr.key });
  assert.equal(res.state, "success");
  const auth = t.getAuth("qq");
  assert.equal(auth.uid, "12345");
  assert.equal(auth.nickname, "QQ 12345");
  assert.equal(auth.credential.refresh_key, "RKEY");
  assert.equal(auth.credential.musickey, "MKEY-1");
  assert.equal(auth.gtk, t.gtkFromKey("MKEY-1"));
  assert.match(auth.cookie, /qm_keyst=MKEY-1/);
  assert.match(auth.cookie, /qqmusic_key=MKEY-1/);
  assert.match(auth.cookie, /uin=12345/);
  assert.equal(auth.cookie.includes("p_skey"), false);
  assert.ok(auth.expiresAt > Date.now() + 24 * 3600 * 1000);
  assert.equal(plugin.storageMap.has("login.qq"), false);

  // refresh success
  auth.expiresAt = Date.now() + 60 * 1000;
  t.setAuth("qq", auth);
  const refreshed = await t.qqAuthWithRefresh(t.getAuth("qq"));
  assert.equal(afterRefresh, true);
  assert.equal(refreshed.credential.musickey, "NEW-MKEY");
  assert.match(refreshed.cookie, /qm_keyst=NEW-MKEY/);
  assert.ok(refreshed.expiresAt > Date.now() + 24 * 3600 * 1000);
  // refresh failure keeps old credentials and sets backoff
  const auth2 = { ...t.getAuth("qq"), expiresAt: Date.now() + 60 * 1000 };
  t.setAuth("qq", auth2);
  const failingPlugin = loadPlugin({
    request: async () => { throw new Error("network down"); },
  });
  const failed = await failingPlugin.__test.qqAuthWithRefresh(auth2);
  assert.equal(failed.credential.musickey, "NEW-MKEY");
  assert.ok(failed.refreshRetryAt > Date.now());

  // expired QR clears pending
  const pluginExpired = loadPlugin(router.http);
  await pluginExpired.register.loginQr({ provider: "qq" });
  ptCode = "65";
  assert.equal((await pluginExpired.register.loginPoll({ provider: "qq" })).state, "expired");
  assert.equal(pluginExpired.storageMap.has("login.qq"), false);
  // error code
  const pluginError = loadPlugin(router.http);
  await pluginError.register.loginQr({ provider: "qq" });
  ptCode = "other";
  const errRes = await pluginError.register.loginPoll({ provider: "qq" });
  assert.equal(errRes.state, "error");
  assert.match(errRes.message, /系统繁忙|错误码/);
  // check_sig 必须带全 graph 三枚 Cookie 才能走到授权
  const pluginMissing = loadPlugin(router.http);
  await pluginMissing.register.loginQr({ provider: "qq" });
  ptCode = "0";
  omitOauthToken = true;
  const missingRes = await pluginMissing.register.loginPoll({ provider: "qq" });
  omitOauthToken = false;
  assert.equal(missingRes.state, "error");
  assert.match(missingRes.message, /pt_oauth_token/);
  assert.equal(pluginMissing.storageMap.has("login.qq"), false);
}

function makeAuth(provider, extra = {}) {
  if (provider === "netease") {
    return { cookie: "MUSIC_U=test; os=pc; appver=8.10.35", jar: { MUSIC_U: "test" }, uid: "42", nickname: "云村", avatarUrl: "", ...extra };
  }
  return {
    cookie: "uin=12345; qqmusic_uin=12345; qm_keyst=MKEY; qqmusic_key=MKEY",
    jar: { uin: "12345", qqmusic_uin: "12345", qm_keyst: "MKEY", qqmusic_key: "MKEY", euin: "EUIN" },
    uid: "12345",
    gtk: 5381,
    nickname: "QQ测试",
    avatarUrl: "",
    credential: { musickey: "MKEY", refresh_key: "", refresh_token: "", musicid: "12345", str_musicid: "12345", encryptUin: "EUIN" },
    expiresAt: Date.now() + 24 * 3600 * 1000,
    ...extra,
  };
}

async function testDataLayers() {
  const neteasePage0 = Array.from({ length: 100 }, (_, i) => ({
    id: 1000 + i,
    name: "歌单" + i,
    coverImgUrl: "http://example.com/" + i + ".jpg",
    trackCount: i,
    specialType: i === 0 ? 5 : 0,
    subscribed: i === 1,
    creator: { userId: i === 2 ? 99 : 42, nickname: "创建者" + i },
  }));
  let neteasePlaylistCalls = 0;
  const router = makeRouter(async (req) => {
    if (req.url.includes("/weapi/user/playlist")) {
      assert.equal(req.method, "POST");
      const page = neteasePlaylistCalls++;
      if (page === 0) return jsonResponse({ code: 200, playlist: neteasePage0 });
      if (page === 1) return jsonResponse({ code: 200, playlist: [{ id: 2000, name: "第二页", trackCount: 1, creator: { userId: 42, nickname: "我" } }] });
      return jsonResponse({ code: 200, playlist: [] });
    }
    if (req.url.includes("reqtype=1")) {
      const sin = Number(new URL(req.url).searchParams.get("sin"));
      if (sin === 0) return jsonResponse({ data: { totalsong: 101, songlist: Array.from({ length: 100 }, (_, i) => ({ data: { songmid: "F" + i, songname: "喜欢" + i, singer: [{ name: "歌手" }], albumname: "专辑", albummid: "ALB", interval: 200 } })) } });
      if (sin === 100) return jsonResponse({ data: { totalsong: 101, songlist: [{ data: { songmid: "F100", songname: "喜欢100", singer: [{ name: "歌手" }], albummid: "ALB", interval: 200 } }] } });
      return jsonResponse({ data: { totalsong: 101, songlist: [] } });
    }
    if (req.url.includes("fcg_user_created_diss")) {
      const sin = Number(new URL(req.url).searchParams.get("sin"));
      if (sin === 0) return jsonResponse({ data: { disslist: Array.from({ length: 100 }, (_, i) => ({ dissid: 5000 + i, dissname: "自建" + i, songnum: i, logo: "http://example.com/q.jpg", nickname: "QQ测试" })) } });
      if (sin === 100) return jsonResponse({ data: { disslist: [{ dissid: 6000, dissname: "自建第二页", songnum: 1, logo: "http://example.com/q.jpg", nickname: "QQ测试" }] } });
      return jsonResponse({ data: { disslist: [] } });
    }
    if (req.url.includes("reqtype=3")) {
      const sin = Number(new URL(req.url).searchParams.get("sin"));
      if (sin === 0) return jsonResponse({ data: { cdlist: [{ dissid: 7000, dissname: "收藏A", songnum: 3, logo: "http://example.com/c.jpg", uin: "12345" }] } });
      return jsonResponse({ data: { cdlist: [] } });
    }
    if (req.url.includes("fcg_ucc_getcdinfo_byids_cp")) {
      const begin = Number(new URL(req.url).searchParams.get("song_begin"));
      const make = (start, count) => Array.from({ length: count }, (_, i) => ({ mid: "S" + (start + i), name: "歌" + (start + i), singer: [{ name: "歌手" }], album: { name: "专辑", mid: "ALB" }, interval: 180 }));
      if (begin === 0) return jsonResponse({ cdlist: [{ songnum: 150, songlist: make(0, 100) }] });
      if (begin === 100) return jsonResponse({ cdlist: [{ songnum: 150, songlist: make(100, 50) }] });
      return jsonResponse({ cdlist: [{ songnum: 150, songlist: [] }] });
    }
    if (req.url.includes("fcg_musiclist_getinfo")) {
      assert.equal(new URL(req.url).searchParams.get("uin"), "EUIN");
      return textResponse(`callback(${JSON.stringify({ code: 0, data: { SongList: [{ data: "D1|目录歌|0|目录歌手|ALB2|目录专辑|0|250" }, { mid: "D2", name: "平面歌", singer: "平面歌手", albummid: "ALB3", interval: 120 }] } })})`);
    }
    throw new Error("unexpected " + req.url);
  });
  const plugin = loadPlugin(router.http);
  const t = plugin.__test;

  const ne = await t.neteasePlaylists(makeAuth("netease"));
  assert.equal(ne.length, 101);
  assert.equal(ne[0].kind, "favorite");
  assert.equal(ne[1].kind, "subscribed");
  assert.equal(ne[2].kind, "subscribed");
  assert.equal(ne[3].kind, "created");
  assert.equal(ne[100].name, "第二页");
  assert.match(ne[0].coverUrl, /^https:\/\//);

  const qq = await t.qqPlaylists(makeAuth("qq"));
  assert.equal(qq[0].id, "profile:favorites");
  assert.equal(qq[0].kind, "favorite");
  assert.equal(qq[0].trackCount, 101);
  assert.ok(qq.some((p) => p.id === "5000" && p.kind === "created"));
  assert.ok(qq.some((p) => p.id === "6000"));
  assert.ok(qq.some((p) => p.id === "7000" && p.kind === "subscribed"));
  assert.equal(qq.filter((p) => p.id === "5000").length, 1);

  const favTracks = await t.qqPlaylistTracks(makeAuth("qq"), "profile:favorites");
  assert.equal(favTracks.length, 101);
  assert.equal(favTracks[100].title, "喜欢100");

  const qqTracks = await t.qqPlaylistTracks(makeAuth("qq"), "7000");
  assert.equal(qqTracks.length, 150);
  assert.equal(qqTracks[149].id, "tx:S149");

  const dirTracks = await t.qqPlaylistTracks(makeAuth("qq"), "profile:dir:88");
  assert.equal(dirTracks.length, 2);
  assert.equal(dirTracks[0].title, "目录歌");
  assert.equal(dirTracks[0].artist, "目录歌手");
  assert.equal(dirTracks[0].duration, 250);
  assert.equal(dirTracks[1].title, "平面歌");
  assert.equal(dirTracks[1].artist, "平面歌手");

  // Netease playlist detail: 250 track ids, first batch fails once then succeeds
  let neteaseDetailAttempts = 0;
  const trackIds = Array.from({ length: 250 }, (_, i) => ({ id: 9000 + i }));
  const neRouter = makeRouter(async (req) => {
    if (req.url.includes("/api/v6/playlist/detail")) return jsonResponse({ playlist: { trackIds, tracks: [{ id: 999, name: "fallback" }] } });
    if (req.url.includes("/api/song/detail")) {
      neteaseDetailAttempts++;
      const ids = JSON.parse(new URL(req.url).searchParams.get("ids"));
      if (ids.length === 200 && neteaseDetailAttempts === 1) throw new Error("temporary");
      return jsonResponse({ songs: ids.map((id) => ({ id, name: "网" + id, ar: [{ name: "歌手" }], al: { name: "专辑", picUrl: "http://example.com/a.jpg" }, dt: 200000 })) });
    }
    throw new Error("unexpected " + req.url);
  });
  const nePlugin = loadPlugin(neRouter.http);
  const neTracks = await nePlugin.__test.neteasePlaylistTracks(makeAuth("netease"), "999");
  assert.equal(neTracks.length, 250);
  assert.equal(neTracks[0].id, "wy:9000");
  assert.equal(neTracks[249].id, "wy:9249");
  assert.equal(neTracks[0].coverUrl, "https://example.com/a.jpg");

  // Netease one batch permanently fails -> still returns remaining batches
  const allIds = Array.from({ length: 405 }, (_, i) => ({ id: i + 1 }));
  const neRouter2 = makeRouter(async (req) => {
    if (req.url.includes("/api/v6/playlist/detail")) return jsonResponse({ playlist: { trackIds: allIds, tracks: [] } });
    if (req.url.includes("/api/song/detail")) {
      const ids = JSON.parse(new URL(req.url).searchParams.get("ids"));
      if (ids.includes(201)) throw new Error("bad batch");
      return jsonResponse({ songs: ids.map((id) => ({ id, name: "ok" + id, ar: [], al: {}, dt: 1000 })) });
    }
    throw new Error("unexpected " + req.url);
  });
  const neTracks2 = await loadPlugin(neRouter2.http).__test.neteasePlaylistTracks(makeAuth("netease"), "1");
  assert.equal(neTracks2.length, 205);
  assert.equal(neTracks2[0].id, "wy:1");
  assert.equal(neTracks2[199].id, "wy:200");
  assert.equal(neTracks2[200].id, "wy:401");

  // 封面规则对齐 Folia：QQ 专辑/歌手图统一 800 档；网易云补 param=800y800。
  const qqCovered = t.qqTrack({
    mid: "MC1",
    name: "带封面",
    singer: [{ name: "歌手" }],
    album: { name: "专辑", mid: "ALB", coverUrl: "http://y.gtimg.cn/music/photo_new/T002R150x150M000ALB.jpg" },
    interval: 200,
  });
  assert.equal(qqCovered.coverUrl, "https://y.gtimg.cn/music/photo_new/T002R800x800M000ALB.jpg");
  assert.equal(qqCovered.info.albumMid, "ALB");
  const qqFlat = t.qqTrack({ mid: "MC2", name: "平铺", singer: "平面歌手", albummid: "ALB2", interval: 100 });
  assert.equal(qqFlat.coverUrl, "https://y.gtimg.cn/music/photo_new/T002R800x800M000ALB2.jpg?max_age=2592000");
  assert.equal(qqFlat.artist, "平面歌手");
  const neteaseCovered = t.neteaseTrack({ id: 77, name: "网歌", ar: [{ name: "歌手" }], al: { name: "专辑", picUrl: "http://p1.music.126.net/abc.jpg" }, dt: 1000 });
  assert.equal(neteaseCovered.coverUrl, "https://p1.music.126.net/abc.jpg?param=800y800");

  // 歌单条目：qpic 封面 150 -> 600；官方算法歌单优先 albumPicUrl 的专辑 mid。
  const qpicItem = t.qqPlaylistItem({ dissid: 12, dissname: "公开", songnum: 3, picUrl: "http://qpic.y.qq.com/music_cover/abc/150?n=1" }, null, "subscribed");
  assert.equal(qpicItem.coverUrl, "https://qpic.y.qq.com/music_cover/abc/600?n=1");
  const officialItem = t.qqPlaylistItem({
    dirid: 201,
    dirName: "每日30首",
    dirType: 2,
    songnum: 30,
    albumPicUrl: "https://y.gtimg.cn/music/photo_new/T002R300x300M000OFFICIALMID.jpg?x=1",
    logo: "http://qpic.y.qq.com/music_cover/logo/150",
  }, makeAuth("qq"), "created");
  assert.equal(officialItem.id, "profile:dir:201");
  assert.equal(officialItem.coverUrl, "https://y.gtimg.cn/music/photo_new/T002R800x800M000OFFICIALMID.jpg?max_age=2592000");

  // 旧歌单 CGI 回 4000 时匿名走 uniform_get_Dissinfo，comm 只带 ct/cv 且不带 Cookie。
  let uniformBodies = [];
  const privacyRouter = makeRouter(async (req) => {
    if (req.url.includes("fcg_ucc_getcdinfo_byids_cp")) {
      assert.equal(new URL(req.url).searchParams.get("new_format"), "1");
      return jsonResponse({ code: 0, subcode: 4000, cdlist: [{ songnum: 2 }] });
    }
    if (req.url.includes("musicu.fcg")) {
      assert.equal(req.headers.Cookie, undefined);
      const body = JSON.parse(req.body);
      uniformBodies.push(body);
      return jsonResponse({
        code: 0,
        req: {
          code: 0,
          data: {
            dirinfo: { id: 888, dir_show: 1, picurl: "http://qpic.y.qq.com/music_cover/dir/150" },
            total_song_num: 2,
            hasmore: 0,
            songlist: [
              { mid: "U1", name: "匿名歌1", singer: [{ name: "歌手" }], album: { name: "专辑", mid: "UA1" }, interval: 120 },
              { mid: "U2", name: "匿名歌2", singer: [{ name: "歌手" }], album: { name: "专辑", mid: "UA2" }, interval: 130 },
            ],
          },
        },
      });
    }
    throw new Error("unexpected " + req.url);
  });
  const privacyTracks = await loadPlugin(privacyRouter.http).__test.qqPlaylistTracks(makeAuth("qq"), "888");
  assert.equal(privacyTracks.length, 2);
  assert.equal(privacyTracks[0].id, "tx:U1");
  assert.equal(privacyTracks[0].coverUrl, "https://y.gtimg.cn/music/photo_new/T002R800x800M000UA1.jpg?max_age=2592000");
  assert.equal(uniformBodies.length, 1);
  assert.equal(uniformBodies[0].req.module, "music.srfDissInfo.aiDissInfo");
  assert.equal(uniformBodies[0].req.method, "uniform_get_Dissinfo");
  assert.deepEqual(uniformBodies[0].comm, {
    ct: 24, cv: 0, format: "json", inCharset: "utf-8", outCharset: "utf-8", notice: 0, needNewCode: 1,
  });
  assert.equal(uniformBodies[0].req.param.disstid, 888);
  assert.equal(uniformBodies[0].req.param.song_num, 150);

  // 旧歌单 CGI 回 code 10（算法/官方歌单）必须带登录凭据走 uniform_get_Dissinfo。
  const officialRouter = makeRouter(async (req) => {
    if (req.url.includes("fcg_ucc_getcdinfo_byids_cp")) return jsonResponse({ code: 10, subcode: 0 });
    if (req.url.includes("musicu.fcg")) {
      assert.match(req.headers.Cookie || "", /qqmusic_key=MKEY/);
      const body = JSON.parse(req.body);
      assert.equal(body.comm.platform, "yqq");
      assert.equal(body.comm.uin, "12345");
      return jsonResponse({
        req: {
          code: 0,
          data: {
            dirinfo: { id: 201, songnum: 1 },
            total_song_num: 1,
            songlist: [{ mid: "OF1", name: "官方歌", singer: [{ name: "歌手" }], album: { mid: "OFALB" }, interval: 60 }],
          },
        },
      });
    }
    throw new Error("unexpected " + req.url);
  });
  const officialTracks = await loadPlugin(officialRouter.http).__test.qqPlaylistTracks(makeAuth("qq"), "201");
  assert.equal(officialTracks.length, 1);
  assert.equal(officialTracks[0].title, "官方歌");
}

async function testNeteaseAlignment() {
  // 账号推荐歌单：已登录走 WEAPI /v1/discovery/recommend/resource，封面/曲数/创建者字段兼容。
  const recRouter = makeRouter(async (req) => {
    if (req.url.includes("/weapi/v1/discovery/recommend/resource")) {
      assert.equal(req.method, "POST");
      return jsonResponse({
        code: 200,
        recommend: [
          { id: 11, name: "每日歌单", picUrl: "http://p1.music.126.net/a.jpg", trackCount: 9, creator: { nickname: "云村" } },
          { id: 12, name: "无封面歌单", coverImgUrl: "//p2.music.126.net/b.jpg", songCount: 7, nickname: "阿云" },
        ],
      });
    }
    throw new Error("unexpected " + req.url);
  });
  const rec = await loadPlugin(recRouter.http).__test.neteaseRecommended(makeAuth("netease"));
  assert.equal(rec.length, 2);
  assert.equal(rec[0].coverUrl, "https://p1.music.126.net/a.jpg?param=800y800");
  assert.equal(rec[0].trackCount, 9);
  assert.equal(rec[0].creator, "云村");
  assert.equal(rec[1].coverUrl, "https://p2.music.126.net/b.jpg?param=800y800");
  assert.equal(rec[1].trackCount, 7);
  assert.equal(rec[1].creator, "阿云");

  // 账号推荐被风控/失效时逐级退回：明文 recommend -> WEAPI personalized -> 明文 personalized。
  const recFallbackCalls = [];
  const recFallbackRouter = makeRouter(async (req) => {
    recFallbackCalls.push(req.url);
    if (req.url.includes("/weapi/v1/discovery/recommend/resource")) return jsonResponse({ code: 301 });
    if (req.url.includes("/api/v1/discovery/recommend/resource")) return jsonResponse({}, {}, 500);
    if (req.url.includes("/weapi/personalized/playlist")) {
      assert.equal(req.method, "POST");
      return jsonResponse({ code: 500 });
    }
    if (req.url.includes("/api/personalized/playlist")) {
      return jsonResponse({ code: 200, result: [{ id: 22, name: "公开推荐", picUrl: "http://p3.music.126.net/c.jpg", song_count: 3 }] });
    }
    throw new Error("unexpected " + req.url);
  });
  const recFallback = await loadPlugin(recFallbackRouter.http).__test.neteaseRecommended(makeAuth("netease"));
  assert.equal(recFallback.length, 1);
  assert.equal(recFallback[0].name, "公开推荐");
  assert.equal(recFallback[0].trackCount, 3);
  assert.equal(recFallback[0].creator, "网易云推荐");
  assert.ok(recFallbackCalls.some((u) => u.includes("/weapi/personalized/playlist")));
  assert.ok(recFallbackCalls.some((u) => u.includes("/api/personalized/playlist")));

  // 搜索：WEAPI cloudsearch 被风控（50000005）时对齐 NeriPlayer 走 EAPI cloudsearch/pc，歌曲自带 al.picUrl。
  const searchRouter = makeRouter(async (req) => {
    if (req.url.includes("/weapi/cloudsearch/get/web")) return jsonResponse({ code: 50000005 });
    if (req.url.includes("interface.music.163.com/eapi/cloudsearch/pc")) {
      assert.equal(req.method, "POST");
      assert.ok(String(req.body || "").includes("params="));
      return jsonResponse({
        result: {
          songs: [{ id: 1001, name: "晴天", ar: [{ name: "周杰伦" }], al: { id: 9, name: "叶惠美", picUrl: "http://p4.music.126.net/x.jpg" }, dt: 269000 }],
        },
      });
    }
    throw new Error("unexpected " + req.url);
  });
  const searched = await loadPlugin(searchRouter.http).__test.searchNetease("晴天", makeAuth("netease"));
  assert.equal(searched.length, 1);
  assert.equal(searched[0].title, "晴天");
  assert.equal(searched[0].artist, "周杰伦");
  assert.equal(searched[0].coverUrl, "https://p4.music.126.net/x.jpg?param=800y800");

  // 搜索：WEAPI / EAPI 都失败时退回明文 /api/cloudsearch/pc。
  const plainSearchRouter = makeRouter(async (req) => {
    if (req.url.includes("/weapi/cloudsearch/get/web")) return jsonResponse({}, {}, 502);
    if (req.url.includes("interface.music.163.com/eapi/cloudsearch/pc")) throw new Error("network");
    if (req.url.includes("/api/cloudsearch/pc")) {
      assert.equal(req.method, "GET");
      return jsonResponse({
        code: 200,
        result: { songs: [{ id: 1002, name: "七里香", ar: [{ name: "周杰伦" }], al: { name: "七里香", picUrl: "http://p5.music.126.net/q.jpg" }, dt: 299000 }] },
      });
    }
    throw new Error("unexpected " + req.url);
  });
  const plainSearched = await loadPlugin(plainSearchRouter.http).__test.searchNetease("七里香", makeAuth("netease"));
  assert.equal(plainSearched.length, 1);
  assert.equal(plainSearched[0].coverUrl, "https://p5.music.126.net/q.jpg?param=800y800");

  // 搜索：旧 /api/search/get/web 结果没有 picUrl，按歌单补齐逻辑拉 song/detail 回填封面。
  const legacySearchRouter = makeRouter(async (req) => {
    if (req.url.includes("/weapi/cloudsearch/get/web")) return jsonResponse({ code: 50000005 });
    if (req.url.includes("interface.music.163.com/eapi/cloudsearch/pc")) return jsonResponse({}, {}, 500);
    if (req.url.includes("/api/cloudsearch/pc")) return jsonResponse({}, {}, 500);
    if (req.url.includes("/api/search/get/web")) {
      return jsonResponse({ code: 200, result: { songs: [{ id: 77, name: "老接口", artists: [{ name: "歌手" }], album: { id: 1, name: "专辑" }, duration: 180000 }] } });
    }
    if (req.url.includes("/api/song/detail")) {
      assert.deepEqual(JSON.parse(new URL(req.url).searchParams.get("ids")), [77]);
      return jsonResponse({ code: 200, songs: [{ id: 77, name: "老接口", ar: [{ name: "歌手" }], al: { id: 1, name: "专辑", picUrl: "http://p6.music.126.net/old.jpg" }, dt: 180000 }] });
    }
    throw new Error("unexpected " + req.url);
  });
  const legacySearched = await loadPlugin(legacySearchRouter.http).__test.searchNetease("老接口", makeAuth("netease"));
  assert.equal(legacySearched.length, 1);
  assert.equal(legacySearched[0].coverUrl, "https://p6.music.126.net/old.jpg?param=800y800");
  assert.equal(legacySearched[0].duration, 180);

  // 歌单详情：对齐 NeriPlayer 用 POST n=100000&s=8，整单曲目随详情返回时不再请求 song/detail。
  let fullDetailSongCalls = 0;
  const fullDetailRouter = makeRouter(async (req) => {
    if (req.url.includes("/api/v6/playlist/detail")) {
      assert.equal(req.method, "POST");
      assert.match(String(req.body || ""), /n=100000/);
      assert.match(String(req.body || ""), /s=8/);
      const tracks = Array.from({ length: 3 }, (_, i) => ({
        id: 500 + i, name: "整单" + i, ar: [{ name: "歌手" }], al: { name: "专辑", picUrl: "http://p7.music.126.net/" + i + ".jpg" }, dt: 120000,
      }));
      return jsonResponse({ code: 200, playlist: { id: 555, tracks, trackIds: tracks.map((t) => ({ id: t.id })) } });
    }
    if (req.url.includes("song/detail")) { fullDetailSongCalls++; throw new Error("should not fetch"); }
    throw new Error("unexpected " + req.url);
  });
  const fullTracks = await loadPlugin(fullDetailRouter.http).__test.neteasePlaylistTracks(makeAuth("netease"), "555");
  assert.equal(fullTracks.length, 3);
  assert.equal(fullTracks[0].id, "wy:500");
  assert.equal(fullTracks[0].coverUrl, "https://p7.music.126.net/0.jpg?param=800y800");
  assert.equal(fullDetailSongCalls, 0);

  // 歌单详情：/api/song/detail 失败时回退 WEAPI /weapi/v3/song/detail。
  const v3Router = makeRouter(async (req) => {
    if (req.url.includes("/api/v6/playlist/detail")) {
      return jsonResponse({ code: 200, playlist: { id: 666, tracks: [], trackIds: [{ id: 81 }, { id: 82 }] } });
    }
    if (req.url.includes("/weapi/v3/song/detail")) {
      assert.equal(req.method, "POST");
      return jsonResponse({
        code: 200,
        songs: [
          { id: 81, name: "V3一", ar: [{ name: "甲" }], al: { name: "专辑", picUrl: "http://p8.music.126.net/81.jpg" }, dt: 100000 },
          { id: 82, name: "V3二", ar: [{ name: "乙" }], al: { name: "专辑", picUrl: "http://p8.music.126.net/82.jpg" }, dt: 110000 },
        ],
      });
    }
    if (req.url.includes("/api/song/detail")) return jsonResponse({}, {}, 500);
    throw new Error("unexpected " + req.url);
  });
  const v3Tracks = await loadPlugin(v3Router.http).__test.neteasePlaylistTracks(makeAuth("netease"), "666");
  assert.equal(v3Tracks.length, 2);
  assert.equal(v3Tracks[0].title, "V3一");
  assert.equal(v3Tracks[1].coverUrl, "https://p8.music.126.net/82.jpg?param=800y800");

  // 账号歌单：WEAPI 不可用时退回明文 /api/user/playlist。
  const playlistFallbackRouter = makeRouter(async (req) => {
    if (req.url.includes("/weapi/user/playlist")) return jsonResponse({}, {}, 500);
    if (req.url.includes("/api/user/playlist")) {
      assert.equal(req.method, "GET");
      const offset = Number(new URL(req.url).searchParams.get("offset") || 0);
      if (offset === 0) return jsonResponse({ code: 200, playlist: [{ id: 1, name: "兜底歌单", coverImgUrl: "http://example.com/f.jpg", trackCount: 2, creator: { userId: 42, nickname: "我" } }] });
      return jsonResponse({ code: 200, playlist: [] });
    }
    throw new Error("unexpected " + req.url);
  });
  const fallbackPlaylists = await loadPlugin(playlistFallbackRouter.http).__test.neteasePlaylists(makeAuth("netease"));
  assert.equal(fallbackPlaylists.length, 1);
  assert.equal(fallbackPlaylists[0].name, "兜底歌单");
  assert.equal(fallbackPlaylists[0].kind, "created");
  assert.equal(fallbackPlaylists[0].creator, "我");

  // 账号歌单：WEAPI 明确回 301（登录失效）且明文接口只回空数组时，不能伪装成“没有歌单”。
  const expiredRouter = makeRouter(async (req) => {
    if (req.url.includes("/weapi/user/playlist")) return jsonResponse({ code: 301 });
    if (req.url.includes("/api/user/playlist")) return jsonResponse({ code: 200, playlist: [] });
    throw new Error("unexpected " + req.url);
  });
  await assert.rejects(
    () => loadPlugin(expiredRouter.http).__test.neteasePlaylists(makeAuth("netease")),
    /登录状态已失效/,
  );

  // 歌单条目 / 歌曲字段兼容：平铺字段、协议相对封面、不同计数与创建者字段。
  const item = loadPlugin(recRouter.http).__test.neteasePlaylistItem({
    id: 88, name: "兼容歌单", picUrl: "//p1.music.126.net/item.jpg", songCount: 13, nickname: "甲", creator: { id: 42 },
  }, makeAuth("netease"));
  assert.equal(item.coverUrl, "https://p1.music.126.net/item.jpg?param=800y800");
  assert.equal(item.trackCount, 13);
  assert.equal(item.creator, "甲");
  assert.equal(item.kind, "created");
  const flatTrack = loadPlugin(recRouter.http).__test.neteaseTrack({
    id: 3, songname: "平面", singer: "平面歌手", album: "平面专辑", picUrl: "//p2.music.126.net/flat.jpg", duration: 200000,
  });
  assert.equal(flatTrack.title, "平面");
  assert.equal(flatTrack.artist, "平面歌手");
  assert.equal(flatTrack.album, "平面专辑");
  assert.equal(flatTrack.coverUrl, "https://p2.music.126.net/flat.jpg?param=800y800");
  assert.equal(flatTrack.duration, 200);
}

async function testGlobalSearch() {
  const router = makeRouter(async (req) => {
    if (req.url.includes("/weapi/cloudsearch/get/web")) return jsonResponse({ code: 50000005 });
    if (req.url.includes("interface.music.163.com/eapi/cloudsearch/pc")) {
      return jsonResponse({
        result: {
          songs: [{ id: 1001, name: "晴天", ar: [{ name: "周杰伦" }], al: { name: "叶惠美", picUrl: "http://p4.music.126.net/x.jpg" }, dt: 269000 }],
        },
      });
    }
    if (req.url.includes("music.163.com/api/search/get/web") && req.url.includes("type=100")) {
      return jsonResponse({ code: 200, result: { artists: [{ id: 6452, name: "周杰伦", picUrl: "http://p2.music.126.net/jay.jpg", alias: ["Jay Chou"], musicSize: 591, albumSize: 46 }] } });
    }
    if (req.url.includes("music.163.com/api/search/get/web") && req.url.includes("type=10")) {
      return jsonResponse({ code: 200, result: { albums: [{ id: 8217, name: "范特西", picUrl: "http://p2.music.126.net/fantasy.jpg", artist: { id: 6452, name: "周杰伦" }, size: 10, publishTime: 1000339200000 }] } });
    }
    if (req.url.includes("c.y.qq.com/soso/fcgi-bin/search_cp")) {
      return jsonResponse({
        data: { song: { list: [{ songmid: "qqmid1", songname: "晴天", singer: [{ mid: "0025NhlN2yWrP4", name: "周杰伦" }], albummid: "000I5jJB3blWeN", albumname: "叶惠美", interval: 268 }] } },
      });
    }
    if (req.url.includes("c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg")) {
      return jsonResponse({
        code: 0,
        data: {
          singer: { itemlist: [{ id: "4558", mid: "0025NhlN2yWrP4", name: "周杰伦", pic: "http://y.gtimg.cn/music/photo_new/T001R150x150M0000025NhlN2yWrP4_11.jpg" }] },
          album: { itemlist: [{ id: "8217", mid: "000I5jJB3blWeN", name: "范特西", singer: "周杰伦", pic: "http://y.gtimg.cn/music/photo_new/T002R180x180M000000I5jJB3blWeN_3.jpg" }] },
        },
      });
    }
    if (req.url.includes("archive.org/advancedsearch.php")) {
      return jsonResponse({
        response: { docs: [{ identifier: "rain-study", title: "Rain Study", creator: "Field Notes", year: "2024" }] },
      });
    }
    throw new Error("unexpected " + req.url);
  });
  const res = await loadPlugin(router.http).register.search({ query: "晴天", provider: "all" });
  assert.equal(res.provider, "all");
  assert.deepEqual(res.items.map((i) => i.provider), ["netease", "qq", "archive"]);
  assert.equal(res.items[0].title, "晴天");
  assert.equal(res.items[1].title, "晴天");
  assert.equal(res.items[2].id, "archive:rain-study");
  assert.deepEqual(res.artists.map((a) => a.provider), ["netease", "qq"]);
  assert.equal(res.artists[0].id, "6452");
  assert.equal(res.artists[0].alias, "Jay Chou");
  assert.equal(res.artists[1].id, "0025NhlN2yWrP4");
  assert.match(res.artists[1].coverUrl, /T001R800x800M0000025NhlN2yWrP4/);
  assert.deepEqual(res.albums.map((a) => a.provider), ["netease", "qq"]);
  assert.equal(res.albums[0].id, "8217");
  assert.equal(res.albums[0].artist, "周杰伦");
  assert.equal(res.albums[0].trackCount, 10);
  assert.equal(res.albums[1].id, "000I5jJB3blWeN");
  assert.match(res.albums[1].coverUrl, /T002R800x800M000000I5jJB3blWeN/);

  // 单个来源失败不拖垮全局搜索：QQ 报错时仍返回网易云与免费音频结果。
  const partialRouter = makeRouter(async (req) => {
    if (req.url.includes("/weapi/cloudsearch/get/web")) return jsonResponse({ code: 50000005 });
    if (req.url.includes("interface.music.163.com/eapi/cloudsearch/pc")) {
      return jsonResponse({
        result: { songs: [{ id: 1001, name: "晴天", ar: [{ name: "周杰伦" }], al: { name: "叶惠美", picUrl: "http://p4.music.126.net/x.jpg" }, dt: 269000 }] },
      });
    }
    if (req.url.includes("music.163.com/api/search/get/web")) return jsonResponse({ code: 200, result: {} });
    if (req.url.includes("c.y.qq.com/soso/fcgi-bin/search_cp")) throw new Error("qq down");
    if (req.url.includes("c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg")) throw new Error("qq down");
    if (req.url.includes("archive.org/advancedsearch.php")) {
      return jsonResponse({ response: { docs: [{ identifier: "rain-study", title: "Rain Study" }] } });
    }
    throw new Error("unexpected " + req.url);
  });
  const partial = await loadPlugin(partialRouter.http).register.search({ query: "晴天", provider: "all" });
  assert.deepEqual(partial.items.map((i) => i.provider), ["netease", "archive"]);
  assert.deepEqual(partial.artists, []);
  assert.deepEqual(partial.albums, []);

  // 五个来源全部失败时才抛错，让宿主显示失败态。
  const failRouter = makeRouter(async () => {
    throw new Error("offline");
  });
  await assert.rejects(
    () => loadPlugin(failRouter.http).register.search({ query: "晴天", provider: "all" }),
    /音乐搜索失败|offline/,
  );
}

async function testArtistAlbumDetails() {
  const router = makeRouter(async (req) => {
    if (req.url.includes("music.163.com/api/artist/top/song")) {
      return jsonResponse({ code: 200, songs: [{ id: 186016, name: "晴天", ar: [{ name: "周杰伦" }], al: { name: "叶惠美", picUrl: "http://p4.music.126.net/x.jpg" }, dt: 269000 }] });
    }
    if (req.url.includes("music.163.com/api/v1/album/8217")) {
      return jsonResponse({ code: 200, songs: [{ id: 186001, name: "爱在西元前", ar: [{ name: "周杰伦" }], al: { name: "范特西", picUrl: "http://p4.music.126.net/y.jpg" }, dt: 234000 }] });
    }
    if (req.url.includes("c.y.qq.com/soso/fcgi-bin/search_cp")) {
      return jsonResponse({
        data: { song: { list: [{ songmid: "qqmid1", songname: "晴天", singer: [{ mid: "0025NhlN2yWrP4", name: "周杰伦" }], albummid: "000I5jJB3blWeN", albumname: "叶惠美", interval: 268 }] } },
      });
    }
    if (req.url.includes("u.y.qq.com/cgi-bin/musicu.fcg")) {
      const body = JSON.parse(String(req.body || "{}"));
      const reqNode = body.req || {};
      if (reqNode.module === "musichall.song_list_server") {
        return jsonResponse({ code: 0, req: { code: 0, data: { songList: [{ songInfo: { id: 97749, mid: "000F0lmz1cBq4c", name: "对不起", singer: [{ name: "周杰伦" }], album: { mid: "000I5jJB3blWeN", name: "范特西" }, interval: 225 } }] } } });
      }
      if (reqNode.module === "music.musichallAlbum.AlbumSongList") {
        return jsonResponse({ code: 0, req: { code: 0, data: { songList: [{ songInfo: { id: 97749, mid: "000F0lmz1cBq4c", name: "对不起", singer: [{ name: "周杰伦" }], album: { mid: "000I5jJB3blWeN", name: "范特西" }, interval: 225 } }] } } });
      }
    }
    throw new Error("unexpected " + req.url);
  });
  const plugin = loadPlugin(router.http);
  const wyArtist = await plugin.register.artistTracks({ provider: "netease", id: "6452" });
  assert.equal(wyArtist.items[0].title, "晴天");
  assert.equal(wyArtist.items[0].provider, "netease");
  const wyAlbum = await plugin.register.albumTracks({ provider: "netease", id: "8217" });
  assert.equal(wyAlbum.items[0].title, "爱在西元前");
  const qqArtist = await plugin.register.artistTracks({ provider: "qq", id: "0025NhlN2yWrP4" });
  assert.equal(qqArtist.items[0].title, "对不起");
  assert.equal(qqArtist.items[0].provider, "qq");
  const qqAlbum = await plugin.register.albumTracks({ provider: "qq", id: "000I5jJB3blWeN" });
  assert.equal(qqAlbum.items[0].title, "对不起");
  assert.equal(qqAlbum.items[0].provider, "qq");
}

async function main() {
  await testNeteaseQr();
  await testQqQr();
  await testDataLayers();
  await testNeteaseAlignment();
  await testGlobalSearch();
  await testArtistAlbumDetails();
  console.log("music-home plugin tests passed");
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
