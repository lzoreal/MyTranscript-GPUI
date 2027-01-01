import { expect, test } from "nsh/test";
import { base64ToBytes, bytesToBase64, utf8Encode } from "./base64";
import {
  activeSlotPlugins,
  addTrustedPublicKey,
  createPluginHostApi,
  disablePlugin,
  enablePlugin,
  getMediaAccounts,
  getMediaAlbumTracks,
  getMediaArtistTracks,
  getMediaLoginQr,
  getMediaLyrics,
  getMediaPlaylistTracks,
  getSourceTracks,
  installManifestJson,
  importPluginBytes,
  invokeProvider,
  mediaHome,
  mediaHomeAvailable,
  packageDigest,
  parseRegistryJson,
  pollMediaLogin,
  encodeHex,
  registerProviderImplementation,
  registerQuickJsRuntime,
  removePlugin,
  resetPluginPlatformForTest,
  resolveMediaStream,
  resolveSourceStream,
  searchMedia,
  searchSource,
  serializeRegistry,
  setPluginEnabled,
  setPermissionGranted,
  setRequireSignature,
  togglePermission,
  fetchJsonFromUrl,
  migrateLegacyPlugins,
  pluginDisplayStatus,
  pluginTrustPolicy,
  plugins,
  findPlugin,
  type PluginRuntime,
} from "./index";

const SLOT_MANIFEST = {
  manifestVersion: 1,
  id: "com.example.slot",
  name: "示例插槽",
  version: "v1.0",
  apiVersion: "1",
  runtime: "declarative",
  permissions: ["player.control", "storage"],
  provides: ["home.picks"],
  declarative: { slot: "home.picks", title: "示例", categories: ["music"], limit: 1 },
};

const AUDIO_MANIFEST = {
  manifestVersion: 1,
  id: "com.example.audio",
  name: "示例音源",
  version: "1.0.0",
  apiVersion: "1",
  runtime: "declarative",
  permissions: ["network.http", "audio.music"],
  audioSource: {
    media: "music",
    search: {
      url: "https://example.test/search?q={query}",
      items: "items",
      filter: { path: "kind", equals: "track" },
      map: { id: "id", title: "title", artist: "artist", cover: "cover", stream: "stream" },
    },
    detail: {
      url: "https://example.test/detail?id={id}",
      items: "tracks",
      map: { id: "id", title: "title", stream: "stream", durationSeconds: "duration" },
    },
  },
};

function quickjsMediaManifest(id = "com.example.media") {
  return {
    manifestVersion: 1,
    id,
    name: "媒体首页",
    version: "1.0.0",
    apiVersion: "1",
    runtime: "quickjs",
    entry: "main.mjs",
    permissions: ["audio.music", "network.http", "storage", "credentials"],
    provides: ["media.home"],
  };
}

function quickjsSourceManifest(id = "com.example.quick") {
  return {
    manifestVersion: 1,
    id,
    name: "脚本音源",
    version: "1.0.0",
    apiVersion: "1",
    runtime: "quickjs",
    entry: "main.js",
    permissions: ["audio.music", "network.http"],
  };
}

function reset(): void {
  resetPluginPlatformForTest();
}

function errorText(fn: () => unknown): string {
  try {
    fn();
  } catch (err) {
    return err instanceof Error ? err.message : String(err);
  }
  return "";
}

async function asyncErrorText(fn: () => Promise<unknown>): Promise<string> {
  try {
    await fn();
  } catch (err) {
    return err instanceof Error ? err.message : String(err);
  }
  return "";
}

function u16(value: number): number[] {
  return [value & 0xff, (value >> 8) & 0xff];
}

function u32(value: number): number[] {
  return [value & 0xff, (value >> 8) & 0xff, (value >> 16) & 0xff, (value >>> 24) & 0xff];
}

function makeZip(entries: Array<{ name: string; content: Uint8Array }>): Uint8Array {
  const out: number[] = [];
  const central: number[] = [];
  for (const entry of entries) {
    const nameBytes = Array.from(utf8Encode(entry.name));
    const data = Array.from(entry.content);
    const localOffset = out.length;
    out.push(...u32(0x04034b50), ...u16(20), ...u16(0), ...u16(0), ...u16(0), ...u16(0), ...u32(0));
    out.push(...u32(data.length), ...u32(data.length), ...u16(nameBytes.length), ...u16(0), ...nameBytes, ...data);
    central.push(
      ...u32(0x02014b50), ...u16(20), ...u16(20), ...u16(0), ...u16(0), ...u16(0), ...u16(0), ...u32(0),
      ...u32(data.length), ...u32(data.length), ...u16(nameBytes.length), ...u16(0), ...u16(0), ...u16(0), ...u16(0),
      ...u32(0), ...u32(localOffset), ...nameBytes,
    );
  }
  const cdOffset = out.length;
  out.push(...central);
  out.push(...u32(0x06054b50), ...u16(0), ...u16(0), ...u16(entries.length), ...u16(entries.length), ...u32(central.length), ...u32(cdOffset), ...u16(0));
  return new Uint8Array(out);
}

