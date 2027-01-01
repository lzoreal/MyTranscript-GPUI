// Document exports: plain text / Markdown / Word (.docx via store ZIP) / knowledge base markdown.
// Pure functions returning strings or bytes; the page layer writes files through the platform.

import { clockLabel, docStats, type Doc } from "./document";
import { xmlEscape } from "../ai/text";
import type { Excerpt } from "../study/excerpts";
import type { VocabItem } from "../study/srs";

const encoder = new TextEncoder();

export function docText(doc: Doc, opts: { timestamps?: boolean; bilingual?: boolean } = {}): string {
  return doc.cues
    .map((c) => {
      const en = c.en.trim();
      const zh = (c.zh ?? "").trim();
      let line: string;
      if (opts.bilingual && zh) line = en && en !== zh ? `${en}\n${zh}` : zh || en;
      else line = en || zh;
      if (!line) return "";
      return opts.timestamps ? `[${clockLabel(c.t)}] ${line}` : line;
    })
    .filter(Boolean)
    .join("\n");
}

export function srt(doc: Doc, bilingual = false): string {
  const stamp = (sec: number) => {
    const ms = Math.max(0, Math.round(sec * 1000));
    const h = Math.floor(ms / 3_600_000);
    const m = Math.floor((ms % 3_600_000) / 60_000);
    const s = Math.floor((ms % 60_000) / 1000);
    const r = ms % 1000;
    return `${String(h).padStart(2, "0")}:${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")},${String(r).padStart(3, "0")}`;
  };
  const out: string[] = [];
  doc.cues.forEach((c, i) => {
    const lines = [c.en.trim(), bilingual ? (c.zh ?? "").trim() : ""].filter(Boolean);
    if (!lines.length) return;
    const end = c.end > c.t ? c.end : c.t + 2;
    out.push(`${i + 1}\n${stamp(c.t)} --> ${stamp(end)}\n${lines.join("\n")}\n`);
  });
  return out.join("\n");
}

export function vtt(doc: Doc, bilingual = false): string {
  const stamp = (sec: number) => {
    const ms = Math.max(0, Math.round(sec * 1000));
    const h = Math.floor(ms / 3_600_000);
    const m = Math.floor((ms % 3_600_000) / 60_000);
    const s = Math.floor((ms % 60_000) / 1000);
    const r = ms % 1000;
    return `${String(h).padStart(2, "0")}:${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}.${String(r).padStart(3, "0")}`;
  };
  const out = ["WEBVTT", ""];
  for (const c of doc.cues) {
    const lines = [c.en.trim(), bilingual ? (c.zh ?? "").trim() : ""].filter(Boolean);
    if (!lines.length) continue;
    const end = c.end > c.t ? c.end : c.t + 2;
    out.push(`${stamp(c.t)} --> ${stamp(end)}`, lines.join("\n"), "");
  }
  return out.join("\n");
}

export function markdownExport(meta: { title: string; show: string; date?: string }, doc: Doc, excerpts: Excerpt[] = []): string {
  const lines = [`# ${meta.title || "未命名"}`, ""];
  if (meta.show) lines.push(`- 节目：${meta.show}`);
  if (meta.date) lines.push(`- 日期：${meta.date}`);
  const st = docStats(doc);
  lines.push(`- 时长：${clockLabel(st.duration)} · ${st.cues} 句`);
  lines.push("", "## 文字稿", "");
  for (const c of doc.cues) {
    if (!c.en.trim() && !(c.zh ?? "").trim()) continue;
    lines.push(`- [${clockLabel(c.t)}] ${c.en.trim()}`);
    if ((c.zh ?? "").trim()) lines.push(`  - ${c.zh!.trim()}`);
  }
  if (excerpts.length) {
    lines.push("", "## 摘录", "");
    for (const ex of [...excerpts].sort((a, b) => a.start - b.start)) {
      lines.push(`- [${clockLabel(ex.start)}] ${ex.text}`);
      if (ex.note.trim()) lines.push(`  - ${ex.note.trim()}`);
    }
  }
  return lines.join("\n") + "\n";
}

