import { expect, test } from "nsh/test";
import { base64ToBytes } from "../plugins/base64";
import {
  analyzeAudio,
  loudnessGain,
  setAudioBackend,
  silenceEndAt,
  toWav16k,
  waveformFromPcm16,
  type AudioBackend,
} from "./audio";
import {
  detectAsrEngine,
  segmentsToDoc,
  setAsrBackend,
  startAsrJob,
  transcribeAudio,
  type AsrBackend,
  type AsrJobState,
} from "./asr";
import { SAMPLE_MP4_BASE64 } from "./fixtures";
import { looksSrt, parseSrt, parseSrtEntries } from "./subtitles";
import { extractVideoFrame, ffmpegStatus, probeMedia, setVideoBackend } from "./video";

function makePcm(
  rate: number,
  channels: number,
  secs: number,
  toneHz: number,
  amp = 0.4,
  silentRanges: Array<[number, number]> = [],
): Int16Array {
  const frames = Math.round(rate * secs);
  const out = new Int16Array(frames * channels);
  for (let i = 0; i < frames; i++) {
    const t = i / rate;
    const silent = silentRanges.some(([a, b]) => t >= a && t < b);
    const v =
      silent || toneHz <= 0
        ? 0
        : Math.round(amp * Math.sin(2 * Math.PI * toneHz * t) * 32767);
    for (let c = 0; c < channels; c++) out[i * channels + c] = v;
  }
  return out;
}

function makeWav(
  rate: number,
  channels: number,
  secs: number,
  toneHz: number,
  silentRanges: Array<[number, number]> = [],
): Uint8Array {
  const pcm = makePcm(rate, channels, secs, toneHz, 0.4, silentRanges);
  const dataLen = pcm.length * 2;
  const buf = new ArrayBuffer(44 + dataLen);
  const view = new DataView(buf);
  const bytes = new Uint8Array(buf);
  const writeAscii = (offset: number, text: string) => {
    for (let i = 0; i < text.length; i++) bytes[offset + i] = text.charCodeAt(i);
  };
  writeAscii(0, "RIFF");
  view.setUint32(4, 36 + dataLen, true);
  writeAscii(8, "WAVE");
  writeAscii(12, "fmt ");
  view.setUint32(16, 16, true);
  view.setUint16(20, 1, true);
  view.setUint16(22, channels, true);
  view.setUint32(24, rate, true);
  view.setUint32(28, rate * channels * 2, true);
  view.setUint16(32, channels * 2, true);
  view.setUint16(34, 16, true);
  writeAscii(36, "data");
  view.setUint32(40, dataLen, true);
  for (let i = 0; i < pcm.length; i++) view.setInt16(44 + i * 2, pcm[i], true);
  return bytes;
}

test("audio: pcm16 waveform matches desktop audiograph semantics", () => {
  const rate = 16000;
  const pcm = makePcm(rate, 1, 4, 440, 0.4, [[1, 3]]);
  const wf = waveformFromPcm16(pcm, rate, 1, 50);
  expect(wf.durationSecs).toBeCloseTo(4, 2);
  expect(wf.peaks).toHaveLength(80);
  expect(wf.peak).toBeGreaterThan(0.35);
  expect(wf.peak).toBeLessThan(0.45);
  expect(wf.rmsMean).toBeGreaterThan(0.1);
  expect(wf.silences).toHaveLength(1);
  expect(wf.silences[0].start).toBeCloseTo(1, 1);
  expect(wf.silences[0].end).toBeCloseTo(3, 1);
  expect(silenceEndAt(wf.silences, 1.5)).toBeCloseTo(3, 1);
  expect(silenceEndAt(wf.silences, 0.5)).toBeNull();
  // 响度均衡增益在桌面端 0.25..2.0 的夹取范围内
  expect(loudnessGain(0.125)).toBeCloseTo(1, 3);
  expect(loudnessGain(0)).toBeLessThanOrEqual(2);
  expect(loudnessGain(0)).toBeGreaterThan(1.9);
  expect(loudnessGain(5)).toBe(0.25);
  expect(() => waveformFromPcm16(pcm, 0, 1)).toThrow();
  expect(() => waveformFromPcm16(pcm, 16000, 0)).toThrow();
});

