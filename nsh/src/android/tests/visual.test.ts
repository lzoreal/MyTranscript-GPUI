import { expect, test } from "nsh/test";
import { alpha } from "../../theme/color";
import { BUILTIN_THEMES, DEFAULT_THEME_ID } from "../../theme/builtin";
import { DEFAULT_A11Y, resolveTheme } from "../../theme/runtime";
import type { ResolvedTheme } from "../../theme/types";
import {
  ANDROID_CAPSULE_HEIGHT,
  ANDROID_CARD_PADDING,
  ANDROID_CHROME_RESERVE,
  ANDROID_GUTTER,
  ANDROID_MINI_RESERVE,
  ANDROID_PRESS_ACTIVE,
  ANDROID_TAP_ACTIVE,
  SAFE_AREA_PADDING,
  ambientLayerStyles,
  androidBlur,
  androidGlass,
  androidPressMotion,
  androidSurfaceStyle,
  dockInk,
  dockLensTint,
} from "../shell/visual";

function builtin() {
  return BUILTIN_THEMES.find((t) => t.id === DEFAULT_THEME_ID) ?? BUILTIN_THEMES[0];
}

function theme(mode: "light" | "dark", overrides: Partial<ResolvedTheme> = {}): ResolvedTheme {
  const base = resolveTheme(builtin(), { mode, a11y: DEFAULT_A11Y });
  return { ...base, ...overrides };
}

function glassTheme(mode: "light" | "dark", overrides: Partial<ResolvedTheme> = {}): ResolvedTheme {
  const base = theme(mode);
  return {
    ...base,
    glass: { enabled: true, blur: 18, panelOpacity: 0.8, material: "regular", tint: base.palette.accent },
    effects: { background: "glow", intensity: 0.5, coverGlow: false },
    cardRadius: 20,
    reduceMotion: false,
    ...overrides,
  };
}

test("Android geometry tokens keep the agreed spacing rhythm", () => {
  expect(ANDROID_GUTTER).toBe(16);
  expect(ANDROID_CARD_PADDING).toBe(16);
  expect(ANDROID_CAPSULE_HEIGHT).toBe(40);
  expect(ANDROID_CHROME_RESERVE).toBe(168);
  expect(ANDROID_MINI_RESERVE).toBe(92);
  expect(SAFE_AREA_PADDING).toEqual({
    paddingTop: "env(safe-area-inset-top)",
    paddingRight: "env(safe-area-inset-right)",
    paddingBottom: "env(safe-area-inset-bottom)",
    paddingLeft: "env(safe-area-inset-left)",
  });
  expect(ANDROID_PRESS_ACTIVE).toEqual({ opacity: 0.72, transform: [{ scale: 0.98 }] } as any);
  expect(ANDROID_TAP_ACTIVE).toEqual({ opacity: 0.78 } as any);
});

test("androidBlur clamps the glass radius into a bounded range", () => {
  expect(androidBlur(glassTheme("light", { glass: { enabled: false, blur: 0, panelOpacity: 1, material: "none" } }))).toBe(18);
  expect(androidBlur(glassTheme("light", { glass: { enabled: true, blur: 4, panelOpacity: 0.8, material: "clear" } }))).toBe(12);
  expect(androidBlur(glassTheme("light"))).toBe(18);
  expect(androidBlur(glassTheme("light", { glass: { enabled: true, blur: 18.6, panelOpacity: 0.8, material: "regular" } }))).toBe(19);
  expect(androidBlur(glassTheme("light", { glass: { enabled: true, blur: 60, panelOpacity: 0.8, material: "regular" } }))).toBe(28);
  expect(androidBlur(glassTheme("light", { glass: { enabled: true, blur: Number.NaN, panelOpacity: 0.8, material: "regular" } }))).toBe(18);
});

test("glass surfaces fall back to a flat panel when glass is off", () => {
  const light = theme("light");
  expect(light.glass.enabled).toBe(false);
  const flat = androidGlass(light, "dock") as any;
  expect(flat.backgroundColor).toBe(light.palette.panel);
  expect(flat.backdropFilter === undefined).toBe(true);
  expect(flat.boxShadow).toEqual([{ x: 0, y: 4, blur: 14, color: alpha("#000000", 0.07) }]);

  const dark = androidGlass(theme("dark"), "mini") as any;
  expect(dark.boxShadow).toEqual([{ x: 0, y: 4, blur: 14, color: alpha("#000000", 0.22) }]);

  const hc = androidGlass(theme("light", { highContrast: true }), "dock") as any;
  expect(hc.backgroundColor === theme("light").palette.panel || hc.backgroundColor === theme("light", { highContrast: true }).palette.panel).toBe(true);
  expect(hc.boxShadow === undefined).toBe(true);
  const eink = androidGlass(theme("light", { eink: true }), "dock") as any;
  expect(eink.boxShadow === undefined).toBe(true);
});