export function safeFilename(raw: string, fallback = "transcript"): string {
  const cleaned = raw.replace(/[\\/:*?"<>|\u0000-\u001f]+/g, "-").replace(/\s+/g, " ").trim().replace(/^[.\- ]+|[.\- ]+$/g, "");
  return cleaned.slice(0, 80) || fallback;
}

// ---------- DOCX (OOXML in an uncompressed ZIP) ----------

function utf8(s: string): Uint8Array {
  return encoder.encode(s);
}

const CRC_TABLE = (() => {
  const t = new Uint32Array(256);
  for (let n = 0; n < 256; n++) {
    let c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    t[n] = c >>> 0;
  }
  return t;
})();

export function crc32(data: Uint8Array): number {
  let c = 0xffffffff;
  for (let i = 0; i < data.length; i++) c = CRC_TABLE[(c ^ data[i]) & 0xff] ^ (c >>> 8);
  return (c ^ 0xffffffff) >>> 0;
}

function u16(n: number): number[] {
  return [n & 0xff, (n >>> 8) & 0xff];
}
function u32(n: number): number[] {
  return [n & 0xff, (n >>> 8) & 0xff, (n >>> 16) & 0xff, (n >>> 24) & 0xff];
}

/** Build a minimal store-only (method 0) ZIP archive. Deterministic timestamps. */
export function zipStore(files: Array<{ path: string; data: Uint8Array }>, dosTime = 0, dosDate = 0x21): Uint8Array {
  const chunks: Uint8Array[] = [];
  const central: number[] = [];
  let offset = 0;
  for (const f of files) {
    const name = utf8(f.path);
    const crc = crc32(f.data);
    const size = f.data.length;
    const local: number[] = [
      ...u32(0x04034b50), ...u16(20), ...u16(0x0800), ...u16(0), ...u16(dosTime), ...u16(dosDate),
      ...u32(crc), ...u32(size), ...u32(size), ...u16(name.length), ...u16(0),
    ];
    const localBytes = new Uint8Array(local.length + name.length);
    localBytes.set(local, 0);
    localBytes.set(name, local.length);
    chunks.push(localBytes, f.data);
    central.push(
      ...u32(0x02014b50), ...u16(20), ...u16(20), ...u16(0x0800), ...u16(0), ...u16(dosTime), ...u16(dosDate),
      ...u32(crc), ...u32(size), ...u32(size), ...u16(name.length), ...u16(0), ...u16(0), ...u16(0), ...u16(0),
      ...u32(0), ...u32(offset),
    );
    const n = name.length;
    for (let i = 0; i < n; i++) central.push(name[i]);
    offset += localBytes.length + size;
  }
  const centralBytes = new Uint8Array(central);
  const end = new Uint8Array([
    ...u32(0x06054b50), ...u16(0), ...u16(0), ...u16(files.length), ...u16(files.length),
    ...u32(centralBytes.length), ...u32(offset), ...u16(0),
  ]);
  const total = offset + centralBytes.length + end.length;
  const out = new Uint8Array(total);
  let pos = 0;
  for (const c of chunks) {
    out.set(c, pos);
    pos += c.length;
  }
  out.set(centralBytes, pos);
  pos += centralBytes.length;
  out.set(end, pos);
  return out;
}

export interface WordBlock { kind: "title" | "heading" | "paragraph" | "quote" | "meta"; text: string }

function wordXml(blocks: WordBlock[]): string {
  const para = (b: WordBlock) => {
    const style = b.kind === "title" ? '<w:pStyle w:val="Title"/>' : b.kind === "heading" ? '<w:pStyle w:val="Heading1"/>' : b.kind === "quote" ? '<w:pStyle w:val="Quote"/>' : "";
    const rpr = b.kind === "meta" ? '<w:rPr><w:color w:val="666666"/><w:sz w:val="20"/></w:rPr>' : b.kind === "heading" ? '<w:rPr><w:b/><w:sz w:val="30"/></w:rPr>' : b.kind === "title" ? '<w:rPr><w:b/><w:sz w:val="40"/></w:rPr>' : "";
    const runs = b.text.split("\n").map((line, i) => `${i > 0 ? "<w:r><w:br/></w:r>" : ""}<w:r>${rpr}<w:t xml:space="preserve">${xmlEscape(line)}</w:t></w:r>`).join("");
    return `<w:p><w:pPr>${style}</w:pPr>${runs}</w:p>`;
  };
  return `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>${blocks.map(para).join("")}<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/></w:sectPr></w:body></w:document>`;
}

const DOCX_CONTENT_TYPES = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/><Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/></Types>`;
const DOCX_RELS = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>`;
const DOCX_DOC_RELS = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>`;
const DOCX_STYLES = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:style w:type="paragraph" w:styleId="Title"><w:name w:val="Title"/></w:style><w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="Heading 1"/></w:style><w:style w:type="paragraph" w:styleId="Quote"><w:name w:val="Quote"/></w:style></w:styles>`;

export function buildDocx(blocks: WordBlock[], title = ""): Uint8Array {
  const core = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n<cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>${xmlEscape(title)}</dc:title><dc:creator>MyTranscript</dc:creator></cp:coreProperties>`;
  return zipStore([
    { path: "[Content_Types].xml", data: utf8(DOCX_CONTENT_TYPES) },
    { path: "_rels/.rels", data: utf8(DOCX_RELS) },
    { path: "word/document.xml", data: utf8(wordXml(blocks)) },
    { path: "word/_rels/document.xml.rels", data: utf8(DOCX_DOC_RELS) },
    { path: "word/styles.xml", data: utf8(DOCX_STYLES) },
    { path: "docProps/core.xml", data: utf8(core) },
  ]);
}

/** Transcript → Word blocks. */
export function transcriptBlocks(meta: { title: string; show: string; date?: string }, doc: Doc, excerpts: Excerpt[] = []): WordBlock[] {
  const blocks: WordBlock[] = [{ kind: "title", text: meta.title || "未命名" }];
  if (meta.show) blocks.push({ kind: "meta", text: `节目：${meta.show}` });
  if (meta.date) blocks.push({ kind: "meta", text: `日期：${meta.date}` });
  blocks.push({ kind: "meta", text: `时长：${clockLabel(docStats(doc).duration)} · ${doc.cues.length} 句` });
  blocks.push({ kind: "heading", text: "文字稿" });
  for (const c of doc.cues) {
    const en = c.en.trim();
    const zh = (c.zh ?? "").trim();
    if (!en && !zh) continue;
    blocks.push({ kind: "paragraph", text: `[${clockLabel(c.t)}] ${en || zh}${zh && en && zh !== en ? `\n${zh}` : ""}` });
  }
  if (excerpts.length) {
    blocks.push({ kind: "heading", text: "摘录" });
    for (const ex of [...excerpts].sort((a, b) => a.start - b.start)) {
      blocks.push({ kind: "quote", text: `[${clockLabel(ex.start)}] ${ex.text}` });
      if (ex.note.trim()) blocks.push({ kind: "meta", text: ex.note.trim() });
    }
  }
  return blocks;
}

export function transcriptDocx(meta: { title: string; show: string; date?: string }, doc: Doc, excerpts: Excerpt[] = []): Uint8Array {
  return buildDocx(transcriptBlocks(meta, doc, excerpts), meta.title);
}

export function vocabCsvLines(vocab: VocabItem[]): string {
  const esc = (s: string | number) => `"${String(s ?? "").replace(/"/g, '""')}"`;
  const lines = ["word,phonetic,meaning,example,example_zh,status,ease,interval,reps,lapses,due,last_review,source,episode"];
  for (const v of vocab) {
    lines.push([v.word, v.phonetic, v.meaning, v.example, v.example_zh, v.status, v.ease, v.interval, v.reps, v.lapses, v.due, v.last_review, v.source, v.episode_title].map(esc).join(","));
  }
  return "\ufeff" + lines.join("\r\n") + "\r\n";
}

