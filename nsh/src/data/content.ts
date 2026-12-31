// Curated content for the nsh port: taxonomy labels, built-in demo track and plugins.

export interface Category {
  id: string;
  label: string;
  children: { id: string; label: string }[];
}

export const CATEGORIES: Category[] = [
  { id: "news", label: "新闻", children: [{ id: "news", label: "综合新闻" }, { id: "local-news", label: "地方新闻" }, { id: "world-news", label: "国际新闻" }, { id: "business", label: "财经" }, { id: "technology", label: "科技" }, { id: "health-news", label: "健康资讯" }] },
  { id: "music", label: "音乐", children: [{ id: "pop", label: "流行" }, { id: "jazz", label: "爵士" }, { id: "blues", label: "蓝调" }, { id: "classical", label: "古典" }, { id: "rock", label: "摇滚" }, { id: "electronic", label: "电子" }, { id: "ambient", label: "氛围" }, { id: "hits", label: "热歌" }] },
  { id: "talk", label: "谈话", children: [{ id: "talk", label: "谈话" }, { id: "podcast", label: "播客" }, { id: "comedy", label: "喜剧" }, { id: "education", label: "教育" }] },
  { id: "sports", label: "体育", children: [{ id: "sports", label: "体育综合" }, { id: "football", label: "足球" }, { id: "boxing", label: "拳击" }] },
  { id: "culture", label: "文化", children: [{ id: "culture", label: "文化" }, { id: "arts", label: "艺术" }, { id: "history", label: "历史" }, { id: "books", label: "读书" }, { id: "literature", label: "文学" }] },
  { id: "lifestyle", label: "生活", children: [{ id: "lifestyle", label: "生活" }, { id: "health", label: "健康" }, { id: "home", label: "家居" }, { id: "fashion", label: "时尚" }] },
  { id: "religion", label: "宗教", children: [{ id: "religion", label: "宗教" }, { id: "christian", label: "基督教" }, { id: "buddhism", label: "佛教" }] },
  { id: "entertainment", label: "娱乐", children: [{ id: "entertainment", label: "娱乐" }, { id: "gaming", label: "游戏" }, { id: "drama", label: "戏剧" }] },
  { id: "kids", label: "少儿", children: [{ id: "kids", label: "少儿" }, { id: "cartoons", label: "动画" }, { id: "parenting", label: "亲子" }] },
];

export function categoryLabel(id: string): string {
  return CATEGORIES.find((c) => c.id === id)?.label ?? id;
}

export interface LyricLine {
  time: number;
  text: string;
}

export interface TranscriptLine {
  time: number;
  speaker: string;
  text: string;
}

export const DEMO_LYRICS: LyricLine[] = [
  { time: 0, text: "夜色缓缓合上城市的窗" },
  { time: 4, text: "路口的灯把影子拉得很长" },
  { time: 8, text: "你听 风从江面吹过来" },
  { time: 12, text: "带着一点潮湿的月光" },
  { time: 16, text: "夜航的人不问终点" },
  { time: 20, text: "只把心事交给频率和远方" },
  { time: 24, text: "等天亮 再慢慢返航" },
];

export const DEMO_TRANSCRIPT: TranscriptLine[] = [
  { time: 0, speaker: "主持人", text: "这里是 MyTranscript 内置试听，一首写给深夜航行的人的歌。" },
  { time: 5, speaker: "主持人", text: "现在是夜里十一点，城市的音量刚刚降下来。" },
  { time: 10, speaker: "嘉宾", text: "我习惯在这个时间打开电台，让陌生的声音陪着。" },
  { time: 15, speaker: "主持人", text: "接下来这两句，留给还在路上的人。" },
  { time: 20, speaker: "主持人", text: "夜航的人不问终点，只把心事交给频率和远方。" },
  { time: 25, speaker: "主持人", text: "感谢收听，晚安。" },
];

// ---- 插件协议类型与内置插件由 src/plugins/ 统一提供 ----

export type {
  DeclarativeSlotConfig,
  InstalledPlugin,
  PluginManifest,
} from "../plugins";
export { BUILTIN_PLUGINS } from "../plugins";