const REPEAT_DEFLATE = "y0jNyclXKMgpTc/MU6jKLFBISU3LSSxJVTA0MjYxVcgYlR6VppY0AA==";

test("install → permission confirmation → enable → revoke → disable flow", () => {
  reset();
  const installed = installManifestJson(JSON.stringify(SLOT_MANIFEST));
  expect(installed.ok).toBe(true);
  expect(installed.message).toBe("已安装「示例插槽」");
  const plugin = findPlugin("com.example.slot")!;
  expect(plugin.enabled).toBe(false);
  expect(plugin.grantedPermissions).toEqual([]);
  expect(plugin.manifest.version).toBe("1.0.0");
  expect(plugin.manifest.declarative!.title).toBe("示例");
  expect(pluginDisplayStatus(plugin)).toBe("disabled");

  expect(activeSlotPlugins("home.picks").some((p) => p.manifest.id === "com.example.slot")).toBe(false);
  const denied = enablePlugin("com.example.slot");
  expect(denied.ok).toBe(false);
  expect(denied.needsConfirmation).toBe(true);
  expect(denied.missing).toEqual(["player.control", "storage"]);
  expect(denied.message).toContain("启用前必须确认全部权限");
  expect(enablePlugin("com.example.slot", ["player.control"]).ok).toBe(false);

  const enabled = enablePlugin("com.example.slot", ["player.control", "storage"]);
  expect(enabled.ok).toBe(true);
  expect(findPlugin("com.example.slot")!.enabled).toBe(true);
  expect(activeSlotPlugins("home.picks").map((p) => p.manifest.id)).toContain("com.example.slot");
  expect(pluginDisplayStatus(findPlugin("com.example.slot")!)).toBe("running");

  const revoked = togglePermission("com.example.slot", "player.control");
  expect(revoked.ok).toBe(true);
  expect(revoked.message).toBe("已撤销 player.control");
  expect(findPlugin("com.example.slot")!.grantedPermissions).toEqual(["storage"]);
  expect(activeSlotPlugins("home.picks").some((p) => p.manifest.id === "com.example.slot")).toBe(false);
  expect(setPermissionGranted("com.example.slot", "unknown.perm", true).ok).toBe(false);

  const disabled = disablePlugin("com.example.slot");
  expect(disabled.ok).toBe(true);
  expect(findPlugin("com.example.slot")!.enabled).toBe(false);
  expect(findPlugin("com.example.slot")!.grantedPermissions).toEqual(["storage"]);
  const reenable = enablePlugin("com.example.slot");
  expect(reenable.ok).toBe(false);
  expect(reenable.missing).toEqual(["player.control"]);
  expect(enablePlugin("com.example.slot", ["storage", "player.control"]).ok).toBe(true);
  expect(enablePlugin("com.example.slot", ["storage", "player.control"]).ok).toBe(true);

  const builtinToggle = disablePlugin("myt.deep-night-radio");
  expect(builtinToggle.ok).toBe(true);
  expect(activeSlotPlugins("home.picks").some((p) => p.manifest.id === "myt.deep-night-radio")).toBe(false);
  // 内置插件的授权保留，重新启用无需再次确认
  expect(enablePlugin("myt.deep-night-radio").ok).toBe(true);
});

