// Knowledge base export: turns the current transcript, excerpts and vocab into an
// Obsidian-friendly markdown vault (single markdown bundle or a ZIP).

import { buildKb, zipStore, type KbEpisode, type KbInput } from "../transcript/export";
import type { Excerpt } from "../study/excerpts";
import type { VocabItem } from "../study/srs";

export interface KbSourceMeta {
  title: string;
  show: string;
  date: string;
}

export function buildKbInputFromLocal(meta: KbSourceMeta, episodeId: string, excerpts: Excerpt[], vocab: VocabItem[]): KbInput {
  const show = meta.show.trim() || "MyTranscript";
  const title = meta.title.trim() || "未命名";
  const episodes: KbEpisode[] = [
    { id: episodeId, slug: show, show, show_slug: show, title, date: meta.date.trim(), audio_url: "" },
  ];
  const kbExcerpts = excerpts.map((ex) => ({
    ep: ex.episodeId || episodeId,
    show,
    show_name: ex.show || show,
    title: ex.episodeTitle || title,
    t: ex.start,
    end: ex.end,
    text: ex.text,
  }));
  return { root: "MyTranscript", episodes, excerpts: kbExcerpts, vocab };
}

export function kbMarkdownBundle(input: KbInput): string {
  return buildKb(input)
    .map(([path, content]) => `<!-- ${path} -->\n${content}`)
    .join("\n\n");
}

export function kbZip(input: KbInput): Uint8Array {
  const enc = new TextEncoder();
  return zipStore(buildKb(input).map(([path, content]) => ({ path, data: enc.encode(content) })));
}
