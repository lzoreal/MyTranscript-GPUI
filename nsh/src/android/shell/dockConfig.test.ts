import { expect, test } from "nsh/test";
import {
  DEFAULT_HIDDEN,
  DEFAULT_ORDER,
  DEFAULT_SEARCH_VISIBLE,
  DOCK_CONFIG_STORAGE_KEY,
  FIXED_ITEM,
  LEGACY_DOCK_CONFIG_STORAGE_KEY,
  available,
  canToggle,
  defaultDockConfig,
  encodeDockConfig,
  encodeHidden,
  encodeOrder,
  fromKey,
  isDefaultDockConfig,
  isDockItem,
  isVisible,
  move,
  normalizeDockConfig,
  normalizeOrder,
  parseDockConfig,
  parseHidden,
  parseOrder,
  resolveActiveItem,
  sameDockConfig,
  toggleHidden,
  visibleOrder,
} from "./dockConfig";

test("dock defaults match the old four destinations with home fixed and search shown", () => {
  expect(DEFAULT_ORDER).toEqual(["home", "radio", "discover", "music"]);
  expect(DEFAULT_HIDDEN).toEqual([]);
  expect(FIXED_ITEM).toBe("home");
  expect(DEFAULT_SEARCH_VISIBLE).toBe(true);
  expect(defaultDockConfig()).toEqual({ order: ["home", "radio", "discover", "music"], hidden: [], searchVisible: true });
  expect(isDefaultDockConfig(defaultDockConfig())).toBe(true);
  expect(DOCK_CONFIG_STORAGE_KEY).toBe("mt.nsh.android.dock.v2");
  expect(LEGACY_DOCK_CONFIG_STORAGE_KEY).toBe("mt.nsh.android.dock.v1");
});

test("availability derives tabs from the discover module and music provider flags", () => {
  expect(available(true, true)).toEqual(["home", "radio", "discover", "music"]);
  expect(available(true, false)).toEqual(["home", "radio", "discover"]);
  expect(available(false, true)).toEqual(["home", "radio", "music"]);
  expect(available(false, false)).toEqual(["home", "radio"]);
});

test("order parsing drops unknown/duplicate keys (including old library/me) and appends missing tabs", () => {
  expect(fromKey("discover")).toBe("discover");
  expect(fromKey("music")).toBe("music");
  expect(fromKey("library")).toBeNull();
  expect(fromKey("me")).toBeNull();
  expect(fromKey("bogus")).toBeNull();
  expect(fromKey(null)).toBeNull();
  expect(isDockItem("radio")).toBe(true);
  expect(isDockItem("library")).toBe(false);
  expect(isDockItem("me")).toBe(false);
  expect(parseOrder(null)).toEqual(DEFAULT_ORDER);
  expect(parseOrder("   ")).toEqual(DEFAULT_ORDER);
  expect(parseOrder("radio,home,radio,bogus,me")).toEqual(["radio", "home", "discover", "music"]);
  expect(parseOrder("home,radio,library,me")).toEqual(["home", "radio", "discover", "music"]);
  expect(normalizeOrder(["music", "music", "x", "discover"])).toEqual(["music", "discover", "home", "radio"]);
  expect(encodeOrder(["music", "home", "home", "discover"])).toBe("music,home,discover,radio");
  expect(encodeOrder(parseOrder("radio,home"))).toBe("radio,home,discover,music");
});

test("hidden parsing never hides the fixed home tab and drops legacy/unknown keys", () => {
  expect(parseHidden(null)).toEqual([]);
  expect(parseHidden("home,radio,radio,ghost")).toEqual(["radio"]);
  expect(parseHidden(["me", "home", "bogus", "library"])).toEqual([]);
  expect(parseHidden(new Set(["library", "home", "library"]))).toEqual([]);
  expect(parseHidden(["discover", "home", "music", "discover"])).toEqual(["discover", "music"]);
  expect(encodeHidden(["me", "home", "me", "library", "discover", "bad"])).toEqual(["discover"]);
  expect(encodeHidden([])).toEqual([]);
});

test("visibility filters hidden and unavailable tabs while always keeping home", () => {
  const reordered = ["music", "discover", "radio", "home"];
  expect(visibleOrder(reordered, ["home", "radio"], available(true, true))).toEqual(["music", "discover", "home"]);
  expect(visibleOrder(reordered, [], available(false, true))).toEqual(["music", "radio", "home"]);
  expect(visibleOrder(reordered, [], available(true, false))).toEqual(["discover", "radio", "home"]);
  expect(visibleOrder(reordered, [], available(false, false))).toEqual(["radio", "home"]);
  expect(visibleOrder(reordered, [], ["home", "radio"])).toEqual(["radio", "home"]);
  expect(isVisible("home", reordered, ["home"])).toBe(true);
  expect(isVisible("radio", reordered, ["radio"])).toBe(false);
  expect(isVisible("discover", reordered, [], available(false, true))).toBe(false);
  expect(isVisible("music", reordered, [], available(true, false))).toBe(false);
  expect(isVisible("home", reordered, [], available(false, false))).toBe(true);
});

