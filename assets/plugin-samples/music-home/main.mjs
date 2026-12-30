import { http, credentials, storage, music } from "mytranscript";

const UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36";
const PROVIDERS = ["netease", "qq"];

function req(method, url, opts = {}) {
  const headers = Object.assign({ "User-Agent": UA }, opts.headers || {});
  return http.request({
    method,
    url,
    headers,
    body: opts.body,
    timeoutMs: opts.timeoutMs || 12000,
    followRedirects: opts.followRedirects !== false,
    responseEncoding: opts.responseEncoding,
  });
}

function jsonBody(res) {
  const raw = typeof res.body === "string" ? res.body : JSON.stringify(res.body || {});
  try { return JSON.parse(raw); } catch (_) { throw new Error("服务返回不是 JSON"); }
}

function parseCookies(header, jar) {
  const map = jar || {};
  if (!header) return map;
  const parts = String(header).split(/\n|,(?=\s*[a-zA-Z_]+=)/);
  for (const part of parts) {
    const pair = part.split(";")[0].trim();
    const i = pair.indexOf("=");
    if (i <= 0) continue;
    const name = pair.slice(0, i).trim();
    const value = pair.slice(i + 1).trim();
    if (name && value) map[name] = value;
  }
  return map;
}

function cookieString(jar) {
  return Object.keys(jar || {}).map((k) => k + "=" + jar[k]).join("; ");
}

function getAuth(provider) {
  try {
    const raw = credentials.get("auth." + provider);
    if (!raw) return null;
    const obj = typeof raw === "string" ? JSON.parse(raw) : raw;
    if (!obj || !obj.cookie) return null;
    return obj;
  } catch (_) { return null; }
}

function setAuth(provider, value) {
  credentials.set("auth." + provider, JSON.stringify(value));
}

function clearAuth(provider) {
  credentials.delete("auth." + provider);
}

function hash33(text) {
  let h = 0;
  for (let i = 0; i < text.length; i++) h += (h << 5) + text.charCodeAt(i);
  return h & 0x7fffffff;
}

function gtkFromKey(pSkey) {
  let hash = 5381;
  for (let i = 0; i < pSkey.length; i++) hash += (hash << 5) + pSkey.charCodeAt(i);
  return hash & 0x7fffffff;
}

function guid() {
  return "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    const v = c === "x" ? r : (r & 0x3) | 0x8;
    return v.toString(16);
  }).toUpperCase();
}

function safeDurationSeconds(v) {
  const n = Number(v);
  if (!isFinite(n) || n <= 0) return 0;
  return n > 10000 ? Math.round(n / 1000) : Math.round(n);
}

function neteaseTrack(s) {
  const id = String(s.id || "");
  if (!id) return null;
  const artists = Array.isArray(s.ar) ? s.ar : (Array.isArray(s.artists) ? s.artists : []);
  const singer = artists.map((a) => (a && (a.name || "")) || "").filter(Boolean).join(" / ");
  const album = (s.al && s.al.name) || (s.album && s.album.name) || "";
  const coverRaw = (s.al && s.al.picUrl) || (s.album && s.album.picUrl) || "";
  const cover = coverRaw.startsWith("http://") ? "https://" + coverRaw.slice(7) : coverRaw;
  const duration = safeDurationSeconds(s.dt || s.duration);
  const name = s.name || "";
  const albumId = String((s.al && s.al.id) || (s.album && s.album.id) || "");
  return {
    id: "wy:" + id,
    source: "wy",
    provider: "netease",
    info: { id, songmid: id, name, singer, albumName: album, albumId, interval: String(duration) },
    title: name,
    artist: singer,
    album,
    coverUrl: cover,
    duration,
  };
}

function qqTrack(s) {
  const mid = String(s.mid || s.songmid || "");
  if (!mid) return null;
  const singers = Array.isArray(s.singer) ? s.singer : [];
  const singer = singers.map((a) => (a && (a.name || "")) || "").filter(Boolean).join(" / ");
  const album = (s.album && s.album.name) || s.albumname || "";
  const albumMid = (s.album && s.album.mid) || s.albummid || "";
  const name = s.name || s.title || s.songname || "";
  const duration = safeDurationSeconds(s.interval);
  const cover = albumMid ? "https://y.gtimg.cn/music/photo_new/T002R300x300M000" + albumMid + ".jpg" : "";
  return {
    id: "tx:" + mid,
    source: "tx",
    provider: "qq",
    info: { songmid: mid, mid, strMediaMid: mid, name, singer, albumName: album, interval: String(duration) },
    title: name,
    artist: singer,
    album,
    coverUrl: cover,
    duration,
  };
}