test("audio: native analyze decodes wav and finds the silent gap", async () => {
  const bytes = makeWav(16000, 1, 4, 440, [[1, 3]]);
  const r = await analyzeAudio({ kind: "bytes", bytes, fileName: "tone.wav" }, { bucketMs: 50 });
  if (!r.ok) throw new Error(`analyze failed: ${r.error.code} ${r.error.message}`);
  expect(r.format).toBe("wav");
  expect(r.sampleRate).toBe(16000);
  expect(r.channels).toBe(1);
  expect(r.bucketMs).toBe(50);
  expect(r.durationSecs).toBeCloseTo(4, 1);
  expect(r.peaks.length).toBeGreaterThanOrEqual(78);
  expect(r.peaks.length).toBeLessThanOrEqual(82);
  expect(r.peak).toBeGreaterThan(0.2);
  expect(r.silences).toHaveLength(1);
  expect(r.silences[0].start).toBeGreaterThan(0.7);
  expect(r.silences[0].start).toBeLessThan(1.3);
  expect(r.silences[0].end).toBeGreaterThan(2.7);
  expect(r.silences[0].end).toBeLessThan(3.3);
});

test("audio: native toWav16k resamples 44.1k stereo to 16k mono", async () => {
  const bytes = makeWav(44100, 2, 0.25, 440);
  const r = await toWav16k({ kind: "bytes", bytes, fileName: "stereo.wav" });
  if (!r.ok) throw new Error(`convert failed: ${r.error.code} ${r.error.message}`);
  expect(r.sampleRate).toBe(16000);
  expect(r.channels).toBe(1);
  expect(r.samples).toBeGreaterThan(3980);
  expect(r.samples).toBeLessThan(4020);
  expect(r.durationSecs).toBeCloseTo(0.25, 2);
  expect(r.peak).toBeGreaterThan(0.2);
  expect(r.usedFfmpeg).toBe(false);
  if (!r.base64) throw new Error("missing wav base64");
  const wav = base64ToBytes(r.base64);
  expect(String.fromCharCode(wav[0], wav[1], wav[2], wav[3])).toBe("RIFF");
  expect(String.fromCharCode(wav[8], wav[9], wav[10], wav[11])).toBe("WAVE");
  const dv = new DataView(wav.buffer, wav.byteOffset, wav.byteLength);
  expect(dv.getUint32(24, true)).toBe(16000);
  expect(dv.getUint16(22, true)).toBe(1);
  expect(dv.getUint16(34, true)).toBe(16);
});

test("audio: native errors are structured and never fake data", async () => {
  const bad = await analyzeAudio({ kind: "bytes", bytes: new Uint8Array([1, 2, 3, 4, 5, 6, 7, 8]), fileName: "x.bin" });
  expect(bad.ok).toBe(false);
  if (!bad.ok) {
    expect(["unsupported_format", "invalid_media", "decode_failed"]).toContain(bad.error.code);
    expect(bad.error.message.length).toBeGreaterThan(0);
  }
  const bad64 = await analyzeAudio({ kind: "base64", base64: "!!!!", fileName: "x.wav" });
  expect(bad64.ok).toBe(false);
  if (!bad64.ok) expect(bad64.error.code).toBe("invalid_input");
  const badConvert = await toWav16k({ kind: "base64", base64: "!!!!", fileName: "x.bin" });
  expect(badConvert.ok).toBe(false);
  if (!badConvert.ok) expect(badConvert.error.code).toBe("invalid_input");
});

test("audio: injectable backend failures surface capability_unavailable", async () => {
  const fake: AudioBackend = {
    label: "fake",
    async analyze() {
      return { ok: false, error: { code: "capability_unavailable", message: "平台后端未接入" } };
    },
    async toWav16k() {
      return { ok: false, error: { code: "capability_unavailable", message: "平台后端未接入" } };
    },
  };
  const r = await analyzeAudio({ kind: "bytes", bytes: new Uint8Array([1, 2]) }, {}, fake);
  expect(r.ok).toBe(false);
  if (!r.ok) expect(r.error.code).toBe("capability_unavailable");
  setAudioBackend(fake);
  const r2 = await analyzeAudio({ kind: "bytes", bytes: new Uint8Array([1, 2]) });
  expect(r2.ok).toBe(false);
  setAudioBackend(null);
});