// ---------- Knowledge base export (ported from mt-core kb.rs) ----------

export interface KbEpisode {
  id: string;
  slug: string;
  show: string;
  show_slug: string;
  title: string;
  date: string;
  audio_url: string;
}

export interface KbExcerpt { ep: string; show: string; show_name: string; title: string; t: number; end: number; text: string }

export interface KbInput {
  root?: string;
  episodes: KbEpisode[];
  excerpts: KbExcerpt[];
  vocab: VocabItem[];
  notes?: Array<{ title: string; body: string; show?: string; at?: string }>;
}

function fnv8(s: string): string {
  let h = 0x811c9dc5;
  const bytes = utf8(s);
  for (let i = 0; i < bytes.length; i++) {
    h ^= bytes[i];
    h = Math.imul(h, 0x01000193) >>> 0;
  }
  return h.toString(16).padStart(8, "0");
}

export function kbFileStem(raw: string, max: number): string {
  let out = "";
  let prev = false;
  for (const c of raw) {
    const code = c.codePointAt(0) ?? 0;
    const bad = code < 0x20 || code === 0x7f || "/\\:*?\"<>|".includes(c);
    if (bad || /\s/.test(c)) {
      if (!prev) {
        out += bad ? "-" : " ";
        prev = true;
      }
    } else {
      out += c;
      prev = false;
    }
  }
  const trimmed = out.trim().replace(/^[.\- ]+|[.\- ]+$/g, "");
  const cut = Array.from(trimmed).slice(0, max).join("").trim();
  return cut || "未命名";
}

