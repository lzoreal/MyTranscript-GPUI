// Time-zone aware date/time parsing for `now_playing_config`
// (time_zone, {date}, {date_kst}, prepare expire_at, pick_window).
//
// nsh's Intl only knows the device zone, UTC, fixed offsets and zones listed
// in nsh.json, so arbitrary IANA names (Asia/Seoul, Europe/Stockholm, ...)
// are resolved here with a compact offset + DST rule table.

import { type JsonObject, optString } from "./configValues";

function pad2(n: number): string {
  return n < 10 ? `0${n}` : String(n);
}

interface TimeParts {
  year: number;
  month: number;
  day: number;
  hour: number;
  minute: number;
  second: number;
}

function utcParts(ms: number): TimeParts {
  const d = new Date(ms);
  return {
    year: d.getUTCFullYear(),
    month: d.getUTCMonth() + 1,
    day: d.getUTCDate(),
    hour: d.getUTCHours(),
    minute: d.getUTCMinutes(),
    second: d.getUTCSeconds(),
  };
}

const MIN = 60_000;
const HOUR = 3_600_000;

const FIXED_ZONE_MINUTES: Record<string, number> = {
  UTC: 0,
  GMT: 0,
  "Etc/UTC": 0,
  "Etc/GMT": 0,
  Z: 0,
  "Asia/Seoul": 540,
  "Asia/Tokyo": 540,
  "Asia/Shanghai": 480,
  "Asia/Chongqing": 480,
  "Asia/Harbin": 480,
  "Asia/Hong_Kong": 480,
  "Asia/Taipei": 480,
  "Asia/Singapore": 480,
  "Asia/Kuala_Lumpur": 480,
  "Asia/Manila": 480,
  "Asia/Bangkok": 420,
  "Asia/Jakarta": 420,
  "Asia/Ho_Chi_Minh": 420,
  "Asia/Dubai": 240,
  "Asia/Abu_Dhabi": 240,
  "Asia/Muscat": 240,
  "Asia/Kolkata": 330,
  "Asia/Calcutta": 330,
  "Asia/Mumbai": 330,
  "Asia/Delhi": 330,
  "Asia/Colombo": 330,
  "Asia/Kathmandu": 345,
  "Asia/Dhaka": 360,
  "Asia/Karachi": 300,
  "Asia/Tashkent": 300,
  "Asia/Almaty": 300,
  "Asia/Baku": 240,
  "Asia/Tbilisi": 240,
  "Asia/Yerevan": 240,
  "Asia/Baghdad": 180,
  "Asia/Riyadh": 180,
  "Asia/Kuwait": 180,
  "Asia/Qatar": 180,
  "Asia/Tehran": 210,
  "Asia/Yekaterinburg": 300,
  "Asia/Omsk": 360,
  "Asia/Novosibirsk": 420,
  "Asia/Krasnoyarsk": 420,
  "Asia/Irkutsk": 480,
  "Asia/Vladivostok": 600,
  "Asia/Kamchatka": 720,
  "Asia/Hebron": 120,
  "Asia/Gaza": 120,
  "Asia/Amman": 180,
  "Asia/Beirut": 120,
  "Asia/Damascus": 180,
  "Asia/Istanbul": 180,
  "Europe/Istanbul": 180,
  "Europe/Moscow": 180,
  "Europe/Minsk": 180,
  "Europe/Reykjavik": 0,
  "Europe/Kaliningrad": 120,
  "Europe/Samara": 240,
  "America/Phoenix": -420,
  "America/Honolulu": -600,
  "America/Puerto_Rico": -240,
  "America/Bogota": -300,
  "America/Lima": -300,
  "America/Quito": -300,
  "America/Caracas": -240,
  "America/La_Paz": -240,
  "America/Santiago": -240,
  "America/Buenos_Aires": -180,
  "America/Argentina/Buenos_Aires": -180,
  "America/Montevideo": -180,
  "America/Sao_Paulo": -180,
  "America/Brasilia": -180,
  "America/Fortaleza": -180,
  "America/Manaus": -240,
  "Africa/Johannesburg": 120,
  "Africa/Lagos": 60,
  "Africa/Nairobi": 180,
  "Africa/Accra": 0,
  "Africa/Dakar": 0,
  "Africa/Algiers": 60,
  "Africa/Tunis": 60,
  "Africa/Tripoli": 120,
  "Africa/Cairo": 120,
  "Africa/Casablanca": 60,
  "Australia/Perth": 480,
  "Australia/Brisbane": 600,
  "Australia/Darwin": 570,
  "Pacific/Guam": 600,
  "Pacific/Port_Moresby": 600,
  "Pacific/Noumea": 660,
  "Pacific/Fiji": 720,
  "Pacific/Tongatapu": 780,
  "Pacific/Apia": 780,
  "Atlantic/Azores": -60,
  "Atlantic/Madeira": 0,
};

