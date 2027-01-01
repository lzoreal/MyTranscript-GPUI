import { expect, test } from "nsh/test";
import {
  DOCK_TABS,
  activeDockIndex,
  backOutcome,
  chromeState,
  chromeTopOffset,
  dockLensRect,
  orderedDockTabs,
  routeKeyOf,
  shouldShowDock,
  shouldShowMiniPlayer,
  toastBottomOffset,
} from "./navigation";

test("route keys qualify main tabs (including discover/music) and keep standalone screens", () => {
  expect(routeKeyOf("main", "home")).toBe("main:home");
  expect(routeKeyOf("main", "radio")).toBe("main:radio");
  expect(routeKeyOf("main", "discover")).toBe("main:discover");
  expect(routeKeyOf("main", "music")).toBe("main:music");
  expect(routeKeyOf("main", "library")).toBe("main:library");
  expect(routeKeyOf("main", "me")).toBe("main:me");
  expect(routeKeyOf("player", "home")).toBe("player");
  expect(routeKeyOf("android-show", "library")).toBe("android-show");
  expect(routeKeyOf("android-reader", "home")).toBe("android-reader");
  // Standalone discover/music routes keep their own keys beside the dock tab routes.
  expect(routeKeyOf("android-discover", "home")).toBe("android-discover");
  expect(routeKeyOf("music", "home")).toBe("music");
});

test("dock tabs are the old four destinations 播客/电台/发现/音乐 in order", () => {
  expect(DOCK_TABS.map((item) => item.id)).toEqual(["home", "radio", "discover", "music"]);
  expect(DOCK_TABS.map((item) => item.label)).toEqual(["播客", "电台", "发现", "音乐"]);
  expect(DOCK_TABS.map((item) => item.icon)).toEqual(["headphones", "radio", "grid", "music"]);
  expect(DOCK_TABS.map((item) => item.testID)).toEqual([
    "android-dock-home",
    "android-dock-radio",
    "android-dock-discover",
    "android-dock-music",
  ]);
  expect(activeDockIndex("home")).toBe(0);
  expect(activeDockIndex("discover")).toBe(2);
  expect(activeDockIndex("music")).toBe(3);
  // Non-dock page states never match a dock slot.
  expect(activeDockIndex("library")).toBe(-1);
  expect(activeDockIndex("me")).toBe(-1);
  expect(orderedDockTabs(["music", "home", "radio", "discover"]).map((item) => item.id)).toEqual([
    "music",
    "home",
    "radio",
    "discover",
  ]);
  expect(orderedDockTabs(["radio", "unknown" as any]).map((item) => item.id)).toEqual(["radio"]);
});

test("selected lens stays inside the measured dock track", () => {
  // (300 - 6*2) / 4 = 72 per slot
  expect(dockLensRect(300, 0, 4)).toEqual({ x: 6, y: 4, width: 72, height: 56 });
  expect(dockLensRect(300, 3, 4)).toEqual({ x: 222, y: 4, width: 72, height: 56 });
  expect(dockLensRect(300, 9, 4)).toEqual({ x: 222, y: 4, width: 72, height: 56 });
  // Unmeasured track / no active tab keeps a zero-width lens.
  expect(dockLensRect(0, 0, 4).width).toBe(0);
  expect(dockLensRect(300, -1, 4).width).toBe(0);
  expect(dockLensRect(300, 0, 0).width).toBe(0);
});

test("dock only on main; mini capsule everywhere except player", () => {
  expect(shouldShowDock("main")).toBe(true);
  expect(shouldShowDock("player")).toBe(false);
  expect(shouldShowDock("android-search")).toBe(false);
  expect(shouldShowDock("android-show")).toBe(false);

  expect(shouldShowMiniPlayer("main", true)).toBe(true);
  expect(shouldShowMiniPlayer("player", true)).toBe(false);
  expect(shouldShowMiniPlayer("android-show", true)).toBe(true);
  expect(shouldShowMiniPlayer("transcript", true)).toBe(true);
  expect(shouldShowMiniPlayer("main", false)).toBe(false);
  expect(shouldShowMiniPlayer("android-show", false)).toBe(false);
  expect(chromeState("player", true)).toEqual({ dock: false, mini: false });
  expect(chromeState("main", false)).toEqual({ dock: true, mini: false });
  expect(chromeState("main", true)).toEqual({ dock: true, mini: true });
  expect(chromeState("android-show", true)).toEqual({ dock: false, mini: true });
});

test("back leaves secondary screens and returns other tabs to home, then exits", () => {
  expect(backOutcome("main", "home")).toBe("exit");
  expect(backOutcome("main", "radio")).toBe("back");
  expect(backOutcome("main", "discover")).toBe("back");
  expect(backOutcome("main", "music")).toBe("back");
  expect(backOutcome("main", "library")).toBe("back");
  expect(backOutcome("main", "me")).toBe("back");
  expect(backOutcome("player", "home")).toBe("back");
  expect(backOutcome("android-discover", "home")).toBe("back");
  expect(backOutcome("android-search", "radio")).toBe("back");
});

test("chrome top offsets clear both floating pieces", () => {
  expect(chromeTopOffset({ dock: false, mini: false })).toBe(8);
  expect(chromeTopOffset({ dock: true, mini: false })).toBe(72);
  expect(chromeTopOffset({ dock: false, mini: true })).toBe(72);
  expect(chromeTopOffset({ dock: true, mini: true })).toBe(146);
  expect(toastBottomOffset({ dock: false, mini: false })).toBe(22);
  expect(toastBottomOffset({ dock: true, mini: false })).toBe(86);
  expect(toastBottomOffset({ dock: false, mini: true })).toBe(86);
  expect(toastBottomOffset({ dock: true, mini: true })).toBe(160);
});
