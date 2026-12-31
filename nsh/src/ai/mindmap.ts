// Episode mind map: chapter/segment tree + SVG/Markdown export (ported from mt-core mindmap.rs).

import { clockLabel } from "../transcript/document";
import { clipChars, xmlEscape } from "./text";

export interface MindNode { t: number; end: number; label: string; children: MindNode[] }
export interface MindMap { title: string; branches: MindNode[] }

function weight(s: string): number {
  return Array.from(s).filter((c) => !/\s/.test(c)).length;
}

function keyCues(cues: Array<[number, string]>, lo: number, hi: number, skipT: number | null): MindNode[] {
  const inside = cues
    .filter(([t, s]) => t >= lo && t < hi && s.trim() !== "")
    .filter(([t]) => skipT === null || Math.abs(t - skipT) > 0.01);
  inside.sort((a, b) => weight(b[1]) - weight(a[1]) || a[0] - b[0]);
  const top = inside.slice(0, 2).sort((a, b) => a[0] - b[0]);
  return top.map(([t, s]) => ({ t, end: t, label: clipChars(s, 44), children: [] }));
}

export function buildMindMap(title: string, chapters: Array<[number, string]>, cues: Array<[number, string]>): MindMap {
  const branches: MindNode[] = [];
  const chs = chapters.filter(([, name]) => name.trim() !== "").map(([t, name]) => [t, name.trim()] as [number, string]);
  if (chs.length > 0) {
    const totalEnd = Math.max(cues.reduce((m, [t]) => Math.max(m, t), 0), chs[chs.length - 1][0]);
    chs.forEach(([t, name], i) => {
      const end = i + 1 < chs.length ? chs[i + 1][0] : totalEnd + 1;
      branches.push({ t, end, label: clipChars(name, 30), children: keyCues(cues, t, end, null) });
    });
  } else if (cues.length > 0) {
    const n = cues.length;
    let i = 0;
    let left = Math.min(5, n);
    while (i < n && left > 0) {
      const remaining = n - i;
      const take = Math.max(1, Math.ceil(remaining / left));
      const lo = cues[i][0];
      const j = Math.min(i + take, n);
      const hi = j < n ? cues[j][0] : lo + 1;
      const head = clipChars(cues[i][1], 24);
      branches.push({
        t: lo,
        end: hi,
        label: head || `第 ${branches.length + 1} 段`,
        children: keyCues(cues, lo, hi, lo),
      });
      i = j;
      left -= 1;
    }
  }
  return { title: title.trim(), branches };
}

export function mindmapSvg(map: MindMap): string {
  const rows = Math.max(1, map.branches.length);
  const rowH = 118;
  const height = 80 + rows * rowH + 20;
  const rootX = 30;
  const rootY = height / 2 - 28;
  const branchX = 380;
  const childX = 740;
  let svg = `<svg xmlns="http://www.w3.org/2000/svg" width="1120" height="${height}" viewBox="0 0 1120 ${height}" font-family="'Microsoft YaHei',sans-serif">\n<rect width="1120" height="${height}" fill="#121318"/>\n`;
  map.branches.forEach((b, i) => {
    const cy = 70 + i * rowH;
    svg += `<path d="M ${rootX + 280} ${rootY + 28} C ${rootX + 330} ${rootY + 28}, ${branchX - 40} ${cy + 24}, ${branchX} ${cy + 24}" fill="none" stroke="#4a4d57" stroke-width="2"/>\n`;
    svg += `<rect x="${branchX}" y="${cy}" width="330" height="50" rx="10" fill="#1d2028" stroke="#fd6a55" stroke-width="1.5"/>\n<text x="${branchX + 14}" y="${cy + 19}" fill="#fd6a55" font-size="12">${xmlEscape(clockLabel(b.t))}</text>\n<text x="${branchX + 14}" y="${cy + 40}" fill="#f2f3f5" font-size="15">${xmlEscape(clipChars(b.label, 24))}</text>\n`;
    b.children.forEach((ch, k) => {
      const y = cy + k * 54;
      svg += `<path d="M ${branchX + 330} ${cy + 25} C ${branchX + 370} ${cy + 25}, ${childX - 34} ${y + 22}, ${childX} ${y + 22}" fill="none" stroke="#3c404b" stroke-width="1.5"/>\n`;
      svg += `<rect x="${childX}" y="${y}" width="340" height="44" rx="8" fill="#181a20" stroke="#2c2f38" stroke-width="1"/>\n`;
      svg += `<text x="${childX + 12}" y="${y + 18}" fill="#9aa0ad" font-size="11">${xmlEscape(clockLabel(ch.t))}</text>\n`;
      svg += `<text x="${childX + 12}" y="${y + 36}" fill="#d5d8df" font-size="13">${xmlEscape(clipChars(ch.label, 28))}</text>\n`;
    });
  });
  svg += `<rect x="${rootX}" y="${rootY}" width="280" height="56" rx="12" fill="#232733" stroke="#fd6a55" stroke-width="1.5"/>\n<text x="${rootX + 16}" y="${rootY + 34}" fill="#f2f3f5" font-size="16" font-weight="600">${xmlEscape(clipChars(map.title, 18))}</text>\n`;
  if (map.branches.length === 0) {
    svg += `<text x="${branchX}" y="82" fill="#9aa0ad" font-size="14">这一集还没有章节或文字稿</text>\n`;
  }
  svg += "</svg>\n";
  return svg;
}

export function mindmapMarkdown(map: MindMap): string {
  let s = "";
  const title = clipChars(map.title, 80);
  if (title) s += `# ${title}\n`;
  for (const b of map.branches) {
    s += `- [${clockLabel(b.t)}] ${clipChars(b.label, 80)}\n`;
    for (const c of b.children) s += `  - [${clockLabel(c.t)}] ${clipChars(c.label, 80)}\n`;
  }
  return s.replace(/\n+$/, "");
}
