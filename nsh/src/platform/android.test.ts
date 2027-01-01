import { expect, test } from "nsh/test";
import {
  activeLyricIndex,
  base64Encode,
  clearSession,
  currentDeepLink,
  getSystemInfo,
  hostAvailable,
  isAndroid,
  nativeMediaHostActive,
  normalizeTransportAction,
  networkStatus,
  normalizeNetworkStatus,
  notificationPermission,
  onAudioFocus,
  onTransport,
  parseDeepLink,
  probeHost,
  refreshWidget,
  requestNotificationPermission,
  resetAdapterStateForTest,
  shareFile,
  shareText,
  syncLyrics,
  syncSession,
} from "./android";

test("android adapter reports no host off Android and never throws", async () => {
  expect(isAndroid()).toBe(false);
  expect(hostAvailable()).toBe(false);
  expect(nativeMediaHostActive()).toBe(false);
  resetAdapterStateForTest();
  syncSession({ title: "夜航", status: "playing", isLive: false, positionMs: 1000 });
  syncSession({ title: "", status: "idle", isLive: false });
  clearSession();
  syncLyrics({ enabled: true, trackTitle: "夜航", positionMs: 0, lines: [{ timeMs: 0, text: "第一句" }] });
  syncLyrics({ enabled: false, lines: [] });
  expect(await probeHost()).toBeNull();
  expect(await getSystemInfo()).toBeNull();
  expect(await notificationPermission()).toBe("unavailable");
  expect(await requestNotificationPermission()).toBe("unavailable");
  expect(await currentDeepLink()).toBeNull();
  expect(await shareFile({ name: "a.txt", text: "hi" })).toBe(false);
  expect(typeof onTransport(() => {})).toBe("function");
  expect(typeof onAudioFocus(() => {})).toBe("function");
  const off = onTransport(() => {});
  off();
  await refreshWidget();
  // shareText falls back to the clipboard when no native chooser exists.
  const shared = await shareText("分享文本");
  expect(shared === "clipboard" || shared === "unavailable").toBe(true);
  expect(await shareText("")).toBe("unavailable");
});

test("parseDeepLink maps myt:// routes and rejects unrelated links", () => {
  expect(parseDeepLink("myt://player")).toEqual({ url: "myt://player", screen: "player" });
  expect(parseDeepLink("myt://home")).toEqual({ url: "myt://home", tab: "home" });
  expect(parseDeepLink("myt://radio")).toEqual({ url: "myt://radio", tab: "radio" });
  expect(parseDeepLink("myt://library")).toEqual({ url: "myt://library", tab: "library" });
  expect(parseDeepLink("myt://me")).toEqual({ url: "myt://me", tab: "me" });
  expect(parseDeepLink("myt://themes")).toEqual({ url: "myt://themes", tab: "me", screen: "themes" });
  expect(parseDeepLink("myt://plugins")).toEqual({ url: "myt://plugins", tab: "me", screen: "plugins" });
  expect(parseDeepLink("myt://appearance")).toEqual({ url: "myt://appearance", tab: "me", screen: "appearance" });
  expect(parseDeepLink("myt://about")).toEqual({ url: "myt://about", tab: "me", screen: "about" });
  const station = parseDeepLink("myt://radio?station=cooltv&q=%E6%B5%8B%E8%AF%95");
  expect(station?.tab).toBe("radio");
  expect(station?.stationId).toBe("cooltv");
  expect(station?.query).toBe("测试");
  expect(parseDeepLink("MYT://Player")?.screen).toBe("player");
  expect(parseDeepLink("myt://now-playing")?.screen).toBe("player");
  expect(parseDeepLink("myt://settings")?.tab).toBe("me");
  expect(parseDeepLink("myt://unknown")?.tab).toBe("home");
  expect(parseDeepLink("https://example.com/player")).toBeNull();
  expect(parseDeepLink("mytranscript://player")).toBeNull();
  expect(parseDeepLink("")).toBeNull();
  expect(parseDeepLink("myt://" + "a".repeat(2100))).toBeNull();
});

test("activeLyricIndex follows the last line at or before the position", () => {
  const lines = [
    { timeMs: 0, text: "a" },
    { timeMs: 4000, text: "b" },
    { timeMs: 8000, text: "c" },
  ];
  expect(activeLyricIndex(lines, 0)).toBe(0);
  expect(activeLyricIndex(lines, 3999)).toBe(0);
  expect(activeLyricIndex(lines, 4000)).toBe(1);
  expect(activeLyricIndex(lines, 9000)).toBe(2);
  expect(activeLyricIndex(lines, -1)).toBe(-1);
  expect(activeLyricIndex([], 0)).toBe(-1);
  expect(activeLyricIndex(undefined, 0)).toBe(-1);
});

