import { expect, open, test } from "nsh/test";
import { DOCK_CONFIG_STORAGE_KEY, defaultDockConfig, encodeDockConfig } from "../shell/dockConfig";

const APP = "../../../App.tsx";

test("dock config sheet reorders, hides, toggles search, persists in session and resets", async () => {
  const app = await open(APP, { platform: "android" });
  await app.waitFor("id:android-dock-home");
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-stats");

  // Entry lives on the Me page.
  expect(app.viewStyle("id:android-me-dock-config")).not.toBeNull();
  await app.press("id:android-me-dock-config");
  await app.waitFor("id:android-dock-config-sheet");
  expect(app.texts("id:android-dock-config-title")[0]).toBe("底栏");

  // Home is fixed: disabled, checked and labelled as fixed; reset hidden while at defaults.
  const homeToggle = app.accessibility("id:android-dock-config-toggle-home")!;
  expect(homeToggle.disabled).toBe(true);
  expect(homeToggle.checked).toBe("true");
  expect(app.texts("id:android-dock-config-fixed-home")[0]).toBe("固定");
  expect(app.viewStyle("id:android-dock-config-reset")).toBeNull();
  expect(app.accessibility("id:android-dock-config-up-home")!.disabled).toBe(true);
  expect(app.accessibility("id:android-dock-config-up-radio")!.disabled).toBe(false);
  // Four-tab sheet: discover row is present; music row is absent without a usable media provider.
  expect(app.viewStyle("id:android-dock-config-row-discover")).not.toBeNull();
  expect(app.viewStyle("id:android-dock-config-row-music")).toBeNull();
  expect(app.viewStyle("id:android-dock-config-row-library")).toBeNull();
  expect(app.viewStyle("id:android-dock-config-row-me")).toBeNull();
  expect(app.accessibility("id:android-dock-config-toggle-discover")!.checked).toBe("true");
  expect(app.accessibility("id:android-dock-config-toggle-discover")!.label).toBe("隐藏发现");
  // Fixed home switch and top boundary move are disabled for real presses.
  await expect(app.press("id:android-dock-config-toggle-home")).rejects.toMatchObject({ code: "ERR_NSH_TEST_DISABLED" });
  await expect(app.press("id:android-dock-config-up-home")).rejects.toMatchObject({ code: "ERR_NSH_TEST_DISABLED" });

  // Move radio above home; boundary states prove the new order.
  await app.press("id:android-dock-config-up-radio");
  expect(app.viewStyle("id:android-dock-config-reset")).not.toBeNull();
  expect(app.accessibility("id:android-dock-config-up-radio")!.disabled).toBe(true);
  expect(app.accessibility("id:android-dock-config-up-home")!.disabled).toBe(false);
  expect(app.accessibility("id:android-dock-config-down-home")!.disabled).toBe(false);
  expect(app.layout("id:android-dock-radio")!.x).toBeLessThan(app.layout("id:android-dock-home")!.x);

  // Hide discover and turn the search round button off.
  await app.press("id:android-dock-config-toggle-discover");
  expect(app.accessibility("id:android-dock-config-toggle-discover")!.checked).toBe("false");
  expect(app.accessibility("id:android-dock-config-toggle-discover")!.label).toBe("显示发现");
  await app.press("id:android-dock-config-search-toggle");
  expect(app.accessibility("id:android-dock-config-search-toggle")!.checked).toBe("false");

  // Close the sheet: dock applies the config immediately.
  await app.press("id:android-dock-config-close");
  expect(app.viewStyle("id:android-dock-config-sheet")).toBeNull();
  expect(app.viewStyle("id:android-dock-discover")).toBeNull();
  expect(app.viewStyle("id:android-dock-search")).toBeNull();
  expect(app.viewStyle("id:android-dock-home")).not.toBeNull();
  expect(app.viewStyle("id:android-dock-radio")).not.toBeNull();
  expect(app.viewStyle("id:android-dock-library")).toBeNull();
  expect(app.viewStyle("id:android-dock-me")).toBeNull();
  expect(app.viewStyle("id:android-dock-music")).toBeNull();
  expect(app.storage()[DOCK_CONFIG_STORAGE_KEY]).toBe(
    JSON.stringify({ order: "radio,home,discover,music", hidden: ["discover"], searchVisible: false }),
  );

  // Reopen the sheet: edits are still there; reset restores default order, tabs and search.
  await app.press("id:android-me-dock-config");
  await app.waitFor("id:android-dock-config-sheet");
  expect(app.accessibility("id:android-dock-config-toggle-discover")!.checked).toBe("false");
  expect(app.accessibility("id:android-dock-config-search-toggle")!.checked).toBe("false");
  expect(app.accessibility("id:android-dock-config-up-radio")!.disabled).toBe(true);

  await app.press("id:android-dock-config-reset");
  expect(app.viewStyle("id:android-dock-config-reset")).toBeNull();
  expect(app.accessibility("id:android-dock-config-up-home")!.disabled).toBe(true);
  expect(app.accessibility("id:android-dock-config-toggle-discover")!.checked).toBe("true");
  expect(app.accessibility("id:android-dock-config-search-toggle")!.checked).toBe("true");
  expect(app.storage()[DOCK_CONFIG_STORAGE_KEY]).toBe(encodeDockConfig(defaultDockConfig()));

  // System back closes the sheet first.
  await app.back();
  expect(app.viewStyle("id:android-dock-config-sheet")).toBeNull();
  expect(app.viewStyle("id:android-dock-discover")).not.toBeNull();
  expect(app.viewStyle("id:android-dock-search")).not.toBeNull();
  expect(app.layout("id:android-dock-home")!.x).toBeLessThan(app.layout("id:android-dock-radio")!.x);

  // Scrim tap also dismisses the sheet.
  await app.press("id:android-me-dock-config");
  await app.waitFor("id:android-dock-config-sheet");
  await app.press("id:android-dock-config-scrim");
  expect(app.viewStyle("id:android-dock-config-sheet")).toBeNull();
});