test("update keeps grants, requires reconfirmation for new permissions, rejects downgrade", () => {
  reset();
  installManifestJson(JSON.stringify(SLOT_MANIFEST));
  expect(enablePlugin("com.example.slot", ["player.control", "storage"]).ok).toBe(true);

  const newer = {
    ...SLOT_MANIFEST,
    version: "1.1",
    permissions: ["storage"],
  };
  const updated = installManifestJson(JSON.stringify(newer));
  expect(updated.ok).toBe(true);
  expect(updated.message).toBe("已更新「示例插槽」");
  let plugin = findPlugin("com.example.slot")!;
  expect(plugin.manifest.version).toBe("1.1.0");
  expect(plugin.grantedPermissions).toEqual(["storage"]);
  expect(plugin.enabled).toBe(true);

  const added = {
    ...SLOT_MANIFEST,
    version: "1.2.0",
    permissions: ["storage", "commands"],
  };
  const updated2 = installManifestJson(JSON.stringify(added));
  expect(updated2.ok).toBe(true);
  expect(updated2.message).toContain("新增权限需重新确认");
  plugin = findPlugin("com.example.slot")!;
  expect(plugin.enabled).toBe(false);
  expect(plugin.grantedPermissions).toEqual(["storage"]);

  const older = installManifestJson(JSON.stringify({ ...SLOT_MANIFEST, version: "0.9.0" }));
  expect(older.ok).toBe(false);
  expect(older.message).toContain("已安装更高版本");

  const builtinClash = installManifestJson(JSON.stringify({ ...SLOT_MANIFEST, id: "myt.deep-night-radio" }));
  expect(builtinClash.ok).toBe(false);
  expect(builtinClash.message).toBe("不能覆盖内置插件");
});

test("remove builtin vs local and runtime fallback for quickjs", () => {
  reset();
  expect(removePlugin("myt.deep-night-radio").message).toBe("内置插件不可移除");
  expect(removePlugin("missing.id").ok).toBe(false);

  installManifestJson(JSON.stringify(SLOT_MANIFEST));
  expect(plugins().some((p) => p.manifest.id === "com.example.slot")).toBe(true);
  const removed = removePlugin("com.example.slot");
  expect(removed.ok).toBe(true);
  expect(removed.message).toBe("已移除「示例插槽」");
  expect(plugins().some((p) => p.manifest.id === "com.example.slot")).toBe(false);

  const quick = installManifestJson(JSON.stringify(quickjsSourceManifest()));
  expect(quick.ok).toBe(true);
  const musicHome = findPlugin("music-home")!;
  expect(pluginDisplayStatus(musicHome)).toBe("needs-runtime");
  const enableResult = setPluginEnabled("music-home", true);
  expect(enableResult.ok).toBe(false);
  expect(enableResult.code).toBe("RUNTIME_UNAVAILABLE");
  expect(enableResult.message).toBe("需 QuickJS 运行时");
  expect(setPermissionGranted("music-home", "audio.music", true).ok).toBe(true);
  expect(setPermissionGranted("music-home", "network.http", true).ok).toBe(true);
  expect(setPermissionGranted("music-home", "storage", true).ok).toBe(true);
  expect(setPluginEnabled("music-home", true, ["audio.music", "network.http", "storage", "credentials"]).ok).toBe(false);
  expect(pluginTrustPolicy().requireSignature).toBe(false);
});

test("injected QuickJS runtime activates plugins and serves provider calls", async () => {
  reset();
  const calls: string[] = [];
  const fake: PluginRuntime = {
    kind: "quickjs",
    available: true,
    activate(plugin) {
      calls.push(`activate:${plugin.manifest.id}`);
    },
    deactivate(id) {
      calls.push(`deactivate:${id}`);
    },
    async invoke(pluginId, method, params) {
      calls.push(`invoke:${pluginId}:${method}`);
      if (method === "media.home.accounts") {
        return {
          accounts: [
            { provider: "netease", label: "", loggedIn: true, uid: "42", nickname: "听友", avatarUrl: "https://example.test/a.jpg" },
          ],
        };
      }
      return { params };
    },
  };
  registerQuickJsRuntime(fake);
  installManifestJson(JSON.stringify(quickjsMediaManifest("com.example.native")));
  expect(enablePlugin("com.example.native", ["audio.music", "network.http", "storage", "credentials"]).ok).toBe(true);
  expect(calls).toContain("activate:com.example.native");
  expect(mediaHomeAvailable()).toBe(true);
  const accounts = await getMediaAccounts();
  expect(accounts.length).toBe(1);
  expect(accounts[0].label).toBe("网易云音乐");
  expect(accounts[0].loggedIn).toBe(true);
  expect(calls).toContain("invoke:com.example.native:media.home.accounts");
  const disabled = disablePlugin("com.example.native");
  expect(disabled.ok).toBe(true);
  expect(calls).toContain("deactivate:com.example.native");
  expect(mediaHomeAvailable()).toBe(false);
  expect(await asyncErrorText(() => getMediaAccounts())).toContain("音乐首页插件未启用");
});

