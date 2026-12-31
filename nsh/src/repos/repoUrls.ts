// Theme/plugin repository URL validation and mirror derivation (ported from Android RepoUrls.kt).

export const DEFAULT_THEME_REPO = "https://github.com/lzoreal/MyTranscript-Themes";
export const DEFAULT_PLUGIN_REPO = "https://github.com/lzoreal/MyTranscript-Plugins";

const NAME_RE = /^[A-Za-z0-9_.-]+$/;
const BRANCH_RE = /^[A-Za-z0-9_.\-/]+$/;

interface ParsedHttps {
  host: string;
  path: string;
}

function parseHttps(text: string): ParsedHttps | null {
  if (!text.startsWith("https://")) return null;
  const rest = text.slice("https://".length);
  // Reject userinfo, query, fragment, whitespace or control characters.
  if (/[?#\s\u0000-\u001f\u007f]/.test(rest)) return null;
  if (rest.includes("@")) return null;
  const slash = rest.indexOf("/");
  const authority = slash < 0 ? rest : rest.slice(0, slash);
  const path = slash < 0 ? "" : rest.slice(slash);
  if (!authority) return null;
  const host = authority.toLowerCase();
  // Allow hostname[:port] only; no empty labels or IPv6 brackets with userinfo.
  if (!/^[a-z0-9.-]+(:\d{1,5})?$/.test(host)) return null;
  if (host.startsWith(".") || host.includes("..") || host.startsWith("-")) return null;
  return { host: host.includes(":") ? host.slice(0, host.indexOf(":")) : host, path };
}

/** Validates and normalizes an https repo URL; GitHub repos keep an optional `/tree/<branch>`. */
export function normalizeRepoUrl(raw: string): string | null {
  const text = raw.trim().replace(/\/+$/, "");
  if (text.length === 0 || text.length > 300) return null;
  if (!text.startsWith("https://")) return null;
  const parsed = parseHttps(text);
  if (!parsed) return null;
  if (parsed.host !== "github.com") return text;
  const parts = parsed.path.split("/").filter((p) => p.length > 0);
  if (parts.length < 2) return null;
  const owner = parts[0];
  const repo = parts[1].replace(/\.git$/, "");
  if (!NAME_RE.test(owner) || !NAME_RE.test(repo)) return null;
  if (parts.length === 2) return `https://github.com/${owner}/${repo}`;
  if (parts.length < 4 || parts[2] !== "tree") return null;
  const branch = parts.slice(3).join("/");
  if (!branch || !BRANCH_RE.test(branch)) return null;
  if (branch.split("/").some((p) => p === "." || p === "..")) return null;
  return `https://github.com/${owner}/${repo}/tree/${branch}`;
}

/** Empty input yields the default repo; invalid input yields null. */
export function normalizeRepoInput(raw: string, defaultRepo: string = DEFAULT_THEME_REPO): string | null {
  const text = raw.trim();
  if (text.length === 0) return defaultRepo;
  return normalizeRepoUrl(text);
}

/** Mirror roots for a repo, each ending with `/`. GitHub expands to jsDelivr (primary/backup) + raw. */
export function repoMirrors(repoUrl: string): string[] {
  const normalized = normalizeRepoUrl(repoUrl);
  if (!normalized) return [];
  const parsed = parseHttps(normalized);
  if (!parsed || parsed.host !== "github.com") {
    return [normalized.replace(/\/+$/, "") + "/"];
  }
  const parts = parsed.path.split("/").filter((p) => p.length > 0);
  const owner = parts[0];
  const repo = parts[1].replace(/\.git$/, "");
  const branch = parts.slice(3).join("/") || "main";
  return [
    `https://cdn.jsdelivr.net/gh/${owner}/${repo}@${branch}/`,
    `https://fastly.jsdelivr.net/gh/${owner}/${repo}@${branch}/`,
    `https://raw.githubusercontent.com/${owner}/${repo}/${branch}/`,
  ];
}