const EU_STD_MINUTES: Record<string, number> = {
  "Europe/London": 0,
  "Europe/Dublin": 0,
  "Europe/Lisbon": 0,
  "Europe/Paris": 60,
  "Europe/Berlin": 60,
  "Europe/Stockholm": 60,
  "Europe/Oslo": 60,
  "Europe/Copenhagen": 60,
  "Europe/Amsterdam": 60,
  "Europe/Brussels": 60,
  "Europe/Luxembourg": 60,
  "Europe/Madrid": 60,
  "Europe/Barcelona": 60,
  "Europe/Rome": 60,
  "Europe/Vienna": 60,
  "Europe/Prague": 60,
  "Europe/Warsaw": 60,
  "Europe/Budapest": 60,
  "Europe/Zurich": 60,
  "Europe/Geneva": 60,
  "Europe/Munich": 60,
  "Europe/Hamburg": 60,
  "Europe/Frankfurt": 60,
  "Europe/Milan": 60,
  "Europe/Naples": 60,
  "Europe/Zagreb": 60,
  "Europe/Ljubljana": 60,
  "Europe/Bratislava": 60,
  "Europe/Belgrade": 60,
  "Europe/Sarajevo": 60,
  "Europe/Skopje": 60,
  "Europe/Tirane": 60,
  "Europe/Malta": 60,
  "Europe/Monaco": 60,
  "Europe/Vaduz": 60,
  "Europe/Athens": 120,
  "Europe/Bucharest": 120,
  "Europe/Sofia": 120,
  "Europe/Helsinki": 120,
  "Europe/Tallinn": 120,
  "Europe/Riga": 120,
  "Europe/Vilnius": 120,
  "Europe/Kyiv": 120,
  "Europe/Kiev": 120,
  "Europe/Chisinau": 120,
  "Europe/Nicosia": 120,
  "Atlantic/Canary": 0,
  "Atlantic/Faroe": 0,
};

const US_STD_MINUTES: Record<string, number> = {
  "America/New_York": -300,
  "America/Detroit": -300,
  "America/Toronto": -300,
  "America/Montreal": -300,
  "America/Indianapolis": -300,
  "America/Miami": -300,
  "America/Atlanta": -300,
  "America/Boston": -300,
  "America/Philadelphia": -300,
  "America/Washington": -300,
  "America/Chicago": -360,
  "America/Winnipeg": -360,
  "America/Dallas": -360,
  "America/Houston": -360,
  "America/Minneapolis": -360,
  "America/New_Orleans": -360,
  "America/Denver": -420,
  "America/Boise": -420,
  "America/Edmonton": -420,
  "America/Los_Angeles": -480,
  "America/Vancouver": -480,
  "America/Tijuana": -480,
  "America/Anchorage": -540,
  "America/Juneau": -540,
  "America/Halifax": -240,
  "America/St_Johns": -210,
};

