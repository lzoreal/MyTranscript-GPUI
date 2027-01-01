// Sentence drills: cloze / dictation pure algorithms (ported from mt-core practice.rs).

export function normText(text: string): string {
  let out = "";
  for (const ch of text) {
    const c = ch.toLowerCase();
    if (/[a-z0-9'’]/.test(c)) out += c;
    else out += " ";
  }
  return out.split(/\s+/).filter(Boolean).join(" ");
}

function isWordLike(w: string): boolean {
  const chars = Array.from(w);
  if (chars.length === 0) return false;
  if (!/[A-Za-z]/.test(chars[0])) return false;
  return chars.every((c) => /[A-Za-z'’\-]/.test(c));
}

export function targetWord(words: Iterable<string>, sentence: string): string {
  let best = "";
  for (const raw of words) {
    const w = raw.trim();
    if (!isWordLike(w)) continue;
    if (Array.from(w).length > Array.from(best).length) best = w;
  }
  if (best) return best;
  for (const raw of sentence.split(/\s+/)) {
    const w = raw.replace(/^[^\p{L}\p{N}'’]+|[^\p{L}\p{N}'’]+$/gu, "");
    if (Array.from(w).length > 4 && /[A-Za-z]/.test(w)) return w;
  }
  return "word";
}

export function cloze(sentence: string, target: string): string {
  if (!target) return sentence;
  const lowerS = sentence.toLowerCase();
  const lowerT = target.toLowerCase();
  const idx = lowerS.indexOf(lowerT);
  if (idx < 0) return sentence;
  // Map lowercase index back to original code units (lowercase may change length in rare locales).
  const startChars = Array.from(lowerS.slice(0, idx)).length;
  const origChars = Array.from(sentence);
  const start = origChars.slice(0, startChars).join("").length;
  const end = start + target.length;
  return `${sentence.slice(0, start)}____${sentence.slice(end)}`;
}

export function checkCloze(input: string, target: string): boolean {
  const a = normText(input).replace(/\s+/g, "");
  const b = normText(target).replace(/\s+/g, "");
  return b.length > 0 && a === b;
}

export function dictationPct(input: string, answer: string): number {
  const a = normText(input).split(/\s+/).filter(Boolean);
  const b = normText(answer).split(/\s+/).filter(Boolean);
  if (b.length === 0) return 0;
  let hit = 0;
  for (let i = 0; i < a.length; i++) if (i < b.length && a[i] === b[i]) hit += 1;
  return Math.round((hit / b.length) * 100);
}
