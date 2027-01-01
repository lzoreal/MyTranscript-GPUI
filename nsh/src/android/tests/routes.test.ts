import { expect, test } from "nsh/test";
import type { ScreenId, TabId } from "../../store";
import { DOCK_TABS, routeKeyOf, type RouteKey } from "../shell/navigation";
import { renderAndroidRoute } from "../shell/routes";

// Compile-time exhaustiveness guard: adding a ScreenId or TabId without updating this
// record breaks `nsh check`; the counts below notice a forgotten mapping.
const ALL_SCREENS: Record<ScreenId, true> = {
  main: true,
  player: true,
  themes: true,
  plugins: true,
  appearance: true,
  about: true,
  music: true,
  ai: true,
  transcript: true,
  study: true,
  "year-end": true,
  share: true,
  "ai-settings": true,
  rules: true,
  "android-discover": true,
  "android-search": true,
  "android-all-shows": true,
  "android-calendar": true,
  "android-queue": true,
  "android-video": true,
  "android-live": true,
  "android-reader": true,
  "android-downloads": true,
  "android-history": true,
  "android-inbox": true,
  "android-localfiles": true,
  "android-notes": true,
  "android-cards": true,
  "android-features": true,
  "android-show": true,
  "android-episode": true,
  "android-settings": true,
  "android-plugin-management": true,
  "android-audio-sources": true,
  "android-theme-editor": true,
  "android-stats": true,
  "android-favorites": true,
};

const ALL_TABS: Record<TabId, true> = {
  home: true,
  radio: true,
  discover: true,
  music: true,
  library: true,
  me: true,
};

function allRouteKeys(): RouteKey[] {
  const keys: RouteKey[] = [];
  for (const tab of Object.keys(ALL_TABS) as TabId[]) keys.push(routeKeyOf("main", tab));
  for (const screen of Object.keys(ALL_SCREENS) as ScreenId[]) {
    if (screen !== "main") keys.push(routeKeyOf(screen, "home"));
  }
  return keys;
}

/** Rendered closure source, used to compare route resolution without a view tree. */
function routeShape(route: RouteKey): string {
  const element = renderAndroidRoute(route);
  expect(typeof element).toBe("function");
  return String(element).replace(/\s+/g, " ").trim();
}

test("every ScreenId and TabId maps to exactly one renderable RouteKey", () => {
  const screens = Object.keys(ALL_SCREENS) as ScreenId[];
  const tabs = Object.keys(ALL_TABS) as TabId[];
  expect(screens.length).toBe(37);
  expect(tabs.length).toBe(6);
  expect(DOCK_TABS.map((item) => item.id)).toEqual(["home", "radio", "discover", "music"]);
  for (const id of DOCK_TABS.map((item) => item.id)) expect(tabs).toContain(id);
  expect(tabs).toContain("library");
  expect(tabs).toContain("me");

  const keys = allRouteKeys();
  expect(keys.length).toBe(screens.length - 1 + tabs.length);
  expect(new Set(keys).size).toBe(keys.length);
  for (const key of keys) {
    expect(typeof renderAndroidRoute(key)).toBe("function");
  }
});

test("route keys keep standalone screens independent of the active tab", () => {
  for (const tab of Object.keys(ALL_TABS) as TabId[]) {
    for (const screen of Object.keys(ALL_SCREENS) as ScreenId[]) {
      if (screen === "main") {
        expect(routeKeyOf(screen, tab)).toBe(`main:${tab}`);
      } else {
        expect(routeKeyOf(screen, tab)).toBe(routeKeyOf(screen, "home"));
      }
    }
  }
});

test("the four dock destinations render four distinct pages", () => {
  const shapes = DOCK_TABS.map((item) => routeShape(routeKeyOf("main", item.id)));
  expect(new Set(shapes).size).toBe(4);
  for (const shape of shapes) expect(shape.length > 20).toBe(true);
});

test("dock tab routes main:discover/main:music keep the standalone discover/music pages", () => {
  expect(routeShape("main:discover")).toBe(routeShape("android-discover"));
  expect(routeShape("main:music")).toBe(routeShape("music"));
  expect(routeShape("main:library")).not.toBe(routeShape("main:me"));
});

test("legacy desktop screen aliases share one Android page", () => {
  const groups: RouteKey[][] = [
    ["transcript", "android-reader"],
    ["plugins", "android-plugin-management"],
    ["themes", "appearance", "android-theme-editor"],
  ];
  for (const group of groups) {
    const shapes = group.map((route) => routeShape(route));
    expect(new Set(shapes).size).toBe(1);
  }
  // Distinct Android routes are not silently collapsed onto one page.
  const singletonShapes = (["player", "android-queue", "android-video", "android-live", "study", "music", "android-search"] as RouteKey[]).map(
    (route) => routeShape(route),
  );
  expect(new Set(singletonShapes).size).toBe(singletonShapes.length);
});

test("unknown runtime route renders null instead of crashing the shell", () => {
  const element = renderAndroidRoute("android-does-not-exist" as any);
  expect(element === null).toBe(true);
});