test("normalizeTransportAction accepts native aliases and drops unknown values", () => {
  expect(normalizeTransportAction("play")).toBe("play");
  expect(normalizeTransportAction("PAUSE")).toBe("pause");
  expect(normalizeTransportAction("toggle")).toBe("toggle");
  expect(normalizeTransportAction("play_pause")).toBe("toggle");
  expect(normalizeTransportAction("skip_next")).toBe("next");
  expect(normalizeTransportAction("skip_previous")).toBe("prev");
  expect(normalizeTransportAction("stop")).toBe("stop");
  expect(normalizeTransportAction("seek")).toBe("seek");
  expect(normalizeTransportAction("rewind")).toBeNull();
  expect(normalizeTransportAction(42)).toBeNull();
  expect(normalizeTransportAction(null)).toBeNull();
});

test("networkStatus degrades to unknown off Android and normalizes host payloads", async () => {
  // No host channel in this runtime: never throws, always unknown.
  expect(await networkStatus()).toEqual({ kind: "unknown", metered: false, validated: false, vpn: false });

  expect(normalizeNetworkStatus({ kind: "wifi", metered: false, validated: true, vpn: false })).toEqual({
    kind: "wifi",
    metered: false,
    validated: true,
    vpn: false,
  });
  // Ethernet is folded into wifi; case/whitespace and aliases are accepted.
  expect(normalizeNetworkStatus({ kind: " ETHERNET " }).kind).toBe("wifi");
  expect(normalizeNetworkStatus({ kind: "ethernet", metered: false }).kind).toBe("wifi");
  expect(normalizeNetworkStatus({ kind: "mobile", metered: true, validated: true }).kind).toBe("cellular");
  expect(normalizeNetworkStatus({ kind: "cellular", metered: true, validated: true, vpn: false })).toEqual({
    kind: "cellular",
    metered: true,
    validated: true,
    vpn: false,
  });
  expect(normalizeNetworkStatus({ kind: "other", vpn: true })).toEqual({ kind: "other", metered: false, validated: false, vpn: true });
  expect(normalizeNetworkStatus({ kind: "wifi", metered: true, validated: false })).toEqual({
    kind: "wifi",
    metered: true,
    validated: false,
    vpn: false,
  });

  // Unknown kind, missing/foreign values and null payloads (bridge failure) all become unknown.
  expect(normalizeNetworkStatus({ kind: "satellite" })).toEqual({ kind: "unknown", metered: false, validated: false, vpn: false });
  expect(normalizeNetworkStatus({ kind: "" })).toEqual({ kind: "unknown", metered: false, validated: false, vpn: false });
  expect(normalizeNetworkStatus(null)).toEqual({ kind: "unknown", metered: false, validated: false, vpn: false });
  expect(normalizeNetworkStatus(undefined)).toEqual({ kind: "unknown", metered: false, validated: false, vpn: false });
  expect(normalizeNetworkStatus("wifi")).toEqual({ kind: "unknown", metered: false, validated: false, vpn: false });
  expect(normalizeNetworkStatus(["wifi"])).toEqual({ kind: "unknown", metered: false, validated: false, vpn: false });
  expect(normalizeNetworkStatus({ kind: "unknown", reason: "permission_missing" })).toEqual({
    kind: "unknown",
    metered: false,
    validated: false,
    vpn: false,
    reason: "permission_missing",
  });
  // Booleans are strict: truthy strings/numbers do not count as metered/validated/vpn.
  expect(normalizeNetworkStatus({ kind: "wifi", metered: "true", validated: 1, vpn: "yes" })).toEqual({
    kind: "wifi",
    metered: false,
    validated: false,
    vpn: false,
  });
});

test("base64Encode encodes UTF-8 without btoa", () => {
  expect(base64Encode("hello")).toBe("aGVsbG8=");
  expect(base64Encode("a")).toBe("YQ==");
  expect(base64Encode("ab")).toBe("YWI=");
  expect(base64Encode("abc")).toBe("YWJj");
  expect(base64Encode("夜航")).toBe("5aSc6Iiq");
  expect(base64Encode("line1\nline2")).toBe("bGluZTEKbGluZTI=");
});