const AU_STD_MINUTES: Record<string, number> = {
  "Australia/Sydney": 600,
  "Australia/Melbourne": 600,
  "Australia/Canberra": 600,
  "Australia/Hobart": 600,
  "Australia/Adelaide": 570,
  "Australia/Broken_Hill": 570,
};

const NZ_STD_MINUTES: Record<string, number> = {
  "Pacific/Auckland": 720,
  "Pacific/Chatham": 765,
};

type ZoneSpec =
  | { kind: "fixed"; offsetMs: number }
  | { kind: "eu"; stdMs: number }
  | { kind: "us"; stdMs: number }
  | { kind: "au"; stdMs: number }
  | { kind: "nz"; stdMs: number }
  | { kind: "intl" };

const zoneCache = new Map<string, ZoneSpec | null>();

function parseOffsetZone(raw: string): number | null {
  const m = /^(?:UTC|GMT)?\s*([+-])(\d{1,2})(?::?(\d{2}))?$/i.exec(raw);
  if (m) {
    const sign = m[1] === "-" ? -1 : 1;
    const hours = Number(m[2]);
    const minutes = Number(m[3] ?? "0");
    if (hours > 14 || minutes > 59) return null;
    return sign * (hours * 60 + minutes);
  }
  if (/^[+-]\d{2}:\d{2}$/.test(raw)) {
    const sign = raw[0] === "-" ? -1 : 1;
    return sign * (Number(raw.slice(1, 3)) * 60 + Number(raw.slice(4, 6)));
  }
  return null;
}

function intlProbe(zone: string): boolean {
  try {
    const fmt = new Intl.DateTimeFormat("en-GB", {
      timeZone: zone,
      year: "numeric",
      month: "2-digit",
      day: "2-digit",
      hour: "2-digit",
      minute: "2-digit",
      second: "2-digit",
      hourCycle: "h23",
    });
    fmt.formatToParts(new Date(0));
    return true;
  } catch {
    return false;
  }
}

function resolveZoneSpec(zone: string): ZoneSpec | null {
  const key = zone.trim();
  if (!key) return null;
  if (zoneCache.has(key)) return zoneCache.get(key) ?? null;
  let spec: ZoneSpec | null = null;
  const offsetMin = parseOffsetZone(key);
  if (offsetMin !== null) spec = { kind: "fixed", offsetMs: offsetMin * MIN };
  else if (Object.prototype.hasOwnProperty.call(FIXED_ZONE_MINUTES, key)) spec = { kind: "fixed", offsetMs: FIXED_ZONE_MINUTES[key]! * MIN };
  else if (Object.prototype.hasOwnProperty.call(EU_STD_MINUTES, key)) spec = { kind: "eu", stdMs: EU_STD_MINUTES[key]! * MIN };
  else if (Object.prototype.hasOwnProperty.call(US_STD_MINUTES, key)) spec = { kind: "us", stdMs: US_STD_MINUTES[key]! * MIN };
  else if (Object.prototype.hasOwnProperty.call(AU_STD_MINUTES, key)) spec = { kind: "au", stdMs: AU_STD_MINUTES[key]! * MIN };
  else if (Object.prototype.hasOwnProperty.call(NZ_STD_MINUTES, key)) spec = { kind: "nz", stdMs: NZ_STD_MINUTES[key]! * MIN };
  else if (intlProbe(key)) spec = { kind: "intl" };
  zoneCache.set(key, spec);
  return spec;
}

function dayOfWeek(year: number, month: number, day: number): number {
  return new Date(Date.UTC(year, month - 1, day)).getUTCDay();
}

function lastSunday(year: number, month: number): number {
  const lastDay = new Date(Date.UTC(year, month, 0)).getUTCDate();
  const dow = dayOfWeek(year, month, lastDay);
  return lastDay - dow;
}

function nthSunday(year: number, month: number, nth: number): number {
  const firstDow = dayOfWeek(year, month, 1);
  const firstSunday = 1 + ((7 - firstDow) % 7);
  return firstSunday + (nth - 1) * 7;
}