test("toggles honor fixed and availability rules", () => {
  expect(canToggle("home")).toBe(false);
  expect(canToggle("radio")).toBe(true);
  expect(canToggle("discover", available(false, false))).toBe(false);
  expect(canToggle("radio", ["home"])).toBe(false);
  expect(toggleHidden([], "home")).toEqual([]);
  expect(toggleHidden([], "radio")).toEqual(["radio"]);
  expect(toggleHidden(["radio"], "radio")).toEqual([]);
  expect(toggleHidden([], "radio", ["home"])).toEqual([]);
  expect(toggleHidden([], "discover", available(false, false))).toEqual([]);
  expect(toggleHidden(["music"], "discover")).toEqual(["music", "discover"]);
});

test("move shifts by slots and clamps at boundaries", () => {
  expect(move(DEFAULT_ORDER, "radio", -1)).toEqual(["radio", "home", "discover", "music"]);
  expect(move(DEFAULT_ORDER, "radio", 1)).toEqual(["home", "discover", "radio", "music"]);
  expect(move(DEFAULT_ORDER, "home", -1)).toEqual(["home", "radio", "discover", "music"]);
  expect(move(DEFAULT_ORDER, "music", 1)).toEqual(["home", "radio", "discover", "music"]);
  expect(move(DEFAULT_ORDER, "home", 99)).toEqual(["radio", "discover", "music", "home"]);
  expect(move(["music", "home"], "music", 1)).toEqual(["home", "music", "radio", "discover"]);
  expect(move(DEFAULT_ORDER, "radio", 0)).toEqual(["home", "radio", "discover", "music"]);
  expect(move(DEFAULT_ORDER, "bogus" as any, 1)).toEqual(["home", "radio", "discover", "music"]);
});

test("hidden/unavailable dock tab falls back to home, non-dock pages keep no selection", () => {
  expect(resolveActiveItem("discover", ["home", "radio", "discover"])).toBe("discover");
  expect(resolveActiveItem("music", ["home", "radio", "discover"])).toBe("home");
  expect(resolveActiveItem("radio", [])).toBe("home");
  expect(resolveActiveItem("home", ["home", "radio"])).toBe("home");
  expect(resolveActiveItem("me", ["home", "radio"])).toBeNull();
  expect(resolveActiveItem("library", ["home", "radio"])).toBeNull();
});

test("config codec normalizes dirty data and round-trips cleanly", () => {
  const dirty = JSON.stringify({
    order: "radio,radio,nope,home",
    hidden: ["home", "discover", "discover", "ghost"],
    searchVisible: false,
  });
  const parsed = parseDockConfig(dirty);
  expect(parsed.order).toEqual(["radio", "home", "discover", "music"]);
  expect(parsed.hidden).toEqual(["discover"]);
  expect(parsed.searchVisible).toBe(false);

  const encoded = encodeDockConfig(parsed);
  expect(JSON.parse(encoded)).toEqual({
    order: "radio,home,discover,music",
    hidden: ["discover"],
    searchVisible: false,
  });
  expect(parseDockConfig(encoded)).toEqual(parsed);
  expect(sameDockConfig(parsed, normalizeDockConfig({ order: ["radio", "home"], hidden: ["discover"], search: false }))).toBe(true);
  expect(isDefaultDockConfig(parsed)).toBe(false);

  expect(parseDockConfig(null)).toEqual(defaultDockConfig());
  expect(parseDockConfig("")).toEqual(defaultDockConfig());
  expect(parseDockConfig("{not-json")).toEqual(defaultDockConfig());
  expect(normalizeDockConfig("nope")).toEqual(defaultDockConfig());
  expect(normalizeDockConfig({ order: 42, hidden: {}, searchVisible: "no" })).toEqual(defaultDockConfig());
  expect(normalizeDockConfig({ order: "music,home", hiddenKeys: "home,radio", search: true })).toEqual({
    order: ["music", "home", "radio", "discover"],
    hidden: ["radio"],
    searchVisible: true,
  });
});

test("legacy v1 config drops library/me, keeps home/radio order and hidden/search prefs", () => {
  const legacy = JSON.stringify({
    order: "me,radio,home,library",
    hidden: ["home", "library", "radio"],
    searchVisible: false,
  });
  const migrated = parseDockConfig(legacy);
  expect(migrated).toEqual({ order: ["radio", "home", "discover", "music"], hidden: ["radio"], searchVisible: false });
  expect(migrated.order.includes("library" as any)).toBe(false);
  expect(migrated.order.includes("me" as any)).toBe(false);

  // The default old config migrates to the default four-tab config.
  const oldDefault = parseDockConfig(JSON.stringify({ order: "home,radio,library,me", hidden: [], searchVisible: true }));
  expect(oldDefault).toEqual(defaultDockConfig());
  expect(isDefaultDockConfig(oldDefault)).toBe(true);
});