export function clockShort(sec: number): string {
  const s = Math.max(0, Math.floor(sec));
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const r = s % 60;
  return h > 0 ? `${h}:${String(m).padStart(2, "0")}:${String(r).padStart(2, "0")}` : `${String(m).padStart(2, "0")}:${String(r).padStart(2, "0")}`;
}

function yamlQuote(s: string): string {
  return `"${s.replace(/\\/g, "\\\\").replace(/"/g, '\\"').replace(/[\r\n]/g, " ")}"`;
}

function inline(s: string): string {
  return s.replace(/\n/g, " ").trim();
}

export function kbEpisodeStem(ep: KbEpisode): string {
  const date = ep.date.trim() ? Array.from(ep.date.trim()).slice(0, 10).join("") : "无日期";
  return `单集/${date}-${kbFileStem(ep.title, 56)}-${fnv8(ep.id)}`;
}

function stampLink(audio: string, sec: number): string {
  const t = clockShort(sec);
  if (!audio.trim()) return `\`${t}\``;
  return `[${t}](${audio.trim()}#t=${Math.max(0, Math.round(sec))})`;
}

function findEp(eps: KbEpisode[], key: string): KbEpisode | undefined {
  if (!key) return undefined;
  return eps.find((e) => e.id === key) ?? eps.find((e) => e.slug === key);
}

export function kbVocabTsv(vocab: VocabItem[]): string {
  const clean = (s: string) => String(s ?? "").replace(/[\t\r\n]+/g, " ").trim();
  const lines = ["word\tphonetic\tmeaning\texample\tstatus\tdue"];
  for (const v of vocab) lines.push([v.word, v.phonetic, v.meaning, v.example, v.status, String(v.due)].map(clean).join("\t"));
  return lines.join("\n") + "\n";
}