function euOffsetMs(t: number, stdMs: number): number {
  const year = new Date(t).getUTCFullYear();
  const start = Date.UTC(year, 2, lastSunday(year, 3), 1, 0, 0);
  const end = Date.UTC(year, 9, lastSunday(year, 10), 1, 0, 0);
  return t >= start && t < end ? stdMs + HOUR : stdMs;
}

function usOffsetMs(t: number, stdMs: number): number {
  const year = new Date(t).getUTCFullYear();
  const start = Date.UTC(year, 2, nthSunday(year, 3, 2), 2, 0, 0) - stdMs;
  const end = Date.UTC(year, 10, nthSunday(year, 11, 1), 2, 0, 0) - (stdMs + HOUR);
  return t >= start && t < end ? stdMs + HOUR : stdMs;
}

function auOffsetMs(t: number, stdMs: number): number {
  const year = new Date(t).getUTCFullYear();
  const end = Date.UTC(year, 3, nthSunday(year, 4, 1), 3, 0, 0) - (stdMs + HOUR);
  const start = Date.UTC(year, 9, nthSunday(year, 10, 1), 2, 0, 0) - stdMs;
  return t < end || t >= start ? stdMs + HOUR : stdMs;
}

function nzOffsetMs(t: number, stdMs: number): number {
  const year = new Date(t).getUTCFullYear();
  const end = Date.UTC(year, 3, nthSunday(year, 4, 1), 3, 0, 0) - (stdMs + HOUR);
  const start = Date.UTC(year, 8, lastSunday(year, 9), 2, 0, 0) - stdMs;
  return t < end || t >= start ? stdMs + HOUR : stdMs;
}

function intlOffsetMs(utcMs: number, zone: string): number {
  const fmt = new Intl.DateTimeFormat("en-GB", {
    timeZone: zone,
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
    hourCycle: "h23",
  });
  const parts = fmt.formatToParts(new Date(utcMs));
  const get = (type: string) => parts.find((p) => p.type === type)?.value ?? "";
  const hour = Number(get("hour"));
  const wall = Date.UTC(
    Number(get("year")),
    Number(get("month")) - 1,
    Number(get("day")),
    hour === 24 ? 0 : hour,
    Number(get("minute")),
    Number(get("second")),
  );
  return wall - Math.floor(utcMs / 1000) * 1000;
}

function zoneOffsetMs(utcMs: number, zone: string): number {
  const spec = resolveZoneSpec(zone);
  if (!spec) return 0;
  switch (spec.kind) {
    case "fixed":
      return spec.offsetMs;
    case "eu":
      return euOffsetMs(utcMs, spec.stdMs);
    case "us":
      return usOffsetMs(utcMs, spec.stdMs);
    case "au":
      return auOffsetMs(utcMs, spec.stdMs);
    case "nz":
      return nzOffsetMs(utcMs, spec.stdMs);
    case "intl":
      try {
        return intlOffsetMs(utcMs, zone);
      } catch {
        return 0;
      }
  }
}

function zoneTimeParts(ms: number, zone: string): TimeParts {
  return utcParts(ms + zoneOffsetMs(ms, zone));
}

/** 配置里的 time_zone，缺省/非法时回落 UTC（对齐 ZoneId.of fallback）。 */
export function configZoneId(config: JsonObject): string {
  const raw = optString(config, "time_zone").trim() || "UTC";
  return resolveZoneSpec(raw) !== null ? raw : "UTC";
}