async function fetchNeteaseAccount(cookie) {
  const res = req("GET", "https://music.163.com/api/nuser/account/get", {
    headers: { Referer: "https://music.163.com/", Cookie: cookie },
  });
  if (res.status < 200 || res.status >= 300) throw new Error("网易云账号接口返回 " + res.status);
  const data = jsonBody(res);
  if (!data.account || !data.account.id) throw new Error("网易云登录状态已失效");
  const profile = data.profile || {};
  return {
    provider: "netease",
    loggedIn: true,
    uid: String(data.account.id),
    nickname: profile.nickname || ("用户 " + data.account.id),
    avatarUrl: profile.avatarUrl || "",
  };
}

function qqUinFromCookie(jar) {
  let uin = jar.uin || jar.p_uin || jar.loginUin || "";
  return String(uin).replace(/^o/, "");
}

async function neteaseLoginQr() {
  const res = req("POST", "https://music.163.com/api/login/qrcode/unikey?type=1", {
    headers: { Referer: "https://music.163.com/", "Content-Type": "application/x-www-form-urlencoded" },
    body: "",
  });
  if (res.status < 200 || res.status >= 300) throw new Error("网易云二维码接口返回 " + res.status);
  const data = jsonBody(res);
  const key = String(data.unikey || "");
  if (!key) throw new Error("网易云没有返回二维码 key");
  const jar = parseCookies(res.headers && res.headers["set-cookie"], {});
  storage.set("login.netease", { key, cookie: cookieString(jar), at: Date.now() });
  const qrUrl = "https://music.163.com/login?codekey=" + encodeURIComponent(key);
  return {
    provider: "netease",
    kind: "url",
    imageUrl: "https://api.qrserver.com/v1/create-qr-code/?size=240x240&data=" + encodeURIComponent(qrUrl),
    url: qrUrl,
    key,
    tip: "使用网易云音乐 App 扫码登录",
  };
}

async function qqLoginQr() {
  const url = "https://ssl.ptlogin2.qq.com/ptqrshow?appid=716027609&e=2&l=M&s=3&d=72&v=4&t=" +
    Date.now() + "&daid=383&pt_3rd_aid=100497308&u1=" + encodeURIComponent("https://graph.qq.com/oauth2.0/login_jump");
  const res = req("GET", url, {
    headers: { Referer: "https://y.qq.com/" },
    responseEncoding: "base64",
  });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐二维码接口返回 " + res.status);
  const jar = parseCookies(res.headers && res.headers["set-cookie"], {});
  const qrsig = jar.qrsig || "";
  if (!qrsig) throw new Error("QQ 音乐没有返回 qrsig");
  const b64 = res.bodyBase64 || "";
  if (!b64) throw new Error("QQ 音乐二维码图片为空");
  const ptqrtoken = hash33(qrsig);
  storage.set("login.qq", { qrsig, ptqrtoken, at: Date.now() });
  return {
    provider: "qq",
    kind: "image",
    imageData: "data:image/png;base64," + b64,
    key: String(ptqrtoken),
    tip: "使用 QQ 扫码登录",
  };
}

