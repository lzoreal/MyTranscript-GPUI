import { expect, test } from "nsh/test";
import {
  DEFAULT_HIDDEN,
  DEFAULT_ORDER,
  FIXED_MODULES,
  HOME_MODULES,
  SINGLE_VARIANT,
  allVariants,
  decodeLayout,
  defaultHomeLayout,
  defaultStyleOf,
  dropModule,
  encodeHidden,
  encodeLayout,
  encodeOrder,
  encodeStyles,
  enabledCount,
  excludedSet,
  isDefaultLayout,
  isFixedModule,
  migrateHidden,
  moveModule,
  moveModuleToIndex,
  moveVisible,
  normalizeOrder,
  parseHidden,
  parseOrder,
  parseStyles,
  resetLayout,
  setStyle,
  styleOf,
  toggleHidden,
  variantOf,
  visibleLayout,
  type HomeModuleKey,
} from "../home/modules";

test("home module registry defines unique keys, variants and default visibility", () => {
  const keys = HOME_MODULES.map((m) => m.key);
  expect(new Set(keys).size).toBe(keys.length);
  expect(keys.length).toBe(20);
  expect(DEFAULT_ORDER.join(",")).toBe(keys.join(","));
  expect(FIXED_MODULES.join(",")).toBe("Hero");
  expect(DEFAULT_HIDDEN.has("Calendar")).toBe(true);
  expect(DEFAULT_HIDDEN.has("Vocab")).toBe(true);
  expect(DEFAULT_HIDDEN.has("Hero")).toBe(false);
  expect(DEFAULT_HIDDEN.has("Resume")).toBe(false);
  expect(isFixedModule("Hero")).toBe(true);
  expect(isFixedModule("Stats")).toBe(false);

  for (const mod of HOME_MODULES) {
    const variants = allVariants(mod.key);
    expect(variants.length).toBeGreaterThan(0);
    const variantKeys = variants.map((v) => v.key);
    expect(new Set(variantKeys).size).toBe(variantKeys.length);
    if (mod.variants.length === 0) expect(variants[0]).toBe(SINGLE_VARIANT);
  }
  expect(allVariants("Resume").map((v) => v.key).join(",")).toBe("cards,stack,compact");
  expect(allVariants("Queue").map((v) => v.key).join(",")).toBe("list,cards");
  expect(allVariants("Calendar").map((v) => v.key).join(",")).toBe("list,week");
  expect(allVariants("Stats").map((v) => v.key).join(",")).toBe("metrics,ring,bars");
  expect(defaultStyleOf("Resume")).toBe("cards");
  expect(defaultStyleOf("Queue")).toBe("list");
  expect(defaultStyleOf("Calendar")).toBe("list");
  expect(defaultStyleOf("Stats")).toBe("metrics");
  expect(variantOf("Resume", "missing").key).toBe("cards");
  expect(variantOf("Resume", "stack").key).toBe("stack");
});

test("order normalization pins the fixed Hero card, dedupes unknowns and appends missing modules", () => {
  expect(parseOrder("").join(",")).toBe(DEFAULT_ORDER.join(","));
  expect(parseOrder(null).join(",")).toBe(DEFAULT_ORDER.join(","));
  const parsed = parseOrder("Queue,Nope,Queue,Hero,Resume");
  expect(parsed[0]).toBe("Hero");
  expect(parsed[1]).toBe("Queue");
  expect(parsed[2]).toBe("Resume");
  expect(parsed.length).toBe(HOME_MODULES.length);
  expect(encodeOrder(parsed)).toBe(parsed.join(","));

  const withoutHero = normalizeOrder(["Radio", "Discover"]);
  expect(withoutHero[0]).toBe("Hero");
  expect(withoutHero[1]).toBe("Radio");
  expect(withoutHero[2]).toBe("Discover");
  expect(withoutHero.includes("Resume")).toBe(true);
});

test("hidden modules can be toggled but fixed modules and unknown keys are ignored", () => {
  const base = new Set(DEFAULT_HIDDEN);
  const hidden = toggleHidden(base, "Shows");
  expect(hidden.has("Shows")).toBe(true);
  expect(base.has("Shows")).toBe(false);
  const shown = toggleHidden(hidden, "Shows");
  expect(shown.has("Shows")).toBe(false);
  expect(toggleHidden(new Set(), "Hero").has("Hero")).toBe(false);

  expect(parseHidden(["Calendar", "Bogus", "Calendar"]).size).toBe(1);
  expect(parseHidden("Stats, Vocab").has("Vocab")).toBe(true);
  expect(encodeHidden(new Set(["Hero", "Calendar"])).join(",")).toBe("Calendar");
});

test("visible layout follows user order and excludes hidden or blocked modules", () => {
  const layout = defaultHomeLayout();
  const hidden = parseHidden(layout.hidden);
  const visible = visibleLayout(layout.order, hidden);
  expect(visible[0]).toBe("Hero");
  expect(visible.includes("Calendar")).toBe(false);
  expect(visible.includes("Vocab")).toBe(false);
  expect(visible.includes("Resume")).toBe(true);

  const blocked = new Set<HomeModuleKey>(["Music"]);
  const withBlocked = visibleLayout(["Hero", "Music", "Resume"], excludedSet(hidden, blocked));
  expect(withBlocked.includes("Music")).toBe(false);
  expect(withBlocked[1]).toBe("Resume");

  const counts = enabledCount(layout, blocked);
  expect(counts).toBe(HOME_MODULES.length - DEFAULT_HIDDEN.size - 1);
  expect(excludedSet(hidden, new Set<HomeModuleKey>(["Hero"])).has("Hero")).toBe(false);
});