test("declarative audio source search/detail/stream with permission revocation", async () => {
  reset();
  expect(installManifestJson(JSON.stringify(AUDIO_MANIFEST)).ok).toBe(true);
  const id = "com.example.audio";
  expect(await asyncErrorText(() => searchSource(id, "jazz"))).toContain("未启用");
  expect(enablePlugin(id, ["network.http", "audio.music"]).ok).toBe(true);

  const seen: string[] = [];
  const fakeFetch = async (url: string) => {
    seen.push(url);
    if (url.includes("/search")) {
      return {
        items: [
          { id: "w1", title: "Work One", artist: "Artist", cover: "https://img.test/1.jpg", stream: "https://cdn.test/1.mp3", kind: "track" },
          { id: "w2", title: "Ignored", kind: "album" },
          { id: "w1", title: "Duplicate", kind: "track" },
        ],
      };
    }
    return { tracks: [{ id: "t1", title: "Track One", stream: "https://cdn.test/t1.mp3", duration: "125" }] };
  };
  const works = await searchSource(id, "jazz night", {}, fakeFetch);
  expect(seen[0]).toBe("https://example.test/search?q=jazz%20night");
  expect(works.length).toBe(1);
  expect(works[0].id).toBe("w1");
  expect(works[0].title).toBe("Work One");

  const tracks = await getSourceTracks(id, works[0], fakeFetch);
  expect(seen[1]).toBe("https://example.test/detail?id=w1");
  expect(tracks.length).toBe(1);
  expect(tracks[0].stream).toBe("https://cdn.test/t1.mp3");
  expect(tracks[0].durationSeconds).toBe(125);

  const resolved = await resolveSourceStream({ ...tracks[0], pluginId: id });
  expect(resolved.pluginId).toBe(id);
  expect(resolved.url).toBe("https://cdn.test/t1.mp3");
  // 未显式指定 pluginId 时从已启用的声明式音源中选择
  const auto = await resolveSourceStream(tracks[0]);
  expect(auto.pluginId).toBe(id);

  const insecure = await asyncErrorText(() =>
    resolveSourceStream({ pluginId: id, stream: "http://cdn.test/t1.mp3" }),
  );
  expect(insecure).toContain("必须使用 HTTPS");
  const empty = await asyncErrorText(() => resolveSourceStream({ pluginId: id }));
  expect(empty).toContain("没有返回可播放地址");

  expect(setPermissionGranted(id, "network.http", false).ok).toBe(true);
  expect(await asyncErrorText(() => searchSource(id, "jazz"))).toContain("network.http");
  expect(await asyncErrorText(() => resolveSourceStream(tracks[0], "standard", id))).toContain("network.http");

  expect(setPermissionGranted(id, "network.http", true).ok).toBe(true);
  expect(setPermissionGranted(id, "audio.music", false).ok).toBe(true);
  expect(await asyncErrorText(() => resolveSourceStream(tracks[0], "standard", id))).toContain("audio.music");
  expect(disablePlugin(id).ok).toBe(true);
  expect(await asyncErrorText(() => searchSource(id, "jazz"))).toContain("未启用");
});

test("declarative fetch enforces https, status, size and json", async () => {
  reset();
  expect(await asyncErrorText(() => fetchJsonFromUrl("http://example.test/a"))).toContain("HTTPS");
  const okFetch = async () => ({ ok: true, status: 200, url: "https://example.test/a", text: async () => '{"ok":1}' });
  const parsed: any = await fetchJsonFromUrl("https://example.test/a", okFetch);
  expect(parsed.ok).toBe(1);
  const badStatus = async () => ({ ok: false, status: 503, text: async () => "down" });
  expect(await asyncErrorText(() => fetchJsonFromUrl("https://example.test/a", badStatus))).toContain("HTTP 503");
  const httpRedirect = async () => ({ ok: true, status: 200, url: "http://insecure.test/a", text: async () => "{}" });
  expect(await asyncErrorText(() => fetchJsonFromUrl("https://example.test/a", httpRedirect))).toContain("重定向");
  const huge = async () => ({ ok: true, status: 200, text: async () => "x".repeat(2 * 1024 * 1024 + 10) });
  expect(await asyncErrorText(() => fetchJsonFromUrl("https://example.test/a", huge))).toContain("2 MB");
  const notJson = async () => ({ ok: true, status: 200, text: async () => "<html>" });
  expect(await asyncErrorText(() => fetchJsonFromUrl("https://example.test/a", notJson))).toContain("JSON");
  const boom = async () => {
    throw new Error("dns failed");
  };
  expect(await asyncErrorText(() => fetchJsonFromUrl("https://example.test/a", boom))).toContain("dns failed");
});