async function pollNetease(payload) {
  const pending = storage.get("login.netease");
  if (!pending || !pending.key) return { state: "expired" };
  const requestKey = String((payload && payload.key) || "");
  if (requestKey && requestKey !== pending.key) return { state: "expired" };
  // 每次轮询都带时间戳并禁用缓存：避免 VPN/代理/系统 HTTP 缓存复用旧的 801 响应，
  // 导致手机已扫码确认但页面一直停在「等待扫码」。
  const url = "https://music.163.com/api/login/qrcode/client/login?type=1&key=" +
    encodeURIComponent(pending.key) + "&_=" + Date.now();
  const cookieHeader = [pending.cookie || "", "os=pc"].filter(Boolean).join("; ").replace(/;\s*;+/g, "; ");
  const res = req("GET", url, {
    headers: {
      Referer: "https://music.163.com/",
      Cookie: cookieHeader,
      "Cache-Control": "no-cache, no-store",
      Pragma: "no-cache",
    },
  });
  if (res.status < 200 || res.status >= 300) throw new Error("网易云登录状态接口返回 " + res.status);
  const data = jsonBody(res);
  const code = Number(data.code || 0);
  if (code === 800) return { state: "expired" };
  if (code === 801) return { state: "waiting" };
  if (code === 802) return { state: "scanned" };
  if (code !== 803) {
    return { state: "error", message: "网易云登录状态异常（" + (code || "未知") + "）：" + String(data.message || data.msg || "") };
  }
  const jar = parseCookies(pending.cookie || "", {});
  parseCookies(res.headers && res.headers["set-cookie"], jar);
  const cookie = cookieString(jar);
  if (!jar.MUSIC_U && !cookie) return { state: "error", message: "网易云登录没有返回 Cookie" };
  let account;
  try {
    account = await fetchNeteaseAccount(cookie);
  } catch (err) {
    setAuth("netease", { cookie, jar, uid: "", nickname: "网易云音乐用户", avatarUrl: "" });
    storage.set("login.netease", null);
    return { state: "success", account: { provider: "netease", loggedIn: true, uid: "", nickname: "网易云音乐用户", avatarUrl: "" }, warning: String((err && err.message) || err) };
  }
  setAuth("netease", { cookie, jar, uid: account.uid, nickname: account.nickname, avatarUrl: account.avatarUrl });
  storage.set("login.netease", null);
  return { state: "success", account };
}

