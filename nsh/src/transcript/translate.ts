// Auto translation (ported from src/translate.rs): engines, cache limits, injectable transport.
// Engines: mymemory (no key), google (gtx), microsoft/azure (key+region), openai (compatible chat).

import { fetchTransport, type HttpTransport } from "../ai/http";
import { validateEndpoint } from "../ai/llm";

export interface TranslateConfig {
  engine: string;
  target: string;
  endpoint: string;
  key: string;
  region: string;
  model: string;
}

export const DEFAULT_TRANSLATE_CONFIG: TranslateConfig = {
  engine: "mymemory",
  target: "简体中文",
  endpoint: "",
  key: "",
  region: "",
  model: "",
};

export const CACHE_MAX_ENTRIES = 20_000;
export const CACHE_MAX_BYTES = 8 * 1024 * 1024;

export function targetCode(label: string): string {
  switch (label) {
    case "繁體中文":
      return "zh-TW";
    case "English":
      return "en";
    case "日本語":
      return "ja";
    case "한국어":
      return "ko";
    default:
      return "zh-CN";
  }
}

function percent(s: string): string {
  const bytes = new TextEncoder().encode(s);
  let out = "";
  for (const b of bytes) {
    const c = String.fromCharCode(b);
    if (/[A-Za-z0-9\-_.~]/.test(c)) out += c;
    else out += "%" + b.toString(16).toUpperCase().padStart(2, "0");
  }
  return out;
}

function utf8Len(s: string): number {
  return new TextEncoder().encode(s).length;
}

/** Ordered cache keyed by source sentence with hard entry/byte caps (oldest keys trimmed first). */
export class TranslateCache {
  private map = new Map<string, string>();
  private bytes = 0;

  constructor(initial?: Record<string, string>) {
    if (initial) {
      for (const [k, v] of Object.entries(initial)) this.put(k, v);
    }
  }

  cached(text: string): string | undefined {
    return this.map.get(text);
  }

  put(text: string, zh: string): void {
    if (!text.trim() || !zh.trim()) return;
    const old = this.map.get(text);
    if (old !== undefined) {
      this.bytes -= utf8Len(old);
      this.map.delete(text);
    } else {
      this.bytes += utf8Len(text);
    }
    this.map.set(text, zh);
    this.bytes += utf8Len(zh);
    this.trim();
  }

  private trim(): void {
    while (this.map.size > CACHE_MAX_ENTRIES || this.bytes > CACHE_MAX_BYTES) {
      const first = this.map.keys().next();
      if (first.done) break;
      const k = first.value;
      const v = this.map.get(k)!;
      this.map.delete(k);
      this.bytes -= utf8Len(k) + utf8Len(v);
    }
  }

  get size(): number {
    return this.map.size;
  }

  clear(): void {
    this.map.clear();
    this.bytes = 0;
  }

  snapshot(): Record<string, string> {
    const out: Record<string, string> = {};
    for (const [k, v] of this.map) out[k] = v;
    return out;
  }
}

function parseGoogle(body: string): string {
  const v = JSON.parse(body);
  let out = "";
  if (Array.isArray(v?.[0])) {
    for (const seg of v[0]) if (typeof seg?.[0] === "string") out += seg[0];
  }
  if (!out) throw new Error("Google 返回空译文");
  return out;
}

function parseMyMemory(body: string, text: string): string {
  const v = JSON.parse(body);
  const out = v?.responseData?.translatedText;
  if (typeof out !== "string" || !out.trim()) throw new Error("MyMemory 返回空译文");
  return out;
}

function parseAzure(body: string): string {
  const v = JSON.parse(body);
  const out = v?.[0]?.translations?.[0]?.text;
  if (typeof out !== "string" || !out.trim()) throw new Error("微软翻译返回空译文");
  return out;
}

/** Translate one sentence using the configured engine. */
export async function translateOne(
  cfg: TranslateConfig,
  text: string,
  transport: HttpTransport = fetchTransport(),
): Promise<string> {
  const target = targetCode(cfg.target);
  const engine = cfg.engine || "mymemory";
  if (engine === "google") {
    const url = `https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=${target}&dt=t&q=${percent(text)}`;
    const res = await transport.request({ method: "GET", url });
    if (res.status >= 400) throw new Error(`Google 翻译请求失败（${res.status}）`);
    return parseGoogle(res.body);
  }
  if (engine === "mymemory") {
    const source = target === "zh-CN" ? "en" : "zh-CN";
    const url = `https://api.mymemory.translated.net/get?q=${percent(text)}&langpair=${source}|${encodeURIComponent(target)}`;
    const res = await transport.request({ method: "GET", url });
    if (res.status >= 400) throw new Error(`MyMemory 请求失败（${res.status}）`);
    return parseMyMemory(res.body, text);
  }
  if (engine === "microsoft" || engine === "azure") {
    const base = (cfg.endpoint.trim() || "https://api.cognitive.microsofttranslator.com").replace(/\/+$/, "");
    validateEndpoint(base);
    const headers: Record<string, string> = {
      "Content-Type": "application/json",
      "Ocp-Apim-Subscription-Key": cfg.key.trim(),
    };
    if (cfg.region.trim()) headers["Ocp-Apim-Subscription-Region"] = cfg.region.trim();
    const res = await transport.request({
      method: "POST",
      url: `${base}/translate?api-version=3.0&to=${target}`,
      headers,
      body: JSON.stringify([{ Text: text }]),
    });
    if (res.status >= 400) throw new Error(`微软翻译请求失败（${res.status}）`);
    return parseAzure(res.body);
  }
  if (engine === "openai") {
    const base = (cfg.endpoint.trim() || "https://api.openai.com/v1").replace(/\/+$/, "");
    validateEndpoint(base);
    const res = await transport.request({
      method: "POST",
      url: `${base}/chat/completions`,
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${cfg.key.trim()}` },
      body: JSON.stringify({
        model: cfg.model.trim() || "gpt-4o-mini",
        temperature: 0.2,
        messages: [
          { role: "system", content: `Translate the user's text into ${target}. Reply with the translation only.` },
          { role: "user", content: text },
        ],
      }),
    });
    if (res.status >= 400) throw new Error(`翻译接口请求失败（${res.status}）`);
    const v = JSON.parse(res.body);
    const out = v?.choices?.[0]?.message?.content;
    if (typeof out !== "string" || !out.trim()) throw new Error("翻译接口返回空译文");
    return out.trim();
  }
  throw new Error(`未知翻译引擎：${engine}`);
}

/** Translate a batch with in-memory cache hits (returns same length as input). */
export async function translateBatch(
  cfg: TranslateConfig,
  texts: string[],
  cache: TranslateCache,
  transport: HttpTransport = fetchTransport(),
): Promise<{ results: string[]; requests: number }> {
  const results: string[] = [];
  let requests = 0;
  for (const text of texts) {
    if (!text.trim()) {
      results.push("");
      continue;
    }
    const hit = cache.cached(text);
    if (hit !== undefined) {
      results.push(hit);
      continue;
    }
    requests += 1;
    const out = await translateOne(cfg, text, transport);
    cache.put(text, out);
    results.push(out);
  }
  return { results, requests };
}
