// Shared Android visual tokens and style builders (cold, minimal surfaces).
// Pages may reuse these helpers so the shell and the parity pages stay in one material.

import type { ViewStyle } from "nsh";
import { alpha } from "../../theme/color";
import type { ResolvedTheme } from "../../theme/types";

/** Pads a box with the platform safe area (status bar, cutouts, gesture bar). */
export const SAFE_AREA_PADDING = {
  paddingTop: "env(safe-area-inset-top)",
  paddingRight: "env(safe-area-inset-right)",
  paddingBottom: "env(safe-area-inset-bottom)",
  paddingLeft: "env(safe-area-inset-left)",
} as const;

export const ANDROID_GUTTER = 16;
export const ANDROID_CARD_PADDING = 16;
export const ANDROID_CAPSULE_HEIGHT = 40;

/** Bottom room a scrolling first-level page leaves for dock + mini capsule. */
export const ANDROID_CHROME_RESERVE = 168;
/** Bottom room a secondary page leaves for the mini capsule alone. */
export const ANDROID_MINI_RESERVE = 92;

export type GlassVariant = "dock" | "mini" | "circle";

export function androidBlur(r: ResolvedTheme): number {
  return Math.max(12, Math.min(28, Math.round(r.glass.blur || 18)));
}

/**
 * Clear floating glass for the dock and the mini capsule. No solid fill and no highlight
 * border: the surface stays translucent over the page and falls back to a flat panel when
 * the theme turns glass off (eink / high contrast / zero blur).
 */
export function androidGlass(r: ResolvedTheme, variant: GlassVariant = "dock"): ViewStyle {
  const p = r.palette;
  const dark = r.mode === "dark";
  if (!r.glass.enabled) {
    return {
      backgroundColor: p.panel,
      ...(r.highContrast || r.eink ? {} : { boxShadow: [{ x: 0, y: 4, blur: 14, color: alpha("#000000", dark ? 0.22 : 0.07) }] }),
    } as ViewStyle;
  }
  const tint = variant === "mini" ? 0.7 : variant === "circle" ? 0.64 : 0.62;
  return {
    backgroundColor: alpha(p.panel, tint),
    backdropFilter: `blur(${androidBlur(r)}px)`,
    boxShadow: [
      { x: 0, y: 6, blur: 20, color: alpha("#000000", dark ? 0.2 : 0.06) },
      { x: 0, y: 1, blur: 4, color: alpha("#000000", dark ? 0.14 : 0.04) },
    ],
  } as ViewStyle;
}

/** Flat translucent selected block inside the dock (lighter in dark, darker in light). */
export function dockLensTint(r: ResolvedTheme): string {
  return r.mode === "dark" ? alpha("#ffffff", 0.09) : alpha("#000000", 0.055);
}

export function dockInk(r: ResolvedTheme, active: boolean): string {
  return active ? r.palette.accent : r.palette.muted;
}

/** Restrained press feedback matching the shared ui primitives. */
export function androidPressMotion(r: ResolvedTheme): ViewStyle {
  return {
    transitionProperty: "opacity, transform, background-color",
    transitionDuration: r.reduceMotion ? 0 : 180,
    transitionTimingFunction: "ease-out",
  } as ViewStyle;
}

export const ANDROID_PRESS_ACTIVE: ViewStyle = { opacity: 0.72, transform: [{ scale: 0.98 }] } as ViewStyle;
export const ANDROID_TAP_ACTIVE: ViewStyle = { opacity: 0.78 } as ViewStyle;

/** Flat tonal card used by pages instead of outlined containers. */
export function androidSurfaceStyle(r: ResolvedTheme): ViewStyle {
  return {
    backgroundColor: r.palette.panel2,
    borderRadius: r.cardRadius,
    padding: ANDROID_CARD_PADDING,
  } as ViewStyle;
}

/** Quiet ambient wash behind page content (theme accent, very low alpha). */
export function ambientLayerStyles(r: ResolvedTheme): { top: ViewStyle; glow: ViewStyle } {
  const p = r.palette;
  const fx = r.effects;
  const strength =
    fx.background === "none" ? 1 : Math.max(0.4, Math.min(1, 0.55 + Math.max(0, Math.min(1, fx.intensity)) * 0.45));
  return {
    top: {
      position: "absolute",
      left: 0,
      top: 0,
      right: 0,
      bottom: 0,
      pointerEvents: "none",
      backgroundImage: `linear-gradient(180deg, ${alpha(p.accent, 0.085 * strength)}, ${alpha(p.accent, 0.03 * strength)} 26%, transparent 46%)`,
    } as ViewStyle,
    glow: {
      position: "absolute",
      left: 0,
      top: 0,
      right: 0,
      bottom: 0,
      pointerEvents: "none",
      backgroundImage: `linear-gradient(205deg, transparent 58%, ${alpha(p.accent2 || p.accent, 0.045 * strength)} 100%)`,
    } as ViewStyle,
  };
}