async function pollQq() {
  const pending = storage.get("login.qq");
  if (!pending || !pending.qrsig || !pending.ptqrtoken) return { state: "expired" };
  const url = "https://ssl.ptlogin2.qq.com/ptqrlogin?u1=" + encodeURIComponent("https://graph.qq.com/oauth2.0/login_jump") +
    "&ptqrtoken=" + pending.ptqrtoken +
    "&ptredirect=0&h=1&t=1&g=1&from_ui=1&ptlang=2052&action=0-0-" + Date.now() +
    "&js_ver=23111510&js_type=1&login_sig=du-YS1h8*0GqVqcrru0pXkpwVg2DYw-DtbFulJ62IgPf6vfiJe*4ONVrYc5hMUNE" +
    "&pt_uistyle=40&aid=716027609&daid=383&pt_3rd_aid=100497308&pt_js_version=v1.48.1";
  const res = req("GET", url, { headers: { Referer: "https://xui.ptlogin2.qq.com/", Cookie: "qrsig=" + pending.qrsig } });
  const text = String(res.body || "");
  const jar = parseCookies(res.headers && res.headers["set-cookie"], {});
  if (text.indexOf("已失效") >= 0) return { state: "expired" };
  if (text.indexOf("登录成功") < 0) {
    if (text.indexOf("已扫描") >= 0 || text.indexOf("正在确认") >= 0) return { state: "scanned" };
    return { state: "waiting" };
  }
  const urlMatch = text.match(/'((?:https?|ftp):\/\/[^']+)'/);
  if (!urlMatch) return { state: "error", message: "QQ 登录检查缺少跳转地址" };
  const checkUrl = urlMatch[1];
  const checkRes = req("GET", checkUrl, {
    headers: { Cookie: cookieString(jar), Referer: "https://xui.ptlogin2.qq.com/" },
    followRedirects: false,
  });
  parseCookies(checkRes.headers && checkRes.headers["set-cookie"], jar);
  const pSkey = jar.p_skey || "";
  if (!pSkey) return { state: "error", message: "QQ 登录缺少 p_skey" };
  const gtk = gtkFromKey(pSkey);
  const fields = {
    response_type: "code",
    client_id: "100497308",
    redirect_uri: "https://y.qq.com/portal/wx_redirect.html?login_type=1&surl=https://y.qq.com/",
    scope: "get_user_info,get_app_friends",
    state: "state",
    switch: "",
    from_ptlogin: "1",
    src: "1",
    update_auth: "1",
    openapi: "1010_1030",
    g_tk: String(gtk),
    auth_time: new Date().toString(),
    ui: guid(),
  };
  const body = Object.keys(fields).map((k) => encodeURIComponent(k) + "=" + encodeURIComponent(fields[k])).join("&");
  const authRes = req("POST", "https://graph.qq.com/oauth2.0/authorize", {
    headers: {
      Cookie: cookieString(jar),
      Referer: "https://graph.qq.com/",
      "Content-Type": "application/x-www-form-urlencoded",
    },
    body,
    followRedirects: false,
  });
  parseCookies(authRes.headers && authRes.headers["set-cookie"], jar);
  const location = (authRes.headers && authRes.headers.location) || "";
  if (!location) return { state: "error", message: "QQ 授权没有返回跳转" };
  const codeMatch = location.match(/[?&]code=([^&]+)/);
  if (!codeMatch) return { state: "error", message: "QQ 授权码解析失败" };
  const code = decodeURIComponent(codeMatch[1]);
  const fcgBody = JSON.stringify({
    comm: { g_tk: gtk, platform: "yqq", ct: 24, cv: 0 },
    req: { module: "QQConnectLogin.LoginServer", method: "QQLogin", param: { code } },
  });
  const loginRes = req("POST", "https://u.y.qq.com/cgi-bin/musicu.fcg", {
    headers: {
      Cookie: cookieString(jar),
      Referer: "https://y.qq.com/",
      "Content-Type": "application/x-www-form-urlencoded",
    },
    body: fcgBody,
  });
  parseCookies(loginRes.headers && loginRes.headers["set-cookie"], jar);
  const loginText = String(loginRes.body || "");
  let euin = "";
  try {
    const parsed = JSON.parse(loginText);
    const findEuin = (v) => {
      if (!v || typeof v !== "object") return "";
      for (const k of ["euin", "encryptUin", "encrypt_uin"]) {
        if (typeof v[k] === "string" && v[k]) return v[k];
      }
      for (const k of Object.keys(v)) {
        const found = findEuin(v[k]);
        if (found) return found;
      }
      return "";
    };
    euin = findEuin(parsed);
  } catch (_) {}
  if (euin) jar.euin = euin;
  const uin = qqUinFromCookie(jar);
  if (!uin) return { state: "error", message: "QQ 登录没有返回 uin" };
  const cookie = cookieString(jar);
  const key = jar.qqmusic_key || jar.qm_keyst || jar.p_skey || "";
  const account = {
    provider: "qq",
    loggedIn: true,
    uid: uin,
    nickname: "QQ " + uin,
    avatarUrl: "https://q1.qlogo.cn/g?b=qq&nk=" + encodeURIComponent(uin) + "&s=100",
  };
  setAuth("qq", { cookie, jar, uid: uin, gtk: key ? gtkFromKey(key) : gtk, nickname: account.nickname, avatarUrl: account.avatarUrl });
  storage.set("login.qq", null);
  return { state: "success", account };
}

async function neteasePlaylists(auth) {
  const res = req("GET", "https://music.163.com/api/user/playlist?uid=" + encodeURIComponent(auth.uid) + "&limit=100&offset=0", {
    headers: { Referer: "https://music.163.com/", Cookie: auth.cookie },
  });
  if (res.status < 200 || res.status >= 300) throw new Error("网易云歌单接口返回 " + res.status);
  const data = jsonBody(res);
  const list = Array.isArray(data.playlist) ? data.playlist : [];
  return list.map((p) => ({
    id: String(p.id),
    provider: "netease",
    name: p.name || "未命名歌单",
    coverUrl: p.coverImgUrl || "",
    trackCount: Number(p.trackCount) || 0,
    creator: (p.creator && p.creator.nickname) || "",
  }));
}

