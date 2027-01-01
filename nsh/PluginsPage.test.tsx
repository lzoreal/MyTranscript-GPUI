import { expect, open, test } from "nsh/test";
import { utf8Encode } from "./src/plugins/base64";
import { buildLxScriptPlugin } from "./src/plugins/lx";

function u16(value: number): number[] {
  return [value & 0xff, (value >> 8) & 0xff];
}

function u32(value: number): number[] {
  return [value & 0xff, (value >> 8) & 0xff, (value >> 16) & 0xff, (value >>> 24) & 0xff];
}

function makeStoredZip(entries: { name: string; content: Uint8Array }[]): Uint8Array {
  const out: number[] = [];
  const central: number[] = [];
  for (const entry of entries) {
    const nameBytes = Array.from(utf8Encode(entry.name));
    const data = Array.from(entry.content);
    const localOffset = out.length;
    out.push(...u32(0x04034b50), ...u16(20), ...u16(0), ...u16(0), ...u16(0), ...u16(0), ...u32(0));
    out.push(...u32(data.length), ...u32(entry.content.length), ...u16(nameBytes.length), ...u16(0), ...nameBytes, ...data);
    central.push(
      ...u32(0x02014b50),
      ...u16(20),
      ...u16(20),
      ...u16(0),
      ...u16(0),
      ...u16(0),
      ...u16(0),
      ...u32(0),
      ...u32(data.length),
      ...u32(entry.content.length),
      ...u16(nameBytes.length),
      ...u16(0),
      ...u16(0),
      ...u16(0),
      ...u16(0),
      ...u32(0),
      ...u32(localOffset),
      ...nameBytes,
    );
  }
  const cdOffset = out.length;
  out.push(...central);
  out.push(...u32(0x06054b50), ...u16(0), ...u16(0), ...u16(entries.length), ...u16(entries.length), ...u32(central.length), ...u32(cdOffset), ...u16(0));
  return new Uint8Array(out);
}

const SLOT_PLUGIN_MANIFEST = {
  manifestVersion: 1,
  id: "local.slot-demo",
  name: "本地精选",
  version: "1.2",
  apiVersion: "1",
  runtime: "declarative",
  permissions: ["player.read", "player.control"],
  provides: ["home.picks"],
  declarative: { slot: "home.picks", title: "本地精选", limit: 2 },
  ui: { slots: [], overlays: [] },
  description: "本地导入的首页精选插槽",
};

async function openPlugins(storage?: Record<string, string>) {
  const app = await open("./App.tsx", storage ? { platform: "windows", storage } : { platform: "windows" });
  await app.press("id:nav-me");
  await app.waitFor("id:row-plugins");
  await app.press("id:row-plugins");
  await app.waitFor("id:plugin-row-myt.deep-night-radio");
  return app;
}

