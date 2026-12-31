// Persisted ad-skip settings: nsh Storage key `mt.nsh.adplayer`.

import { Storage, signal } from "nsh";
import { KEYS, saveJSON } from "../study/store";
import { defaultAdPlayerSettings, parseAdPlayerSettings, type AdPlayerSettings } from "./adplayer";

export const adPlayerSettings = signal<AdPlayerSettings>(defaultAdPlayerSettings());

export async function bootstrapAdPlayer(): Promise<void> {
  try {
    const raw = await Storage.getItem(KEYS.adPlayer);
    if (raw) adPlayerSettings.set(parseAdPlayerSettings(JSON.parse(raw)));
  } catch {
    /* corrupt settings keep conservative defaults (auto skip off) */
  }
}

export function updateAdPlayerSettings(next: AdPlayerSettings): void {
  adPlayerSettings.set({ ...next });
  void saveJSON(
    {
      getItem: (k) => Storage.getItem(k),
      setItem: (k, v) => Storage.setItem(k, v),
      removeItem: (k) => Storage.removeItem(k),
    },
    KEYS.adPlayer,
    next,
  );
}