async function qqPlaylists(auth) {
  const url = "https://c.y.qq.com/rsc/fcgi-bin/fcg_user_created_diss?hostuin=" + encodeURIComponent(auth.uid) +
    "&sin=0&size=100&g_tk=" + encodeURIComponent(String(auth.gtk || 5381)) +
    "&format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0";
  const res = req("GET", url, { headers: { Referer: "https://y.qq.com/", Cookie: auth.cookie } });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐歌单接口返回 " + res.status);
  const data = jsonBody(res);
  const raw = (data.data && (data.data.disslist || data.data.dissList || data.data.v_playlist)) || data.disslist || [];
  return (Array.isArray(raw) ? raw : []).map((p) => {
    let cover = p.logo || p.diss_cover || p.picUrl || "";
    if (cover.startsWith("http://")) cover = "https://" + cover.slice(7);
    return {
      id: String(p.tid || p.dissid || p.dissId || p.dirId || p.dirid || ""),
      provider: "qq",
      name: p.dissname || p.diss_name || p.dissName || p.dirName || "未命名歌单",
      coverUrl: cover,
      trackCount: Number(p.songnum || p.song_cnt || p.song_count || p.songNum || p.total_song_num) || 0,
      creator: (p.nick || p.nickname) || "",
    };
  }).filter((p) => p.id);
}

function coverHttps(value) {
  const text = String(value || "");
  return text.startsWith("http://") ? "https://" + text.slice(7) : text;
}

async function neteaseRecommended(auth) {
  // 已登录优先取账号的每日推荐歌单；接口不可用时退回公开的个性化推荐歌单。
  if (auth && auth.cookie) {
    try {
      const res = req("GET", "https://music.163.com/api/v1/discovery/recommend/resource?timestamp=" + Date.now(), {
        headers: { Referer: "https://music.163.com/", Cookie: auth.cookie },
      });
      if (res.status >= 200 && res.status < 300) {
        const data = jsonBody(res);
        const raw = Array.isArray(data.recommend) ? data.recommend : [];
        if (raw.length) {
          return raw.map((p) => ({
            id: String(p.id || ""),
            provider: "netease",
            name: p.name || "推荐歌单",
            coverUrl: coverHttps(p.picUrl),
            trackCount: Number(p.trackCount) || 0,
            creator: (p.creator && p.creator.nickname) || "每日推荐",
          })).filter((p) => p.id);
        }
      }
    } catch (_) {}
  }
  const res = req("GET", "https://music.163.com/api/personalized/playlist?limit=12&offset=0", {
    headers: { Referer: "https://music.163.com/" },
  });
  if (res.status < 200 || res.status >= 300) throw new Error("网易云推荐歌单接口返回 " + res.status);
  const data = jsonBody(res);
  const raw = Array.isArray(data.result) ? data.result : [];
  return raw.map((p) => ({
    id: String(p.id || ""),
    provider: "netease",
    name: p.name || "推荐歌单",
    coverUrl: coverHttps(p.picUrl),
    trackCount: Number(p.trackCount) || 0,
    creator: (p.creator && p.creator.nickname) || "网易云推荐",
  })).filter((p) => p.id);
}

async function qqRecommended(auth) {
  const payload = {
    comm: { ct: 24 },
    recomPlaylist: {
      method: "get_hot_recommend",
      param: { async: 1, cmd: 2 },
      module: "playlist.HotRecommendServer",
    },
  };
  const url = "https://u.y.qq.com/cgi-bin/musicu.fcg?format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0&data=" +
    encodeURIComponent(JSON.stringify(payload));
  const headers = { Referer: "https://y.qq.com/" };
  if (auth && auth.cookie) headers.Cookie = auth.cookie;
  const res = req("GET", url, { headers });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐推荐歌单接口返回 " + res.status);
  const data = jsonBody(res);
  const node = data && data.recomPlaylist && data.recomPlaylist.data;
  const raw = (node && (node.v_hot || node.v_hot_list || node.list)) || [];
  return (Array.isArray(raw) ? raw : []).map((p) => ({
    id: String(p.content_id || p.dissid || p.id || p.rid || ""),
    provider: "qq",
    name: p.title || p.dissname || p.name || "推荐歌单",
    coverUrl: coverHttps(p.cover || p.picurl || p.picUrl || p.imgurl || ""),
    trackCount: Number(p.song_num || p.songnum || p.song_count || p.total) || 0,
    creator: p.username || p.nickname || p.user_nick || (p.creator && (p.creator.nick || p.creator.name)) || "QQ 音乐推荐",
  })).filter((p) => p.id);
}