test("media.home provider contract adapters and permission revocation", async () => {
  reset();
  const id = "com.example.media";
  expect(installManifestJson(JSON.stringify(quickjsMediaManifest(id))).ok).toBe(true);
  expect(mediaHomeAvailable()).toBe(false);
  expect(await asyncErrorText(() => getMediaAccounts())).toContain("音乐首页插件未启用");

  const host = createPluginHostApi(id);
  let streamImpl: (track: any, quality: string) => any = (_track: any, _quality: string) => ({ url: "https://cdn.test/stream.mp3", mime: "audio/mpeg", quality: "standard" });
  host.sources.register({
    async getStream(track: any, quality: string) {
      return streamImpl(track, quality);
    },
    async search(query: string, options: any) {
      return { items: [{ id: `w:${query}`, title: `Work ${query}`, artist: "A", album: "B", cover: "https://img.test/w.jpg", stream: "" }] };
    },
    async getTracks(workId: string) {
      return { items: [{ id: `${workId}/t1`, title: "T1", stream: "https://cdn.test/t1.mp3", duration_seconds: 30 }] };
    },
  });
  host.providers.register("media.home", {
    async accounts() {
      return {
        accounts: [
          { provider: "netease", label: "", loggedIn: true, uid: "42", nickname: "听友", avatarUrl: "https://example.test/a.jpg" },
          { provider: "", label: "bad" },
        ],
      };
    },
    async loginQr(payload: any) {
      return { provider: payload.provider, kind: "image", url: "https://qr.test/1", key: "k1", tip: "扫码" };
    },
    async loginPoll(payload: any) {
      return { state: "confirmed", message: "ok", account: { provider: payload.provider, label: "QQ 音乐", loggedIn: true, uid: "7" } };
    },
    async logout() {
      return {};
    },
    async playlists(payload: any) {
      return { items: [{ id: "p1", provider: payload.provider, name: "歌单", coverUrl: "https://img.test/p.jpg", trackCount: 12, creator: "me" }, { id: "" }] };
    },
    async recommended(payload: any) {
      return { items: [{ id: "r1", provider: payload.provider, name: "推荐" }] };
    },
    async playlistTracks(payload: any) {
      return { items: [{ id: "t1", source: "wy", provider: payload.provider, info: { id: "t1" }, title: "曲目", artist: "歌手", album: "专辑", coverUrl: "https://img.test/c.jpg", duration: 180 }] };
    },
    async search(payload: any) {
      if (payload.query === "fail") throw new Error("[plugin_error] plugin call `media.home.search` failed: 网络超时\n at x");
      return {
        provider: payload.provider,
        items: [
          { id: "wy:1", source: "wy", provider: payload.provider, info: { n: 1 }, title: "曲", artist: "唱", album: "专", coverUrl: "c", duration: 100 },
          { id: "bad", source: "", title: "skip" },
        ],
        artists: [{ provider: payload.provider, id: "a1", name: "歌手", avatarUrl: "https://img.test/a.jpg" }],
        albums: [{ provider: payload.provider, id: "al1", name: "专辑", coverUrl: "https://img.test/al.jpg", artist: "歌手" }],
      };
    },
    async artistTracks(payload: any) {
      return { provider: payload.provider, items: [{ id: "t2", source: "wy", provider: payload.provider, title: "歌手曲", duration: "200" }] };
    },
    async albumTracks(payload: any) {
      return { provider: payload.provider, items: [{ id: "t3", source: "tx", provider: payload.provider, title: "专辑曲" }] };
    },
    async lyrics() {
      return { lyrics: "[00:00]歌词", translation: "trans" };
    },
  });
  expect(enablePlugin(id, ["audio.music", "network.http", "storage", "credentials"]).ok).toBe(true);
  expect(mediaHomeAvailable()).toBe(true);
  const accounts = await getMediaAccounts();
  expect(accounts.length).toBe(1);
  expect(accounts[0].label).toBe("网易云音乐");

  const qr = await getMediaLoginQr("netease");
  expect(qr.provider).toBe("netease");
  expect(qr.url).toBe("https://qr.test/1");
  const poll = await pollMediaLogin("qq", "k1");
  expect(poll.state).toBe("confirmed");
  expect(poll.account!.label).toBe("QQ 音乐");
  expect((await mediaHome.playlists("netease"))[0].trackCount).toBe(12);
  expect((await mediaHome.recommended("netease"))[0].name).toBe("推荐");
  const playlistTracks = await getMediaPlaylistTracks("netease", "p1");
  expect(playlistTracks[0].coverUrl).toBe("https://img.test/c.jpg");
  expect(playlistTracks[0].duration).toBe(180);

  const result = await searchMedia("all", "jazz");
  expect(result.provider).toBe("all");
  expect(result.items.length).toBe(1);
  expect(result.items[0].source).toBe("wy");
  expect(result.artists[0].name).toBe("歌手");
  expect(result.albums[0].name).toBe("专辑");
  expect((await getMediaArtistTracks("netease", "a1"))[0].duration).toBe(200);
  expect((await getMediaAlbumTracks("qq", "al1"))[0].source).toBe("tx");
  expect(await getMediaLyrics(result.items[0])).toBe("[00:00]歌词");

  const cleaned = await asyncErrorText(() => searchMedia("all", "fail"));
  expect(cleaned).toBe("网络超时");
  expect(await asyncErrorText(() => searchMedia("all", "fail"))).not.toContain("plugin_error");

  const stream = await resolveMediaStream(result.items[0]);
  expect(stream.pluginId).toBe(id);
  expect(stream.url).toBe("https://cdn.test/stream.mp3");
  expect(stream.mime).toBe("audio/mpeg");

  streamImpl = () => ({ url: "http://cdn.test/insecure.mp3", quality: "standard" });
  expect(await asyncErrorText(() => resolveMediaStream(result.items[0]))).toContain("必须使用 HTTPS");
  streamImpl = () => ({ url: "" });
  expect(await asyncErrorText(() => resolveMediaStream(result.items[0]))).toContain("没有返回可播放地址");

  // 脚本音源接口（QuickJS sources.register）经由宿主桥可用
  const works = await searchSource(id, "lofi", {});
  expect(works[0].id).toBe("w:lofi");
  const tracks = await getSourceTracks(id, works[0]);
  expect(tracks[0].stream).toBe("https://cdn.test/t1.mp3");
  expect(tracks[0].durationSeconds).toBe(30);

  // 权限撤销后 provider 与取链都被拒绝
  expect(setPermissionGranted(id, "audio.music", false).ok).toBe(true);
  expect(mediaHomeAvailable()).toBe(false);
  expect(await asyncErrorText(() => getMediaAccounts())).toContain("audio.music");
  expect(await asyncErrorText(() => resolveMediaStream(result.items[0]))).toContain("audio.music");
  expect(setPermissionGranted(id, "audio.music", true).ok).toBe(true);
  expect(setPermissionGranted(id, "network.http", false).ok).toBe(true);
  expect(await asyncErrorText(() => searchMedia("all", "jazz"))).toContain("network.http");
  expect(await asyncErrorText(() => resolveMediaStream(result.items[0]))).toContain("network.http");

  // 角色校验
  expect(() => registerProviderImplementation(id, "media.unknown", {})).toThrow();
  expect(errorText(() => host.providers.register("media.unknown", {}))).toContain("未声明提供者角色");
  expect(setPermissionGranted(id, "network.http", true).ok).toBe(true);
  expect(errorText(() => host.authorize("audio.music"))).toBe("");
  expect(setPermissionGranted(id, "audio.music", false).ok).toBe(true);
  expect(errorText(() => host.authorize("audio.music"))).toContain("未授予权限");
  expect(disablePlugin(id).ok).toBe(true);
  expect(errorText(() => host.authorize("network.http"))).toContain("未启用");
});

