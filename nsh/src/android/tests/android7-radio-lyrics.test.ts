import { expect, test } from "nsh/test";
import { lrclibSearchUrl } from "../../content/lrc";
import {
  activeRadioLyricIndex,
  fetchRadioLyricsVersions,
  nextRadioLyricIndex,
  parseRadioLyricVersions,
  preferredRadioLyricIndex,
  radioLyricKey,
  radioLyricPositionSec,
  radioLyricVersionTitle,
  radioLyricsQueryUrl,
  radioLyricsSearchUrl,
} from "../player/radio/lyrics";

const LRCLIB_BODY = JSON.stringify([
  {
    id: 1,
    trackName: "Song",
    artistName: "Artist",
    albumName: "Album",
    duration: 200,
    syncedLyrics: "[00:01.00]Hello\n[00:05.50]World",
    plainLyrics: "Hello\nWorld",
  },
  {
    id: 2,
    trackName: "Song",
    artistName: "Other",
    albumName: "",
    duration: 199,
    syncedLyrics: null,
    plainLyrics: "Plain one\nPlain two",
  },
  {
    id: 3,
    trackName: "Instrumental",
    artistName: "Artist",
    duration: 100,
    syncedLyrics: null,
    plainLyrics: null,
  },
]);

function response(body: unknown, status = 200): any {
  const text = async () => (typeof body === "string" ? body : JSON.stringify(body));
  return { ok: status >= 200 && status < 300, status, text };
}

test("radio lyric key and URL helpers reuse lrc.ts", () => {
  expect(radioLyricKey("  Artist ", "  Song ")).toBe("artist|song");
  expect(radioLyricKey("", "Song")).toBe("|song");
  expect(radioLyricKey("Artist", "   ")).toBe("");
  expect(radioLyricsSearchUrl("Artist · extra", "Song")).toBe(lrclibSearchUrl("Artist · extra", "Song"));
  expect(radioLyricsSearchUrl("Artist · extra", "Song")).toBe(
    "https://lrclib.net/api/search?track_name=Song&artist_name=Artist&q=Artist%20Song",
  );
  expect(radioLyricsSearchUrl("", "My Song")).toBe("https://lrclib.net/api/search?track_name=My%20Song&q=My%20Song");
  expect(radioLyricsSearchUrl("Artist", "   ")).toBeNull();
  expect(radioLyricsQueryUrl("Artist Song")).toBe("https://lrclib.net/api/search?q=Artist%20Song");
  expect(radioLyricsQueryUrl("  ")).toBeNull();
});

test("version parsing, preference, cycling and title", () => {
  const versions = parseRadioLyricVersions(LRCLIB_BODY);
  expect(versions.length).toBe(2);
  expect(versions[0]!.synced).toBe(true);
  expect(versions[0]!.lines.length).toBe(2);
  expect(versions[0]!.lines[0]!.time).toBe(1);
  expect(versions[0]!.lines[0]!.text).toBe("Hello");
  expect(versions[0]!.lines[1]!.time).toBe(5.5);
  expect(versions[1]!.synced).toBe(false);
  expect(versions[1]!.lines.map((l) => l.text)).toEqual(["Plain one", "Plain two"]);
  expect(parseRadioLyricVersions("not json")).toEqual([]);
  expect(parseRadioLyricVersions({})).toEqual([]);
  expect(preferredRadioLyricIndex([versions[1]!, versions[0]!])).toBe(1);
  expect(preferredRadioLyricIndex([versions[1]!])).toBe(0);
  expect(preferredRadioLyricIndex([])).toBe(-1);
  expect(nextRadioLyricIndex(0, 2)).toBe(1);
  expect(nextRadioLyricIndex(1, 2)).toBe(0);
  expect(nextRadioLyricIndex(0, 1)).toBe(0);
  expect(nextRadioLyricIndex(0, 0)).toBe(-1);
  expect(radioLyricVersionTitle(versions[0]!)).toBe("Song · Artist · Album");
  expect(radioLyricVersionTitle(versions[1]!)).toBe("Song · Other");
  expect(radioLyricVersionTitle({ ...versions[0]!, trackName: "", artistName: "", albumName: "" })).toBe("歌词版本");
});

