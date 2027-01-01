// Podcast RSS 2.0 / Atom feed and OPML domain. Aligned with the shared Rust
// crates/mt-mobile/src/podcast.rs and opml.rs models, implemented without DOM
// or third-party XML libraries.

export interface PodcastPerson {
  name: string;
  role: string;
  href: string;
  img: string;
}

export interface PodcastChapter {
  startSec: number;
  title: string;
}

export interface PodcastAlternate {
  type: string;
  length: number;
  sources: Array<{ uri: string; contentType: string }>;
}

export interface RssItem {
  guid: string;
  title: string;
  pubDateMillis: number | null;
  durationSec: number;
  audioUrl: string | null;
  videoUrl: string | null;
  videoMime: string | null;
  description: string;
  link: string;
  transcriptUrl: string | null;
  chapters: PodcastChapter[];
  chaptersUrl: string | null;
  imageUrl: string;
  persons: PodcastPerson[];
  alternates: PodcastAlternate[];
}

export interface RssFeed {
  title: string;
  description: string;
  link: string;
  imageUrl: string;
  items: RssItem[];
}

export interface OpmlFeed {
  title: string;
  xmlUrl: string;
  htmlUrl: string;
}

export interface PodcastSubscription {
  id: string;
  title: string;
  feedUrl: string;
  htmlUrl: string;
  imageUrl: string;
  description: string;
  link: string;
  lastFetchedAt: number;
  items: RssItem[];
}

function escapeRegex(value: string): string {
  return value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

export function decodeXmlEntities(value: string): string {
  return value.replace(/&(#x[0-9a-f]+|#\d+|amp|lt|gt|quot|apos|nbsp);/gi, (match, body: string) => {
    const lower = body.toLowerCase();
    if (lower === "amp") return "&";
    if (lower === "lt") return "<";
    if (lower === "gt") return ">";
    if (lower === "quot") return '"';
    if (lower === "apos") return "'";
    if (lower === "nbsp") return " ";
    if (lower.startsWith("#x")) {
      const n = Number.parseInt(lower.slice(2), 16);
      return Number.isFinite(n) && n > 0 && n <= 0x10ffff ? String.fromCodePoint(n) : match;
    }
    if (lower.startsWith("#")) {
      const n = Number.parseInt(lower.slice(1), 10);
      return Number.isFinite(n) && n > 0 && n <= 0x10ffff ? String.fromCodePoint(n) : match;
    }
    return match;
  });
}

function decodeEntitiesBounded(value: string): string {
  let out = value;
  // Some feeds double-encode descriptions; decode a second pass only when it changes.
  for (let i = 0; i < 2; i++) {
    const next = decodeXmlEntities(out);
    if (next === out) break;
    out = next;
  }
  return out;
}

export function stripHtml(value: string): string {
  let out = value
    .replace(/<!\[CDATA\[([\s\S]*?)\]\]>/g, "$1")
    .replace(/<!--[\s\S]*?-->/g, " ")
    .replace(/<(script|style)\b[^>]*>[\s\S]*?<\/\1>/gi, " ")
    .replace(/<br\s*\/?>/gi, "\n")
    .replace(/<\/(p|div|li|h[1-6])>/gi, "\n")
    .replace(/<[^>]+>/g, " ");
  out = decodeEntitiesBounded(out);
  return out
    .replace(/[\u00a0\u200b\ufeff]/g, " ")
    .replace(/[ \t\f\v]+/g, " ")
    .replace(/\s*\n\s*/g, "\n")
    .replace(/\n{3,}/g, "\n\n")
    .trim();
}

function cleanInline(raw: string): string {
  return stripHtml(raw).replace(/\s+/g, " ").trim();
}

function findTagContent(block: string, tag: string): string | null {
  const re = new RegExp(`<${escapeRegex(tag)}\\b[^>]*>([\\s\\S]*?)<\\/${escapeRegex(tag)}>`, "i");
  const match = block.match(re);
  return match ? match[1] : null;
}

function findFirstText(block: string, tags: string[]): string {
  for (const tag of tags) {
    const raw = findTagContent(block, tag);
    if (raw !== null) {
      const cleaned = cleanInline(raw);
      if (cleaned) return cleaned;
    }
  }
  return "";
}

function findRawFirst(block: string, tags: string[]): string {
  for (const tag of tags) {
    const raw = findTagContent(block, tag);
    if (raw !== null && raw.trim()) return raw;
  }
  return "";
}

export function parseTagAttributes(tagText: string): Record<string, string> {
  const attrs: Record<string, string> = {};
  const re = /([a-zA-Z_:][\w:.-]*)\s*=\s*(?:"([^"]*)"|'([^']*)')/g;
  let match: RegExpExecArray | null;
  while ((match = re.exec(tagText)) !== null) {
    const key = match[1].toLowerCase();
    const value = decodeXmlEntities(match[2] ?? match[3] ?? "");
    attrs[key] = value.trim();
  }
  return attrs;
}

