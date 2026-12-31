// Text helpers shared by AI modules.

export function clipChars(s: string, max: number): string {
  const norm = s.split(/\s+/).filter(Boolean).join(" ");
  const chars = Array.from(norm);
  if (chars.length <= max) return norm;
  return chars.slice(0, Math.max(0, max - 1)).join("") + "…";
}

export function xmlEscape(s: string): string {
  let out = "";
  for (const c of s) {
    switch (c) {
      case "&": out += "&amp;"; break;
      case "<": out += "&lt;"; break;
      case ">": out += "&gt;"; break;
      case '"': out += "&quot;"; break;
      case "'": out += "&apos;"; break;
      default: out += c;
    }
  }
  return out;
}

export function scrubMedia(s: string): string {
  return s.trim().replace(/^\*+|\*+$/g, "").trim();
}

/** Simple stable content hash (FNV-1a 32-bit) for cache keys. */
export function fnv1a(s: string): string {
  let h = 0x811c9dc5;
  for (let i = 0; i < s.length; i++) {
    h ^= s.charCodeAt(i);
    h = Math.imul(h, 0x01000193) >>> 0;
  }
  return h.toString(16).padStart(8, "0");
}
