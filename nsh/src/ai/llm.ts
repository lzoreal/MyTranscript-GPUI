// LLM protocol layer (ported from crates/mt-core/src/llm.rs).
// Pure protocol logic: providers, URL building, request bodies, response/model parsing, JSON extraction.
// Network IO goes through an injectable HttpTransport (see ./http).

import { fetchTransport, requestWithAbort, throwIfAborted, type HttpTransport } from "./http";

export type Protocol = "openai" | "claude" | "gemini";

export interface Provider {
  id: string;
  label: string;
  endpoint: string;
  model: string;
  proto: Protocol;
}

export const PROVIDERS: Provider[] = [
  { id: "openai", label: "OpenAI", endpoint: "https://api.openai.com/v1", model: "gpt-4o-mini", proto: "openai" },
  { id: "claude", label: "Claude", endpoint: "https://api.anthropic.com/v1/messages", model: "claude-3-5-sonnet-latest", proto: "claude" },
  { id: "gemini", label: "Gemini", endpoint: "https://generativelanguage.googleapis.com/v1beta", model: "gemini-3.5-flash-lite", proto: "gemini" },
  { id: "deepseek", label: "DeepSeek", endpoint: "https://api.deepseek.com/v1", model: "deepseek-chat", proto: "openai" },
  { id: "kimi", label: "Kimi", endpoint: "https://api.moonshot.cn/v1", model: "kimi-k2-0905-preview", proto: "openai" },
  { id: "glm", label: "GLM", endpoint: "https://open.bigmodel.cn/api/paas/v4", model: "glm-4-plus", proto: "openai" },
  { id: "custom", label: "自定义", endpoint: "", model: "", proto: "openai" },
];

export function provider(id: string): Provider | undefined {
  let key = id.trim().toLowerCase();
  if (key === "") key = "openai";
  else if (key === "anthropic") key = "claude";
  else if (key === "google") key = "gemini";
  else if (key === "openai-compatible") key = "custom";
  return PROVIDERS.find((p) => p.id === key);
}