function openingTagAttrs(block: string, tag: string): Record<string, string>[] {
  const re = new RegExp(`<${escapeRegex(tag)}\\b([^>]*)>`, "gi");
  const out: Record<string, string>[] = [];
  let match: RegExpExecArray | null;
  while ((match = re.exec(block)) !== null) out.push(parseTagAttributes(match[1] ?? ""));
  return out;
}

function firstAttr(tags: Record<string, string>[], names: string[]): string {
  for (const tag of tags) {
    for (const name of names) {
      const value = tag[name.toLowerCase()];
      if (value) return value;
    }
  }
  return "";
}

function looksLikeAudio(url: string, mime: string): boolean {
  const m = mime.toLowerCase();
  if (m.startsWith("audio/")) return true;
  if (m.includes("mpeg") && !m.startsWith("video/")) return true;
  return /\.(mp3|m4a|aac|ogg|oga|opus|wav|flac)(\?|#|$)/i.test(url);
}

function looksLikeVideo(url: string, mime: string): boolean {
  const m = mime.toLowerCase();
  if (m.startsWith("video/")) return true;
  return /\.(mp4|m4v|mov|webm|mkv)(\?|#|$)/i.test(url);
}

export function parseTimecode(raw: string): number | null {
  const value = raw.trim();
  if (!value) return null;
  if (/^\d+(\.\d+)?$/.test(value)) {
    const n = Number(value);
    return Number.isFinite(n) ? n : null;
  }
  const parts = value.split(":").map((p) => p.trim());
  if (parts.length < 2 || parts.length > 3) return null;
  if (parts.some((p) => !/^\d+(\.\d+)?$/.test(p))) return null;
  const nums = parts.map(Number);
  if (nums.some((n) => !Number.isFinite(n))) return null;
  if (nums.length === 2) return nums[0] * 60 + nums[1];
  return nums[0] * 3600 + nums[1] * 60 + nums[2];
}

export function parseDurationSeconds(raw: string): number {
  const parsed = parseTimecode(raw);
  if (parsed === null || !Number.isFinite(parsed) || parsed < 0) return 0;
  return Math.round(Math.min(parsed, 7 * 24 * 3600));
}

export function parseFeedDate(raw: string): number | null {
  const value = raw.trim();
  if (!value) return null;
  const ms = Date.parse(value);
  return Number.isFinite(ms) ? ms : null;
}

export function stableHash(value: string, length = 12): string {
  // Two independent 32-bit FNV-1a lanes -> stable hex ID without crypto.
  let a = 0x811c9dc5;
  let b = 0x9e3779b1;
  for (let i = 0; i < value.length; i++) {
    const code = value.charCodeAt(i);
    a ^= code;
    a = Math.imul(a, 0x01000193) >>> 0;
    b ^= code + i;
    b = Math.imul(b, 0x85ebca6b) >>> 0;
  }
  const hex = a.toString(16).padStart(8, "0") + b.toString(16).padStart(8, "0");
  return hex.slice(0, Math.max(4, length));
}

function extractEnclosure(block: string): { url: string; type: string } {
  const attrs = openingTagAttrs(block, "enclosure");
  return { url: firstAttr(attrs, ["url"]), type: firstAttr(attrs, ["type"]) };
}

function parsePersons(block: string): PodcastPerson[] {
  const out: PodcastPerson[] = [];
  const re = /<((?:podcast|itunes):person)\b([^>]*)>([\s\S]*?)<\/\1>/gi;
  let match: RegExpExecArray | null;
  while ((match = re.exec(block)) !== null) {
    const attrs = parseTagAttributes(match[2] ?? "");
    const name = cleanInline(match[3] ?? "");
    if (!name) continue;
    out.push({
      name,
      role: attrs["role"] ?? "",
      href: attrs["href"] ?? "",
      img: attrs["img"] ?? "",
    });
  }
  return out;
}

function parseInlineChapters(block: string): PodcastChapter[] {
  const out: PodcastChapter[] = [];
  const re = /<(?:[a-z0-9]+:)?chapter\b([^>]*)\/?>/gi;
  let match: RegExpExecArray | null;
  while ((match = re.exec(block)) !== null) {
    const attrs = parseTagAttributes(match[1] ?? "");
    const start = parseTimecode(attrs["start"] ?? "");
    const title = attrs["title"] ?? attrs["name"] ?? "";
    if (start === null) continue;
    out.push({ startSec: Math.max(0, Math.round(start)), title });
  }
  out.sort((a, b) => a.startSec - b.startSec);
  return out;
}

function parseAlternates(block: string): PodcastAlternate[] {
  const out: PodcastAlternate[] = [];
  const re = /<podcast:alternateEnclosure\b[^>]*>([\s\S]*?)<\/podcast:alternateEnclosure>/gi;
  let match: RegExpExecArray | null;
  while ((match = re.exec(block)) !== null) {
    const open = match[0].match(/<podcast:alternateEnclosure\b([^>]*)>/i);
    const attrs = parseTagAttributes(open?.[1] ?? "");
    const sources: Array<{ uri: string; contentType: string }> = [];
    const srcRe = /<podcast:source\b([^>]*)\/?>/gi;
    let src: RegExpExecArray | null;
    while ((src = srcRe.exec(match[1] ?? "")) !== null) {
      const sattrs = parseTagAttributes(src[1] ?? "");
      if (sattrs["uri"]) sources.push({ uri: sattrs["uri"], contentType: sattrs["contenttype"] ?? "" });
    }
    const length = Number(attrs["length"] ?? "0");
    out.push({ type: attrs["type"] ?? "", length: Number.isFinite(length) ? Math.max(0, Math.floor(length)) : 0, sources });
  }
  return out;
}

function parseRssItem(block: string, feedImage: string): RssItem {
  const title = findFirstText(block, ["title", "itunes:title"]) || "未命名单集";
  const description = cleanInline(findRawFirst(block, ["content:encoded", "description", "itunes:summary", "summary"]));
  const guidRaw = findFirstText(block, ["guid"]);
  const link = findFirstText(block, ["link"]) || firstAttr(openingTagAttrs(block, "link"), ["href"]);
  const enclosure = extractEnclosure(block);
  let audioUrl: string | null = null;
  let videoUrl: string | null = null;
  let videoMime: string | null = null;
  if (enclosure.url) {
    if (looksLikeVideo(enclosure.url, enclosure.type)) {
      videoUrl = enclosure.url;
      videoMime = enclosure.type || null;
    } else if (looksLikeAudio(enclosure.url, enclosure.type) || !looksLikeVideo(enclosure.url, enclosure.type)) {
      audioUrl = enclosure.url;
    }
  }
  if (!audioUrl && !videoUrl) {
    const media = openingTagAttrs(block, "media:content");
    const url = firstAttr(media, ["url"]);
    if (url) {
      const type = firstAttr(media, ["type"]);
      if (looksLikeVideo(url, type)) {
        videoUrl = url;
        videoMime = type || null;
      } else if (looksLikeAudio(url, type)) {
        audioUrl = url;
      }
    }
  }
  const durationRaw = findFirstText(block, ["itunes:duration", "media:duration"]);
  const durationSec = durationRaw ? parseDurationSeconds(durationRaw) : 0;
  const pubRaw = findFirstText(block, ["pubDate", "published", "updated"]);
  const pubDateMillis = pubRaw ? parseFeedDate(pubRaw) : null;
  const imageTags = openingTagAttrs(block, "itunes:image");
  const imageUrl = firstAttr(imageTags, ["href", "url"]) || findFirstText(block, ["image"]) || feedImage;
  const transcriptAttrs = openingTagAttrs(block, "podcast:transcript");
  const transcriptUrl = firstAttr(transcriptAttrs, ["url"]) || null;
  const chaptersAttrs = openingTagAttrs(block, "podcast:chapters");
  const chaptersUrl = firstAttr(chaptersAttrs, ["url"]) || null;
  const guid = guidRaw || link || audioUrl || videoUrl || `${title}:${pubRaw}`;
  return {
    guid: guid || stableHash(title + description),
    title,
    pubDateMillis,
    durationSec,
    audioUrl,
    videoUrl,
    videoMime,
    description,
    link,
    transcriptUrl,
    chapters: parseInlineChapters(block),
    chaptersUrl,
    imageUrl,
    persons: parsePersons(block),
    alternates: parseAlternates(block),
  };
}

function parseAtomEntry(block: string, feedImage: string): RssItem {
  const title = findFirstText(block, ["title"]) || "未命名单集";
  const description = cleanInline(findRawFirst(block, ["content", "summary"]));
  const links = openingTagAttrs(block, "link");
  let link = "";
  let audioUrl: string | null = null;
  let videoUrl: string | null = null;
  let videoMime: string | null = null;
  for (const attrs of links) {
    const href = attrs["href"] ?? "";
    if (!href) continue;
    const rel = (attrs["rel"] ?? "alternate").toLowerCase();
    const type = attrs["type"] ?? "";
    if (rel === "enclosure") {
      if (looksLikeVideo(href, type)) {
        videoUrl = href;
        videoMime = type || null;
      } else {
        audioUrl = href;
      }
    } else if (!link && rel === "alternate") {
      link = href;
    }
  }
  const guid = findFirstText(block, ["id"]) || link || audioUrl || stableHash(title + description);
  const pubDateMillis = parseFeedDate(findFirstText(block, ["published", "updated"]));
  const durationSec = parseDurationSeconds(findFirstText(block, ["itunes:duration"]));
  const imageUrl = firstAttr(openingTagAttrs(block, "itunes:image"), ["href", "url"]) || feedImage;
  return {
    guid,
    title,
    pubDateMillis,
    durationSec,
    audioUrl,
    videoUrl,
    videoMime,
    description,
    link,
    transcriptUrl: firstAttr(openingTagAttrs(block, "podcast:transcript"), ["url"]) || null,
    chapters: parseInlineChapters(block),
    chaptersUrl: firstAttr(openingTagAttrs(block, "podcast:chapters"), ["url"]) || null,
    imageUrl,
    persons: parsePersons(block),
    alternates: parseAlternates(block),
  };
}

export function parseFeed(xml: string, maxItems = 200): RssFeed {
  if (!xml || !xml.trim()) throw new Error("RSS 内容为空");
  const source = xml
    .replace(/<!--[\s\S]*?-->/g, " ")
    .replace(/<\?[\s\S]*?\?>/g, " ")
    .replace(/<!DOCTYPE[\s\S]*?>/gi, " ");
  const isAtom = /<feed\b/i.test(source) && !/<rss\b/i.test(source) && !/<channel\b/i.test(source);
  const isRss = /<(rss|rdf:RDF|channel)\b/i.test(source);
  if (!isAtom && !isRss) throw new Error("无效的 RSS 源");

  let header = source;
  const firstItemAt = source.search(/<(item|entry)\b/i);
  if (firstItemAt >= 0) header = source.slice(0, firstItemAt);
  const itunesImage = firstAttr(openingTagAttrs(header, "itunes:image"), ["href", "url"]);
  const imageBlock = findTagContent(header, "image");
  const imageUrl = itunesImage || (imageBlock ? findFirstText(imageBlock, ["url"]) : "") || firstAttr(openingTagAttrs(header, "media:thumbnail"), ["url"]);
  const title = findFirstText(header, ["title"]) || "未命名播客";
  const description = cleanInline(findRawFirst(header, ["description", "itunes:summary", "subtitle"]));
  const link = isAtom
    ? firstAttr(openingTagAttrs(header, "link").filter((a) => !a["rel"] || a["rel"] === "alternate"), ["href"])
    : findFirstText(header, ["link"]);

  const items: RssItem[] = [];
  const itemRe = isAtom ? /<entry\b[^>]*>([\s\S]*?)<\/entry>/gi : /<item\b[^>]*>([\s\S]*?)<\/item>/gi;
  let match: RegExpExecArray | null;
  while ((match = itemRe.exec(source)) !== null && items.length < Math.max(1, maxItems)) {
    const block = match[1] ?? "";
    const item = isAtom ? parseAtomEntry(block, imageUrl) : parseRssItem(block, imageUrl);
    if (item.title || item.audioUrl || item.videoUrl) items.push(item);
  }
  return { title, description, link, imageUrl, items };
}

export function normalizeFeedUrl(raw: string): string | null {
  let value = raw.trim();
  if (!value) return null;
  if (value.startsWith("//")) value = "https:" + value;
  try {
    const url = new URL(value);
    if (url.protocol !== "http:" && url.protocol !== "https:") return null;
    return url.toString();
  } catch {
    return null;
  }
}

export type PodcastSource =
  | { kind: "feed"; feed: RssFeed; feedUrl: string }
  | { kind: "opml"; xml: string; feedUrl: string };

export async function fetchPodcastSource(feedUrl: string, fetchImpl: typeof fetch = fetch): Promise<PodcastSource> {
  const normalized = normalizeFeedUrl(feedUrl);
  if (!normalized) throw new Error("请输入有效的 RSS 地址");
  const response = await fetchImpl(normalized, {
    headers: { Accept: "application/rss+xml, application/atom+xml, application/xml, application/x-opml, text/xml, */*" },
  });
  if (!response.ok) throw new Error(`HTTP ${response.status}`);
  const xml = await response.text();
  if (/<opml\b/i.test(xml)) return { kind: "opml", xml, feedUrl: normalized };
  return { kind: "feed", feed: parseFeed(xml), feedUrl: normalized };
}

export async function fetchPodcastFeed(feedUrl: string, fetchImpl: typeof fetch = fetch): Promise<{ feed: RssFeed; feedUrl: string }> {
  const source = await fetchPodcastSource(feedUrl, fetchImpl);
  if (source.kind !== "feed") throw new Error("这是 OPML 文件");
  return { feed: source.feed, feedUrl: source.feedUrl };
}

/** Parses OPML outlines, skipping comments / processing instructions / doctype. */
export function parseOpml(xml: string): OpmlFeed[] {
  if (!xml || !xml.trim()) throw new Error("OPML 文件为空");
  const feeds: OpmlFeed[] = [];
  const seen = new Set<string>();
  const source = xml;
  let index = 0;
  while (index < source.length) {
    const lt = source.indexOf("<", index);
    if (lt < 0) break;
    if (source.startsWith("<!--", lt)) {
      const end = source.indexOf("-->", lt + 4);
      index = end < 0 ? source.length : end + 3;
      continue;
    }
    if (source.startsWith("<?", lt)) {
      const end = source.indexOf("?>", lt + 2);
      index = end < 0 ? source.length : end + 2;
      continue;
    }
    if (/^<!doctype/i.test(source.slice(lt, lt + 9))) {
      const end = source.indexOf(">", lt + 2);
      index = end < 0 ? source.length : end + 1;
      continue;
    }
    let end = lt + 1;
    let quote = "";
    while (end < source.length) {
      const ch = source[end];
      if (quote) {
        if (ch === quote) quote = "";
      } else if (ch === '"' || ch === "'") {
        quote = ch;
      } else if (ch === ">") {
        break;
      }
      end++;
    }
    if (end >= source.length) break;
    const inner = source.slice(lt + 1, end).trim();
    index = end + 1;
    if (inner.startsWith("/") || inner.startsWith("!")) continue;
    const nameMatch = inner.match(/^([A-Za-z_][\w:.-]*)/);
    if (!nameMatch || nameMatch[1].toLowerCase() !== "outline") continue;
    const attrs = parseTagAttributes(inner.slice(nameMatch[0].length));
    const xmlUrl = attrs["xmlurl"] ?? "";
    if (!xmlUrl || seen.has(xmlUrl)) continue;
    seen.add(xmlUrl);
    const title = attrs["title"] || attrs["text"] || xmlUrl;
    const htmlUrl = attrs["htmlurl"] ?? "";
    feeds.push({ title, xmlUrl, htmlUrl });
  }
  return feeds;
}

function escapeXmlAttr(value: string): string {
  return value
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

export function buildOpml(title: string, feeds: readonly OpmlFeed[]): string {
  const lines: string[] = [];
  lines.push('<?xml version="1.0" encoding="UTF-8"?>');
  lines.push('<opml version="2.0">');
  lines.push("  <head>");
  lines.push(`    <title>${escapeXmlAttr(title || "MyTranscript")}</title>`);
  lines.push("  </head>");
  lines.push("  <body>");
  for (const feed of feeds) {
    const text = escapeXmlAttr(feed.title || feed.xmlUrl);
    let line = `    <outline type="rss" text="${text}" title="${text}" xmlUrl="${escapeXmlAttr(feed.xmlUrl)}"`;
    if (feed.htmlUrl) line += ` htmlUrl="${escapeXmlAttr(feed.htmlUrl)}"`;
    line += " />";
    lines.push(line);
  }
  lines.push("  </body>");
  lines.push("</opml>");
  return lines.join("\n") + "\n";
}

export function subscriptionFromFeed(feed: RssFeed, feedUrl: string, now = Date.now()): PodcastSubscription {
  return {
    id: stableHash("feed:" + feedUrl, 12),
    title: feed.title || "未命名播客",
    feedUrl,
    htmlUrl: feed.link,
    imageUrl: feed.imageUrl,
    description: feed.description,
    link: feed.link,
    lastFetchedAt: now,
    items: feed.items,
  };
}

export function updateSubscriptionFromFeed(sub: PodcastSubscription, feed: RssFeed, now = Date.now()): PodcastSubscription {
  return {
    ...sub,
    title: feed.title || sub.title,
    htmlUrl: feed.link || sub.htmlUrl,
    imageUrl: feed.imageUrl || sub.imageUrl,
    description: feed.description || sub.description,
    link: feed.link || sub.link,
    lastFetchedAt: now,
    items: feed.items,
  };
}

export function findEpisode(subscriptions: readonly PodcastSubscription[], subscriptionId: string, episodeGuid: string): { subscription: PodcastSubscription; item: RssItem } | null {
  const subscription = subscriptions.find((s) => s.id === subscriptionId);
  if (!subscription) return null;
  const item = subscription.items.find((it) => it.guid === episodeGuid);
  return item ? { subscription, item } : null;
}

export function opmlFromSubscriptions(subscriptions: readonly PodcastSubscription[]): string {
  return buildOpml(
    "MyTranscript Podcasts",
    subscriptions.map((sub) => ({ title: sub.title, xmlUrl: sub.feedUrl, htmlUrl: sub.htmlUrl || sub.link })),
  );
}