test("video: native probe parses real mp4 and wav metadata", async () => {
  const probe = await probeMedia({ kind: "base64", base64: SAMPLE_MP4_BASE64, fileName: "sample.mp4" });
  if (!probe.ok) throw new Error(`probe failed: ${probe.error.code} ${probe.error.message}`);
  expect(probe.format).toBe("mp4");
  expect(probe.container).toBe("MPEG-4");
  expect(probe.mime).toBe("video/mp4");
  expect(probe.durationSecs).toBeGreaterThan(0.8);
  expect(probe.durationSecs).toBeLessThan(1.2);
  expect(probe.sizeBytes).toBeGreaterThan(1000);
  const video = probe.streams.find((s) => s.kind === "video");
  const audio = probe.streams.find((s) => s.kind === "audio");
  if (!video || !audio) throw new Error("fixture should contain audio and video tracks");
  expect(video.codec).toBe("h264");
  expect(video.width).toBe(160);
  expect(video.height).toBe(90);
  expect(audio.codec).toBe("aac");
  expect(audio.channels).toBeGreaterThanOrEqual(1);
  expect(audio.sampleRate).toBeGreaterThan(40000);

  const wavProbe = await probeMedia({
    kind: "bytes",
    bytes: makeWav(16000, 1, 0.2, 440),
    fileName: "tone.wav",
  });
  if (!wavProbe.ok) throw new Error(`wav probe failed: ${wavProbe.error.code}`);
  expect(wavProbe.format).toBe("wav");
  expect(wavProbe.streams).toHaveLength(1);
  expect(wavProbe.streams[0].codec).toBe("pcm_s16le");
  expect(wavProbe.streams[0].sampleRate).toBe(16000);

  const bad = await probeMedia({ kind: "bytes", bytes: new Uint8Array(64), fileName: "junk.bin" });
  expect(bad.ok).toBe(false);
  if (!bad.ok) expect(bad.error.code).toBe("unsupported_format");
});

test("video: frame extraction returns jpeg or explicit ffmpeg_unavailable", async () => {
  const ff = await ffmpegStatus();
  const input = { kind: "base64" as const, base64: SAMPLE_MP4_BASE64, fileName: "sample.mp4" };
  const frame = await extractVideoFrame(input, 0.2, { maxWidth: 80 });
  if (ff.available) {
    if (!frame.ok) throw new Error(`extract frame failed: ${frame.error.code} ${frame.error.message}`);
    expect(frame.mime).toBe("image/jpeg");
    expect(frame.width).toBeGreaterThan(0);
    expect(frame.width).toBeLessThanOrEqual(80);
    expect(frame.height).toBeGreaterThan(0);
    expect(frame.height).toBeLessThanOrEqual(90);
    expect(frame.base64.length).toBeGreaterThan(100);
    expect(frame.dataUrl).toContain("data:image/jpeg;base64,");
    expect(frame.timeSecs).toBeCloseTo(0.2, 3);
  } else {
    expect(frame.ok).toBe(false);
    if (!frame.ok) expect(frame.error.code).toBe("ffmpeg_unavailable");
  }
  const negative = await extractVideoFrame(input, -1, { maxWidth: 80 });
  expect(negative.ok).toBe(false);
  if (!negative.ok) expect(negative.error.code).toBe("invalid_input");
});

test("video: injectable backend is honored and restored", async () => {
  const fake = {
    label: "fake-video",
    async probe() {
      return { ok: false as const, error: { code: "capability_unavailable", message: "未接入平台解码" } };
    },
    async extractFrame() {
      return { ok: false as const, error: { code: "ffmpeg_unavailable", message: "模拟无 ffmpeg" } };
    },
    async ffmpeg() {
      return { available: false, path: "", version: "", error: "模拟缺失" };
    },
  };
  setVideoBackend(fake);
  const p = await probeMedia({ kind: "bytes", bytes: new Uint8Array([1, 2, 3]) });
  expect(p.ok).toBe(false);
  if (!p.ok) expect(p.error.code).toBe("capability_unavailable");
  const f = await extractVideoFrame({ kind: "bytes", bytes: new Uint8Array([1, 2, 3]) }, 0);
  expect(f.ok).toBe(false);
  if (!f.ok) expect(f.error.code).toBe("ffmpeg_unavailable");
  const st = await ffmpegStatus();
  expect(st.available).toBe(false);
  setVideoBackend(null);
});

