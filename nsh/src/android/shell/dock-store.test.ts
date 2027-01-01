import { afterEach, expect, test } from "nsh/test";
import { navigateTab, tab } from "../../store";
import { homeLayoutState, parseHidden } from "../home/modules";
import { dockConfig, resetDockConfig, syncActiveTabWithDock, toggleDockItem } from "./dockStore";

afterEach(() => {
  resetDockConfig();
  navigateTab("home");
});

test("hiding the active dock tab makes sync fall back to home", () => {
  navigateTab("discover");
  syncActiveTabWithDock();
  expect(tab()).toBe("discover");

  toggleDockItem("discover");
  expect(dockConfig().hidden).toContain("discover");
  expect(tab()).toBe("home");

  // Re-entering the hidden route (deep link / stale route) also resolves back to home.
  navigateTab("discover");
  syncActiveTabWithDock();
  expect(tab()).toBe("home");
});

test("an unavailable dock dest falls back to home, while non-dock library/me keep their state", () => {
  const prev = homeLayoutState();
  try {
    homeLayoutState.set({ ...prev, hidden: [...prev.hidden, "Discover"] });
    expect(parseHidden(homeLayoutState().hidden).has("Discover")).toBe(true);

    navigateTab("discover");
    syncActiveTabWithDock();
    expect(tab()).toBe("home");

    navigateTab("library");
    syncActiveTabWithDock();
    expect(tab()).toBe("library");

    navigateTab("me");
    syncActiveTabWithDock();
    expect(tab()).toBe("me");
  } finally {
    homeLayoutState.set(prev);
  }
});