test("plugins page: import manifest JSON, permission confirmation and grant toggles", async () => {
  const app = await openPlugins();
  expect(app.texts("id:plugin-row-music-home").join(" ")).toContain("media.home");
  expect(app.texts("id:plugin-row-music-home").join(" ")).toContain("未启用 · quickjs");

  app.onPick(() => [{ name: "slot-demo.json", data: utf8Encode(JSON.stringify(SLOT_PLUGIN_MANIFEST)) }]);
  await app.press("id:plugin-import");
  await app.waitFor("id:plugin-row-local.slot-demo");
  expect(app.picks().length).toBe(1);
  expect(app.picks()[0].kind).toBe("files");
  expect(app.viewStyle("id:plugin-import-error")).toBeNull();

  const id = "local.slot-demo";
  expect(app.texts(`id:plugin-status-${id}`)[0]).toBe("未启用 · declarative");
  const rowText = app.texts(`id:plugin-row-${id}`).join(" ");
  expect(rowText).toContain("1.2.0");
  expect(rowText).toContain("控制播放");
  expect(rowText).toContain("高危");
  expect(app.texts(`id:plugin-signature-${id}`)[0]).toContain("未签名");

  const permRead = `id:plugin-perm-${id}-player.read`;
  const permControl = `id:plugin-perm-${id}-player.control`;
  expect(app.accessibility(permRead)?.checked).toBe("false");
  expect(app.accessibility(permControl)?.checked).toBe("false");
  await app.press(permRead);
  expect(app.accessibility(permRead)?.checked).toBe("true");
  await app.press(permRead);
  expect(app.accessibility(permRead)?.checked).toBe("false");

  // 启用前缺少授权：弹出逐项确认面板。
  await app.press(`id:plugin-switch-${id}`);
  await app.waitFor(`id:plugin-auth-dialog-${id}`);
  expect(app.texts(`id:plugin-status-${id}`)[0]).toBe("未启用 · declarative");
  await app.press(`id:plugin-auth-confirm-${id}`);
  await app.waitFor("id:plugin-auth-error");
  expect(app.texts("id:plugin-auth-error")[0]).toBe("请确认全部权限后再启用");

  const authRead = `id:plugin-auth-perm-${id}-player.read`;
  const authControl = `id:plugin-auth-perm-${id}-player.control`;
  expect(app.accessibility(authRead)?.checked).toBe("false");
  await app.press(authRead);
  expect(app.accessibility(authRead)?.checked).toBe("true");
  await app.press(`id:plugin-auth-confirm-${id}`);
  await app.waitFor("id:plugin-auth-error");
  expect(app.viewStyle(`id:plugin-auth-dialog-${id}`)).not.toBeNull();

  await app.press(authControl);
  expect(app.accessibility(authControl)?.checked).toBe("true");
  expect(app.viewStyle("id:plugin-auth-error")).toBeNull();
  await app.press(`id:plugin-auth-confirm-${id}`);
  await app.waitFor(`id:plugin-status-${id}`);
  await app.waitUntil(() => !app.shows(`id:plugin-auth-dialog-${id}`));
  expect(app.texts(`id:plugin-status-${id}`)[0]).toBe("运行中 · declarative");
  expect(app.accessibility(`id:plugin-switch-${id}`)?.checked).toBe("true");
  expect(app.accessibility(permRead)?.checked).toBe("true");
  expect(app.accessibility(permControl)?.checked).toBe("true");

  // 启用后声明式插槽出现在首页。
  await app.press("id:header-back");
  await app.press("id:nav-home");
  await app.waitFor(`id:plugin-slot-${id}`);
  expect(app.texts()).toContain("本地精选");

  // 撤销权限后保留启用状态，但依赖该权限的首页插槽不再生效。
  await app.press("id:nav-me");
  await app.waitFor("id:row-plugins");
  await app.press("id:row-plugins");
  await app.waitFor(`id:plugin-row-${id}`);
  await app.press(permControl);
  expect(app.accessibility(permControl)?.checked).toBe("false");
  await app.press("id:header-back");
  await app.press("id:nav-home");
  await app.waitFor("id:home-hero");
  expect(app.viewStyle(`id:plugin-slot-${id}`)).toBeNull();

  // 移除需要确认：取消保留，确认后消失。
  await app.press("id:nav-me");
  await app.waitFor("id:row-plugins");
  await app.press("id:row-plugins");
  await app.waitFor(`id:plugin-row-${id}`);
  await app.press(`id:plugin-remove-${id}`);
  await app.waitFor(`id:plugin-remove-dialog-${id}`);
  await app.press(`id:plugin-remove-cancel-${id}`);
  await app.waitUntil(() => !app.shows(`id:plugin-remove-dialog-${id}`));
  expect(app.viewStyle(`id:plugin-row-${id}`)).not.toBeNull();
  await app.press(`id:plugin-remove-${id}`);
  await app.waitFor(`id:plugin-remove-dialog-${id}`);
  await app.press(`id:plugin-remove-confirm-${id}`);
  await app.waitUntil(() => !app.shows(`id:plugin-row-${id}`));
  expect(app.viewStyle(`id:plugin-row-${id}`)).toBeNull();
});