test("dock config sheet reflects availability and hiding discover updates dock and storage", async () => {
  const app = await open(APP, { platform: "android" });
  await app.waitFor("id:android-dock-discover");
  await app.press("id:android-dock-discover");
  await app.waitFor("id:android-discover-scroll");
  expect(app.accessibility("id:android-dock-discover")!.selected).toBe(true);

  // From Discover's top-bar Me entry (non-dock page) open the dock config on the Me page.
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-stats");
  await app.press("id:android-me-dock-config");
  await app.waitFor("id:android-dock-config-sheet");
  expect(app.viewStyle("id:android-dock-config-blocked-discover")).toBeNull();
  await app.press("id:android-dock-config-toggle-discover");
  expect(app.accessibility("id:android-dock-config-toggle-discover")!.checked).toBe("false");
  await app.press("id:android-dock-config-close");

  expect(app.viewStyle("id:android-dock-discover")).toBeNull();
  expect(app.viewStyle("id:android-dock-home")).not.toBeNull();
  expect(app.viewStyle("id:android-dock-radio")).not.toBeNull();
  expect(app.viewStyle("id:android-dock-search")).not.toBeNull();
  expect(app.storage()[DOCK_CONFIG_STORAGE_KEY]).toBe(
    JSON.stringify({ order: "home,radio,discover,music", hidden: ["discover"], searchVisible: true }),
  );

  await app.press("id:android-dock-home");
  await app.waitFor("id:android-home-scroll");
  expect(app.accessibility("id:android-dock-home")!.selected).toBe(true);
});

test("stored dirty dock config is normalized on boot and applied to the dock", async () => {
  const app = await open(APP, {
    platform: "android",
    storage: {
      [DOCK_CONFIG_STORAGE_KEY]: JSON.stringify({
        order: "radio,radio,nope,home",
        hidden: ["home", "discover", "discover"],
        searchVisible: false,
      }),
    },
  });
  await app.waitFor("id:android-dock-home");

  // Wait for the async storage read to apply by looking for the changed reset action in the sheet.
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-stats");
  await app.press("id:android-me-dock-config");
  await app.waitFor("id:android-dock-config-reset");
  expect(app.accessibility("id:android-dock-config-up-radio")!.disabled).toBe(true);
  expect(app.accessibility("id:android-dock-config-up-home")!.disabled).toBe(false);
  expect(app.accessibility("id:android-dock-config-toggle-home")!.checked).toBe("true");
  expect(app.accessibility("id:android-dock-config-toggle-discover")!.checked).toBe("false");

  await app.press("id:android-dock-config-close");
  expect(app.viewStyle("id:android-dock-discover")).toBeNull();
  expect(app.viewStyle("id:android-dock-search")).toBeNull();
  expect(app.viewStyle("id:android-dock-home")).not.toBeNull();
  expect(app.viewStyle("id:android-dock-radio")).not.toBeNull();
});