async function neteasePlaylistTracks(auth, id) {
  const headers = { Referer: "https://music.163.com/" };
  if (auth && auth.cookie) headers.Cookie = auth.cookie;
  // 歌单详情只随带前 10 首歌曲，完整顺序在 trackIds 里；按 trackIds 分批取 song/detail。
  const detailRes = req("GET", "https://music.163.com/api/v6/playlist/detail?id=" + encodeURIComponent(String(id)) + "&n=1&s=0", { headers });
  if (detailRes.status < 200 || detailRes.status >= 300) throw new Error("网易云歌单详情返回 " + detailRes.status);
  const detail = jsonBody(detailRes);
  const playlist = (detail && detail.playlist) || {};
  const trackIds = Array.isArray(playlist.trackIds) ? playlist.trackIds.map((t) => t && t.id).filter(Boolean) : [];
  if (!trackIds.length) {
    const fallback = Array.isArray(playlist.tracks) ? playlist.tracks : [];
    return fallback.map(neteaseTrack).filter(Boolean);
  }
  const out = [];
  for (let i = 0; i < trackIds.length && out.length < 1000; i += 200) {
    const chunk = trackIds.slice(i, i + 200);
    const res = req("GET", "https://music.163.com/api/song/detail?ids=" + encodeURIComponent(JSON.stringify(chunk)), { headers });
    if (res.status < 200 || res.status >= 300) throw new Error("网易云歌曲详情返回 " + res.status);
    const data = jsonBody(res);
    const songs = Array.isArray(data.songs) ? data.songs : [];
    out.push(...songs.map(neteaseTrack).filter(Boolean));
  }
  return out;
}

async function qqPlaylistTracks(auth, id) {
  const gtk = (auth && auth.gtk) || 5381;
  const url = "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?type=1&json=1&utf8=1&onlysong=0&disstid=" +
    encodeURIComponent(String(id)) + "&format=json&g_tk=" + encodeURIComponent(String(gtk)) +
    "&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0&song_begin=0&song_num=200";
  const headers = { Referer: "https://y.qq.com/" };
  if (auth && auth.cookie) headers.Cookie = auth.cookie;
  const res = req("GET", url, { headers });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐歌单详情返回 " + res.status);
  const data = jsonBody(res);
  const cdlist = Array.isArray(data.cdlist) ? data.cdlist : [];
  const songs = (cdlist[0] && Array.isArray(cdlist[0].songlist)) ? cdlist[0].songlist : [];
  return songs.map(qqTrack).filter(Boolean);
}

async function searchNetease(query, auth) {
  const url = "https://music.163.com/api/search/get/web?type=1&limit=30&offset=0&s=" + encodeURIComponent(query);
  const headers = { Referer: "https://music.163.com/" };
  if (auth) headers.Cookie = auth.cookie;
  const res = req("GET", url, { headers });
  if (res.status < 200 || res.status >= 300) throw new Error("网易云搜索返回 " + res.status);
  const data = jsonBody(res);
  const songs = (data.result && Array.isArray(data.result.songs)) ? data.result.songs : [];
  return songs.map(neteaseTrack).filter(Boolean);
}

async function searchQq(query, auth) {
  const url = "https://c.y.qq.com/soso/fcgi-bin/search_cp?ct=24&qqmusic_ver=1298&remoteplace=txt.yqq.song&t=0&aggr=1&cr=1&lossless=0&flag_qc=0&p=1&n=30&w=" +
    encodeURIComponent(query) + "&g_tk=5381&loginUin=0&hostUin=0&format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0";
  const headers = { Referer: "https://y.qq.com/" };
  if (auth) headers.Cookie = auth.cookie;
  const res = req("GET", url, { headers });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐搜索返回 " + res.status);
  const data = jsonBody(res);
  const list = (data.data && data.data.song && Array.isArray(data.data.song.list)) ? data.data.song.list : [];
  return list.map(qqTrack).filter(Boolean);
}


async function neteaseLyrics(auth, id) {
  const url = "https://music.163.com/api/song/lyric?id=" + encodeURIComponent(String(id)) + "&lv=1&kv=1&tv=-1";
  const headers = { Referer: "https://music.163.com/" };
  if (auth) headers.Cookie = auth.cookie;
  const res = req("GET", url, { headers });
  if (res.status < 200 || res.status >= 300) throw new Error("网易云歌词接口返回 " + res.status);
  const data = jsonBody(res);
  return { lyrics: (data.lrc && data.lrc.lyric) || "", translation: (data.tlyric && data.tlyric.lyric) || "", provider: "netease" };
}