test("anchor position and active synced line match Android semantics", () => {
  const versions = parseRadioLyricVersions(LRCLIB_BODY);
  const synced = versions[0]!;
  const plain = versions[1]!;
  expect(radioLyricPositionSec(1000, 6000)).toBe(5);
  expect(radioLyricPositionSec(0, 6000)).toBe(0);
  expect(radioLyricPositionSec(6000, 1000)).toBe(0); // clock before anchor never goes negative
  expect(radioLyricPositionSec(1000, 6000, 500)).toBe(5.5);
  expect(activeRadioLyricIndex(synced, 0.5)).toBe(-1);
  expect(activeRadioLyricIndex(synced, 1.2)).toBe(0);
  expect(activeRadioLyricIndex(synced, 5.5)).toBe(1);
  expect(activeRadioLyricIndex(synced, 6)).toBe(1);
  expect(activeRadioLyricIndex(plain, 5)).toBe(-1);
  expect(activeRadioLyricIndex(null, 5)).toBe(-1);
});

test("fetchRadioLyricsVersions: success, empty, failures, timeout and abort", async () => {
  const calls: Array<{ url: string; init: any }> = [];
  const okFetch: any = async (url: string, init: any) => {
    calls.push({ url: String(url), init });
    return response(LRCLIB_BODY);
  };
  const ok = await fetchRadioLyricsVersions("Artist · extra", "Song", { fetchImpl: okFetch });
  expect(ok.status).toBe("ok");
  if (ok.status === "ok") {
    expect(ok.versions.length).toBe(2);
    expect(ok.versions[0]!.synced).toBe(true);
  }
  expect(calls[0]!.url).toBe("https://lrclib.net/api/search?track_name=Song&artist_name=Artist&q=Artist%20Song");
  expect(calls[0]!.init.headers.Accept).toBe("application/json");
  expect(calls[0]!.init.method).toBe("GET");

  const emptyFetch: any = async () => response([]);
  const empty = await fetchRadioLyricsVersions("Artist", "No Match", { fetchImpl: emptyFetch });
  expect(empty).toEqual({ status: "ok", versions: [] });

  let blankCalls = 0;
  const blankFetch: any = async () => {
    blankCalls++;
    return response([]);
  };
  const blank = await fetchRadioLyricsVersions("Artist", "   ", { fetchImpl: blankFetch });
  expect(blank).toEqual({ status: "ok", versions: [] });
  expect(blankCalls).toBe(0);

  const httpFail = await fetchRadioLyricsVersions("Artist", "Song", { fetchImpl: (async () => response("nope", 500)) as any });
  expect(httpFail).toEqual({ status: "error", message: "HTTP 500" });

  const badJson = await fetchRadioLyricsVersions("Artist", "Song", { fetchImpl: (async () => response("<html>oops</html>")) as any });
  expect(badJson).toEqual({ status: "error", message: "响应格式无效" });

  const notArray = await fetchRadioLyricsVersions("Artist", "Song", { fetchImpl: (async () => response({ error: "x" })) as any });
  expect(notArray).toEqual({ status: "error", message: "响应格式无效" });

  const netFail = await fetchRadioLyricsVersions("Artist", "Song", {
    fetchImpl: (async () => {
      throw new Error("dns error");
    }) as any,
  });
  expect(netFail).toEqual({ status: "error", message: "dns error" });

  const preAborted = new AbortController();
  preAborted.abort();
  const aborted = await fetchRadioLyricsVersions("Artist", "Song", { fetchImpl: okFetch, signal: preAborted.signal });
  expect(aborted).toEqual({ status: "aborted" });

  const abortCtrl = new AbortController();
  const pendingFetch: any = (_url: string, init: any) =>
    new Promise((_resolve, reject) => {
      init.signal.addEventListener("abort", () => reject(new Error("aborted")));
    });
  const pendingPromise = fetchRadioLyricsVersions("Artist", "Song", { fetchImpl: pendingFetch, signal: abortCtrl.signal });
  abortCtrl.abort();
  expect(await pendingPromise).toEqual({ status: "aborted" });

  const hangingFetch: any = (_url: string, init: any) =>
    new Promise((_resolve, reject) => {
      init.signal.addEventListener("abort", () => reject(new Error("aborted")));
    });
  const timeout = await fetchRadioLyricsVersions("Artist", "Song", { fetchImpl: hangingFetch, timeoutMs: 15 });
  expect(timeout).toEqual({ status: "error", message: "请求超时" });
});