test("moving modules keeps Hero fixed and skips hidden modules in visible steps", () => {
  const order = defaultHomeLayout().order;
  expect(moveModule(order, "Hero", 1).join(",")).toBe(normalizeOrder(order).join(","));

  const moved = moveModuleToIndex(order, "Resume", 0);
  expect(moved[0]).toBe("Hero");
  expect(moved[1]).toBe("Resume");

  const toEnd = moveModuleToIndex(order, "Hero", 5);
  expect(toEnd[0]).toBe("Hero");

  const hidden = parseHidden(["Calendar", "Vocab"]);
  const visible = visibleLayout(order, hidden);
  const target = visible[2];
  const movedVisible = moveVisible(order, hidden, visible[1], 1);
  expect(visibleLayout(movedVisible, hidden)[1]).toBe(target);
  expect(movedVisible[0]).toBe("Hero");

  // First movable module cannot move above the pinned Hero card.
  const blockedUp = moveVisible(order, hidden, visible[1], -1);
  expect(blockedUp.join(",")).toBe(normalizeOrder(order).join(","));
});

test("drag drop moves before or after a target without crossing the fixed prefix", () => {
  const order = defaultHomeLayout().order;
  const before = dropModule(order, "Radio", "Resume", false);
  expect(before[1]).toBe("Radio");
  expect(before[2]).toBe("Resume");

  const after = dropModule(order, "Resume", "Queue", true);
  const idxResume = after.indexOf("Resume");
  const idxQueue = after.indexOf("Queue");
  expect(idxResume).toBeGreaterThan(idxQueue);

  const ontoFixed = dropModule(order, "Resume", "Hero", false);
  expect(ontoFixed[0]).toBe("Hero");
  expect(ontoFixed[1]).toBe("Resume");

  const fixedDrag = dropModule(order, "Hero", "Resume", true);
  expect(fixedDrag[0]).toBe("Hero");
  expect(dropModule(order, "Resume", "Resume", true).join(",")).toBe(normalizeOrder(order).join(","));
});

test("style variants parse, encode and fall back to module defaults", () => {
  const parsed = parseStyles("Stats=ring,Resume=bogus,Unknown=cards,Queue=cards");
  expect(parsed.Stats).toBe("ring");
  expect(parsed.Resume).toBe(undefined);
  expect(parsed.Queue).toBe("cards");
  expect(parsed.Unknown).toBe(undefined);
  expect(parseStyles("Resume=cards").Resume).toBe(undefined);

  const styles = setStyle({}, "Stats", "bars");
  expect(styleOf(styles, "Stats")).toBe("bars");
  expect(styleOf(styles, "Resume")).toBe("cards");
  expect(encodeStyles(styles)).toBe("Stats=bars");
  const back = setStyle(styles, "Stats", "metrics");
  expect(encodeStyles(back)).toBe("");
  expect(setStyle(styles, "Resume", "invalid").Resume).toBe(undefined);
  expect(styleOf(setStyle({}, "Queue", "cards"), "Queue")).toBe("cards");
});

test("layout persistence round-trips, migrates old data and falls back on corrupt input", () => {
  const fresh = defaultHomeLayout();
  expect(isDefaultLayout(fresh)).toBe(true);
  expect(decodeLayout(null).order.join(",")).toBe(DEFAULT_ORDER.join(","));
  expect(decodeLayout("not json").order.join(",")).toBe(DEFAULT_ORDER.join(","));
  expect(decodeLayout("[]").hidden.join(",")).toBe(encodeHidden(DEFAULT_HIDDEN).join(","));

  const customOrder = moveModuleToIndex(DEFAULT_ORDER, "Radio", 1);
  const raw = encodeLayout({
    order: customOrder,
    hidden: ["Calendar"],
    styles: setStyle({}, "Stats", "ring"),
  });
  const decoded = decodeLayout(raw);
  expect(decoded.order.join(",")).toBe(customOrder.join(","));
  expect(decoded.hidden.join(",")).toBe("Calendar");
  expect(decoded.styles.Stats).toBe("ring");
  expect(isDefaultLayout(decoded)).toBe(false);

  // Version 0 data had no hidden field: HIDDEN_DEFAULTS_VERSION migration adds default-hidden modules.
  const migrated = decodeLayout(JSON.stringify({ v: 0, order: "Hero,Resume", hidden: [], styles: "" }));
  expect(migrated.hidden.includes("Calendar")).toBe(true);
  expect(migrated.hidden.includes("Vocab")).toBe(true);

  // Version 1 explicitly unhiding a default-hidden module stays unhidden; only the six
  // modules introduced in layout v2 are merged hidden on upgrade.
  const v1 = decodeLayout(JSON.stringify({ v: 1, order: "Hero,Resume", hidden: [], styles: "" }));
  expect(v1.hidden.includes("Calendar")).toBe(false);
  expect(v1.hidden.includes("Vocab")).toBe(false);
  expect(v1.hidden.length).toBe(6);
  expect(v1.hidden).toEqual(["Heatmap", "Milestone", "Categories", "Achievements", "YearMonths", "RandomPick"]);

  const merged = migrateHidden(new Set(["Resume"]), 0);
  expect(merged.has("Resume")).toBe(true);
  expect(merged.has("Calendar")).toBe(true);
  expect(migrateHidden(new Set(["Resume"]), 1).has("Calendar")).toBe(false);

  const reset = resetLayout();
  expect(isDefaultLayout(reset)).toBe(true);
  expect(reset.hidden.join(",")).toBe(fresh.hidden.join(","));
});