/** Only HTTPS, or http loopback (localhost/127.0.0.1/[::1]) for local models. */
export function validateEndpoint(url: string): void {
  const s = url.trim();
  if (!s) throw new Error("请先填写接口地址");
  if (/[\s\u0000-\u001f\u007f]/.test(s)) throw new Error("接口地址不能包含空白或控制字符");
  const lower = s.toLowerCase();
  if (lower.startsWith("https://")) {
    const rest = lower.slice("https://".length);
    const host = rest.split(/[/?#]/)[0];
    if (host && !host.startsWith(":")) return;
  } else if (lower.startsWith("http://")) {
    const rest = lower.slice("http://".length);
    for (const host of ["127.0.0.1", "localhost", "[::1]"]) {
      if (rest.startsWith(host)) {
        const after = rest.slice(host.length);
        if (after === "" || after.startsWith(":") || after.startsWith("/") || after.startsWith("?") || after.startsWith("#")) return;
      }
    }
  }
  throw new Error("接口地址只允许 https://，或本机 http://localhost / http://127.0.0.1 / http://[::1]");
}

export function chatUrl(p: Provider, endpoint: string, model: string): string {
  const raw = endpoint.trim();
  let base = raw || p.endpoint;
  base = base.replace(/\/+$/, "");
  if (!base) throw new Error("请先填写 AI 接口地址");
  validateEndpoint(base);
  if (p.proto === "openai") {
    return base.endsWith("/chat/completions") ? base : `${base}/chat/completions`;
  }
  if (p.proto === "claude") {
    if (base.endsWith("/messages")) return base;
    if (base.endsWith("/v1")) return `${base}/messages`;
    return `${base}/v1/messages`;
  }
  if (base.includes(":generateContent")) return base;
  if (base.includes("{model}")) return base.replaceAll("{model}", model);
  if (base.includes("/models/")) return `${base}:generateContent`;
  if (base.endsWith("/models")) return `${base}/${model}:generateContent`;
  return `${base}/models/${model}:generateContent`;
}

export function modelsUrl(p: Provider, endpoint: string): string {
  const raw = endpoint.trim();
  let base = (raw || p.endpoint).replace(/\/+$/, "");
  if (!base) throw new Error("请先填写 AI 接口地址");
  validateEndpoint(base);
  if (p.proto === "openai") {
    if (base.endsWith("/chat/completions")) base = base.slice(0, -"/chat/completions".length);
    return base.endsWith("/models") ? base : `${base}/models`;
  }
  if (p.proto === "claude") {
    if (base.endsWith("/models")) return base;
    if (base.endsWith("/messages")) return `${base.slice(0, -"/messages".length)}/models`;
    if (base.endsWith("/v1")) return `${base}/models`;
    return `${base}/v1/models`;
  }
  const gen = base.indexOf(":generateContent");
  if (gen >= 0) base = base.slice(0, gen);
  const mi = base.indexOf("/models/");
  if (mi >= 0) base = base.slice(0, mi + "/models".length);
  return base.endsWith("/models") ? base : `${base}/models`;
}

export function authHeaders(p: Provider, key: string): Array<[string, string]> {
  if (p.proto === "openai") return [["authorization", `Bearer ${key}`]];
  if (p.proto === "claude") return [["x-api-key", key], ["anthropic-version", "2023-06-01"]];
  return [["x-goog-api-key", key]];
}

export function chatBody(p: Provider, model: string, system: string, user: string): any {
  if (p.proto === "openai") {
    return {
      model,
      temperature: 0.3,
      messages: [
        { role: "system", content: system },
        { role: "user", content: user },
      ],
    };
  }
  if (p.proto === "claude") {
    return { model, max_tokens: 4096, temperature: 0.3, system, messages: [{ role: "user", content: user }] };
  }
  return {
    systemInstruction: { parts: [{ text: system }] },
    contents: [{ role: "user", parts: [{ text: user }] }],
    generationConfig: { temperature: 0.3, maxOutputTokens: 4096 },
  };
}

export function snippet(raw: string): string {
  const t = raw.trim();
  const chars = Array.from(t);
  if (chars.length <= 200) return t;
  return chars.slice(0, 200).join("") + "…";
}

export function parseChat(p: Provider, raw: string): string {
  let parsed: any;
  try {
    parsed = JSON.parse(raw);
  } catch {
    throw new Error(`AI 服务响应不是 JSON：${snippet(raw)}`);
  }
  if (p.proto === "openai") {
    const msg = parsed?.choices?.[0]?.message?.content;
    if (typeof msg === "string") return msg;
    if (Array.isArray(msg)) {
      const joined = msg.map((part) => (typeof part?.text === "string" ? part.text : "")).join("");
      if (joined) return joined;
    }
    throw new Error(`AI 服务响应缺少 choices[0].message.content：${snippet(raw)}`);
  }
  if (p.proto === "claude") {
    const joined = Array.isArray(parsed?.content)
      ? parsed.content.map((part: any) => (typeof part?.text === "string" ? part.text : "")).join("")
      : "";
    if (!joined) throw new Error(`Claude 响应缺少 content 文本：${snippet(raw)}`);
    return joined;
  }
  const joined = Array.isArray(parsed?.candidates?.[0]?.content?.parts)
    ? parsed.candidates[0].content.parts.map((part: any) => (typeof part?.text === "string" ? part.text : "")).join("")
    : "";
  if (!joined) {
    const reason = typeof parsed?.promptFeedback?.blockReason === "string" ? parsed.promptFeedback.blockReason : "";
    const tag = reason ? `（${reason}）` : "";
    throw new Error(`Gemini 没有返回文本${tag}：${snippet(raw)}`);
  }
  return joined;
}

export function parseModels(p: Provider, raw: string): Array<[string, string]> {
  let parsed: any;
  try {
    parsed = JSON.parse(raw);
  } catch {
    throw new Error(`模型列表响应不是 JSON：${snippet(raw)}`);
  }
  const out: Array<[string, string]> = [];
  if (p.proto === "gemini") {
    if (!Array.isArray(parsed?.models)) throw new Error(`模型列表响应缺少 models 数组：${snippet(raw)}`);
    for (const item of parsed.models) {
      const name = typeof item?.name === "string" ? item.name.trim() : "";
      if (!name) continue;
      const id = name.replace(/^models\//, "");
      if (!id) continue;
      if (Array.isArray(item?.supportedGenerationMethods) && !item.supportedGenerationMethods.includes("generateContent")) continue;
      out.push([id, typeof item?.displayName === "string" ? item.displayName : id]);
    }
    out.sort((a, b) => (a[0] < b[0] ? -1 : a[0] > b[0] ? 1 : 0));
    if (out.length === 0) throw new Error(`Gemini 没有返回可用的 generateContent 模型：${snippet(raw)}`);
    return out;
  }
  if (!Array.isArray(parsed?.data)) throw new Error(`模型列表响应缺少 data 数组：${snippet(raw)}`);
  for (const item of parsed.data) {
    const id = typeof item?.id === "string" ? item.id.trim() : "";
    if (!id) continue;
    const name = typeof item?.display_name === "string" ? item.display_name : typeof item?.name === "string" ? item.name : id;
    out.push([id, name]);
  }
  out.sort((a, b) => (a[0] < b[0] ? -1 : a[0] > b[0] ? 1 : 0));
  if (out.length === 0) throw new Error(`服务商没有返回可用模型：${snippet(raw)}`);
  return out;
}

/** Pull the first JSON object/array out of model text (strips ``` fences and chatter). */
export function extractJson(text: string): string | null {
  let t = text.trim();
  if (t.startsWith("```")) {
    let rest = t.slice(3).replace(/^json/, "").replace(/^JSON/, "").replace(/^\n/, "");
    const end = rest.lastIndexOf("```");
    t = end >= 0 ? rest.slice(0, end) : rest;
  }
  t = t.trim();
  let start = -1;
  for (let i = 0; i < t.length; i++) {
    if (t[i] === "{" || t[i] === "[") {
      start = i;
      break;
    }
  }
  if (start < 0) return null;
  const a = t.lastIndexOf("}");
  const b = t.lastIndexOf("]");
  const end = Math.max(a, b);
  if (end < start) return null;
  return t.slice(start, end + 1);
}

// ---------- Injectable chat client ----------

export interface LlmConfig {
  provider: string;
  endpoint: string;
  key: string;
  model: string;
}

export const DEFAULT_LLM_CONFIG: LlmConfig = { provider: "openai", endpoint: "", key: "", model: "" };

export interface ChatOptions {
  /** Cancels the in-flight model request; rejected with an AbortError when triggered. */
  signal?: AbortSignal;
}

export interface ChatClient {
  chat(system: string, user: string, options?: ChatOptions): Promise<string>;
}

export function resolveModel(p: Provider, cfg: LlmConfig): string {
  return cfg.model.trim() || p.model;
}

export function createHttpChatClient(cfg: LlmConfig, transport: HttpTransport = fetchTransport()): ChatClient {
  return {
    async chat(system, user, options) {
      const signal = options?.signal;
      throwIfAborted(signal);
      const p = provider(cfg.provider);
      if (!p) throw new Error("未知的 AI 服务商");
      const model = resolveModel(p, cfg);
      const url = chatUrl(p, cfg.endpoint, model);
      const headers: Record<string, string> = { "Content-Type": "application/json" };
      for (const [k, v] of authHeaders(p, cfg.key.trim())) headers[k] = v;
      const res = await requestWithAbort(
        transport,
        {
          method: "POST",
          url,
          headers,
          body: JSON.stringify(chatBody(p, model, system, user)),
          signal,
        },
        signal,
      );
      throwIfAborted(signal);
      if (res.status >= 400) throw new Error(`AI 请求失败（${res.status}）：${snippet(res.body)}`);
      return parseChat(p, res.body);
    },
  };
}

/** Run game: pass through to injected client (keeps call sites testable with a fake). */
export async function chatText(client: ChatClient, system: string, user: string, options?: ChatOptions): Promise<string> {
  return client.chat(system, user, options);
}