function zonedLocalToMs(
  year: number,
  month: number,
  day: number,
  hour: number,
  minute: number,
  second: number,
  zone: string,
): number | null {
  if (
    month < 1 ||
    month > 12 ||
    day < 1 ||
    day > 31 ||
    hour < 0 ||
    hour > 23 ||
    minute < 0 ||
    minute > 59 ||
    second < 0 ||
    second > 59
  ) {
    return null;
  }
  const wall = Date.UTC(year, month - 1, day, hour, minute, second);
  const check = new Date(wall);
  if (check.getUTCFullYear() !== year || check.getUTCMonth() !== month - 1 || check.getUTCDate() !== day) return null;
  let guess = wall;
  for (let i = 0; i < 3; i++) {
    const offset = zoneOffsetMs(guess, zone);
    const next = wall - offset;
    if (next === guess) break;
    guess = next;
  }
  return guess;
}

export function dateStringInZone(ms: number, zone: string): string {
  const p = zoneTimeParts(ms, zone);
  return `${p.year}-${pad2(p.month)}-${pad2(p.day)}`;
}

export function compactDateInZone(ms: number, zone: string): string {
  const p = zoneTimeParts(ms, zone);
  return `${p.year}${pad2(p.month)}${pad2(p.day)}`;
}

function epochNumberToMs(value: number): number | null {
  if (!Number.isFinite(value) || value <= 0) return null;
  if (value >= 100_000_000_000) return value;
  if (value >= 100_000_000) return value * 1000;
  return null;
}

const ISO_LOCAL_RE = /^(\d{4})-(\d{2})-(\d{2})[T ](\d{1,2}):(\d{2})(?::(\d{2})(?:\.(\d{1,3}))?)?$/;
const DATE_TIME_RE = /^(\d{4}[-/]\d{1,2}[-/]\d{1,2})[ T](\d{1,2}):(\d{2})(?::(\d{2}))?$/;
const COMPACT_DATE_TIME_RE = /^(\d{4})(\d{2})(\d{2})(\d{2})(\d{2})(\d{2})?$/;

function parseStringTimeMs(raw: string, zone: string): number | null {
  let s = raw.trim();
  if (s.length >= 2 && s.startsWith('"') && s.endsWith('"')) s = s.slice(1, -1);
  if (!s) return null;
  if (/^\d+$/.test(s)) return epochNumberToMs(Number(s));
  if (s.includes("T")) {
    const explicitOffset = /(?:Z|[+-]\d{2}:?\d{2})$/i.test(s);
    if (explicitOffset) {
      const parsed = Date.parse(s);
      if (Number.isFinite(parsed)) return parsed;
    }
    const local = ISO_LOCAL_RE.exec(s);
    if (local) {
      const frac = (local[7] ?? "").padEnd(3, "0").slice(0, 3);
      const ms = zonedLocalToMs(
        Number(local[1]),
        Number(local[2]),
        Number(local[3]),
        Number(local[4]),
        Number(local[5]),
        Number(local[6] ?? "0"),
        zone,
      );
      return ms === null ? null : ms + Number(frac);
    }
    const parsed = Date.parse(s);
    return Number.isFinite(parsed) ? parsed : null;
  }
  const dateTime = DATE_TIME_RE.exec(s);
  if (dateTime) {
    const d = dateTime[1]!.replace(/\//g, "-").split("-");
    return zonedLocalToMs(
      Number(d[0]),
      Number(d[1]),
      Number(d[2]),
      Number(dateTime[2]),
      Number(dateTime[3]),
      Number(dateTime[4] ?? "0"),
      zone,
    );
  }
  const compact = COMPACT_DATE_TIME_RE.exec(s);
  if (compact) {
    return zonedLocalToMs(
      Number(compact[1]),
      Number(compact[2]),
      Number(compact[3]),
      Number(compact[4]),
      Number(compact[5]),
      Number(compact[6] ?? "0"),
      zone,
    );
  }
  return null;
}

export function parseTimeMs(raw: unknown, zone: string): number | null {
  if (raw === null || raw === undefined) return null;
  if (typeof raw === "number") return epochNumberToMs(Math.trunc(raw));
  if (typeof raw === "string") return parseStringTimeMs(raw, zone);
  return null;
}