function decodeMaybeBase64(text) {
  const raw = String(text || "");
  if (!raw) return "";
  if (/^[A-Za-z0-9+/=\s]+$/.test(raw) && raw.replace(/\s/g, "").length % 4 === 0) {
    try { const out = atob(raw.replace(/\s/g, "")); if (out.indexBy) return out; } catch (_) {}
    try { return atob(raw.replace(/\s/g, "")); } catch (_) {}
  }
  return raw;
}

async function qqLyrics(auth, info) {
  const mid = String((info && (info.songmid || info.mid)) || "");
  if (!mid) return { lyrics: "", translation: "", provider: "qq" };
  const url = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=" + encodeURIComponent(mid) +
    "&format=json&nobase64=0&g_tk=5381&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0";
  const headers = { Referer: "https://y.qq.com/" };
  if (auth) headers.Cookie = auth.cookie;
  const res = req("GET", url, { headers });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐歌词接口返回 " + res.status);
  const data = jsonBody(res);
  return { lyrics: decodeMaybeBase64(data.lyric || ""), translation: decodeMaybeBase64(data.trans || ""), provider: "qq" };
}

music.register({
  async accounts() {
    const out = [];
    for (const provider of PROVIDERS) {
      const auth = getAuth(provider);
      out.push({
        provider,
        label: provider === "netease" ? "网易云音乐" : "QQ 音乐",
        loggedIn: Boolean(auth),
        uid: auth ? auth.uid || "" : "",
        nickname: auth ? auth.nickname || "" : "",
        avatarUrl: auth ? auth.avatarUrl || "" : "",
      });
    }
    return { accounts: out };
  },

  async loginQr(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    if (provider === "netease") return neteaseLoginQr();
    if (provider === "qq") return qqLoginQr();
    throw new Error("不支持的登录平台：" + provider);
  },

  async loginPoll(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    if (provider === "netease") return pollNetease(payload);
    if (provider === "qq") return pollQq();
    throw new Error("不支持的登录平台：" + provider);
  },

  async logout(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    if (PROVIDERS.indexOf(provider) < 0) throw new Error("不支持的登录平台：" + provider);
    clearAuth(provider);
    storage.set("login." + provider, null);
    return { ok: true };
  },

  async playlists(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    const auth = getAuth(provider);
    if (!auth) throw new Error("请先登录" + (provider === "netease" ? "网易云音乐" : "QQ 音乐"));
    if (provider === "netease") return { provider, items: await neteasePlaylists(auth) };
    if (provider === "qq") return { provider, items: await qqPlaylists(auth) };
    throw new Error("不支持的登录平台：" + provider);
  },

  async recommended(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    const auth = getAuth(provider);
    if (provider === "netease") return { provider, items: await neteaseRecommended(auth) };
    if (provider === "qq") return { provider, items: await qqRecommended(auth) };
    throw new Error("不支持的推荐平台：" + provider);
  },

  async playlistTracks(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    const id = String((payload && payload.id) || "");
    const auth = getAuth(provider);
    if (!id) throw new Error("缺少歌单 ID");
    if (provider === "netease") return { provider, items: await neteasePlaylistTracks(auth, id) };
    if (provider === "qq") return { provider, items: await qqPlaylistTracks(auth, id) };
    throw new Error("不支持的登录平台：" + provider);
  },

  async lyrics(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    const track = payload && payload.track && typeof payload.track === "object" ? payload.track : {};
    const info = track.info && typeof track.info === "object" ? track.info : {};
    const auth = getAuth(provider);
    if (provider === "netease") {
      const id = String(info.id || track.id || "").replace(/^wy:/, "");
      return await neteaseLyrics(auth, id);
    }
    if (provider === "qq") return await qqLyrics(auth, info);
    throw new Error("不支持的歌词平台：" + provider);
  },

  async search(payload) {
    const query = String((payload && payload.query) || "").trim();
    const provider = String((payload && payload.provider) || "netease").toLowerCase();
    if (!query) return { provider, items: [] };
    const auth = getAuth(provider);
    if (provider === "netease") return { provider, items: await searchNetease(query, auth) };
    if (provider === "qq") return { provider, items: await searchQq(query, auth) };
    throw new Error("不支持的搜索平台：" + provider);
  },
});

export default {};
