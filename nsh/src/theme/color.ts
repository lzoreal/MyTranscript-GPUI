// Color utilities for the MyTranscript theme resolver (sRGB hex, #rgb/#rrggbb/#rrggbbaa).

export interface Rgb {
  r: number;
  g: number;
  b: number;
  a: number;
}

export function parseColor(input: string): Rgb {
  let s = (input || "").trim();
  if (s.startsWith("#")) s = s.slice(1);
  if (s.length === 3 || s.length === 4) {
    s = s.split("").map((c) => c + c).join("");
  }
  if (s.length === 6) s += "ff";
  if (s.length !== 8 || /[^0-9a-fA-F]/.test(s)) {
    return { r: 0, g: 0, b: 0, a: 1 };
  }
  return {
    r: parseInt(s.slice(0, 2), 16),
    g: parseInt(s.slice(2, 4), 16),
    b: parseInt(s.slice(4, 6), 16),
    a: parseInt(s.slice(6, 8), 16) / 255,
  };
}

function hex2(n: number): string {
  return Math.max(0, Math.min(255, Math.round(n))).toString(16).padStart(2, "0");
}

export function toHex(c: Rgb): string {
  const a = c.a >= 0.999 ? "" : hex2(c.a * 255);
  return `#${hex2(c.r)}${hex2(c.g)}${hex2(c.b)}${a}`;
}

export function isColor(input: unknown): input is string {
  if (typeof input !== "string") return false;
  return /^#([0-9a-fA-F]{3}|[0-9a-fA-F]{4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$/.test(input.trim());
}

export function mix(a: string, b: string, t: number): string {
  const x = parseColor(a);
  const y = parseColor(b);
  const k = Math.max(0, Math.min(1, t));
  return toHex({
    r: x.r + (y.r - x.r) * k,
    g: x.g + (y.g - x.g) * k,
    b: x.b + (y.b - x.b) * k,
    a: 1,
  });
}

export function alpha(color: string, a: number): string {
  const c = parseColor(color);
  c.a = Math.max(0, Math.min(1, a));
  return toHex(c);
}

export function luminance(color: string): number {
  const c = parseColor(color);
  const f = (v: number) => {
    const s = v / 255;
    return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
  };
  return 0.2126 * f(c.r) + 0.7152 * f(c.g) + 0.0722 * f(c.b);
}

export function contrastRatio(a: string, b: string): number {
  const la = luminance(a);
  const lb = luminance(b);
  const hi = Math.max(la, lb);
  const lo = Math.min(la, lb);
  return (hi + 0.05) / (lo + 0.05);
}

/** Picks the text color (black or white) that contrast best against `bg`. */
export function bestOn(bg: string): string {
  return contrastRatio("#000000", bg) >= contrastRatio("#ffffff", bg) ? "#000000" : "#ffffff";
}

/** Pushes `fg` toward black or white until it reaches `min` contrast on `bg`. */
export function ensureContrast(fg: string, bg: string, min = 4.5): string {
  if (contrastRatio(fg, bg) >= min) return fg;
  const target = luminance(bg) > 0.4 ? "#000000" : "#ffffff";
  for (let step = 1; step <= 20; step++) {
    const next = mix(fg, target, step / 20);
    if (contrastRatio(next, bg) >= min) return next;
  }
  return target;
}

export function grayscale(color: string): string {
  const c = parseColor(color);
  const y = 0.2126 * c.r + 0.7152 * c.g + 0.0722 * c.b;
  return toHex({ r: y, g: y, b: y, a: c.a });
}

export function lighten(color: string, amount: number): string {
  return mix(color, "#ffffff", amount);
}

export function darken(color: string, amount: number): string {
  return mix(color, "#000000", amount);
}
