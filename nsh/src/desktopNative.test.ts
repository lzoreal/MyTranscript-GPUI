import { expect, test } from "nsh/test";
import { captionAt, cueIndexAtTime, lineIndexAt, sentenceCuesFor } from "./desktop/captions";

const TRACK = {
  transcript: [
    { time: 0, speaker: "主持人", text: "夜色缓缓合上城市的窗" },
    { time: 5, speaker: "主持人", text: "最后一班地铁驶过桥面" },
    { time: 12, speaker: "嘉宾", text: "我们沿着河岸慢慢走" },
  ],
  lyrics: [
    { time: 0, text: "夜色缓缓合上城市的窗" },
    { time: 16, text: "夜航的人不问终点" },
  ],
};

test("captions: active line follows playback time", () => {
  expect(lineIndexAt([], 0)).toBe(-1);
  expect(lineIndexAt(TRACK.lyrics, 0)).toBe(0);
  expect(lineIndexAt(TRACK.lyrics, 15.9)).toBe(0);
  expect(lineIndexAt(TRACK.lyrics, 16)).toBe(1);
  expect(lineIndexAt([{ time: 12 }], 0)).toBe(0);
  expect(lineIndexAt([{ time: 12 }], 12.04)).toBe(0);
  expect(lineIndexAt([{ time: 12 }], 12.06)).toBe(0);

  const first = captionAt(TRACK, 1);
  expect(first?.kind).toBe("transcript");
  expect(first?.index).toBe(0);
  expect(first?.speaker).toBe("主持人");
  expect(first?.text).toBe("夜色缓缓合上城市的窗");
  const last = captionAt(TRACK, 13);
  expect(last?.index).toBe(2);
  expect(last?.speaker).toBe("嘉宾");
  expect(last?.text).toBe("我们沿着河岸慢慢走");

  const musicOnly = { lyrics: TRACK.lyrics };
  const lyric = captionAt(musicOnly, 20);
  expect(lyric?.kind).toBe("lyrics");
  expect(lyric?.index).toBe(1);
  expect(lyric?.text).toBe("夜航的人不问终点");
  expect(lyric?.speaker).toBeNull();

  expect(captionAt({}, 1)).toBeNull();
  expect(captionAt(null, 1)).toBeNull();
  expect(captionAt({ transcript: [{ time: 0, speaker: "   ", text: "无说话人" }] }, 0)?.speaker).toBeNull();
});

test("captions: sentence cues bound each line and prefer transcript over lyrics", () => {
  const meta = { episodeId: "demo:night-flight", episodeTitle: "夜航", show: "MyTranscript Studio" };
  const src = sentenceCuesFor(TRACK, meta);
  expect(src?.kind).toBe("transcript");
  expect(src?.cues.length).toBe(3);
  expect(src?.cues[0]).toEqual({ t: 0, end: 5, en: "夜色缓缓合上城市的窗" });
  expect(src?.cues[1]).toEqual({ t: 5, end: 12, en: "最后一班地铁驶过桥面" });
  expect(src?.cues[2]).toEqual({ t: 12, end: 16, en: "我们沿着河岸慢慢走" });
  expect(src?.meta).toEqual(meta);

  const lyrics = sentenceCuesFor({ lyrics: TRACK.lyrics }, { episodeId: "m1", episodeTitle: "歌", show: "歌手" });
  expect(lyrics?.kind).toBe("lyrics");
  expect(lyrics?.cues[0]).toEqual({ t: 0, end: 16, en: "夜色缓缓合上城市的窗" });
  expect(lyrics?.cues[1]).toEqual({ t: 16, end: 20, en: "夜航的人不问终点" });

  expect(sentenceCuesFor({}, meta)).toBeNull();
  expect(sentenceCuesFor(null, meta)).toBeNull();

  expect(cueIndexAtTime(src!.cues, 6)).toBe(1);
  expect(cueIndexAtTime(src!.cues, 0)).toBe(0);
  expect(cueIndexAtTime([], 0)).toBe(-1);
});