test("quickjs provider without implementation or runtime reports unavailable", async () => {
  reset();
  const id = "com.example.media";
  const fake: PluginRuntime = {
    kind: "quickjs",
    available: true,
    activate() {},
    deactivate() {},
    async invoke() {
      return {};
    },
  };
  registerQuickJsRuntime(fake);
  installManifestJson(JSON.stringify(quickjsMediaManifest(id)));
  expect(enablePlugin(id, ["audio.music", "network.http", "storage", "credentials"]).ok).toBe(true);
  // 运行时下线后插件保持启用但不可调用
  registerQuickJsRuntime(null);
  expect(mediaHomeAvailable()).toBe(false);
  expect(await asyncErrorText(() => getMediaAccounts())).toContain("需 QuickJS 运行时");
  expect(await asyncErrorText(() => invokeProvider(id, "media.home", "accounts", {}))).toContain("需 QuickJS 运行时");
});

test("local import supports .zip / JSON / LX .js and signature policy", async () => {
  reset();
  const manifestText = JSON.stringify(SLOT_MANIFEST);
  const zip = makeZip([
    { name: "manifest.json", content: utf8Encode(manifestText) },
    { name: "data.txt", content: utf8Encode("hello plugin zip deflate 12345") },
  ]);
  const zipRes = await importPluginBytes("demo.zip", zip);
  expect(zipRes.ok).toBe(true);
  expect(zipRes.message).toBe("已安装「示例插槽」");
  const record = findPlugin("com.example.slot")!;
  expect(record.source).toBe("local");
  expect(record.signature!.state).toBe("unsigned");
  expect(record.files!["manifest.json"]).toBe(bytesToBase64(utf8Encode(manifestText)));
  expect(record.files!["data.txt"]).toBe(bytesToBase64(utf8Encode("hello plugin zip deflate 12345")));

  const jsonRes = await importPluginBytes("other.json", utf8Encode(JSON.stringify({ ...AUDIO_MANIFEST, id: "com.example.json" })));
  expect(jsonRes.ok).toBe(true);
  expect(jsonRes.message).toBe("已安装「示例音源」");

  const lxSource = utf8Encode("/*\n * @name 洛雪测试源\n * @version 2.0.0\n * @author 社区作者\n */\nexport default {};");
  const lxRes = await importPluginBytes("my-source.js", lxSource);
  expect(lxRes.ok).toBe(true);
  const lx = plugins().find((p) => p.manifest.compatibility.lx)!;
  expect(lx.manifest.runtime).toBe("quickjs");
  expect(lx.manifest.name).toBe("洛雪测试源");
  expect(lx.manifest.version).toBe("2.0.0");
  expect(lx.manifest.provides).toEqual([]);
  expect(lx.files!["main.js"]).toBe(bytesToBase64(lxSource));
  expect(lxRes.message).toContain("已安装");
  const lxAgain = await importPluginBytes("my-source.js", lxSource);
  expect(lxAgain.ok).toBe(true);
  expect(plugins().filter((p) => p.manifest.compatibility.lx).length).toBe(1);

  const badExt = await importPluginBytes("notes.txt", utf8Encode("hello"));
  expect(badExt.ok).toBe(false);
  expect(badExt.message).toContain("不支持的插件文件");
  const badJson = await importPluginBytes("bad.json", utf8Encode("{oops"));
  expect(badJson.ok).toBe(false);
  expect(badJson.message).toContain("JSON");
  const badManifest = await importPluginBytes("bad.json", utf8Encode(JSON.stringify({ ...SLOT_MANIFEST, id: "X" })));
  expect(badManifest.ok).toBe(false);
  expect(badManifest.pluginId).toBeUndefined();
  const badZip = await importPluginBytes("empty.zip", new Uint8Array([0x50, 0x4b, 3, 4, 1, 2, 3]));
  expect(badZip.ok).toBe(false);

  // 签名策略：要求签名后 JSON 与未签名 zip 被拒
  expect(setRequireSignature(true).ok).toBe(true);
  const jsonBlocked = await importPluginBytes("other2.json", utf8Encode(JSON.stringify({ ...AUDIO_MANIFEST, id: "com.example.json2" })));
  expect(jsonBlocked.ok).toBe(false);
  expect(jsonBlocked.code).toBe("SIGNATURE_REQUIRED");
  const lxBlocked = await importPluginBytes("blocked-source.js", lxSource);
  expect(lxBlocked.ok).toBe(false);
  expect(lxBlocked.code).toBe("SIGNATURE_REQUIRED");
  const zipBlocked = await importPluginBytes("unsigned.zip", zip);
  expect(zipBlocked.ok).toBe(false);
  expect(zipBlocked.message).toContain("未签名");

  // 生成 Ed25519 密钥并签名 zip 包
  const kp: any = await crypto.subtle.generateKey({ name: "Ed25519" } as any, true, ["sign", "verify"]);
  const publicBytes = new Uint8Array(await crypto.subtle.exportKey("raw", kp.publicKey));
  const publicHex = Array.from(publicBytes).map((b) => b.toString(16).padStart(2, "0")).join("");
  expect(addTrustedPublicKey("0x" + publicHex.toUpperCase()).ok).toBe(true);
  expect(addTrustedPublicKey("abcd").ok).toBe(false);
  const filesForSign: Record<string, Uint8Array> = {
    "manifest.json": utf8Encode(JSON.stringify({ ...SLOT_MANIFEST, id: "com.example.signed" })),
  };
  const digest = await packageDigest(filesForSign);
  const signature = new Uint8Array(
    await crypto.subtle.sign({ name: "Ed25519" } as any, kp.privateKey, digest.slice().buffer as ArrayBuffer),
  );
  const sigFile = utf8Encode(
    JSON.stringify({ algorithm: "ed25519", keyId: "publisher", publicKey: publicHex, signature: encodeHex(signature) }),
  );
  const signedZip = makeZip([
    { name: "manifest.json", content: filesForSign["manifest.json"] },
    { name: "signature.json", content: sigFile },
  ]);
  const signedRes = await importPluginBytes("signed.zip", signedZip);
  expect(signedRes.ok).toBe(true);
  expect(signedRes.message).toBe("已安装「示例插槽」");
  const signed = findPlugin("com.example.signed")!;
  expect(signed.signature!.state).toBe("trusted");
  expect(signed.signature!.publicKey).toBe(publicHex);
  expect(signed.signature!.keyId).toBe("publisher");

  // 篡改内容
  const tamperedZip = makeZip([
    { name: "manifest.json", content: utf8Encode(JSON.stringify({ ...SLOT_MANIFEST, id: "com.example.signed", name: "被篡改" })) },
    { name: "signature.json", content: sigFile },
  ]);
  const tamperedRes = await importPluginBytes("tampered.zip", tamperedZip);
  expect(tamperedRes.ok).toBe(false);
  expect(tamperedRes.message).toContain("签名校验失败");

  // 未受信公钥
  const kp2: any = await crypto.subtle.generateKey({ name: "Ed25519" } as any, true, ["sign", "verify"]);
  const pub2 = Array.from(new Uint8Array(await crypto.subtle.exportKey("raw", kp2.publicKey)))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
  const manifest2 = utf8Encode(JSON.stringify({ ...SLOT_MANIFEST, id: "com.example.otherkey" }));
  const d2 = await packageDigest({ "manifest.json": manifest2 });
  const s2 = new Uint8Array(await crypto.subtle.sign({ name: "Ed25519" } as any, kp2.privateKey, d2.slice().buffer as ArrayBuffer));
  const untrustedZip = makeZip([
    { name: "manifest.json", content: manifest2 },
    { name: "signature.json", content: utf8Encode(JSON.stringify({ algorithm: "ed25519", publicKey: pub2, signature: encodeHex(s2) })) },
  ]);
  const untrustedRes = await importPluginBytes("untrusted.zip", untrustedZip);
  expect(untrustedRes.ok).toBe(false);
  expect(untrustedRes.message).toContain("不在宿主受信列表");
});