/** Build `[relativePath, content]` files for an Obsidian-friendly markdown vault. */
export function buildKb(input: KbInput): Array<[string, string]> {
  const root = input.root?.trim() || "MyTranscript";
  const eps = [...input.episodes];
  for (const ex of input.excerpts) {
    if (!findEp(eps, ex.ep)) {
      eps.push({ id: ex.ep, slug: ex.show, show: ex.show_name || ex.show, show_slug: ex.show, title: ex.title, date: "", audio_url: "" });
    }
  }
  for (const v of input.vocab) {
    if (v.episode_id && !findEp(eps, v.episode_id)) {
      eps.push({ id: v.episode_id, slug: v.show_slug, show: v.show_slug, show_slug: v.show_slug, title: v.episode_title, date: "", audio_url: "" });
    }
  }
  const files: Array<[string, string]> = [];
  const epStems = new Map<string, string>();
  const shows = new Map<string, { name: string; eps: KbEpisode[] }>();
  for (const ep of eps) {
    const exs = input.excerpts.filter((x) => findEp([ep], x.ep)).sort((a, b) => a.t - b.t);
    const vcs = input.vocab.filter((v) => v.episode_id === ep.id);
    if (exs.length === 0 && vcs.length === 0) continue;
    const stem = kbEpisodeStem(ep);
    epStems.set(ep.id, stem);
    let s = "---\n";
    s += `title: ${yamlQuote(ep.title)}\nshow: ${yamlQuote(ep.show)}\n`;
    if (ep.date) s += `date: ${ep.date}\n`;
    if (ep.audio_url.trim()) s += `audio: ${ep.audio_url.trim()}\n`;
    s += `tags: [${root.replace(/ /g, "-")}, podcast, ${kbFileStem(ep.show_slug, 40).replace(/ /g, "-")}]\n---\n\n`;
    s += `# ${inline(ep.title)}\n\n- 节目：${inline(ep.show)}\n`;
    if (ep.date) s += `- 日期：${ep.date}\n`;
    if (ep.audio_url.trim()) s += `- 原声：[打开音频](${ep.audio_url.trim()})\n`;
    s += `- 知识库：[[${root}]]\n`;
    if (exs.length) {
      s += `\n## 摘录（${exs.length}）\n`;
      for (const ex of exs) {
        s += `\n### ${clockShort(ex.t)}\n\n> ${ex.text.replace(/\n/g, "\n> ")}\n\n- 时间：${stampLink(ep.audio_url, ex.t)}${ex.end > ex.t ? ` – ${clockShort(ex.end)}` : ""}\n`;
      }
    }
    if (vcs.length) {
      s += `\n## 生词（${vcs.length}）\n\n`;
      for (const v of vcs) {
        const meta = [v.phonetic, v.meaning].filter(Boolean).join(" ");
        s += `- **${v.word}**${meta ? ` — ${inline(meta)}` : ""}${v.episode_id ? ` · [[${stem}|${inline(ep.title)}]]` : ""}\n`;
      }
    }
    files.push([`${root}/${stem}.md`, s]);
    const ent = shows.get(ep.show_slug) ?? { name: ep.show, eps: [] };
    ent.eps.push(ep);
    shows.set(ep.show_slug, ent);
  }
  for (const [slug, { name, eps: list }] of shows) {
    let s = `# ${inline(name || slug)}\n\n`;
    for (const ep of list) s += `- [[${epStems.get(ep.id)}|${inline(ep.title)}]]\n`;
    files.push([`${root}/节目/${kbFileStem(name, 56)}-${fnv8(slug)}.md`, s]);
  }
  // vocab page
  if (input.vocab.length) {
    let s = "# 生词本\n";
    const groups: Array<[string, VocabItem[]]> = [
      ["学习中", input.vocab.filter((v) => v.status === "learning")],
      ["已掌握", input.vocab.filter((v) => v.status === "known")],
      ["已忽略", input.vocab.filter((v) => v.status === "ignored")],
    ];
    for (const [label, items] of groups) {
      if (!items.length) continue;
      s += `\n## ${label}（${items.length}）\n\n`;
      for (const v of items) {
        const ep = findEp(eps, v.episode_id);
        const stem = ep ? epStems.get(ep.id) : null;
        const link = ep && stem ? ` · [[${stem}|${inline(ep.title)}]] · ${stampLink(ep.audio_url, v.start)}` : "";
        s += `- **${v.word}** ${v.phonetic} — ${v.meaning}${link}\n`;
      }
    }
    files.push([`${root}/生词本.md`, s]);
  }
  for (const n of input.notes ?? []) {
    files.push([`${root}/笔记.md`, `# 笔记\n\n## ${inline(n.title)}\n\n${n.body}\n`]);
  }
  let index = `# ${root}\n\n- 节目：${shows.size} · 单集：${epStems.size} · 生词：${input.vocab.length}\n\n`;
  for (const [slug, { name, eps: list }] of shows) {
    index += `## ${inline(name || slug)}\n\n`;
    for (const ep of list) index += `- [[${epStems.get(ep.id)}|${inline(ep.title)}]]\n`;
    index += "\n";
  }
  if (input.vocab.length) index += "- [[生词本]]\n";
  files.unshift([`${root}/index.md`, index]);
  return files;
}
