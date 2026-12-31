// Share card layout + SVG rendering (ported from src/sharecard.rs canvas specs).
// PNG rasterization needs a platform canvas; nsh delivers SVG + plain-text fallback.

import { xmlEscape } from "../ai/text";

export type ShareCardKind = "share" | "quote";

export interface ShareCard {
  kind: ShareCardKind;
  show: string;
  title: string;
  en: string;
  zh: string;
  time: string;
  stem?: string;
}

export function cardSpec(kind: ShareCardKind): { w: number; h: number; pngName: string } {
  return kind === "quote"
    ? { w: 1080, h: 1350, pngName: "quote-card" }
    : { w: 1080, h: 1080, pngName: "share-card" };
}

/** Approximate glyph width in px: CJK ~1em, latin ~0.55em. */
function glyphAdvance(ch: string, size: number): number {
  const c = ch.codePointAt(0) ?? 0;
  if (c >= 0x2e80) return size;
  if (ch === " ") return size * 0.3;
  if (/[ilI.,'’!|]/.test(ch)) return size * 0.3;
  if (/[mwMW]/.test(ch)) return size * 0.85;
  return size * 0.55;
}

export function wrapText(text: string, size: number, maxWidth: number, maxLines: number): string[] {
  const lines: string[] = [];
  for (const para of text.split(/\n+/)) {
    const clean = para.trim();
    if (!clean) continue;
    let line = "";
    let w = 0;
    const tokens = Array.from(clean).some((c) => (c.codePointAt(0) ?? 0) >= 0x2e80)
      ? Array.from(clean)
      : clean.split(/(\s+)/).filter((t) => t !== "");
    for (const tok of tokens) {
      const tw = Array.from(tok).reduce((n, ch) => n + glyphAdvance(ch, size), 0);
      if (w + tw > maxWidth && line.trim()) {
        lines.push(line.trimEnd());
        line = tok.trimStart();
        w = Array.from(line).reduce((n, ch) => n + glyphAdvance(ch, size), 0);
        if (lines.length >= maxLines) return clipLines(lines, maxLines);
      } else {
        line += tok;
        w += tw;
      }
    }
    if (line.trim()) lines.push(line.trimEnd());
    if (lines.length >= maxLines) return clipLines(lines, maxLines);
  }
  return clipLines(lines, maxLines);
}

function clipLines(lines: string[], maxLines: number): string[] {
  if (lines.length <= maxLines) return lines;
  const out = lines.slice(0, maxLines);
  out[maxLines - 1] = out[maxLines - 1] + "…";
  return out;
}

/** Vector share card: share = 1080×1080 (dark, gold bar), quote = 1080×1350 (gradient + gold). */
export function shareCardSvg(card: ShareCard): string {
  const spec = cardSpec(card.kind);
  const { w, h } = spec;
  let svg = `<svg xmlns="http://www.w3.org/2000/svg" width="${w}" height="${h}" viewBox="0 0 ${w} ${h}" font-family="'Microsoft YaHei','PingFang SC',sans-serif">\n`;
  if (card.kind === "share") {
    svg += `<rect width="${w}" height="${h}" fill="#101216"/>\n`;
    svg += `<rect x="80" y="150" width="8" height="520" rx="4" fill="#e9c46a"/>\n`;
    const enLines = wrapText(card.en, 52, 840, 7);
    let y = 220;
    for (const l of enLines) {
      svg += `<text x="130" y="${y}" fill="#f4f1ea" font-size="52" font-weight="700">${xmlEscape(l)}</text>\n`;
      y += 72;
    }
    if (card.zh.trim()) {
      const zhLines = wrapText(card.zh, 40, 840, 5);
      y += 14;
      for (const l of zhLines) {
        svg += `<text x="130" y="${y}" fill="#c9c5ba" font-size="40">${xmlEscape(l)}</text>\n`;
        y += 58;
      }
    }
    svg += `<line x1="80" y1="860" x2="1000" y2="860" stroke="#2c2f38" stroke-width="1"/>\n`;
    svg += `<text x="80" y="930" fill="#9aa0ad" font-size="28">${xmlEscape(card.time)}${card.show ? " · " + xmlEscape(card.show) : ""}</text>\n`;
    svg += `<text x="80" y="990" fill="#6f7583" font-size="24">MyTranscript · 逐词字幕</text>\n`;
  } else {
    svg += `<defs><linearGradient id="bg" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#15171d"/><stop offset="0.55" stop-color="#231d14"/><stop offset="1" stop-color="#3a2a12"/></linearGradient><radialGradient id="glow" cx="0.82" cy="0.88" r="0.5"><stop offset="0" stop-color="#e9c46a" stop-opacity="0.34"/><stop offset="1" stop-color="#e9c46a" stop-opacity="0"/></radialGradient></defs>\n`;
    svg += `<rect width="${w}" height="${h}" fill="url(#bg)"/>\n<rect width="${w}" height="${h}" fill="url(#glow)"/>\n`;
    svg += `<rect x="104" y="120" width="6" height="64" fill="#e9c46a"/>\n`;
    svg += `<text x="130" y="162" fill="#e9c46a" font-size="24" letter-spacing="4">MYTRANSCRIPT · 金句卡片</text>\n`;
    const enLines = wrapText(card.en, 58, 880, 7);
    let y = 330;
    for (const l of enLines) {
      svg += `<text x="104" y="${y}" fill="#f6ead0" font-size="58" font-family="Georgia,'Songti SC',serif">${xmlEscape(l)}</text>\n`;
      y += 82;
    }
    if (card.zh.trim()) {
      const zhLines = wrapText(card.zh, 36, 880, 4);
      y += 18;
      for (const l of zhLines) {
        svg += `<text x="104" y="${y}" fill="#cdbf9f" font-size="36">${xmlEscape(l)}</text>\n`;
        y += 56;
      }
    }
    svg += `<rect x="90" y="1120" width="900" height="2" fill="#e9c46a"/>\n`;
    svg += `<text x="104" y="1190" fill="#e9c46a" font-size="30">${xmlEscape(card.time)}</text>\n`;
    const titleLines = wrapText(card.title || card.show, 28, 880, 2);
    let ty = 1244;
    for (const l of titleLines) {
      svg += `<text x="104" y="${ty}" fill="#d8d2c4" font-size="28">${xmlEscape(l)}</text>\n`;
      ty += 36;
    }
    svg += `<text x="104" y="1316" fill="#8f8674" font-size="24">${xmlEscape(Array.from("MyTranscript · 逐词字幕").slice(0, 34).join(""))}</text>\n`;
  }
  svg += "</svg>\n";
  return svg;
}

/** Plain-text fallback (copy to clipboard when vector rendering isn't delivered as an image). */
export function shareCardText(card: ShareCard): string {
  const parts = [card.en.trim()];
  if (card.zh.trim()) parts.push(card.zh.trim());
  const meta = [card.time, card.show].filter((x) => x.trim()).join(" · ");
  if (meta) parts.push(meta);
  parts.push("MyTranscript");
  return parts.join("\n");
}

export function shareCardFilename(card: ShareCard): string {
  const stem = (card.stem || cardSpec(card.kind).pngName).replace(/[\\/:*?"<>|\s]+/g, "-");
  return `${stem}.svg`;
}

export function shareCardPngFilename(card: ShareCard): string {
  const stem = (card.stem || cardSpec(card.kind).pngName).replace(/[\\/:*?"<>|\s]+/g, "-");
  return `${stem}.png`;
}

/** Minimal 2D context surface shared by nsh OffscreenCanvas and test fakes. */
export interface ShareCanvasCtx {
  fillStyle: any;
  font: string;
  textBaseline: string;
  fillRect(x: number, y: number, w: number, h: number): void;
  fillText(text: string, x: number, y: number): void;
  createLinearGradient(x0: number, y0: number, x1: number, y1: number): { addColorStop(offset: number, color: string): void };
  createRadialGradient(x0: number, y0: number, r0: number, x1: number, y1: number, r1: number): { addColorStop(offset: number, color: string): void };
}

const SANS = "'Microsoft YaHei','PingFang SC',sans-serif";
const SERIF = "Georgia,'Songti SC',serif";

/** Draw the same layout as shareCardSvg onto a 2D canvas context (used for native PNG export). */
export function drawShareCard(ctx: ShareCanvasCtx, card: ShareCard): void {
  const { w, h } = cardSpec(card.kind);
  ctx.textBaseline = "alphabetic";
  if (card.kind === "share") {
    ctx.fillStyle = "#101216";
    ctx.fillRect(0, 0, w, h);
    ctx.fillStyle = "#e9c46a";
    ctx.fillRect(80, 150, 8, 520);
    ctx.fillStyle = "#f4f1ea";
    ctx.font = `700 52px ${SANS}`;
    const enLines = wrapText(card.en, 52, 840, 7);
    let y = 220;
    for (const l of enLines) {
      ctx.fillText(l, 130, y);
      y += 72;
    }
    if (card.zh.trim()) {
      ctx.fillStyle = "#c9c5ba";
      ctx.font = `400 40px ${SANS}`;
      const zhLines = wrapText(card.zh, 40, 840, 5);
      y += 14;
      for (const l of zhLines) {
        ctx.fillText(l, 130, y);
        y += 58;
      }
    }
    ctx.fillStyle = "#2c2f38";
    ctx.fillRect(80, 860, 920, 1);
    ctx.fillStyle = "#9aa0ad";
    ctx.font = `400 28px ${SANS}`;
    ctx.fillText(`${card.time}${card.show ? " · " + card.show : ""}`, 80, 930);
    ctx.fillStyle = "#6f7583";
    ctx.font = `400 24px ${SANS}`;
    ctx.fillText("MyTranscript · 逐词字幕", 80, 990);
  } else {
    const bg = ctx.createLinearGradient(0, 0, w, h);
    bg.addColorStop(0, "#15171d");
    bg.addColorStop(0.55, "#231d14");
    bg.addColorStop(1, "#3a2a12");
    ctx.fillStyle = bg;
    ctx.fillRect(0, 0, w, h);
    const glow = ctx.createRadialGradient(0.82 * w, 0.88 * h, 0, 0.82 * w, 0.88 * h, 0.5 * Math.max(w, h));
    glow.addColorStop(0, "rgba(233,196,106,0.34)");
    glow.addColorStop(1, "rgba(233,196,106,0)");
    ctx.fillStyle = glow;
    ctx.fillRect(0, 0, w, h);
    ctx.fillStyle = "#e9c46a";
    ctx.fillRect(104, 120, 6, 64);
    ctx.font = `400 24px ${SANS}`;
    ctx.fillText("MYTRANSCRIPT · 金句卡片", 130, 162);
    ctx.fillStyle = "#f6ead0";
    ctx.font = `400 58px ${SERIF}`;
    const enLines = wrapText(card.en, 58, 880, 7);
    let y = 330;
    for (const l of enLines) {
      ctx.fillText(l, 104, y);
      y += 82;
    }
    if (card.zh.trim()) {
      ctx.fillStyle = "#cdbf9f";
      ctx.font = `400 36px ${SANS}`;
      const zhLines = wrapText(card.zh, 36, 880, 4);
      y += 18;
      for (const l of zhLines) {
        ctx.fillText(l, 104, y);
        y += 56;
      }
    }
    ctx.fillStyle = "#e9c46a";
    ctx.fillRect(90, 1120, 900, 2);
    ctx.font = `400 30px ${SANS}`;
    ctx.fillText(card.time, 104, 1190);
    ctx.fillStyle = "#d8d2c4";
    ctx.font = `400 28px ${SANS}`;
    const titleLines = wrapText(card.title || card.show, 28, 880, 2);
    let ty = 1244;
    for (const l of titleLines) {
      ctx.fillText(l, 104, ty);
      ty += 36;
    }
    ctx.fillStyle = "#8f8674";
    ctx.font = `400 24px ${SANS}`;
    ctx.fillText(Array.from("MyTranscript · 逐词字幕").slice(0, 34).join(""), 104, 1316);
  }
}