test("subtitles: SRT parsing handles BOM/CRLF/multiline/bilingual and skips junk", () => {
  const srt =
    "\ufeff1\r\n00:00:01,000 --> 00:00:03,500\r\nHello <i>world</i>\r\n\r\n" +
    "2\r\n00:00:04,250 --> 00:00:05,000\r\n你好\r\nHello\r\n\r\n" +
    "broken block\r\nwithout arrow\r\n\r\n" +
    "3\n00:00:06.5 --> 00:00:07.75\n{\\an8}Second line\ncontinues\n";
  expect(looksSrt(srt)).toBe(true);
  expect(looksSrt("WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nHi")).toBe(false);
  expect(looksSrt("plain text")).toBe(false);
  const entries = parseSrtEntries(srt);
  expect(entries).toHaveLength(3);
  expect(entries[0].start).toBe(1);
  expect(entries[0].end).toBe(3.5);
  expect(entries[0].en).toBe("Hello world");
  expect(entries[0].zh).toBeNull();
  expect(entries[1].en).toBe("Hello");
  expect(entries[1].zh).toBe("你好");
  expect(entries[2].start).toBe(6.5);
  expect(entries[2].end).toBe(7.75);
  expect(entries[2].en).toBe("Second line continues");

  const doc = parseSrt(srt);
  expect(doc.cues).toHaveLength(3);
  expect(doc.cues[0].en).toBe("Hello world");
  expect(doc.cues[0].words.length).toBeGreaterThan(0);
  expect(doc.cues[1].zh).toBe("你好");
  expect(doc.audio_secs).toBe(7.75);
});

function fakeAsr(overrides: Partial<AsrBackend> & { poll?: (jobId: string) => Promise<AsrJobState> }): AsrBackend & {
  calls: { detect: number; start: number; poll: number; cancel: number };
} {
  const calls = { detect: 0, start: 0, poll: 0, cancel: 0 };
  const base: AsrBackend = {
    label: "fake-asr",
    async detect() {
      calls.detect++;
      return { ok: true, backend: "faster-whisper", python: "python", version: "1.0", platform: "test" };
    },
    async start() {
      calls.start++;
      return { ok: true, jobId: "job-1" };
    },
    async poll(jobId) {
      calls.poll++;
      return {
        jobId,
        state: "running",
        phase: "loading",
        pct: 0,
        atSecs: 0,
        durationSecs: 0,
        segments: [],
        model: "small.en",
        language: "en",
      };
    },
    async cancel() {
      calls.cancel++;
      return true;
    },
  };
  const merged = { ...base, ...overrides, calls } as AsrBackend & { calls: typeof calls };
  return merged;
}

test("asr: missing model/engine degrades with engine_unavailable and never starts a job", async () => {
  const fake = fakeAsr({
    async detect() {
      return {
        ok: false,
        backend: "faster-whisper",
        python: "",
        version: "",
        reason: "本机没有 Python 3.10 + faster-whisper",
        platform: "test",
      };
    },
  });
  const r = await transcribeAudio({ bytes: new Uint8Array([1, 2, 3]), fileName: "a.wav" }, {}, {}, fake);
  expect(r.ok).toBe(false);
  if (!r.ok) {
    expect(r.code).toBe("engine_unavailable");
    expect(r.error).toContain("faster-whisper");
    expect(r.cancelled).toBe(false);
    expect(r.segments).toHaveLength(0);
  }
  expect(fake.calls.start).toBe(0);
  setAsrBackend(fake);
  const status = await detectAsrEngine();
  expect(status.ok).toBe(false);
  expect(status.reason).toContain("faster-whisper");
  setAsrBackend(null);
});

test("asr: success flow polls progress, returns segments and builds Doc", async () => {
  let polls = 0;
  const doneSegments = [
    { t: 0.0, end: 1.2, text: "Hello" },
    { t: 1.3, end: 2.5, text: "world" },
  ];
  const fake = fakeAsr({
    async start() {
      return { ok: true, jobId: "job-ok" };
    },
    async poll(jobId) {
      polls++;
      if (polls === 1) {
        return {
          jobId,
          state: "running",
          phase: "running",
          pct: 40,
          atSecs: 1.0,
          durationSecs: 2.5,
          segments: [],
          model: "small.en",
          language: "en",
        };
      }
      return {
        jobId,
        state: "done",
        phase: "done",
        pct: 100,
        atSecs: 2.5,
        durationSecs: 2.5,
        segments: doneSegments,
        model: "small.en",
        language: "en",
      };
    },
  });
  const progress: number[] = [];
  const r = await transcribeAudio(
    { bytes: new Uint8Array([9, 8, 7]), fileName: "episode.mp3" },
    { model: "small.en", language: "en" },
    { pollMs: 0, onProgress: (p) => progress.push(p.pct) },
    fake,
  );
  if (!r.ok) throw new Error(`transcribe failed: ${r.code} ${r.error}`);
  expect(r.segments).toHaveLength(2);
  expect(r.text).toBe("Hello world");
  expect(r.durationSecs).toBeCloseTo(2.5, 3);
  expect(r.model).toBe("small.en");
  expect(progress).toContain(40);
  expect(progress[progress.length - 1]).toBe(100);

  const doc = segmentsToDoc(r.segments, r.durationSecs);
  expect(doc.cues).toHaveLength(2);
  expect(doc.cues[0].t).toBe(0);
  expect(doc.cues[0].end).toBe(1.2);
  expect(doc.cues[0].en).toBe("Hello");
  expect(doc.cues[0].zh).toBeNull();
  expect(doc.cues[0].words.length).toBeGreaterThan(0);
  expect(doc.cues[1].end).toBe(2.5);
  expect(doc.audio_secs).toBeCloseTo(2.5, 3);
});