test("plugins page: import zip package, persist registry across reopen and restore enabled state", async () => {
  const manifest = {
    manifestVersion: 1,
    id: "local.zip-demo",
    name: "邮报精选",
    version: "0.4.2",
    apiVersion: "1",
    runtime: "declarative",
    permissions: ["network.http"],
    provides: ["home.headlines"],
    declarative: { slot: "home.headlines", title: "邮报精选", limit: 3 },
    ui: { slots: [], overlays: [] },
    description: "本地 zip 插件包",
  };
  const zip = makeStoredZip([
    { name: "manifest.json", content: utf8Encode(JSON.stringify(manifest)) },
    { name: "README.txt", content: utf8Encode("local package asset") },
  ]);
  const app = await openPlugins();
  app.onPick(() => [{ name: "zip-demo.zip", data: zip }]);
  await app.press("id:plugin-import");
  await app.waitFor("id:plugin-row-local.zip-demo");
  const id = "local.zip-demo";
  expect(app.texts(`id:plugin-status-${id}`)[0]).toBe("未启用 · declarative");
  expect(app.texts(`id:plugin-signature-${id}`)[0]).toContain("未签名");
  expect(app.texts(`id:plugin-row-${id}`).join(" ")).toContain("0.4.2");

  await app.press(`id:plugin-switch-${id}`);
  await app.waitFor(`id:plugin-auth-dialog-${id}`);
  await app.press(`id:plugin-auth-perm-${id}-network.http`);
  await app.press(`id:plugin-auth-confirm-${id}`);
  await app.waitUntil(() => app.texts(`id:plugin-status-${id}`)[0] === "运行中 · declarative");

  await app.wait(120);
  const saved = app.storage()["myt.nsh.plugins.v1"];
  expect(saved).toBeTruthy();
  const parsed = JSON.parse(saved);
  expect(parsed.schemaVersion).toBe(1);
  expect(parsed.plugins.some((p: any) => p.manifest.id === id && p.enabled === true)).toBe(true);

  const app2 = await openPlugins({ "myt.nsh.plugins.v1": saved });
  await app2.waitFor(`id:plugin-row-${id}`);
  expect(app2.texts(`id:plugin-status-${id}`)[0]).toBe("运行中 · declarative");
  expect(app2.accessibility(`id:plugin-switch-${id}`)?.checked).toBe("true");
  expect(app2.accessibility(`id:plugin-perm-${id}-network.http`)?.checked).toBe("true");
  expect(app2.texts(`id:plugin-signature-${id}`)[0]).toContain("未签名");
});

test("plugins page: QuickJS zip plugin activates through permission confirmation and stays running after reopen", async () => {
  const manifest = {
    manifestVersion: 1,
    id: "local.qjs-ui",
    name: "原生脚本插件",
    version: "1.0.0",
    apiVersion: "1",
    runtime: "quickjs",
    entry: "main.mjs",
    permissions: ["audio.music"],
    provides: ["media.home"],
    description: "在 QuickJS 中执行的本地脚本插件",
  };
  const source = `
    mytranscript.authorize("audio.music");
    mytranscript.providers.register("media.home", {
      accounts() { return { accounts: [{ provider: "netease", loggedIn: false }] }; },
    });
  `;
  const zip = makeStoredZip([
    { name: "manifest.json", content: utf8Encode(JSON.stringify(manifest)) },
    { name: "main.mjs", content: utf8Encode(source) },
  ]);
  const app = await openPlugins();
  app.onPick(() => [{ name: "qjs-ui.zip", data: zip }]);
  await app.press("id:plugin-import");
  await app.waitFor("id:plugin-row-local.qjs-ui");
  const id = "local.qjs-ui";
  expect(app.texts(`id:plugin-status-${id}`)[0]).toBe("未启用 · quickjs");
  await app.press(`id:plugin-switch-${id}`);
  await app.waitFor(`id:plugin-auth-dialog-${id}`);
  await app.press(`id:plugin-auth-perm-${id}-audio.music`);
  await app.press(`id:plugin-auth-confirm-${id}`);
  await app.waitUntil(() => app.texts(`id:plugin-status-${id}`)[0] === "运行中 · quickjs");
  expect(app.accessibility(`id:plugin-switch-${id}`)?.checked).toBe("true");

  await app.wait(120);
  const saved = app.storage()["myt.nsh.plugins.v1"];
  expect(saved).toBeTruthy();
  const app2 = await openPlugins({ "myt.nsh.plugins.v1": saved });
  await app2.waitFor(`id:plugin-row-${id}`);
  await app2.waitUntil(() => app2.texts(`id:plugin-status-${id}`)[0] === "运行中 · quickjs");
  expect(app2.accessibility(`id:plugin-switch-${id}`)?.checked).toBe("true");
});

