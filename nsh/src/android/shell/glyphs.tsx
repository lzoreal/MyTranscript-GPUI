// Outline glyphs the shared ui icon set does not carry (person, music note, reorder chevrons).
// Same stroke language as src/ui.tsx icons: 24-unit grid, round caps and joins.

import { Canvas } from "nsh";
import { resolvedTheme } from "../../store";

export type AndroidGlyphName = "person" | "music" | "headphones" | "grid" | "up" | "down";

export interface AndroidGlyphProps {
  name: AndroidGlyphName;
  size?: number;
  color?: string;
  strokeWidth?: number;
}

function drawGlyph(cx: any, size: number, name: AndroidGlyphName, color: string, sw: number): void {
  const k = size / 24;
  cx.clearRect(0, 0, size, size);
  cx.save();
  cx.scale(k, k);
  cx.strokeStyle = color;
  cx.fillStyle = color;
  cx.lineWidth = sw;
  cx.lineCap = "round";
  cx.lineJoin = "round";
  switch (name) {
    case "person":
      cx.beginPath();
      cx.arc(12, 8.2, 3.4, 0, Math.PI * 2);
      cx.stroke();
      cx.beginPath();
      cx.moveTo(4.8, 19.4);
      cx.bezierCurveTo(5.4, 15.7, 8.2, 14, 12, 14);
      cx.bezierCurveTo(15.8, 14, 18.6, 15.7, 19.2, 19.4);
      cx.stroke();
      break;
    case "music":
      cx.beginPath();
      cx.moveTo(9.6, 17.4);
      cx.lineTo(9.6, 6.4);
      cx.lineTo(18.2, 4.6);
      cx.lineTo(18.2, 15.4);
      cx.stroke();
      cx.beginPath();
      cx.arc(7.5, 17.6, 2.2, 0, Math.PI * 2);
      cx.fill();
      cx.beginPath();
      cx.arc(16.1, 15.6, 2.2, 0, Math.PI * 2);
      cx.fill();
      break;
    case "headphones":
      cx.beginPath();
      cx.moveTo(4.6, 14.4);
      cx.bezierCurveTo(4.6, 7.8, 7.8, 4.4, 12, 4.4);
      cx.bezierCurveTo(16.2, 4.4, 19.4, 7.8, 19.4, 14.4);
      cx.stroke();
      cx.beginPath();
      cx.moveTo(4.4, 14.2);
      cx.lineTo(7.2, 14.2);
      cx.lineTo(7.2, 19.4);
      cx.lineTo(4.4, 19.4);
      cx.closePath();
      cx.stroke();
      cx.beginPath();
      cx.moveTo(16.8, 14.2);
      cx.lineTo(19.6, 14.2);
      cx.lineTo(19.6, 19.4);
      cx.lineTo(16.8, 19.4);
      cx.closePath();
      cx.stroke();
      break;
    case "grid":
      for (const box of [
        { x: 4.6, y: 4.6 },
        { x: 13.6, y: 4.6 },
        { x: 4.6, y: 13.6 },
        { x: 13.6, y: 13.6 },
      ]) {
        cx.beginPath();
        cx.moveTo(box.x, box.y);
        cx.lineTo(box.x + 5.8, box.y);
        cx.lineTo(box.x + 5.8, box.y + 5.8);
        cx.lineTo(box.x, box.y + 5.8);
        cx.closePath();
        cx.stroke();
      }
      break;
    case "up":
      cx.beginPath();
      cx.moveTo(7.2, 14.2);
      cx.lineTo(12, 9.4);
      cx.lineTo(16.8, 14.2);
      cx.stroke();
      break;
    case "down":
      cx.beginPath();
      cx.moveTo(7.2, 9.8);
      cx.lineTo(12, 14.6);
      cx.lineTo(16.8, 9.8);
      cx.stroke();
      break;
    default:
      break;
  }
  cx.restore();
}

export function AndroidGlyph(props: AndroidGlyphProps) {
  return () => {
    const { name, size = 20, color, strokeWidth = 1.8 } = props;
    return (
      <Canvas
        style={{ width: size, height: size }}
        draw={(cx, canvasSize) => {
          const palette = resolvedTheme().palette;
          const c = color ?? palette.muted;
          drawGlyph(cx, Math.min(canvasSize.width, canvasSize.height) || size, name, c, strokeWidth);
        }}
      />
    );
  };
}