test("asr: job errors, busy start and empty input are reported explicitly", async () => {
  const errored = fakeAsr({
    async poll(jobId) {
      return {
        jobId,
        state: "error",
        phase: "error",
        pct: 10,
        atSecs: 0.2,
        durationSecs: 2,
        segments: [],
        error: { code: "transcription_failed", message: "模型文件损坏" },
        model: "small.en",
        language: "en",
      };
    },
  });
  const fail1 = await transcribeAudio(
    { bytes: new Uint8Array([1]), fileName: "a.wav" },
    {},
    { pollMs: 0 },
    errored,
  );
  expect(fail1.ok).toBe(false);
  if (!fail1.ok) {
    expect(fail1.code).toBe("transcription_failed");
    expect(fail1.error).toContain("模型文件损坏");
  }

  const busy = fakeAsr({
    async start() {
      return { ok: false, error: { code: "busy", message: "已有转写任务在运行" } };
    },
  });
  const fail2 = await transcribeAudio(
    { bytes: new Uint8Array([1]), fileName: "a.wav" },
    {},
    { pollMs: 0 },
    busy,
  );
  expect(fail2.ok).toBe(false);
  if (!fail2.ok) expect(fail2.code).toBe("busy");

  const empty = await transcribeAudio({ bytes: new Uint8Array(0), fileName: "a.wav" }, {}, {}, fakeAsr({}));
  expect(empty.ok).toBe(false);
  if (!empty.ok) expect(empty.code).toBe("invalid_input");
});

test("asr: cancellation stops polling and asks the backend to cancel the job", async () => {
  const fake = fakeAsr({});
  let progressCount = 0;
  const result = await transcribeAudio(
    { bytes: new Uint8Array([5, 5]), fileName: "long.mp3" },
    {},
    {
      pollMs: 0,
      onProgress: () => {
        progressCount++;
      },
      shouldCancel: () => progressCount >= 1,
    },
    fake,
  );
  expect(result.ok).toBe(false);
  if (!result.ok) {
    expect(result.code).toBe("cancelled");
    expect(result.cancelled).toBe(true);
    expect(result.error).toBe("已取消转写");
  }
  expect(fake.calls.cancel).toBe(1);
  expect(fake.calls.poll).toBe(1);
});

test("asr: startAsrJob validates input and exposes cancel/poll handles", async () => {
  const invalid = await startAsrJob({ bytes: new Uint8Array(0) }, {}, fakeAsr({}));
  expect(invalid.ok).toBe(false);
  if (!invalid.ok) expect(invalid.error.code).toBe("invalid_input");
  const fake = fakeAsr({
    async poll(jobId) {
      return {
        jobId,
        state: "done",
        phase: "done",
        pct: 100,
        atSecs: 1,
        durationSecs: 1,
        segments: [{ t: 0, end: 1, text: "ok" }],
        model: "small",
        language: "auto",
      };
    },
  });
  const handle = await startAsrJob({ bytes: new Uint8Array([1, 2]) }, { model: "small", language: "auto" }, fake);
  if (!handle.ok) throw new Error(`start failed: ${handle.error.code}`);
  const snap = await handle.poll();
  expect(snap.state).toBe("done");
  expect(snap.segments).toHaveLength(1);
  expect(await handle.cancel()).toBe(true);
});

test("asr: native engine detection is structured (and unavailable degrades cleanly)", async () => {
  const engine = await detectAsrEngine();
  expect(engine.backend).toBe("faster-whisper");
  expect(typeof engine.ok).toBe("boolean");
  expect(engine.platform.length).toBeGreaterThan(0);
  if (!engine.ok) {
    expect(engine.reason).toBeTruthy();
    const wav = makeWav(16000, 1, 0.1, 440);
    const r = await transcribeAudio({ bytes: wav, fileName: "tone.wav" }, {}, {}, undefined);
    expect(r.ok).toBe(false);
    if (!r.ok) {
      expect(r.code).toBe("engine_unavailable");
      expect(r.error.length).toBeGreaterThan(0);
    }
  } else {
    expect(engine.python.length).toBeGreaterThan(0);
  }
});
