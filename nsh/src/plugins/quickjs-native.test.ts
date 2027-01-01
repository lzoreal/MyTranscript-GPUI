import { expect, test } from "nsh/test";
import { QuickJs } from "myt-core";
import { utf8Encode } from "./base64";
import {
  createNativeQuickJsRuntime,
  disablePlugin,
  enablePlugin,
  findPlugin,
  getMediaAccounts,
  getSourceTracks,
  hasProviderImplementation,
  hasSourceImplementation,
  importPluginBytes,
  installManifestJson,
  invokeProvider,
  mediaHomeAvailable,
  nativeQuickJsAvailable,
  pluginRuntimeErrors,
  registerNativeQuickJsRuntime,
  resetPluginPlatformForTest,
  resolveMediaStream,
  resolveSourceStream,
  searchMedia,
  searchSource,
  setPermissionGranted,
} from "./index";

const MEDIA_ID = "local.qjs.media";
const MEDIA_PERMS = ["audio.music", "network.http", "storage"];

function makeZip(entries: Array<{ name: string; content: Uint8Array }>): Uint8Array {
  const u16 = (value: number) => [value & 0xff, (value >> 8) & 0xff];
  const u32 = (value: number) => [value & 0xff, (value >> 8) & 0xff, (value >> 16) & 0xff, (value >>> 24) & 0xff];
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

function quickjsManifest(overrides: Record<string, unknown> = {}) {
  return {
    manifestVersion: 1,
    id: MEDIA_ID,
    name: "原生 QuickJS 媒体",
    version: "1.0.0",
    apiVersion: "1",
    runtime: "quickjs",
    entry: "main.mjs",
    permissions: MEDIA_PERMS,
    provides: ["media.home"],
    ...overrides,
  };
}

async function zipPlugin(manifest: Record<string, unknown>, files: Record<string, string>): Promise<string> {
  const entries = [{ name: "manifest.json", content: utf8Encode(JSON.stringify(manifest)) }];
  for (const [name, content] of Object.entries(files)) entries.push({ name, content: utf8Encode(content) });
  const installed = await importPluginBytes(`${String(manifest.id)}.zip`, makeZip(entries));
  expect(installed.ok).toBe(true);
  return String(manifest.id);
}

async function asyncErrorText(fn: () => Promise<unknown>): Promise<string> {
  try {
    await fn();
  } catch (err) {
    return err instanceof Error ? err.message : String(err);
  }
  return "";
}

const MAIN_SOURCE = `
import { providers, sources, authorize } from "mytranscript";
import { decorate } from "./lib/meta.mjs";

const state = { closed: false };

export default {
  activate(api) {
    api.authorize("audio.music");
    api.providers.register("media.home", {
      async accounts() {
        return {
          accounts: [
            { provider: "netease", label: "", loggedIn: true, uid: "42", nickname: "QuickJS", avatarUrl: "https://example.test/a.jpg" },
          ],
        };
      },
      async search(payload) {
        return {
          provider: payload.provider,
          items: [
            {
              id: "qjs:" + payload.query,
              title: decorate(payload.query),
              artist: "QuickJS",
              album: "原生引擎",
              source: "local",
              coverUrl: "https://example.test/c.jpg",
              duration: 188,
              provider: payload.provider,
            },
          ],
          artists: [],
          albums: [],
        };
      },
      async storageCheck(payload) {
        authorize("storage");
        return { note: payload && payload.note ? payload.note : "" };
      },
      async explode() {
        throw new Error("方法内故意抛错");
      },
    });
    api.sources.register({
      async search(query) {
        return [{ id: "w:" + query, title: decorate(String(query)), artist: "QuickJS", cover: "https://example.test/w.jpg" }];
      },
      async getTracks(workId) {
        return [{ id: "t1", title: "曲目 " + workId, artist: "QuickJS", stream: "https://cdn.test/t1.mp3", durationSeconds: 42 }];
      },
      async getStream(track, quality) {
        return { url: "https://cdn.test/" + (quality || "standard") + "/" + track.id + ".mp3", quality: quality || "standard", mime: "audio/mpeg" };
      },
    });
  },
  deactivate() {
    state.closed = true;
  },
};
`;

const META_SOURCE = `
export function decorate(text) {
  return "[qjs] " + String(text);
}
`;

test("desktop myt-core ships the native QuickJS runtime", () => {
  expect(nativeQuickJsAvailable()).toBe(true);
  expect(QuickJs.available()).toBe(true);
  resetPluginPlatformForTest();
  expect(createNativeQuickJsRuntime()).not.toBeNull();
  expect(registerNativeQuickJsRuntime()).toBe(true);
});

test("local QuickJS zip plugin activates, serves media.home.search and sources.getStream, and rejects revoked grants", async () => {
  resetPluginPlatformForTest();
  expect(registerNativeQuickJsRuntime()).toBe(true);
  const id = await zipPlugin(quickjsManifest(), { "main.mjs": MAIN_SOURCE, "lib/meta.mjs": META_SOURCE });
  expect(id).toBe(MEDIA_ID);
  const record = findPlugin(MEDIA_ID)!;
  expect(record.enabled).toBe(false);
  expect(typeof record.files?.["main.mjs"]).toBe("string");
  expect(typeof record.files?.["lib/meta.mjs"]).toBe("string");

  expect(enablePlugin(MEDIA_ID, MEDIA_PERMS).ok).toBe(true);
  expect(findPlugin(MEDIA_ID)!.enabled).toBe(true);
  expect(QuickJs.isActive(MEDIA_ID)).toBe(true);
  expect(pluginRuntimeErrors()[MEDIA_ID]).toBeUndefined();
  expect(mediaHomeAvailable()).toBe(true);
  expect(hasProviderImplementation(MEDIA_ID, "media.home")).toBe(true);
  expect(hasSourceImplementation(MEDIA_ID)).toBe(true);

  const accounts = await getMediaAccounts();
  expect(accounts.length).toBe(1);
  expect(accounts[0].provider).toBe("netease");
  expect(accounts[0].label).toBe("网易云音乐");
  expect(accounts[0].nickname).toBe("QuickJS");

  const result = await searchMedia("local", "夜航");
  expect(result.items.length).toBe(1);
  expect(result.items[0].id).toBe("qjs:夜航");
  expect(result.items[0].title).toBe("[qjs] 夜航");
  expect(result.items[0].artist).toBe("QuickJS");
  expect(result.items[0].source).toBe("local");
  expect(result.items[0].duration).toBe(188);

  const stream = await resolveMediaStream(result.items[0], "high");
  expect(stream.pluginId).toBe(MEDIA_ID);
  expect(stream.url).toBe("https://cdn.test/high/qjs:夜航.mp3");
  expect(stream.quality).toBe("high");
  expect(stream.mime).toBe("audio/mpeg");

  const works = await searchSource(MEDIA_ID, "lofi");
  expect(works.length).toBe(1);
  expect(works[0].id).toBe("w:lofi");
  expect(works[0].title).toBe("[qjs] lofi");
  const tracks = await getSourceTracks(MEDIA_ID, works[0]);
  expect(tracks.length).toBe(1);
  expect(tracks[0].id).toBe("t1");
  expect(tracks[0].stream).toBe("https://cdn.test/t1.mp3");
  expect(tracks[0].durationSeconds).toBe(42);
  const sourceStream = await resolveSourceStream({ ...tracks[0], pluginId: MEDIA_ID }, "lossless");
  expect(sourceStream.url).toBe("https://cdn.test/lossless/t1.mp3");
  expect(sourceStream.quality).toBe("lossless");

  // 脚本内 authorize 依据宿主同步的授权集合放行/拒绝。
  expect(await invokeProvider(MEDIA_ID, "media.home", "storageCheck", { note: "ok" })).toEqual({ note: "ok" });

  // 撤销 audio.music：media.home 与取链都被宿主权限检查拒绝。
  expect(setPermissionGranted(MEDIA_ID, "audio.music", false).ok).toBe(true);
  expect(mediaHomeAvailable()).toBe(false);
  expect(await asyncErrorText(() => searchMedia("local", "x"))).toContain("audio.music");
  expect(await asyncErrorText(() => resolveMediaStream(result.items[0]))).toContain("audio.music");
  expect(setPermissionGranted(MEDIA_ID, "audio.music", true).ok).toBe(true);
  expect(mediaHomeAvailable()).toBe(true);

  // 撤销 network.http：清单声明了网络权限时 provider 与脚本音源都拒绝。
  expect(setPermissionGranted(MEDIA_ID, "network.http", false).ok).toBe(true);
  expect(await asyncErrorText(() => searchMedia("local", "x"))).toContain("network.http");
  expect(await asyncErrorText(() => resolveSourceStream({ ...tracks[0], pluginId: MEDIA_ID }))).toContain("network.http");
  expect(setPermissionGranted(MEDIA_ID, "network.http", true).ok).toBe(true);

  // 撤销 storage：宿主前置检查放行，但脚本内 authorize("storage") 必须立即拒绝（授权同步到 QuickJS）。
  expect(await invokeProvider(MEDIA_ID, "media.home", "storageCheck", { note: "again" })).toEqual({ note: "again" });
  expect(setPermissionGranted(MEDIA_ID, "storage", false).ok).toBe(true);
  expect(await asyncErrorText(() => invokeProvider(MEDIA_ID, "media.home", "storageCheck", { note: "no" }))).toContain("storage");
  expect((await getMediaAccounts())[0].nickname).toBe("QuickJS");

  // 方法内抛错：可读错误回传，插件保持启用，后续调用不受影响。
  const thrown = await asyncErrorText(() => invokeProvider(MEDIA_ID, "media.home", "explode", {}));
  expect(thrown).toContain("方法内故意抛错");
  expect(findPlugin(MEDIA_ID)!.enabled).toBe(true);
  expect((await getMediaAccounts())[0].nickname).toBe("QuickJS");

  // 停用会释放 QuickJS 实例与宿主桥实现；重新启用得到全新实例。
  expect(disablePlugin(MEDIA_ID).ok).toBe(true);
  expect(QuickJs.isActive(MEDIA_ID)).toBe(false);
  expect(hasProviderImplementation(MEDIA_ID, "media.home")).toBe(false);
  expect(hasSourceImplementation(MEDIA_ID)).toBe(false);
  expect(await asyncErrorText(() => searchMedia("local", "x"))).toContain("音乐首页插件未启用");
  expect(enablePlugin(MEDIA_ID, MEDIA_PERMS).ok).toBe(true);
  expect((await getMediaAccounts())[0].nickname).toBe("QuickJS");
  expect(disablePlugin(MEDIA_ID).ok).toBe(true);
});

test("broken QuickJS plugins fail cleanly at activation or call time without crashing the host", async () => {
  resetPluginPlatformForTest();
  expect(registerNativeQuickJsRuntime({ timeoutMs: 150 })).toBe(true);

  // 入口语法错误：激活失败 → 自动停用并记录可读错误。
  const syntaxId = await zipPlugin(quickjsManifest({ id: "local.qjs.syntax", name: "语法错误插件" }), {
    "main.mjs": "export default {",
  });
  enablePlugin(syntaxId, MEDIA_PERMS);
  expect(findPlugin(syntaxId)!.enabled).toBe(false);
  expect(QuickJs.isActive(syntaxId)).toBe(false);
  const syntaxError = pluginRuntimeErrors()[syntaxId] ?? "";
  expect(syntaxError.length).toBeGreaterThan(0);
  expect(syntaxError.length).toBeLessThanOrEqual(240);

  // 入口顶层抛错：错误消息原样回传，自动停用。
  const throwId = await zipPlugin(quickjsManifest({ id: "local.qjs.throw", name: "抛错插件" }), {
    "main.mjs": 'throw new Error("激活时故意抛错");',
  });
  enablePlugin(throwId, MEDIA_PERMS);
  expect(findPlugin(throwId)!.enabled).toBe(false);
  expect(pluginRuntimeErrors()[throwId]).toContain("激活时故意抛错");

  // 注册未声明的提供者角色：宿主 API 拒绝并让激活失败。
  const roleId = await zipPlugin(quickjsManifest({ id: "local.qjs.role", name: "越权角色插件" }), {
    "main.mjs": 'mytranscript.providers.register("media.unknown", {});',
  });
  enablePlugin(roleId, MEDIA_PERMS);
  expect(findPlugin(roleId)!.enabled).toBe(false);
  expect(pluginRuntimeErrors()[roleId]).toContain("media.unknown");

  // 入口死循环：中断器按超时终止激活，进程存活。
  const hangId = await zipPlugin(quickjsManifest({ id: "local.qjs.hang", name: "死循环插件" }), {
    "main.mjs": "while (true) {}",
  });
  enablePlugin(hangId, MEDIA_PERMS);
  expect(findPlugin(hangId)!.enabled).toBe(false);
  expect(pluginRuntimeErrors()[hangId]).toContain("超时");

  // 仅有清单、缺少入口脚本文件。
  const noFilesId = "local.qjs.nofiles";
  const noFiles = installManifestJson(
    JSON.stringify(quickjsManifest({ id: noFilesId, name: "缺入口插件", entry: "main.mjs" })),
  );
  expect(noFiles.ok).toBe(true);
  enablePlugin(noFilesId, MEDIA_PERMS);
  expect(findPlugin(noFilesId)!.enabled).toBe(false);
  expect(pluginRuntimeErrors()[noFilesId]).toContain("缺少入口脚本");

  // 方法死循环：调用按超时失败，错误可读；QuickJS 实例随后仍能继续服务调用。
  const timeoutId = await zipPlugin(
    quickjsManifest({ id: "local.qjs.timeout", name: "调用超时插件", permissions: ["audio.music"], entry: "main.js" }),
    {
      "main.js": `
        mytranscript.providers.register("media.home", {
          hang() { while (true) {} },
          ok() { return { alive: true }; },
        });
      `,
    },
  );
  expect(enablePlugin(timeoutId, ["audio.music"]).ok).toBe(true);
  expect(findPlugin(timeoutId)!.enabled).toBe(true);
  expect(await invokeProvider(timeoutId, "media.home", "ok", {})).toEqual({ alive: true });
  const timedOut = await asyncErrorText(() => invokeProvider(timeoutId, "media.home", "hang", {}));
  expect(timedOut).toContain("超时");
  expect(await invokeProvider(timeoutId, "media.home", "ok", {})).toEqual({ alive: true });
  expect(disablePlugin(timeoutId).ok).toBe(true);

  // 前面的失败插件没有影响宿主：重新启用正常插件仍可执行。
  const okId = await zipPlugin(quickjsManifest({ id: "local.qjs.ok", name: "正常插件", permissions: ["audio.music"] }), {
    "main.mjs": `
      mytranscript.authorize("audio.music");
      mytranscript.providers.register("media.home", {
        accounts() { return { accounts: [{ provider: "qq", loggedIn: false }] }; },
      });
    `,
  });
  expect(enablePlugin(okId, ["audio.music"]).ok).toBe(true);
  const accounts = await getMediaAccounts();
  expect(accounts.length).toBe(1);
  expect(accounts[0].provider).toBe("qq");
  expect(accounts[0].label).toBe("QQ 音乐");
  expect(disablePlugin(okId).ok).toBe(true);
});
