import { expect, test } from "nsh/test";
import {
  DEFAULT_HIDDEN,
  DEFAULT_ORDER,
  DEFAULT_SEARCH_VISIBLE,
  DOCK_CONFIG_STORAGE_KEY,
  FIXED_ITEM,
  available,
  canToggle,
  defaultDockConfig,
  dockExtrasFor,
  encodeDockConfig,
  encodeHidden,
  encodeOrder,
  fromKey,
  isDefaultDockConfig,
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

test("dock defaults match the four Android tabs with home fixed and search shown", () => {
  expect(DEFAULT_ORDER).toEqual(["home", "radio", "library", "me"]);
  expect(DEFAULT_HIDDEN).toEqual([]);
  expect(FIXED_ITEM).toBe("home");
  expect(DEFAULT_SEARCH_VISIBLE).toBe(true);
  expect(available()).toEqual(["home", "radio", "library", "me"]);
  expect(defaultDockConfig()).toEqual({ order: ["home", "radio", "library", "me"], hidden: [], searchVisible: true });
  expect(isDefaultDockConfig(defaultDockConfig())).toBe(true);
  expect(DOCK_CONFIG_STORAGE_KEY).toBe("mt.nsh.android.dock.v1");
});

test("order parsing drops unknown and duplicate keys and appends missing tabs", () => {
  expect(fromKey("radio")).toBe("radio");
  expect(fromKey("bogus")).toBeNull();
  expect(fromKey(null)).toBeNull();
  expect(parseOrder(null)).toEqual(DEFAULT_ORDER);
  expect(parseOrder("   ")).toEqual(DEFAULT_ORDER);
  expect(parseOrder("radio,home,radio,bogus,me")).toEqual(["radio", "home", "me", "library"]);
  expect(normalizeOrder(["me", "me", "x", "library"])).toEqual(["me", "library", "home", "radio"]);
  expect(encodeOrder(["me", "home", "home", "library"])).toBe("me,home,library,radio");
  expect(encodeOrder(parseOrder("radio,home"))).toBe("radio,home,library,me");
});

test("hidden parsing never hides the fixed home tab and encodes stable keys", () => {
  expect(parseHidden(null)).toEqual([]);
  expect(parseHidden("home,radio,radio,ghost")).toEqual(["radio"]);
  expect(parseHidden(["me", "home", "bogus"])).toEqual(["me"]);
  expect(parseHidden(new Set(["library", "home", "library"]))).toEqual(["library"]);
  expect(encodeHidden(["me", "home", "me", "library", "bad"])).toEqual(["library", "me"]);
  expect(encodeHidden([])).toEqual([]);
});

test("visibility filters hidden and unavailable tabs while keeping the fixed tab", () => {
  const reordered = ["me", "home", "radio", "library"];
  expect(visibleOrder(reordered, ["home", "radio"], available())).toEqual(["me", "home", "library"]);
  expect(visibleOrder(reordered, [], ["home", "radio"])).toEqual(["home", "radio"]);
  expect(isVisible("home", reordered, ["home"])).toBe(true);
  expect(isVisible("radio", reordered, ["radio"])).toBe(false);
  expect(isVisible("library", reordered, [], ["home", "radio"])).toBe(false);
  expect(isVisible("home", reordered, [], ["home", "radio"])).toBe(true);
});

test("toggles honor fixed and availability rules", () => {
  expect(canToggle("home")).toBe(false);
  expect(canToggle("radio")).toBe(true);
  expect(canToggle("radio", ["home"])).toBe(false);
  expect(toggleHidden([], "home")).toEqual([]);
  expect(toggleHidden([], "radio")).toEqual(["radio"]);
  expect(toggleHidden(["radio"], "radio")).toEqual([]);
  expect(toggleHidden([], "radio", ["home"])).toEqual([]);
  expect(toggleHidden(["me"], "radio")).toEqual(["me", "radio"]);
});

test("move shifts by slots and clamps at boundaries", () => {
  expect(move(DEFAULT_ORDER, "radio", -1)).toEqual(["radio", "home", "library", "me"]);
  expect(move(DEFAULT_ORDER, "radio", 1)).toEqual(["home", "library", "radio", "me"]);
  expect(move(DEFAULT_ORDER, "home", -1)).toEqual(["home", "radio", "library", "me"]);
  expect(move(DEFAULT_ORDER, "me", 1)).toEqual(["home", "radio", "library", "me"]);
  expect(move(DEFAULT_ORDER, "home", 99)).toEqual(["radio", "library", "me", "home"]);
  expect(move(["me", "home"], "me", 1)).toEqual(["home", "me", "radio", "library"]);
  expect(move(DEFAULT_ORDER, "radio", 0)).toEqual(["home", "radio", "library", "me"]);
  expect(move(DEFAULT_ORDER, "bogus" as any, 1)).toEqual(["home", "radio", "library", "me"]);
});

test("dock extras keep music tied to the plugin and search tied to config", () => {
  expect(dockExtrasFor(false)).toEqual({ search: true, music: false });
  expect(dockExtrasFor(true)).toEqual({ search: true, music: true });
  expect(dockExtrasFor(false, false)).toEqual({ search: false, music: false });
  expect(dockExtrasFor(true, false)).toEqual({ search: false, music: true });
});

test("hidden active tab resolves to the fixed landing tab", () => {
  expect(resolveActiveItem("me", ["home", "me"])).toBe("me");
  expect(resolveActiveItem("me", ["home", "radio"])).toBe("home");
  expect(resolveActiveItem("radio", [])).toBe("home");
});

test("config codec normalizes dirty data and round-trips cleanly", () => {
  const dirty = JSON.stringify({
    order: "radio,radio,nope,home",
    hidden: ["home", "me", "me", "ghost"],
    searchVisible: false,
  });
  const parsed = parseDockConfig(dirty);
  expect(parsed.order).toEqual(["radio", "home", "library", "me"]);
  expect(parsed.hidden).toEqual(["me"]);
  expect(parsed.searchVisible).toBe(false);

  const encoded = encodeDockConfig(parsed);
  expect(JSON.parse(encoded)).toEqual({
    order: "radio,home,library,me",
    hidden: ["me"],
    searchVisible: false,
  });
  expect(parseDockConfig(encoded)).toEqual(parsed);
  expect(sameDockConfig(parsed, normalizeDockConfig({ order: ["radio", "home"], hidden: ["me"], search: false }))).toBe(true);
  expect(isDefaultDockConfig(parsed)).toBe(false);

  expect(parseDockConfig(null)).toEqual(defaultDockConfig());
  expect(parseDockConfig("")).toEqual(defaultDockConfig());
  expect(parseDockConfig("{not-json")).toEqual(defaultDockConfig());
  expect(normalizeDockConfig("nope")).toEqual(defaultDockConfig());
  expect(normalizeDockConfig({ order: 42, hidden: {}, searchVisible: "no" })).toEqual(defaultDockConfig());
  expect(normalizeDockConfig({ order: "me,home", hiddenKeys: "home,radio", search: true })).toEqual({
    order: ["me", "home", "radio", "library"],
    hidden: ["radio"],
    searchVisible: true,
  });
});
