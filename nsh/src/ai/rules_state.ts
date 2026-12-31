// Persisted smart-rule list: nsh Storage key `mt.nsh.rules`.

import { Storage, signal } from "nsh";
import { KEYS, saveJSON, type KeyValue } from "../study/store";
import { defaultRuleEntries, parseRuleEntries, type RuleEntry } from "./rules";

const kv: KeyValue = {
  getItem: (k) => Storage.getItem(k),
  setItem: (k, v) => Storage.setItem(k, v),
  removeItem: (k) => Storage.removeItem(k),
};

export const ruleEntries = signal<RuleEntry[]>(defaultRuleEntries());

export async function bootstrapRules(): Promise<void> {
  try {
    const raw = await Storage.getItem(KEYS.rules);
    if (!raw) return;
    const parsed = parseRuleEntries(JSON.parse(raw));
    if (parsed && parsed.length > 0) ruleEntries.set(parsed);
  } catch {
    /* corrupt rules fall back to defaults */
  }
}

export function commitRules(next: RuleEntry[]): void {
  ruleEntries.set(next);
  void saveJSON(kv, KEYS.rules, next);
}