test("glass variants use distinct panel tints, blur and layered shadows", () => {
  const light = glassTheme("light");
  const p = light.palette;
  for (const [variant, tint] of [
    ["dock", 0.62],
    ["mini", 0.7],
    ["circle", 0.64],
  ] as Array<[any, number]>) {
    const style = androidGlass(light, variant) as any;
    expect(style.backgroundColor).toBe(alpha(p.panel, tint));
    expect(style.backdropFilter).toBe("blur(18px)");
    expect(style.boxShadow).toEqual([
      { x: 0, y: 6, blur: 20, color: alpha("#000000", 0.06) },
      { x: 0, y: 1, blur: 4, color: alpha("#000000", 0.04) },
    ]);
  }
  const dark = androidGlass(glassTheme("dark"), "dock") as any;
  expect(dark.boxShadow).toEqual([
    { x: 0, y: 6, blur: 20, color: alpha("#000000", 0.2) },
    { x: 0, y: 1, blur: 4, color: alpha("#000000", 0.14) },
  ]);
  const defaultVariant = androidGlass(light) as any;
  expect(defaultVariant.backgroundColor).toBe(alpha(p.panel, 0.62));
});

test("dock lens and ink switch with mode and active state", () => {
  const light = glassTheme("light");
  const dark = glassTheme("dark");
  expect(dockLensTint(light)).toBe(alpha("#000000", 0.055));
  expect(dockLensTint(dark)).toBe(alpha("#ffffff", 0.09));
  expect(dockInk(light, true)).toBe(light.palette.accent);
  expect(dockInk(light, false)).toBe(light.palette.muted);
  expect(dockInk(dark, true)).toBe(dark.palette.accent);
  expect(dockInk(dark, false)).toBe(dark.palette.muted);
});

test("press motion honours reduce-motion and surface cards use theme radius", () => {
  const normal = androidPressMotion(glassTheme("light")) as any;
  expect(normal.transitionDuration).toBe(180);
  expect(normal.transitionProperty).toBe("opacity, transform, background-color");
  expect(normal.transitionTimingFunction).toBe("ease-out");
  const reduced = androidPressMotion(glassTheme("light", { reduceMotion: true })) as any;
  expect(reduced.transitionDuration).toBe(0);

  const r = glassTheme("dark");
  expect(androidSurfaceStyle(r)).toEqual({ backgroundColor: r.palette.panel2, borderRadius: 20, padding: 16 } as any);
});

test("ambient wash strength follows background mode and clamps intensity", () => {
  const r = glassTheme("light");
  const p = r.palette;
  const mid = ambientLayerStyles(r);
  const midStrength = 0.55 + 0.5 * 0.45;
  expect((mid.top as any).backgroundImage).toBe(
    `linear-gradient(180deg, ${alpha(p.accent, 0.085 * midStrength)}, ${alpha(p.accent, 0.03 * midStrength)} 26%, transparent 46%)`,
  );
  expect((mid.glow as any).backgroundImage).toBe(
    `linear-gradient(205deg, transparent 58%, ${alpha(p.accent2 || p.accent, 0.045 * midStrength)} 100%)`,
  );
  expect((mid.top as any).pointerEvents).toBe("none");
  expect((mid.top as any).position).toBe("absolute");

  const off = ambientLayerStyles(glassTheme("light", { effects: { background: "none", intensity: 0.2, coverGlow: false } }));
  expect((off.top as any).backgroundImage).toBe(
    `linear-gradient(180deg, ${alpha(p.accent, 0.085)}, ${alpha(p.accent, 0.03)} 26%, transparent 46%)`,
  );

  const strong = ambientLayerStyles(glassTheme("light", { effects: { background: "glow", intensity: 5, coverGlow: false } }));
  expect((strong.top as any).backgroundImage).toBe(
    `linear-gradient(180deg, ${alpha(p.accent, 0.085)}, ${alpha(p.accent, 0.03)} 26%, transparent 46%)`,
  );

  const weak = ambientLayerStyles(glassTheme("light", { effects: { background: "glow", intensity: -2, coverGlow: false } }));
  expect((weak.top as any).backgroundImage).toBe(
    `linear-gradient(180deg, ${alpha(p.accent, 0.085 * 0.55)}, ${alpha(p.accent, 0.03 * 0.55)} 26%, transparent 46%)`,
  );

  const noAccent2 = glassTheme("light", { palette: { ...p, accent2: "" } });
  const fallback = ambientLayerStyles(noAccent2);
  expect((fallback.glow as any).backgroundImage).toBe(
    `linear-gradient(205deg, transparent 58%, ${alpha(p.accent, 0.045 * midStrength)} 100%)`,
  );
});