test("plugins page: import errors stay inline, LX .js imports as quickjs manifest and awaits enable", async () => {
  const app = await openPlugins();
  app.onPick(() => [{ name: "broken.json", data: utf8Encode("{not json") }]);
  await app.press("id:plugin-import");
  await app.waitFor("id:plugin-import-error");
  expect(app.texts("id:plugin-import-error")[0].length).toBeGreaterThan(0);

  app.onPick(() => [{ name: "notes.txt", data: utf8Encode("plain text") }]);
  await app.press("id:plugin-import");
  await app.waitUntil(() => app.texts("id:plugin-import-error")[0]?.includes("不支持的插件文件"));

  const script = `// @name 夜航洛雪\n// @version 2.3\n// @author 社区音源\nconst source = { name: "夜航" };\n`;
  const scriptBytes = utf8Encode(script);
  const built = await buildLxScriptPlugin(scriptBytes, "night-lx.js");
  const id = built.manifest.id;
  app.onPick(() => [{ name: "night-lx.js", data: scriptBytes }]);
  await app.press("id:plugin-import");
  await app.waitFor(`id:plugin-row-${id}`);
  await app.waitUntil(() => !app.shows("id:plugin-import-error"));
  expect(app.texts(`id:plugin-status-${id}`)[0]).toBe("未启用 · quickjs");
  expect(app.accessibility(`id:plugin-switch-${id}`)?.disabled).not.toBe(true);
  expect(app.texts(`id:plugin-signature-${id}`)[0]).toContain("未签名");
  const rowText = app.texts(`id:plugin-row-${id}`).join(" ");
  expect(rowText).toContain("夜航洛雪");
  expect(rowText).toContain("2.3.0");
  expect(rowText).toContain("音乐音源");
  expect(rowText).toContain("洛雪");

  // 本地导入的 QuickJS 清单可通过确认面板移除。
  await app.press(`id:plugin-remove-${id}`);
  await app.waitFor(`id:plugin-remove-dialog-${id}`);
  await app.press(`id:plugin-remove-confirm-${id}`);
  await app.waitUntil(() => !app.shows(`id:plugin-row-${id}`));
});

test("plugins page: legacy state plugins migrate into the registry with grants preserved", async () => {
  const legacy = {
    manifest: {
      manifestVersion: 1,
      id: "legacy.slot",
      name: "旧版插槽",
      version: "1.0.0",
      apiVersion: "1",
      runtime: "declarative",
      permissions: ["player.control"],
      declarative: { slot: "home.picks", title: "旧版精选", limit: 2 },
    },
    enabled: true,
    builtin: false,
  };
  const app = await open("./App.tsx", {
    platform: "windows",
    storage: { "myt.nsh.state.v1": JSON.stringify({ plugins: [legacy] }) },
  });
  await app.waitFor("id:plugin-slot-legacy.slot");
  expect(app.texts()).toContain("旧版精选");
  await app.press("id:nav-me");
  await app.waitFor("id:row-plugins");
  await app.press("id:row-plugins");
  await app.waitFor("id:plugin-row-legacy.slot");
  expect(app.texts("id:plugin-status-legacy.slot")[0]).toBe("运行中 · declarative");
  expect(app.accessibility("id:plugin-perm-legacy.slot-player.control")?.checked).toBe("true");
  expect(app.accessibility("id:plugin-switch-legacy.slot")?.checked).toBe("true");
});

