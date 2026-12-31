// Native PNG export for share cards through nsh OffscreenCanvas.convertToBlob.
// Platforms without an offscreen canvas renderer reject with ERR_FEATURE_UNAVAILABLE_ON_PLATFORM;
// callers keep the SVG path and surface that boundary instead of faking a PNG.

import { OffscreenCanvas } from "nsh";
import { drawShareCard, type ShareCard } from "./sharecard";

export const PNG_UNSUPPORTED_MESSAGE = "当前平台不支持画布导出，已保留 SVG";

export async function shareCardPng(card: ShareCard): Promise<Uint8Array> {
  const spec = card.kind === "quote" ? { w: 1080, h: 1350 } : { w: 1080, h: 1080 };
  const canvas = new OffscreenCanvas(spec.w, spec.h);
  const ctx = canvas.getContext("2d");
  if (!ctx) throw new Error("画布不可用");
  drawShareCard(ctx as any, card);
  const blob = await canvas.convertToBlob({ type: "image/png", scale: 1 });
  return await blob.bytes();
}
