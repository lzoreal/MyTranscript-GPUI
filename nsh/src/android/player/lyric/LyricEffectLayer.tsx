// Lyric ambient effect layer (glow / snow / sand / ripple / wave), ported from the old
// Android ExLyricEffectLayer. Drawn behind the lyric lines; reduced motion paints a fixed
// frame (phase 0.35) and e-ink never draws it.

import { Canvas, signal, type CanvasRenderingContext2D } from "nsh";
import { resolvedTheme } from "../../../store";
import { alpha } from "../../../theme/color";
import type { LyricEffect } from "./tuning";

/** Ambient phase driven while a visible lyric effect is active. */
export const lyricFxPhase = signal(0);

function circle(cx: CanvasRenderingContext2D, x: number, y: number, r: number): void {
  cx.beginPath();
  cx.arc(x, y, r, 0, Math.PI * 2);
}

export function LyricEffectLayer(props: { effect: LyricEffect; intensity: number }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    if (props.effect === "none" || props.intensity <= 0 || r.eink) return null;
    const k = Math.max(0, Math.min(1, props.intensity));
    const tint = p.accent;
    const tint2 = p.accent2 || p.accent;
    const reduceMotion = r.reduceMotion;
    const effect = props.effect;

    return (
      <Canvas
        testID="android-lyric-effect"
        style={{ position: "absolute", left: 0, top: 0, right: 0, bottom: 0, pointerEvents: "none" }}
        draw={(cx, size) => {
          const w = size.width;
          const h = size.height;
          if (w <= 0 || h <= 0) return;
          const phase = reduceMotion ? 0.35 : lyricFxPhase();

          if (effect === "glow") {
            const breath = 0.7 + 0.3 * Math.sin(phase * 2 * Math.PI);
            const gradient = cx.createLinearGradient(0, 0, 0, h);
            gradient.addColorStop(0, alpha(tint, 0.1 * k * breath));
            gradient.addColorStop(0.5, alpha(tint, 0));
            gradient.addColorStop(1, alpha(tint, 0.08 * k * breath));
            cx.fillStyle = gradient;
            cx.fillRect(0, 0, w, h);
          } else if (effect === "snow") {
            const count = Math.round(20 + 30 * k);
            let seed = 0x1234567;
            const next = (): number => {
              seed = (seed * 1103515245 + 12345) | 0;
              return ((seed >>> 8) & 0xffff) / 65535;
            };
            for (let i = 0; i < count; i++) {
              const baseX = next() * w;
              const speed = 0.25 + next() * 0.5;
              const y = (((next() + phase * speed) % 1 + 1) % 1) * h;
              const radius = 1.2 + next() * 2.2;
              const a = (0.25 + 0.45 * k) * (0.6 + next() * 0.4);
              cx.fillStyle = alpha(p.bright || tint, a);
              circle(cx, baseX, y, radius);
              cx.fill();
            }
          } else if (effect === "sand") {
            const lines = Math.round(8 + 10 * k);
            cx.strokeStyle = alpha(tint, 0.12 * k);
            cx.lineWidth = 1;
            cx.lineCap = "round";
            for (let i = 0; i < lines; i++) {
              const y = (h * (i + 0.5)) / lines;
              const offset = ((phase + i * 0.13) % 1) * w;
              cx.beginPath();
              cx.moveTo(offset - w * 0.25, y);
              cx.lineTo(offset, y);
              cx.stroke();
            }
          } else if (effect === "ripple") {
            const centerX = w * 0.5;
            const centerY = h * 0.5;
            const unit = Math.min(w, h);
            cx.lineWidth = 1.2;
            for (let i = 0; i <= 3; i++) {
              const t = (phase + i / 4) % 1;
              cx.strokeStyle = alpha(tint, (1 - t) * 0.18 * k);
              circle(cx, centerX, centerY, unit * (0.08 + 0.42 * t));
              cx.stroke();
            }
          } else if (effect === "wave") {
            const levels = 4;
            const steps = 40;
            cx.lineWidth = 1.1;
            cx.strokeStyle = alpha(tint2, 0.13 * k);
            for (let j = 0; j < levels; j++) {
              const baseY = h * (0.62 + j * 0.08);
              const amp = h * (0.012 + 0.01 * k);
              cx.beginPath();
              for (let i = 0; i <= steps; i++) {
                const x = (w * i) / steps;
                const y = baseY + Math.sin((i / steps) * 4 * Math.PI + j * 0.5 * Math.PI + phase * 2 * Math.PI) * amp;
                if (i === 0) cx.moveTo(x, y);
                else cx.lineTo(x, y);
              }
              cx.stroke();
            }
          }
        }}
      />
    );
  };
}
