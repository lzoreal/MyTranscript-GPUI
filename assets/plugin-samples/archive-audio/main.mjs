// 示例 JS 音源插件：Internet Archive 免费音频。
// API 覆盖：搜索 → 作品详情 → 音轨列表 → 播放地址 / 封面 / 歌词。
// 仅通过宿主虚拟模块 `mytranscript` 发起受控 HTTPS 请求，不接触文件系统。
import { http } from "mytranscript";

const SOURCE_ID = "archive-audio";
const ARCHIVE = "https://archive.org";
const AUDIO_FORMATS = /^(VBR MP3|128Kbps MP3|64Kbps MP3|MP3|Ogg Vorbis|Flac|24bit Flac|AAC)$/i;

function textOf(value) {
  if (Array.isArray(value)) return value.filter(Boolean).join(" / ");
  if (value === undefined || value === null) return "";
  return String(value);
}

function getJson(url) {
  const response = http.get(url, { headers: { Accept: "application/json" } });
  if (response.status < 200 || response.status >= 300) {
    throw new Error("Internet Archive 返回 HTTP " + response.status);
  }
  return JSON.parse(response.body);
}

function encodePath(path) {
  return String(path)
    .split("/")
    .filter((part) => part.length > 0)
    .map((part) => encodeURIComponent(part))
    .join("/");
}

function stripArchivePrefix(id) {
  return String(id || "").replace(/^archive:/, "");
}

function coverUrl(identifier) {
  return ARCHIVE + "/services/img/" + encodeURIComponent(identifier);
}

function workFromDoc(doc) {
  const identifier = textOf(doc.identifier);
  return {
    id: "archive:" + identifier,
    title: textOf(doc.title) || identifier,
    creator: textOf(doc.creator),
    description: textOf(doc.description),
    coverUrl: coverUrl(identifier),
    mediaType: "music",
    sourceId: SOURCE_ID,
    webUrl: ARCHIVE + "/details/" + encodeURIComponent(identifier),
  };
}

function searchDocs(query, extra, rows) {
  const clauses = ["mediatype:(audio)"];
  if (extra) clauses.push(extra);
  const keyword = String(query || "").trim();
  if (keyword) clauses.push("(" + keyword + ")");
  const q = clauses.join(" AND ");
  const params = [
    "q=" + encodeURIComponent(q),
    "fl[]=identifier",
    "fl[]=title",
    "fl[]=creator",
    "fl[]=description",
    "rows=" + (rows || 20),
    "page=1",
    "output=json",
  ].join("&");
  const data = getJson(ARCHIVE + "/advancedsearch.php?" + params);
  return (data.response && data.response.docs) || [];
}

function audioFiles(metadata) {
  const files = (metadata && metadata.files) || [];
  return files.filter((file) => {
    const name = String(file.name || "");
    return AUDIO_FORMATS.test(String(file.format || "")) && /\.(mp3|ogg|oga|flac|m4a|aac)$/i.test(name);
  });
}

function trackFromFile(identifier, file, index) {
  const name = String(file.name || "");
  const title = textOf(file.title) || name.split("/").pop() || ("音轨 " + (index + 1));
  return {
    id: identifier + "/" + name,
    title: title,
    artist: textOf(file.artist) || textOf(file.creator),
    album: textOf(file.album),
    index: index,
    duration: Number(file.length) || undefined,
    format: String(file.format || ""),
    mime: /\.flac$/i.test(name) ? "audio/flac" : (/\.(ogg|oga)$/i.test(name) ? "audio/ogg" : "audio/mpeg"),
  };
}

function identifierFromTrack(track) {
  const id = String((track && track.id) || "");
  return id.split("/")[0] || "";
}

export default {
  async activate(ctx) {
ctx.sources.register({
  async search(query, options) {
    const page = options && typeof options.page === "number" ? options.page : 1;
    const docs = searchDocs(query, "", 20);
    const items = docs.map(workFromDoc).filter((work) => work.id !== "archive:");
    const start = (page - 1) * 20;
    return { items: items.slice(start, start + 20), page: page, hasMore: items.length >= 20 };
  },

  async getDetail(id, payload) {
    const identifier = stripArchivePrefix(id);
    if (!identifier) throw new Error("缺少作品 id");
    const metadata = getJson(ARCHIVE + "/metadata/" + encodeURIComponent(identifier));
    const info = metadata.metadata || {};
    const tracks = audioFiles(metadata).map((file, i) => trackFromFile(identifier, file, i));
    return {
      id: "archive:" + identifier,
      title: textOf(info.title) || identifier,
      creator: textOf(info.creator),
      description: textOf(info.description),
      coverUrl: coverUrl(identifier),
      mediaType: "music",
      sourceId: SOURCE_ID,
      webUrl: ARCHIVE + "/details/" + encodeURIComponent(identifier),
      tracks: tracks,
    };
  },

  async getTracks(workId, page) {
    const identifier = stripArchivePrefix(workId);
    if (!identifier) throw new Error("缺少作品 id");
    const metadata = getJson(ARCHIVE + "/metadata/" + encodeURIComponent(identifier));
    const all = audioFiles(metadata).map((file, i) => trackFromFile(identifier, file, i));
    const offset = page && typeof page.offset === "number" ? page.offset : 0;
    const limit = page && typeof page.limit === "number" ? page.limit : 50;
    return { items: all.slice(offset, offset + limit), total: all.length, offset: offset };
  },

  async getStream(track) {
    const id = String((track && track.id) || "");
    const parts = id.split("/");
    const identifier = parts.shift();
    if (!identifier || parts.length === 0) throw new Error("音轨 id 无效");
    const filename = parts.join("/");
    return {
      url: ARCHIVE + "/download/" + encodeURIComponent(identifier) + "/" + encodePath(filename),
      mime: (track && track.mime) || "audio/mpeg",
      quality: "standard",
    };
  },

  async getCover(work) {
    const identifier = stripArchivePrefix(work && (work.id || work));
    return { url: coverUrl(identifier) };
  },

  async getLyrics() {
    return null;
  },

  async getPlaylists(query) {
    const curated = [
      { id: "collection:opensource_audio", title: "社区共享音频", description: "Internet Archive 开放音频合集" },
      { id: "collection:etree", title: "现场音乐档案", description: "乐队授权的现场录音" },
      { id: "collection:librivoxaudio", title: "LibriVox 有声书", description: "公共领域有声书" },
    ];
    const keyword = String(query || "").trim().toLowerCase();
    const filtered = keyword
      ? curated.filter((item) => (item.title + " " + item.description).toLowerCase().includes(keyword))
      : curated;
    return { items: filtered };
  },
});

ctx.commands.register({
  id: "browse-curated",
  title: "浏览自由音频合集",
  async handler(args) {
    const collection = (args && args.collection) || "opensource_audio";
    const docs = searchDocs("", "collection:(" + collection + ")", 10);
    return { items: docs.map(workFromDoc) };
  },
});

ctx.ui.register({
  render() {
    return {
      component: "page",
      props: {},
      children: [
        {
          component: "text",
          props: { text: "Internet Archive 免费音频：按关键词检索开放音频与现场录音。" },
          children: [],
        },
      ],
    };
  },
});
  },
};