test("registry serialization and legacy state migration", () => {
  reset();
  installManifestJson(JSON.stringify(SLOT_MANIFEST));
  enablePlugin("com.example.slot", ["player.control", "storage"]);
  disablePlugin("myt.deep-night-radio");
  setPermissionGranted("myt.world-news", "player.control", false);
  const serialized = serializeRegistry();
  const parsed = parseRegistryJson(serialized)!;
  expect(parsed).not.toBeNull();
  const slot = parsed.plugins.find((p) => p.manifest.id === "com.example.slot")!;
  expect(slot.enabled).toBe(true);
  expect(slot.grantedPermissions).toEqual(["player.control", "storage"]);
  expect(slot.builtin).toBe(false);
  const night = parsed.plugins.find((p) => p.manifest.id === "myt.deep-night-radio")!;
  expect(night.enabled).toBe(false);
  expect(parsed.plugins.find((p) => p.manifest.id === "myt.world-news")!.grantedPermissions).toEqual([]);
  expect(parsed.plugins.length).toBe(4);
  expect(parseRegistryJson("{bad")).toBeNull();
  expect(parseRegistryJson(JSON.stringify({ schemaVersion: 99, plugins: [] }))).toBeNull();

  const legacy = migrateLegacyPlugins([
    { builtin: true, enabled: false, manifest: { ...SLOT_MANIFEST, id: "myt.deep-night-radio" } },
    {
      builtin: true,
      enabled: true,
      manifest: {
        manifestVersion: 1,
        id: "music-home",
        name: "音乐首页",
        version: "0.9.0",
        apiVersion: "1",
        runtime: "quickjs",
        entry: "main.mjs",
        permissions: ["audio.music", "network.http", "storage", "credentials"],
        provides: ["media.home"],
        compatibility: { minHostVersion: "0.1.0" },
      },
    },
    { builtin: false, enabled: true, manifest: SLOT_MANIFEST },
    { builtin: false, enabled: true, manifest: { id: "bad" } },
  ]);
  const migratedSlot = legacy.find((p) => p.manifest.id === "com.example.slot")!;
  expect(migratedSlot.enabled).toBe(true);
  expect(migratedSlot.grantedPermissions).toEqual(["player.control", "storage"]);
  expect(migratedSlot.source).toBe("legacy");
  expect(legacy.find((p) => p.manifest.id === "myt.deep-night-radio")!.enabled).toBe(false);
  // 缺失的内置插件会被补回，quickjs 插件迁移后保持禁用
  expect(legacy.filter((p) => p.builtin).length).toBe(3);
  expect(legacy.find((p) => p.manifest.id === "music-home")!.enabled).toBe(false);
});
