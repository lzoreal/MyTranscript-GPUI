// Speaker separation (ported from crates/mt-core/src/speaker.rs).
// Prefer explicit metadata (VTT <v name> / JSON speaker); fall back to a pause/question heuristic.

export interface SpeakerInfo {
  id: number;
  name: string;
  count: number;
  first_t: number;
  secs: number;
}

export interface SpeakerMap {
  ids: Array<number | null>;
  speakers: SpeakerInfo[];
  inferred: boolean;
}

export function overrideKey(epId: string, id: number): string {
  return `${epId}:${id}`;
}

export function displayName(custom: Record<string, string>, epId: string, sp: SpeakerInfo): string {
  const name = custom[overrideKey(epId, sp.id)];
  if (name) {
    const n = Array.from(name.trim()).slice(0, 24).join("");
    if (n) return n;
  }
  return sp.name;
}

/** Extract `<v name>` / `<v.class name>` from a VTT line. */
export function vttVoiceName(line: string): string | null {
  const i = line.indexOf("<v");
  if (i < 0) return null;
  const after = line.slice(i + 2);
  const end = after.indexOf(">");
  if (end < 0) return null;
  let inner = after.slice(0, end).trim();
  if (inner.startsWith(".")) {
    const m = inner.match(/\s+(.*)$/);
    inner = m ? m[1].trim() : "";
  }
  const name = inner.split("<")[0].trim();
  if (!name) return null;
  return Array.from(name).slice(0, 24).join("");
}

/** Read explicit speaker label from a transcript JSON segment. */
export function jsonSpeaker(seg: any): string | null {
  for (const key of ["speaker", "speaker_label", "speaker_name"]) {
    const v = seg?.[key];
    if (v === undefined || v === null) continue;
    if (typeof v === "string") {
      const s = v.trim();
      if (s) return Array.from(s).slice(0, 24).join("");
    }
    if (typeof v === "number" && Number.isInteger(v)) {
      return `说话人 ${v + 1}`;
    }
  }
  return null;
}

function isQuestionEnd(text: string): boolean {
  const t = text
    .trim()
    .replace(/["'”’」）)]+$/u, "")
    .trim();
  return t.endsWith("?") || t.endsWith("？");
}

function turnSwitch(gap: number, prev: string): boolean {
  return gap >= 1.6 || isQuestionEnd(prev);
}

export function resolveSpeakers(labels: Array<string | null | undefined>, times: Array<[number, number]>, texts: string[]): SpeakerMap {
  const n = Math.min(times.length, texts.length);
  const ids: Array<number | null> = new Array(n).fill(null);
  if (n === 0) return { ids: [], speakers: [], inferred: false };
  const hasExplicit = Array.from({ length: n }, (_, i) => labels[i]).some((l) => typeof l === "string" && l.trim() !== "");
  const nameToId = new Map<string, number>();
  const names: string[] = [];
  const intern = (label: string): number => {
    const existing = nameToId.get(label);
    if (existing !== undefined) return existing;
    const id = names.length;
    names.push(label);
    nameToId.set(label, id);
    return id;
  };

  if (hasExplicit) {
    let cur = 0;
    for (let i = 0; i < n; i++) {
      const l = labels[i];
      if (typeof l === "string" && l.trim() !== "") {
        cur = intern(l.trim());
        ids[i] = cur;
        continue;
      }
      if (i === 0) {
        cur = intern("说话人 1");
      } else if (names.length >= 2) {
        const gap = times[i][0] - times[i - 1][1];
        if (turnSwitch(gap, texts[i - 1])) {
          cur = (cur + 1) % names.length;
        }
      }
      ids[i] = cur;
    }
  } else {
    let cur = 0;
    let name1: number | null = null;
    let name2: number | null = null;
    for (let i = 0; i < n; i++) {
      if (i > 0) {
        const gap = times[i][0] - times[i - 1][1];
        if (turnSwitch(gap, texts[i - 1])) cur = 1 - cur;
      }
      if (cur === 0) {
        if (name1 === null) name1 = intern("说话人 1");
        ids[i] = name1;
      } else {
        if (name2 === null) name2 = intern("说话人 2");
        ids[i] = name2;
      }
    }
  }

  const speakers: SpeakerInfo[] = names.map((nm, i) => ({ id: i, name: nm, count: 0, first_t: Infinity, secs: 0 }));
  for (let i = 0; i < n; i++) {
    const id = ids[i];
    if (id === null) continue;
    const sp = speakers[id];
    if (!sp) continue;
    sp.count += 1;
    sp.first_t = Math.min(sp.first_t, times[i][0]);
    let d = times[i][1] - times[i][0];
    if (!Number.isFinite(d) || d <= 0) {
      const next = i + 1 < times.length ? times[i + 1][0] : times[i][0] + 2;
      d = Math.min(6, Math.max(0.2, next - times[i][0]));
    }
    sp.secs += Math.min(120, d);
  }
  const kept = speakers.filter((s) => s.count > 0);
  for (const s of kept) if (!Number.isFinite(s.first_t)) s.first_t = 0;
  return { ids, speakers: kept, inferred: !hasExplicit };
}
