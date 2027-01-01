#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""离线电台语义分类与标签增强（不依赖网络 / 外部 LLM 密钥）。

由本仓库维护者（AI）直接设计多级分类体系与多语言词典，对
`assets/radio/catalog_seed.json` 做幂等增强：

  source_tags     首次增强时保留的原始目录 tags（再次运行以此为准）
  categories      一级分类 ID 数组（news / music / talk / sports / culture /
                  lifestyle / religion / entertainment / kids）
  subcategories   二级分类 ID 数组（jazz / pop / local-news / football ...）
  tags            面向界面展示的中文标签串（如「音乐 · 爵士 · 新闻」）

同时输出 `assets/radio/taxonomy.json` 供桌面端 / Android 端共享分类口径。
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
import unicodedata
from pathlib import Path
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parents[2]
SEED_PATH = ROOT / "assets" / "radio" / "catalog_seed.json"
TAXONOMY_PATH = ROOT / "assets" / "radio" / "taxonomy.json"

# 一级分类顺序即界面排序与分类数组顺序。
CATEGORY_ORDER = [
    "news",
    "music",
    "talk",
    "sports",
    "culture",
    "lifestyle",
    "religion",
    "entertainment",
    "kids",
]

CATEGORY_LABELS = {
    "news": "新闻",
    "music": "音乐",
    "talk": "谈话",
    "sports": "体育",
    "culture": "文化",
    "lifestyle": "生活",
    "religion": "宗教",
    "entertainment": "娱乐",
    "kids": "少儿",
}

# 二级分类：parent -> {id: 中文标签}。每个一级至少有一个通用子类。
TAXONOMY: dict[str, dict[str, str]] = {
    "news": {
        "news": "综合新闻",
        "local-news": "地方新闻",
        "world-news": "国际新闻",
        "business": "财经",
        "politics": "时政",
        "weather": "天气",
        "traffic": "交通",
        "science": "科学",
        "technology": "科技",
        "health-news": "健康资讯",
        "sports-news": "体育资讯",
    },
    "music": {
        "variety": "综合音乐",
        "pop": "流行",
        "top40": "榜单",
        "hits": "热歌",
        "rock": "摇滚",
        "classic-rock": "经典摇滚",
        "rocknroll": "摇滚乐",
        "alternative": "另类摇滚",
        "indie": "独立音乐",
        "metal": "金属",
        "punk": "朋克",
        "jazz": "爵士",
        "blues": "蓝调",
        "classical": "古典",
        "opera": "歌剧",
        "musical": "音乐剧",
        "electronic": "电子",
        "dance": "舞曲",
        "house": "浩室",
        "techno": "科技舞曲",
        "trance": "迷幻舞曲",
        "edm": "EDM",
        "hiphop": "嘻哈",
        "rnb": "节奏蓝调",
        "soul": "灵魂乐",
        "funk": "放克",
        "disco": "迪斯科",
        "folk": "民谣",
        "country": "乡村",
        "americana": "美式根源",
        "latin": "拉丁",
        "salsa": "萨尔萨",
        "reggaeton": "雷鬼顿",
        "reggae": "雷鬼",
        "afro": "非洲音乐",
        "world": "世界音乐",
        "chinese": "华语",
        "cantopop": "粤语",
        "kpop": "韩流",
        "jpop": "日系",
        "oldies": "怀旧金曲",
        "retro": "复古",
        "60s": "60年代",
        "70s": "70年代",
        "80s": "80年代",
        "90s": "90年代",
        "00s": "00年代",
        "easy": "轻音乐",
        "chillout": "休闲",
        "ambient": "氛围",
        "lounge": "沙发音乐",
        "acoustic": "原声",
        "soundtrack": "原声带",
        "gospel": "福音音乐",
        "christian-music": "基督教音乐",
        "schlager": "施拉格",
        "ballad": "抒情歌曲",
        "community-music": "社区音乐",
    },
    "talk": {
        "talk": "综合谈话",
        "interview": "访谈",
        "podcast": "播客",
        "current-affairs": "时事",
        "debate": "辩论",
        "phone-in": "热线互动",
        "storytelling": "故事",
        "audiobook": "有声书",
        "documentary": "纪实",
        "drama": "广播剧",
        "books": "文学",
        "family": "家庭",
        "education": "教育",
        "science-talk": "科普",
        "technology-talk": "科技",
        "old-time-radio": "老广播",
        "mystery": "悬疑",
        "community": "社区电台",
        "public-radio": "公共广播",
    },
    "sports": {
        "sports": "体育",
        "football": "足球",
        "basketball": "篮球",
        "baseball": "棒球",
        "tennis": "网球",
        "cricket": "板球",
        "rugby": "橄榄球",
        "hockey": "冰球",
        "motorsport": "赛车",
        "golf": "高尔夫",
        "boxing": "拳击",
        "esports": "电竞",
    },
    "culture": {
        "culture": "文化",
        "arts": "艺术",
        "theatre": "戏剧",
        "history": "历史",
        "literature": "文学",
        "cinema": "影视",
        "philosophy": "哲学",
        "heritage": "非遗民俗",
        "language": "语言",
    },
    "lifestyle": {
        "lifestyle": "生活方式",
        "food": "美食",
        "travel": "旅游",
        "health": "健康",
        "fashion": "时尚",
        "home": "家居",
        "cars": "汽车",
        "gardening": "园艺",
        "pets": "宠物",
        "outdoors": "户外",
        "personal-finance": "理财",
        "relationships": "情感",
        "parenting": "育儿",
    },
    "religion": {
        "religion": "宗教",
        "christian": "基督教",
        "catholic": "天主教",
        "protestant": "新教",
        "orthodox": "东正教",
        "islam": "伊斯兰教",
        "quran": "古兰经",
        "buddhism": "佛教",
        "hinduism": "印度教",
        "judaism": "犹太教",
        "sermons": "讲道",
        "meditation": "冥想",
        "spiritual": "灵修",
    },
    "entertainment": {
        "entertainment": "娱乐",
        "comedy": "喜剧",
        "satire": "讽刺",
        "celebrity": "明星",
        "gaming": "游戏",
        "quiz": "竞猜",
    },
    "kids": {
        "kids": "少儿",
        "childrens-music": "儿歌",
        "bedtime-stories": "睡前故事",
        "kids-education": "少儿教育",
        "cartoons": "动画",
    },
}

# 一级通用词（用于标签展示去重，不当作具体风格显示）。
GENERIC_SUBS = {
    "variety",
    "news",
    "talk",
    "sports",
    "culture",
    "lifestyle",
    "religion",
    "entertainment",
    "kids",
}

SUB_PARENT: dict[str, str] = {}
SUB_LABELS: dict[str, str] = {}
for _cat, _children in TAXONOMY.items():
    for _sub, _label in _children.items():
        assert _sub not in SUB_PARENT, f"duplicate subcategory id: {_sub}"
        SUB_PARENT[_sub] = _cat
        SUB_LABELS[_sub] = _label


def norm(text: str) -> str:
    """去重音、转小写、标点转空格；保留 CJK / 西里尔 / 阿拉伯等文字。"""
    if not text:
        return ""
    s = unicodedata.normalize("NFKD", str(text))
    s = "".join(ch for ch in s if not unicodedata.combining(ch))
    s = s.lower()
    s = re.sub(r"[\W_]+", " ", s, flags=re.UNICODE)
    return re.sub(r"\s+", " ", s).strip()


def split_camel(text: str) -> str:
    """PopTron / JazzFM / NewsTalk -> 分开书写，避免黏连词漏检。"""
    s = re.sub(r"([a-z0-9])([A-Z])", r"\1 \2", text)
    s = re.sub(r"([A-Z]+)([A-Z][a-z])", r"\1 \2", s)
    return s


def _term_regex(term: str) -> str:
    t = norm(term)
    if not t:
        return ""
    esc = re.escape(t)
    # 纯英文数字术语需要词边界；CJK / 西里尔等直接子串匹配。
    if re.fullmatch(r"[a-z0-9 ]+", t):
        return r"(?<![a-z0-9])" + esc + r"(?![a-z0-9])"
    return esc


RULES: list[tuple[re.Pattern[str], tuple[str, ...], tuple[str, ...]]] = []


def add(cats: tuple[str, ...], subs: tuple[str, ...], *terms: str) -> None:
    for c in cats:
        assert c in TAXONOMY, c
    for s in subs:
        assert s in SUB_PARENT, s
    parts: list[str] = []
    seen: set[str] = set()
    for term in terms:
        pat = _term_regex(term)
        if pat and pat not in seen:
            seen.add(pat)
            parts.append(pat)
    if not parts:
        return
    rx = re.compile("|".join(parts), re.IGNORECASE)
    RULES.append((rx, tuple(cats), tuple(subs)))


# ───────────────────────────── 新闻资讯 ─────────────────────────────
add(("news",), ("news",),
    "news", "newsroom", "newscast", "newsreel", "informacion", "información", "informativos",
    "info", "infos", "information", "informations", "informationen", "actualidad", "actualité",
    "actualités", "noticias", "notícias", "noticia", "notícia", "nachrichten", "journal",
    "journalistic", "novosti", "новости", "вести", "新闻", "新聞", "资讯", "資訊", "消息",
    "报道", "報導", "快讯", "快訊", "要闻", "要聞", "时事", "時事", "정보", "뉴스", "ニュース",
    "新闻报道", "新聞報導", "综合新闻", "綜合新聞", "全天新闻", "all news", "news 24",
    "24 hour news", "24h news", "24hs noticias", "newstalk", "news talk", "news and talk")
add(("news",), ("news", "local-news"),
    "local news", "locales", "noticias locales", "notícias locais", "local newsroom",
    "地方新闻", "地方新聞", "本地新闻", "本地新聞", "本地资讯", "城市新闻", "城市新聞",
    "city news", "community news", "regional news")
add(("news",), ("news", "world-news"),
    "world news", "international news", "internacional", "international", "internacionales",
    "welt", "monde", "world service", "global news", "foreign news", "exterior",
    "国际新闻", "國際新聞", "国际资讯", "國際資訊", "环球资讯", "環球資訊", "全球新闻",
    "世界新闻", "国际时讯", "國際時訊")
add(("news",), ("news", "business"),
    "business", "business news", "negocios", "negócios", "economia", "economía", "economie",
    "économie", "wirtschaft", "finanz", "finanzen", "financial news", "markets", "market",
    "stock market", "bolsa", "bourse", "mercado", "economy", "economics", "money news",
    "财经", "財經", "经济", "經濟", "商业", "商業", "金融", "股市", "股票", "证券",
    "證券", "产经", "產經", "财经资讯", "財經資訊")
add(("news", "talk"), ("news", "politics"),
    "politics", "political", "política", "politica", "politique", "politik", "politica",
    "government", "gobierno", "governo", "gouvernement", "congress", "parliament",
    "election", "elections", "elecciones", "eleições", "政治", "时政", "時政", "政府",
    "国会", "國會", "议会", "議會", "选举", "選舉", "政务", "政務")
add(("news",), ("news", "weather"),
    "weather", "weather report", "tiempo", "meteorologia", "meteorología", "météo",
    "meteo", "wetter", "clima", "forecast", "天气", "天氣", "气象", "氣象", "天气预报",
    "天氣預報", "交通天气", "路况天气")
add(("news",), ("news", "traffic"),
    "traffic", "traffic report", "trafico", "tráfico", "transito", "trânsito",
    "circulation", "verkehr", "路况", "路況", "交通", "交通广播", "交通廣播", "交通台",
    "交通資訊", "交通资讯", "实时路况", "實時路況", "塞车", "塞車")
add(("news", "talk"), ("news", "science", "science-talk"),
    "science", "sciences", "ciencia", "ciência", "ciencias", "ciências", "wissenschaft",
    "scientific", "science talk", "science friday", "popular science", "科学", "科學",
    "科普", "探索", "自然探索", "science news")
add(("news", "talk"), ("news", "technology", "technology-talk"),
    "technology", "tech", "tecnologia", "tecnología", "technologie", "technik", "digital",
    "digital life", "computing", "informatics", "informática", "internet", "gadgets",
    "artificial intelligence", "technology news", "tech news", "科技", "技術", "技术",
    "数码", "數碼", "互联网", "互聯網", "人工智能", "智能科技", "科技资讯", "科技資訊")
add(("news", "lifestyle"), ("health-news",),
    "health", "health news", "salud", "saúde", "santé", "gesundheit", "wellness",
    "well being", "healthcare", "medical", "medicine", "medicina", "mental health",
    "健康", "医疗", "醫療", "医学", "醫學", "养生", "養生", "心理健康", "健康资讯",
    "健康資訊", "保健")
add(("news", "sports"), ("sports-news", "sports"),
    "sports news", "sport news", "deportes", "esportes", "desporto", "sports update",
    "sports report", "体育新闻", "體育新聞", "体育资讯", "體育資訊", "赛事直播", "賽事直播")

# ───────────────────────────── 谈话人文 ─────────────────────────────
add(("talk",), ("talk",),
    "talk", "talks", "talking", "talk radio", "talk show", "talk shows", "conversation",
    "conversa", "conversación", "charla", "tertulia", "causerie", "gespräch", "rede",
    "谈话", "談話", "对话", "對話", "访谈节目", "訪談節目", "脱口秀", "脫口秀", "聊天",
    "聊天室", "夜谈", "夜談", "谈心", "談心", "广播谈话", "廣播談話")
add(("talk",), ("interview",),
    "interview", "interviews", "entrevista", "entrevistas", "entretien", "entretiens",
    "访谈", "訪談", "专访", "專訪", "人物专访", "人物專訪", "面对面", "面對面")
add(("talk",), ("podcast",),
    "podcast", "podcasts", "podcasting", "播客", " podcasts", "podcast radio", "播客电台",
    "播客電台", "播客节目", "播客節目")
add(("talk", "news"), ("current-affairs", "debate"),
    "current affairs", "current affair", "debate", "debates", "debat", "débat",
    "mesa redonda", "roundtable", "round table", "panel discussion", "时事", "時事",
    "时事评论", "時事評論", "新闻评论", "新聞評論", "辩论", "辯論", "圆桌", "圓桌",
    "时事辩论", "時事辯論", "公共事务", "公共事務")
add(("talk",), ("phone-in",),
    "phone in", "phone-in", "call in", "call-in", "hotline", "phone in show",
    "listener calls", "听众热线", "聽眾熱線", "热线互动", "熱線互動", "热线", "熱線",
    "互动直播", "互動直播", "caller")
add(("talk",), ("storytelling",),
    "storytelling", "story telling", "stories", "short stories", "story time",
    "cuentos", "contos", "histoires", "geschichten", "narration", "narrative",
    "讲故事", "講故事", "故事", "故事时间", "故事時間", "故事会", "故事會", "传说",
    "傳說", "民间故事", "民間故事", "小说连播", "小說連播")
add(("talk",), ("audiobook",),
    "audiobook", "audiobooks", "audio book", "audio books", "audiolibro", "audiolivro",
    "livre audio", "hörbuch", "有声书", "有聲書", "听书", "聽書", "有声读物",
    "有聲讀物", "有声小说", "有聲小說", "广播小说", "廣播小說")
add(("talk", "culture"), ("history",),
    "history", "historia", "histoire", "geschichte", "historische", "历史", "歷史",
    "史话", "史話", "人文历史", "人文歷史", "历史故事", "歷史故事", "历史人文",
    "歷史人文", "口述历史", "口述歷史")
add(("talk", "news"), ("documentary",),
    "documentary", "documentaries", "documental", "documentário", "documentaire",
    "dokumentation", "reportage", "reportaje", "深度报道", "深度報導", "专题", "專題",
    "专题报道", "專題報導", "纪实", "紀實", "纪录片", "紀錄片", "调查报道", "調查報導",
    "新闻调查", "新聞調查")
add(("talk", "culture", "entertainment"), ("drama",),
    "radio drama", "radio drama series", "radio theater", "radio theatre", "drama",
    "dramas", "teatro", "théâtre", "hoerspiel", "hörspiel", "广播剧", "廣播劇",
    "话剧", "話劇", "戏剧", "戲劇", "舞台剧", "舞台劇", "广播剧场", "廣播劇場")
add(("talk", "culture"), ("arts",),
    "arts", "artes", "art culture", "culture", "cultural", "cultura", "culture",
    "kultur", "kulture", "culturel", "艺术", "藝術", "文艺", "文藝", "文化艺术",
    "文化藝術", "人文", "文化", "文化生活", "文化节目", "文化節目")
add(("talk", "culture"), ("books", "literature"),
    "books", "book", "literature", "literatura", "littérature", "literatur", "livres",
    "libros", "livros", "bücher", "poetry", "poesía", "poésie", "poesía", "诗歌",
    "詩歌", "文学", "文學", "读书", "讀書", "阅读", "閱讀", "书香", "書香", "文学作品",
    "文學作品", "小说", "小說", "散文", "书评", "書評")
add(("talk", "culture"), ("cinema",),
    "cinema", "cine", "film", "films", "movie", "movies", "películas", "filmes",
    "film music", "cinema talk", "电影", "電影", "影视", "影視", "影评", "影評",
    "电影赏析", "電影賞析", "影视评论", "影視評論")
add(("talk", "lifestyle"), ("food",),
    "food", "foodie", "food show", "comida", "gastronomia", "gastronomía",
    "gastronomia", "cuisine", "cocina", "cozinha", "cooking", "recipes", "receitas",
    "recetas", "chef", "美食", "餐饮", "餐飲", "厨房", "廚房", "烹饪", "烹飪",
    "做菜", "吃喝", "美食节目", "美食節目")
add(("talk", "lifestyle"), ("travel",),
    "travel", "travel show", "viajes", "viajar", "viagens", "viagem", "voyage",
    "voyages", "reisen", "turismo", "tourism", "destinos", "destinations", "旅游",
    "旅遊", "旅行", "旅行者", "旅游节目", "旅遊節目", "环游世界", "環遊世界")
add(("talk", "culture"), ("philosophy",),
    "philosophy", "filosofia", "filosofía", "philosophie", "philosophy talk",
    "wisdom", "哲学", "哲學", "思想", "智慧", "人生哲理", "国学", "國學")
add(("talk",), ("education",),
    "education", "educational", "educación", "educação", "éducation", "bildung",
    "university", "universidad", "universidade", "université", "university radio",
    "college radio", "campus radio", "learning", "lecture", "lectures", "course",
    "教育", "教学", "教學", "课堂", "課堂", "讲座", "講座", "大学", "大學", "校园",
    "校園", "学习", "學習", "公开课", "公開課", "外语教学", "外語教學", "英语教学",
    "英語教學", "空中课堂", "空中課堂")
add(("talk", "culture"), ("old-time-radio", "mystery"),
    "old time radio", "old-time radio", "otr", "classic radio", "classic radio shows",
    "radio classics", "vintage radio", "老广播", "老廣播", "经典广播", "經典廣播",
    "怀旧广播", "懷舊廣播", "老电台", "老電台", "怀旧电台", "懷舊電台")
add(("talk", "entertainment"), ("mystery",),
    "mystery", "mysteries", "misterio", "misterio", "mistério", "mystère", "krimi",
    "krimi hoerspiel", "true crime", "crime", "crimen", "suspense", "suspenso",
    "悬疑", "懸疑", "推理", "侦探", "偵探", "探案", "罪案", "刑侦", "刑偵",
    "悬疑故事", "懸疑故事")
add(("news", "talk"), ("news", "public-radio"),
    "public service", "public radio", "public broadcasting", "public broadcaster",
    "public service radio", "public radio international", "publica", "pública",
    "offentlich rechtlich", "öffentlich rechtlich", "oeffentlich rechtlich",
    "service public", "national public radio", "npr", "bbc radio 4", "bbc radio 5 live",
    "bbc world service", "abc radio national", "rnz national", "cbc radio one",
    "deutschlandfunk", "deutschlandfunk kultur", "france culture", "france info",
    "france inter", "france bleu", "rai radio 1", "radio 1 rai", "nrk p1", "sr p1",
    "svt p1", "yle ykkonen", "yle ykkönen", "yle vega", "yle radio suomi", "dr p1",
    "radio nacional", "radio national", "rte radio 1", "rté radio 1", "npo 1", "npo 2",
    "npo radio 1", "npo radio 2", "newstalk", "news talk", "nfm", "bfm", "bfm business",
    "europe 1", "europe1", "rtl", "rtl 2", "sud radio", "公共服务", "公共服務",
    "公共广播", "公共廣播", "公共电台", "公共電台", "公营广播", "公營廣播",
    "公共广播电台", "公共廣播電台", "公共电视台", "公共電視台")
add(("talk",), ("community",),
    "community", "community radio", "radio comunitaria", "radio comunitaria",
    "comunitaria", "comunitária", "radios comunitarias", "radio comunidad",
    "comunidad", "comunidade", "communauté", "communaute", "gemeinde", "community fm",
    "社区", "社區", "社区电台", "社區電台", "社区广播", "社區廣播", "社区广播电台",
    "社區廣播電台", "社区之声", "社區之聲")

# 谈话类娱乐/音乐节目（避免把纯娱乐台都归到 talk）
add(("entertainment",), ("entertainment",),
    "entertainment", "entertainment news", "entretenimiento", "entretenimento",
    "divertissement", "unterhaltung", "showbiz", "show biz", "variety show",
    "综艺", "綜藝", "娱乐", "娛樂", "娱乐资讯", "娛樂資訊", "娱乐节目", "娛樂節目",
    "综艺节目", "綜藝節目", "影视娱乐", "影視娛樂", "明星八卦", "八卦")
add(("entertainment",), ("celebrity",),
    "celebrity", "celebrities", "celebridades", "famosos", "famous", "stars",
    "明星", "明星动态", "明星動態", "名人", "偶像", "粉丝", "粉絲", "星闻", "星聞")
add(("entertainment",), ("comedy",),
    "comedy", "comedies", "comedia", "comédia", "comédie", "komödie", "komoedie",
    "humor", "humour", "funny", "comic", "comedians", "stand up comedy", "stand-up",
    "喜剧", "喜劇", "搞笑", "幽默", "相声", "相聲", "小品", "段子", "脱口秀喜剧",
    "脫口秀喜劇", "滑稽", "笑话", "笑話")
add(("entertainment",), ("satire",),
    "satire", "satirical", "sátira", "satira", "satir", "讽刺", "諷刺", "反讽", "反諷")
add(("entertainment",), ("gaming",),
    "gaming", "video games", "videogames", "videojuegos", "jogos", "jeux video",
    "gamer", "games", "esports talk", "游戏", "遊戲", "电竞", "電競", "游戏解说",
    "遊戲解說", "游戏直播", "遊戲直播")
add(("entertainment",), ("quiz",),
    "quiz", "quiz show", "trivia", "jeopardy", "competition", "contest", "竞猜", "競猜",
    "答题", "答題", "知识竞赛", "知識競賽", "有奖竞猜", "有獎競猜")

# ───────────────────────────── 体育 ─────────────────────────────
add(("sports",), ("sports",),
    "sport", "sports", "deporte", "deportes", "esporte", "esportes", "desporto",
    "sportif", "sportlich", "sports radio", "sport radio", "体育", "體育", "体育台",
    "體育台", "赛事", "賽事", "运动", "運動", "体坛", "體壇", "스포츠", "スポーツ")
add(("sports",), ("football",),
    "football", "football league", "soccer", "futbol", "fútbol", "futebol", "calcio",
    "fußball", "fussball", "premier league", "champions league", "world cup",
    "足球", "英超", "欧冠", "歐冠", "世界杯", "世界盃", "足球联赛", "足球聯賽")
add(("sports",), ("basketball",),
    "basketball", "basket", "basquetbol", "baloncesto", "basquete", "nba", "cba",
    "篮球", "籃球", "nba直播", "篮球比赛", "籃球比賽")
add(("sports",), ("baseball",),
    "baseball", "beisbol", "béisbol", "beisebol", "mlb", "棒球", "mlb直播")
add(("sports",), ("tennis",),
    "tennis", "tenis", "tênis", "tennis channel", "网球", "網球")
add(("sports",), ("cricket",),
    "cricket", "cricket radio", "板球", "板球直播")
add(("sports",), ("rugby",),
    "rugby", "橄榄球", "橄欖球", "rugby league")
add(("sports",), ("hockey",),
    "hockey", "ice hockey", "nhl", "冰球", "曲棍球", "冰球直播")
add(("sports",), ("motorsport",),
    "motorsport", "motor sport", "formula 1", "formula one", "f1", "nascar", "motogp",
    "rally", "rallies", "racing", "赛车", "賽車", "一级方程式", "一級方程式", "f1直播",
    "摩托", "拉力赛", "拉力賽")
add(("sports",), ("golf",),
    "golf", "golf radio", "pga", "高尔夫", "高爾夫", "高尔夫球", "高爾夫球")
add(("sports",), ("boxing",),
    "boxing", "boxeo", "boxe", "boxen", "ufc", "mma", "wrestling", "拳击", "拳擊",
    "摔跤", "格斗", "格鬥", "ufc直播")
add(("sports",), ("esports",),
    "esports", "e sports", "电竞体育", "電競體育", "电竞比赛", "電競比賽")

# ───────────────────────────── 文化 ─────────────────────────────
add(("culture",), ("culture",),
    "culture", "cultural", "cultura", "culturel", "kultur", "kulture", "kultura",
    "culture générale", "文化", "人文", "文艺", "文藝", "文化艺术", "文化藝術",
    "文化节目", "文化節目", "人文节目", "人文節目", "公共文化")
add(("culture",), ("arts",),
    "arts", "artes", "fine arts", "art show", "arts radio", "艺术", "藝術", "艺术欣赏",
    "藝術欣賞", "艺术人生", "藝術人生", "艺术文化", "藝術文化", "美术", "美術", "音乐艺术",
    "音樂藝術")
add(("culture",), ("theatre",),
    "theatre", "theater", "teatro", "théâtre", "theatre show", "stage", "舞台", "戏剧",
    "戲劇", "话剧", "話劇", "舞台剧", "舞台劇", "戏剧艺术", "戲劇藝術", "戏剧频道",
    "戲劇頻道")
add(("culture",), ("heritage",),
    "heritage", "patrimonio", "património", "patrimoine", "非遗", "非遺", "文化遗产",
    "文化遺產", "民俗", "传统", "傳統", "传统文化", "傳統文化", "民俗文化", "民间文化",
    "民間文化", "地方文化", "地域文化")
add(("culture",), ("language",),
    "language", "languages", "idioma", "idiomas", "língua", "línguas", "langue",
    "langues", "sprache", "languages radio", "语言", "語言", "方言", "语言学习",
    "語言學習", "语言文化", "語言文化")

# ───────────────────────────── 生活 ─────────────────────────────
add(("lifestyle",), ("lifestyle",),
    "lifestyle", "estilo de vida", "modo de vida", "modo de vida", "vivre",
    "lebensstil", "leben", "生活", "生活方式", "时尚生活", "時尚生活", "生活服务",
    "生活服務", "生活资讯", "生活資訊", "都市生活", "城市生活", "品质生活", "品質生活",
    "生活家", "生活秀")
add(("lifestyle",), ("fashion",),
    "fashion", "moda", "mode", "fashion radio", "时尚", "時尚", "服饰", "服飾", "潮流",
    "时尚生活", "時尚生活", "美妆", "美妝")
add(("lifestyle",), ("home",),
    "home", "home living", "hogar", "casa", "家居", "装修", "裝修", "家装", "家裝",
    "房产", "房產", "家居生活", "软装", "軟裝", "收纳", "收納")
add(("lifestyle",), ("cars",),
    "cars", "car", "autos", "automovil", "automóvil", "coches", "carros", "automóveis",
    "automobile", "automobile radio", "汽车", "汽車", "汽车生活", "汽車生活", "车友",
    "車友", "买车", "買車", "汽车音乐", "汽車音樂", "汽车电台", "汽車電台")
add(("lifestyle",), ("gardening",),
    "gardening", "garden", "jardineria", "jardinería", "jardinagem", "jardinage",
    "garten", "园艺", "園藝", "花卉", "花艺", "花藝", "种植", "種植", "植物", "菜园",
    "菜園")
add(("lifestyle",), ("pets",),
    "pets", "pet", "mascotas", "mascota", "animais", "animais de estimacao",
    "animais de estimação", "animaux", "haustiere", "宠物", "寵物", "萌宠", "萌寵",
    "爱宠", "愛寵", "动物", "動物")
add(("lifestyle",), ("outdoors",),
    "outdoors", "outdoor", "naturaleza", "aventura", "aventura", "户外", "戶外",
    "钓鱼", "釣魚", "野营", "野營", "露营", "露營", "徒步", "登山", "hiking",
    "fishing", "camping", "nature radio")
add(("lifestyle", "talk"), ("personal-finance",),
    "personal finance", "finanzas personales", "finanças pessoais", "理财", "理財",
    "投资理财", "投資理財", "财富", "財富", "省钱", "省錢", "个人理财", "個人理財",
    "家庭理财", "家庭理財")
add(("lifestyle", "talk"), ("relationships",),
    "relationships", "relationship", "pareja", "parejas", "relacionamentos",
    "relacionamento", " emocional", "emotivo", "情感", "婚恋", "婚戀", "爱情", "愛情",
    "两性", "兩性", "婚姻", "相亲", "相親", "约会", "約會", "dating", "love radio",
    "情感电台", "情感電台", "情感故事")
add(("lifestyle", "kids"), ("parenting",),
    "parenting", "crianza", "criacao", "criação", "育儿", "育兒", "亲子", "親子",
    "亲子教育", "親子教育", "家庭教育", "母婴", "母嬰", "亲子成长", "親子成長",
    "亲子电台", "親子電台")
add(("lifestyle",), ("health",),
    "wellness", "wellbeing", "well being", "bienestar", "bem estar", "bien être",
    "lifestyle health", "健康生活", "养生", "養生", "养生保健", "養生保健", "保健",
    "健康养生", "健康養生", "运动健康", "運動健康", "心理健康", "膳食", "营养", "營養")

# ───────────────────────────── 宗教 ─────────────────────────────
add(("religion",), ("religion",),
    "religion", "religious", "religioso", "religiosa", "religiao", "religião",
    "religieux", "religion", "glaube", "faith", "宗教", "信仰", "宗教文化", "宗教电台",
    "宗教電台", "宗教广播", "宗教廣播", "信仰电台", "信仰電台")
add(("religion",), ("christian",),
    "christian", "christianity", "cristiano", "cristiana", "cristao", "cristão",
    "chrétien", "chrétienne", "christlich", "protestant", "protestante", "evangelical",
    "evangelico", "evangélico", "evangelische", "baptist", "baptista", "methodist",
    "metodista", "pentecostal", "pentecostal", "presbyterian", "presbiteriana",
    "anglican", "anglicana", "lutheran", "luterana", "adventist", "adventista",
    "mormon", "lds", "church", "iglesia", "igreja", "église", "kirche", "ministerio",
    "ministerio", "ministry", "gospel radio", "基督教", "基督", "教会", "教會", "教堂",
    "新教", "福音派", "浸信会", "浸信會", "循道会", "信义会", "信義會", "长老会",
    "長老會", "圣公会", "聖公會", "安息日会", "安息日會", "摩门教", "摩門教")
add(("religion",), ("catholic",),
    "catholic", "catholicism", "catolico", "católico", "catolica", "católica",
    "catholique", "katholisch", "天主", "天主教", "天主教会", "天主教會", "公教")
add(("religion",), ("orthodox",),
    "orthodox", "orthodoxy", "ortodoxo", "ortodoxa", "orthodoxe", "orthodox",
    "orthodoxie", "东正教", "東正教", "正教会", "正教會")
add(("religion",), ("islam", "quran"),
    "islam", "islamic", "islamico", "islámico", "islamique", "islamisch", "muslim",
    "musulman", "musulmán", "musulmana", "islã", "islam", "伊斯兰", "伊斯蘭", "穆斯林",
    "清真", "回教", "古兰经", "古蘭經", "quran", "qur'an", "koran", "coran", "corán",
    "corão", "al quran", "an quran", "古兰", "古蘭")
add(("religion", "culture"), ("buddhism",),
    "buddhism", "buddhist", "budista", "bouddhiste", "buddhistisch", "佛教", "佛学",
    "佛學", "佛法", "佛经", "佛經", "禅", "禪", "禅修", "禪修", "禅意", "禪意",
    "法师", "法師", "讲经", "講經", "诵经", "誦經", "念佛", "寺院", "寺庙", "寺廟",
    "台语讲经", "台語講經", "粤语讲经", "粵語講經", "悟道", "净空", "淨空")
add(("religion",), ("hinduism",),
    "hindu", "hinduism", "hinduista", "hindou", "hindutva", "印度教", "印度教电台",
    "印度教電台", "巴克提", "bhakti")
add(("religion",), ("judaism",),
    "judaism", "jewish", "judio", "judío", "juif", "jüdisch", "judentum", "hebrew",
    "犹太教", "猶太教", "犹太", "猶太", "希伯来", "希伯來", "torah", "torá", "talmud")
add(("religion",), ("sermons",),
    "sermon", "sermons", "sermones", "sermao", "sermão", "predica", "prédica",
    "predigt", "preaching", "homily", "homilia", "讲道", "講道", "讲经", "講經",
    "布道", "传道", "傳道", "牧师", "牧師", "神父", "证道", "證道", "主日", "礼拜",
    "禮拜")
add(("religion", "lifestyle"), ("meditation",),
    "meditation", "meditations", "meditacion", "meditación", "meditacao", "meditação",
    "méditation", " Meditation", "冥想", "静坐", "靜坐", " Mindfulness", "mindfulness",
    "正念", "禅修", "禪修", "心灵", "心靈", "疗愈", "療癒", "spa meditation")
add(("religion",), ("spiritual",),
    "spiritual", "spirituality", "espiritual", "espiritualidade", "spirituel",
    "spirituell", "灵修", "靈修", "心灵成长", "心靈成長", "灵性", "靈性", "灵修电台",
    "靈修電台", "信仰成长", "信仰成長")

# ───────────────────────────── 少儿 ─────────────────────────────
add(("kids",), ("kids", "cartoons"),
    "kids", "kid", "kids radio", "children", "children's", "childrens", "infantil",
    "infantil", "jeunesse", "enfance", "kinder", "kinderradio", "少儿", "少兒", "儿童",
    "兒童", "小朋友", "幼儿", "幼兒", "少儿频道", "少兒頻道", "少儿广播", "少兒廣播",
    "少儿电台", "少兒電台", "亲子电台", "親子電台", "卡通", "cartoon", "cartoons",
    "dibujos animados", "desenhos animados", "动画", "動畫", "动漫", "動漫")
add(("kids", "music"), ("childrens-music",),
    "children's music", "childrens music", "childrens songs", "kids songs",
    "canciones infantiles", "canções infantis", "cancoes infantis", "comptines",
    "kinderlieder", "nursery rhymes", "儿歌", "兒歌", "童谣", "童謠", "儿童歌曲",
    "兒童歌曲", "宝宝音乐", "寶寶音樂", "摇篮曲", "搖籃曲", "胎教音乐", "胎教音樂")
add(("kids", "talk"), ("bedtime-stories",),
    "bedtime stories", "bedtime story", "sleep stories", "sleep story",
    "cuentos para dormir", "cuentos infantiles", "historias infantiles",
    "histórias infantis", "historias infantis", "histoire du soir", "gute nacht geschichten",
    "睡前故事", "晚安故事", "睡前绘本", "睡前繪本", "儿童故事", "兒童故事", "少儿故事",
    "少兒故事", "童话", "童話", "童话故事", "童話故事", "寓言", "寓言故事")
add(("kids",), ("kids-education",),
    "kids education", "children education", "educational kids", "early learning",
    "少儿英语", "少兒英語", "儿童英语", "兒童英語", "少儿教育", "少兒教育", "早教",
    "早教课堂", "早教課堂", "幼儿教育", "幼兒教育", "亲子英语", "親子英語", "儿童国学",
    "兒童國學", "少儿科普", "少兒科普")
add(("kids", "lifestyle"), ("parenting",),
    "parenting", "crianza", "criação", "育儿", "育兒", "亲子", "親子", "亲子教育",
    "親子教育", "家庭教育", "母婴", "母嬰", "亲子成长", "親子成長")

# ───────────────────────────── 音乐 ─────────────────────────────
add(("music",), ("variety",),
    "music", "musica", "música", "musique", "musik", "muziek", "muzyka", "musica",
    "muzica", "música", "musicas", "músicas", "musiques", "music radio", "musical",
    "musique radio", "音乐", "音樂", "音楽", "음악", "música radio", "all music",
    "music mix", "music station", "音乐台", "音樂台", "音乐电台", "音樂電台",
    "音乐广播", "音樂廣播", "综合音乐", "綜合音樂", "全音乐", "全音樂", "variety",
    "variedades", "variétés", "variedade", "eclectic", "ecletico", "eclético",
    "mixed music", "misc music", "music variety", "a mix of", "various", "all genres",
    "综合", "綜合", "综合广播", "綜合廣播", "文艺广播", "文藝廣播")
add(("music",), ("pop",),
    "pop", "pop music", "pop music radio", "musica pop", "música pop", "musique pop",
    "pop music", "pop radio", "流行", "流行音乐", "流行音樂", "流行歌曲", "华语流行",
    "華語流行", "中文流行", "国语流行", "國語流行", "粤语流行", "粵語流行", "欧美流行",
    "歐美流行", "日韩流行", "日韓流行", "流行金曲", "流行乐", "流行樂", "pop hits")
add(("music",), ("top40",),
    "top 40", "top 40", "top40", "top-40", "top forty", "charts", "chart", "billboard",
    "music charts", "hits chart", "榜单", "榜單", "排行榜", "音乐榜", "音樂榜",
    "金曲榜", "流行榜", "歌曲榜", "音乐排行榜", "音樂排行榜", "top hits", "chart hits")
add(("music",), ("hits",),
    "hits", "hit", "hit music", "big hits", "best hits", "greatest hits", "hit radio",
    "热歌", "熱歌", "金曲", "劲歌", "勁歌", "热门歌曲", "熱門歌曲", "热门金曲",
    "熱門金曲", "经典金曲", "經典金曲", "主打歌", "新歌", "hits radio", "exitos",
    "éxitos", "sucessos", "tubes", "tube hits", "хіти", "хиты", "сучасні хіти",
    "популярные хиты")
add(("music",), ("rock",),
    "rock", "rock music", "rock radio", "rock show", "hard rock", "rock hits",
    "摇滚", "搖滾", "摇滚乐", "搖滾樂", "摇滚音乐", "搖滾音樂", "摇滚电台", "搖滾電台",
    "经典摇滚", "經典搖滾", "rock and roll", "rock n roll", "rock'n'roll", "rock & roll")
add(("music",), ("classic-rock",),
    "classic rock", "classic rock", "rock clasico", "rock clásico", "rock classico",
    "rock clássico", "rock classique", "classic rock radio", "经典摇滚", "經典搖滾",
    "经典摇滚乐", "經典搖滾樂", "老摇滚", "老搖滾")
add(("music",), ("rocknroll",),
    "rock and roll", "rock n roll", "rock'n'roll", "rock & roll", "rockabilly",
    "rocknroll", "rock roll", "摇滚乐", "搖滾樂", "早期摇滚", "早期搖滾")
add(("music",), ("alternative",),
    "alternative", "alternativa", "alternativo", "alternatif", "alternative rock",
    "alt rock", "alternative music", "另类", "另類", "另类摇滚", "另類搖滾", "另类音乐",
    "另類音樂", "非主流")
add(("music",), ("indie",),
    "indie", "indie music", "indie radio", "indie rock", "indie pop", "independent",
    "independiente", "independente", "indépendant", "独立音乐", "獨立音樂", "独立摇滚",
    "獨立搖滾", "独立流行", "獨立流行", "独立电台", "獨立電台", "小清新", "独立厂牌",
    "獨立廠牌")
add(("music",), ("metal",),
    "metal", "heavy metal", "death metal", "black metal", "thrash metal", "metalcore",
    "power metal", "symphonic metal", "nu metal", "industrial metal", "doom metal",
    "金属", "金屬", "重金属", "重金屬", "金属乐", "金屬樂", "死亡金属", "死亡金屬",
    "黑金属", "黑金屬", "硬摇滚金属")
add(("music",), ("punk",),
    "punk", "punk rock", "punk pop", "hardcore punk", "hardcore", "post punk",
    "emo", "ska punk", "朋克", "龐克", "朋克摇滚", "龐克搖滾", "硬核朋克", "后朋克",
    "後龐克")
add(("music",), ("jazz",),
    "jazz", "jazz music", "jazz radio", "smooth jazz", "acid jazz", "contemporary jazz",
    "bebop", "be bop", "big band", "swing", "jazz fusion", "jazz funk", "latin jazz",
    "爵士", "爵士乐", "爵士樂", "爵士音乐", "爵士音樂", "爵士电台", "爵士電台",
    "融合爵士", "大乐队", "大樂隊", "摇摆乐", "搖擺樂", "酸性爵士")
add(("music",), ("blues",),
    "blues", "blues music", "blues radio", "delta blues", "chicago blues",
    "electric blues", "rhythm and blues", "蓝调", "藍調", "布鲁斯", "布魯斯",
    "蓝调音乐", "藍調音樂", "蓝调电台", "藍調電台", "节奏布鲁斯")
add(("music",), ("classical",),
    "classical", "classical music", "música clásica", "musica clasica", "musique classique",
    "klassische musik", "klassik", "classical radio", "clasica", "clásica", "classica",
    "clássica", "symphony", "symphonic",
    "sinfonica", "sinfónica", "sinfonica", "philharmonic", "filarmonica", "filarmónica",
    "chamber music", "baroque", "barroco", "baroque music", "orchestra", "orchester",
    "orquesta", "orquestra", "classic fm", "古典", "古典音乐", "古典樂", "古典音樂",
    "古典电台", "古典電台", "交响乐", "交響樂", "交响曲", "交響曲", "管弦乐", "管弦樂",
    "室内乐", "室內樂", "巴洛克", "歌剧", "歌劇", "音乐厅", "音樂廳", "爱乐", "愛樂")
add(("music",), ("opera",),
    "opera", "opera music", "opera radio", "operatic", "ópera", "opera", "opéra",
    "oper", "歌剧", "歌劇", "歌剧音乐", "歌劇音樂", "歌剧精选", "歌劇精選", "咏叹调",
    "詠嘆調")
add(("music",), ("musical",),
    "musical theatre", "musical theater", "musicals", "show tunes", "broadway",
    "west end", "musical songs", "音乐剧", "音樂劇", "百老汇", "百老匯", "音乐剧歌曲",
    "音樂劇歌曲", "歌舞剧", "歌舞劇")
add(("music",), ("electronic",),
    "electronic", "electronic music", "electronica", "electrónica", "electronica",
    "eletronica", "eletrônica", "électronique", "elektronik", "elektronische musik",
    "electro", "synth", "synthwave", "synth pop", "electronica", "idm", "downtempo",
    "trip hop", "trip-hop", "dubstep", "drum and bass", "drum & bass", "dnb", "d&b",
    "breakbeat", "big beat", "glitch", "future bass", "bass music", "chiptune",
    "demoscene", "tracker music", "电子", "電子",
    "电子音乐", "電子音樂", "电音", "電音", "电子舞曲", "電子舞曲", "合成器", "电子乐",
    "電子樂", "低音", "鼓打贝斯", "鼓打貝斯")
add(("music",), ("dance",),
    "dance", "dance music", "dancing", "danza", "dança", "danse", "tanz", "tanzmusik",
    "baile", "dancehall", "dance radio", "舞曲", "舞曲音乐", "舞曲音樂", "跳舞音乐",
    "跳舞音樂", "舞蹈音乐", "舞蹈音樂", "蹦迪", "迪厅", "迪廳")
add(("music",), ("house",),
    "house", "house music", "deep house", "tech house", "progressive house",
    "electro house", "acid house", "afro house", "tropical house", "future house",
    "浩室", "浩室音乐", "浩室音樂", "深浩室", "tech house", "house radio")
add(("music",), ("techno",),
    "techno", "techno music", "hard techno", "minimal techno", "melodic techno",
    "detroit techno", "hardstyle", "hardstyle", "hardcore techno", "科技舞曲", "铁克诺",
    "鐵克諾", "泰克诺", "泰克諾", "硬派", "hard techno", "techno radio")
add(("music",), ("trance",),
    "trance", "trance music", "psytrance", "psy trance", "uplifting trance",
    "vocal trance", "progressive trance", "迷幻舞曲", "幻舞", "出神音乐", "出神音樂",
    "迷幻电音", "trance radio")
add(("music",), ("edm",),
    "edm", "electronic dance music", "dance edm", "club", "club music", "club mix",
    "clubbing", "nightclub", "rave", "party music", "party mix", "festival music",
    "电音舞曲", "電音舞曲", "俱乐部音乐", "俱樂部音樂", "夜店", "夜店舞曲", "派对音乐",
    "派對音樂", "狂欢", "狂歡", "电音节", "電音節", "dj mix", "dj set", "dj radio")
add(("music",), ("hiphop",),
    "hip hop", "hip-hop", "hiphop", "rap", "rapper", "rapping", "trap", "drill",
    "grime", "urban music", "urbano", "urbana", "latin trap", "trap latino",
    "嘻哈", "饶舌", "饒舌", "说唱", "說唱", "嘻哈音乐", "嘻哈音樂", "说唱音乐", "說唱音樂",
    "街头音乐", "街頭音樂", "都市音乐", "都市音樂", "陷阱说唱", "rap radio", "hip hop radio")
add(("music",), ("rnb",),
    "r&b", "r b", "rnb", "rhythm and blues", "rhythm blues", "contemporary r&b",
    "smooth r&b", "节奏布鲁斯", "節奏藍調", "节奏蓝调", "節奏布魯斯", "rnb radio", "r&b radio")
add(("music",), ("soul",),
    "soul", "soul music", "neo soul", "neo-soul", "motown", "southern soul",
    "northern soul", "soul radio", "灵魂乐", "靈魂樂", "灵魂音乐", "靈魂音樂", "骚灵",
    "騷靈", "摩城")
add(("music",), ("funk",),
    "funk", "funky", "funk music", "funk radio", "g funk", "g-funk", "放克", "放克音乐",
    "放克音樂", "疯克", "瘋克", "芬克", "funk soul")
add(("music",), ("disco",),
    "disco", "disco music", "nu disco", "nu-disco", "italo disco", "disco polo",
    "disco radio", "迪斯科", "迪士高", "迪斯科音乐", "迪斯科音樂", "复古迪斯科", "復古迪斯科")
add(("music",), ("folk",),
    "folk", "folk music", "folklore", "folklor", "folclor", "folclore", "folklorica",
    "folklorica", "tradicional", "traditional music", "traditional", "singer songwriter",
    "singer-songwriter", "cantautor", "cantautores", "cantautora", "trova", "trova",
    "民谣", "民謠", "民歌", "民谣音乐", "民謠音樂", "民乐", "民樂", "民族音乐", "民族音樂",
    "传统音乐", "傳統音樂", "原生态", "原生態", "唱作人", "创作歌手", "創作歌手")
add(("music",), ("country",),
    "country", "country music", "country radio", "modern country", "classic country",
    "bluegrass", "blue grass", "honky tonk", "country pop", "country rock",
    "乡村", "鄉村", "乡村音乐", "鄉村音樂", "乡村歌曲", "鄉村歌曲", "蓝草", "藍草",
    "蓝草音乐", "藍草音樂", "美式乡村", "美式鄉村", "纳什维尔", "納什維爾")
add(("music",), ("americana",),
    "americana", "roots music", "roots", "american roots", "americana radio",
    "美式根源", "美式根源音乐", "美式根源音樂", "根源音乐", "根源音樂", "美式民谣",
    "美式民謠")
add(("music",), ("latin",),
    "latin", "latin music", "latina", "latino", "latine", "musica latina", "música latina",
    "musique latine", "latinoamerica", "latinoamérica", "latinoamericana", "tropical",
    "tropical music", "cumbia", "bachata", "merengue", "bolero", "boleros", "ranchera",
    "rancheras", "banda", "norteño", "norteno", "norteña", "tejano", "mariachi",
    "samba", "bossa nova", "mpb", "pagode", "sertanejo", "forro", "forró", "axe",
    "axé", "lambada", "cuarteto", "chicha", "reggaeton", "reggaetón", "拉丁",
    "拉丁音乐", "拉丁音樂", "拉丁风情", "拉丁風情", "热带音乐", "熱帶音樂", "坎比亚",
    "巴恰塔", "梅伦格", "波莱罗", "博莱罗", "兰切拉", "班达", "马里亚奇", "马里亚契",
    "桑巴", "波萨诺瓦", "巴萨诺瓦", "弗罗", "塞塔内霍", "巴西乡村", "拉丁舞曲")
add(("music",), ("salsa",),
    "salsa", "salsa music", "salsa radio", "salsa dura", "timba", "son cubano",
    "萨尔萨", "薩爾薩", "莎莎", "salsa caliente")
add(("music",), ("reggaeton",),
    "reggaeton", "regueton", "reguetón", "reggaetón", "dembow", "dembow", "trap latino",
    "雷鬼顿", "雷鬼頓", "雷吉顿", "雷吉頓", "雷鬼动", "ダンスホール")
add(("music",), ("reggae",),
    "reggae", "ragga", "dub", "ska", "rocksteady", "roots reggae", "dancehall reggae",
    "雷鬼", "雷鬼音乐", "雷鬼音樂", "雷盖", "雷蓋", "斯卡", "斯卡音乐", "达布")
add(("music",), ("afro",),
    "afro", "afrobeats", "afrobeat", "afro beat", "afro house", "afro pop", "amapiano",
    "soukous", "coupe decale", "coupé decalé", "highlife", "makossa", "ndombolo",
    "rumba congolesa", "kizomba", "kuduro", "mbalax", "taarab", "bongo flava",
    "kwaito", "maskandi", "mbaqanga", "isicathamiya", "african music", "musica africana",
    "música africana", "musique africaine", "afrikanische musik", "非洲", "非洲音乐",
    "非洲音樂", "非洲节奏", "非洲節奏", "阿弗罗", "阿芙罗", "阿莫皮亚诺", "基宗巴",
    "库杜罗", "马卡ossa", "马卡萨", "刚果伦巴", "剛果倫巴", "非洲鼓")
add(("music",), ("world",),
    "world music", "world", "musica del mundo", "música del mundo", "musiques du monde",
    "weltmusik", "world radio", "ethnic", "etnica", "étnica", "ethnic music",
    "traditional world", "celtic", "celta", "celtique", "keltisch", "arabic music",
    "musica arabe", "música árabe", "indian music", "asian music", "asian", "greek music",
    "rebetiko", "fado", "flamenco", "sega", "sega music", "polka", "klezmer",
    "世界音乐", "世界音樂", "世界音乐电台", "民族风情", "民族風情", "异域音乐", "異域音樂",
    "异域风情", "異域風情", "凯尔特", "凱爾特", "阿拉伯音乐", "阿拉伯音樂", "印度音乐",
    "印度音樂", "亚洲音乐", "亞洲音樂", "希腊音乐", "希臘音樂", "法朵", "弗拉门戈",
    "弗拉門戈", "弗拉明戈", "波尔卡", "波爾卡", "克莱兹默", "克萊茲默")
add(("music",), ("chinese",),
    "mandopop", "mandarin", "mandarin pop", "chinese music", "chinese pop",
    "chinese hits", "中文歌", "中文歌曲", "华语", "華語", "华语歌", "華語歌", "华语音乐",
    "華語音樂", "国语", "國語", "普通话", "普通話", "汉语", "漢語", "中文", "中文音乐",
    "中文音樂", "国语歌", "國語歌", "国语音乐", "國語音樂", "内地音乐", "內地音樂",
    "大陆音乐", "大陸音樂", "华语金曲", "華語金曲")
add(("music",), ("cantopop",),
    "cantopop", "cantonese", "cantonese pop", "canto pop", "hkpop", "hong kong pop",
    "粤语", "粵語", "粤语歌", "粵語歌", "粤语音乐", "粵語音樂", "粤语流行", "粵語流行",
    "港乐", "港樂", "香港音乐", "香港音樂", "广东歌", "廣東歌")
add(("music",), ("kpop",),
    "kpop", "k pop", "k-pop", "korean pop", "korean music", "k pop radio", "韩流",
    "韓流", "韩国流行", "韓國流行", "韩国音乐", "韓國音樂", "kpop radio", "케이팝")
add(("music",), ("jpop",),
    "jpop", "j pop", "j-pop", "japanese pop", "japanese music", "j pop radio", "anison",
    "anime songs", "日系", "日系音乐", "日系音樂", "日本流行", "日本音乐", "日本音樂",
    "日本流行音乐", "日本流行音樂", "动漫歌曲", "動漫歌曲", "二次元", "动漫音乐", "動漫音樂")
add(("music",), ("oldies",),
    "oldies", "oldie", "old school", "oldies but goodies", "golden oldies", "nostalgia",
    "nostalgic", "nostalgica", "nostálgica", "nostalgico", "nostálgico", "nostalgie",
    "evergreens", "clasicos", "clásicos", "classicos", "clássicos", "classiques",
    "怀旧", "懷舊", "怀旧金曲", "懷舊金曲", "经典老歌", "經典老歌", "老歌", "经典金曲",
    "經典金曲", "怀旧音乐", "懷舊音樂", "怀旧电台", "懷舊電台", "岁月金曲", "歲月金曲",
    "年代金曲")
add(("music",), ("retro",),
    "retro", "retro music", "vintage", "vintage music", "复古", "復古", "复古音乐",
    "復古音樂", "复古电台", "復古電台", "复古风", "復古風")
add(("music",), ("60s",),
    "60s", "60's", "1960s", "sixties", "años 60", "anos 60", "années 60", "60年代",
    "六十年代", "60 年代", "六十年代音乐")
add(("music",), ("70s",),
    "70s", "70's", "1970s", "seventies", "años 70", "anos 70", "années 70", "70er",
    "70年代", "七十年代", "70 年代")
add(("music",), ("80s",),
    "80s", "80's", "1980s", "eighties", "años 80", "anos 80", "années 80", "80er",
    "80年代", "八十年代", "80 年代", "80后", "80後", "八十后")
add(("music",), ("90s",),
    "90s", "90's", "1990s", "nineties", "años 90", "anos 90", "années 90", "90er",
    "90年代", "九十年代", "90 年代")
add(("music",), ("00s",),
    "00s", "00's", "2000s", "2000er", "años 2000", "anos 2000", "années 2000", "y2k",
    "千禧", "00年代", "零年代", "2000年代", "千禧年代")
add(("music",), ("easy",),
    "easy listening", "easy listen", "easy", "instrumental", "instrumental music",
    "beautiful music", "smooth", "smooth music", "relaxing music", "relajante",
    "relaxante", "relax", "轻音乐",
    "輕音樂", "纯音乐", "純音樂", "背景音乐", "背景音樂", "轻音乐电台", "輕音樂電台",
    "心灵音乐", "心靈音樂", "舒心", "轻音乐台", "輕音樂台")
add(("music",), ("chillout",),
    "chillout", "chill out", "chill-out", "chill", "chillhop", "chillstep", "lofi",
    "lo-fi", "lo fi", "放松", "放鬆", "休闲音乐", "休閒音樂", "舒缓", "舒緩", "安逸",
    "慵懒", "慵懶", "慢生活", "低保真", "学习音乐", "學習音樂", "睡眠音乐", "睡眠音樂",
    "助眠", "解压", "解壓")
add(("music",), ("ambient",),
    "ambient", "ambient music", "ambient radio", "space music", "drone", "new age",
    "newage", "atmospheric", "atmosferica", "atmosphérique", "氛围", "氛圍", "氛围音乐",
    "氛圍音樂", "环境音乐", "環境音樂", "新世纪", "新世紀", "新世纪音乐", "新世紀音樂",
    "太空音乐", "太空音樂", "宇宙音乐", "宇宙音樂", "疗愈音乐", "療癒音樂", "冥想音乐",
    "冥想音樂", "空灵", "空靈")
add(("music",), ("lounge",),
    "lounge", "lounge music", "exotica", "cocktail", "cocktail music", "lounge radio",
    "沙发", "沙發", "沙发音乐", "沙發音樂", "酒廊", "酒廊音乐", "酒廊音樂", "鸡尾酒",
    "雞尾酒", "会所音乐", "會所音樂", "格调音乐", "格調音樂")
add(("music",), ("acoustic",),
    "acoustic", "acoustic music", "acoustic radio", "unplugged", "acoustic guitar",
    "guitar", "guitar music", "原声", "原聲", "原声吉他", "原聲吉他", "不插电", "不插電",
    "木吉他", "吉他", "吉他音乐", "吉他音樂", "民谣吉他", "民謠吉他")
add(("music",), ("soundtrack",),
    "soundtrack", "soundtracks", "ost", "original soundtrack", "film music",
    "movie music", "cinema music", "bandas sonoras", "banda sonora", "musique de film",
    "filmmusik", "anime music", "game music", "video game music", "原声带", "原聲帶",
    "影视音乐", "影視音樂", "电影音乐", "電影音樂", "电视音乐", "電視音樂", "动漫音乐",
    "動漫音樂", "游戏音乐", "遊戲音樂", "配乐", "配樂", "背景配乐", "背景配樂",
    "电影原声", "電影原聲", "游戏原声", "遊戲原聲")
add(("music", "religion"), ("gospel", "christian", "christian-music"),
    "gospel", "gospel music", "gospel radio", "praise and worship", "worship music",
    "evangelho", "evangelio", "evangile", "evangelium", "evangelista", "evangelistic",
    "christian music", "musica cristiana", "música cristiana", "musica crista",
    "música cristã", "musique chrétienne", "christliche musik", "福音音乐", "福音音樂",
    "福音", "赞美诗", "讚美詩", "敬拜", "圣歌", "聖歌", "基督教音乐", "基督教音樂",
    "赞美", "讚美", "敬拜赞美", "敬拜讚美", "灵歌", "靈歌", "gospel songs")
add(("music",), ("schlager",),
    "schlager", "schlager music", "volksmusik", "volkstumliche musik", "volkstümliche musik",
    "schlager radio", "施拉格", "施拉格音乐", "施拉格音樂", "德国流行", "德國流行",
    "民俗流行", "阿尔卑斯", "阿爾卑斯")
add(("music",), ("ballad",),
    "ballad", "ballads", "balada", "baladas", "ballade", "balladen", "love songs",
    "love song", "romantic", "romantica", "romántica", "romantico", "romántico",
    "romantica", "romântica", "slow jams", "slow jam", "抒情", "抒情歌曲", "情歌",
    "情歌金曲", "经典情歌", "經典情歌", "浪漫", "浪漫情歌", "慢歌", "柔情", "轻抒情",
    "輕抒情", "发烧情歌", "發燒情歌")
add(("music",), ("community-music",),
    "community music", "local artists", "local bands", "independent artists",
    "本地音乐", "本地音樂", "地方音乐", "地方音樂", "本地原创", "本地原創", "原创音乐",
    "原創音樂", "本土音乐", "本土音樂", "社区音乐", "社區音樂", "草根音乐", "草根音樂")

# ───────────────────────────── 兜底与后处理 ─────────────────────────────
# 一些单独的公共台 / 校园台 / 音乐台描述，避免完全无标签时只能猜「music」。
add(("music", "talk"), ("variety", "community"),
    "college radio", "campus radio", "university radio", "student radio", "school radio",
    "校园广播", "校園廣播", "校园电台", "校園電台", "大学广播", "大學廣播", "学生电台",
    "學生電台", "学校广播", "學校廣播")

# 目录中很多是纯音乐台但 tags 只有 80s/pop 等；若只命中年代/榜单等，也需要有音乐一级分类。
# 规则已经给每个具体风格配了 parent category，无需额外推断。

SEP_RE = re.compile(r"[,;|/•·\n\r]+")


def split_raw_tags(raw: str) -> list[str]:
    out: list[str] = []
    for part in SEP_RE.split(raw or ""):
        p = part.strip()
        if not p:
            continue
        # 过滤营销长句（如 "enjoy the moments of our vibes, we are by far..."）。
        if len(p) > 60 or len(p.split()) > 9:
            continue
        out.append(p)
    return out


def classify(row: dict) -> tuple[list[str], list[str], str, str]:
    source_raw = row.get("source_tags")
    if source_raw is None:
        source_raw = row.get("tags", "")
    source_raw = str(source_raw or "")
    segments = split_raw_tags(source_raw)
    name = str(row.get("name", ""))
    homepage = str(row.get("homepage", ""))
    # 只取主页路径/查询串（如 /jazz、/news、/sports），不取域名，避免 info-mali.com 之类误中 info。
    home_path = ""
    if homepage:
        try:
            u = urlsplit(homepage)
            home_path = f"{u.path} {u.query}"
        except ValueError:
            home_path = ""
    # 每个来源片段独立匹配，用哨兵隔开，防止相邻标签拼出 "world news" 之类跨片段假短语。
    parts = [norm(split_camel(name))]
    parts.extend(norm(split_camel(seg)) for seg in segments)
    parts.append(norm(split_camel(home_path)))
    text = " qzx ".join(p for p in parts if p)

    cats: set[str] = set()
    subs: set[str] = set()
    for rx, r_cats, r_subs in RULES:
        if rx.search(text):
            cats.update(r_cats)
            subs.update(r_subs)

    # 有具体音乐风格但没有 music 一级（例如个别规则只配了 sub）时补上；正常不会发生。
    for sub in list(subs):
        cats.add(SUB_PARENT[sub])

    if not cats:
        # 未命中任何语义线索：绝大多数此类台是综合音乐/伴听型电台，给保守兜底。
        cats = {"music"}
        subs = {"variety"}

    # 若只有一级分类而没有二级（极端情况），补通用子类。
    for c in list(cats):
        if not any(SUB_PARENT[s] == c for s in subs):
            generic = {
                "news": "news",
                "music": "variety",
                "talk": "talk",
                "sports": "sports",
                "culture": "culture",
                "lifestyle": "lifestyle",
                "religion": "religion",
                "entertainment": "entertainment",
                "kids": "kids",
            }[c]
            subs.add(generic)

    ordered_cats = [c for c in CATEGORY_ORDER if c in cats]
    ordered_subs = []
    for c in ordered_cats:
        ordered_subs.extend(s for s in TAXONOMY[c] if s in subs)

    # 展示标签：优先一级分类 + 每个一级下最多 2 个具体二级标签。
    labels: list[str] = []
    for c in ordered_cats:
        labels.append(CATEGORY_LABELS[c])
        specific = [s for s in ordered_subs if SUB_PARENT[s] == c and s not in GENERIC_SUBS]
        # 年代标签放在具体风格之后，避免「80年代」挤掉「流行」。
        decade = [s for s in specific if s in {"60s", "70s", "80s", "90s", "00s"}]
        other = [s for s in specific if s not in decade]
        for s in (other[:2] + decade[:1])[:2]:
            lab = SUB_LABELS[s]
            if lab not in labels:
                labels.append(lab)
        if len(labels) >= 5:
            break
    display = " · ".join(labels[:5])
    return ordered_cats, ordered_subs, display, source_raw


def write_taxonomy(seed_sha256: str, seed_count: int, seed_bytes: int) -> None:
    doc = {
        "version": 1,
        "classifier": "myt-radio-semantic-v1",
        "seed_sha256": seed_sha256,
        "seed_count": seed_count,
        "seed_bytes": seed_bytes,
        "categories": [
            {
                "id": c,
                "label": CATEGORY_LABELS[c],
                "children": [{"id": s, "label": l} for s, l in TAXONOMY[c].items()],
            }
            for c in CATEGORY_ORDER
        ],
    }
    TAXONOMY_PATH.parent.mkdir(parents=True, exist_ok=True)
    TAXONOMY_PATH.write_text(
        json.dumps(doc, ensure_ascii=False, separators=(",", ":")), encoding="utf-8"
    )


def main() -> int:
    global SEED_PATH, TAXONOMY_PATH
    parser = argparse.ArgumentParser(description="离线增强共享电台种子分类与中文标签")
    parser.add_argument("--seed", type=Path, default=SEED_PATH)
    parser.add_argument("--taxonomy", type=Path, default=TAXONOMY_PATH)
    args = parser.parse_args()
    SEED_PATH = args.seed.resolve()
    TAXONOMY_PATH = args.taxonomy.resolve()
    if not SEED_PATH.exists():
        print(f"seed not found: {SEED_PATH}", file=sys.stderr)
        return 1
    rows = json.loads(SEED_PATH.read_text(encoding="utf-8"))
    if not isinstance(rows, list):
        print("seed must be a JSON array", file=sys.stderr)
        return 1
    stats = {c: 0 for c in CATEGORY_ORDER}
    fallback = 0
    no_tags = 0
    sub_counts: dict[str, int] = {}
    for row in rows:
        cats, subs, display, source_raw = classify(row)
        if not source_raw.strip():
            no_tags += 1
        if cats == ["music"] and subs == ["variety"]:
            fallback += 1
        for c in cats:
            stats[c] += 1
        for s in subs:
            sub_counts[s] = sub_counts.get(s, 0) + 1
        row["source_tags"] = source_raw
        row["categories"] = cats
        row["subcategories"] = subs
        row["tags"] = display
    payload = json.dumps(rows, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    SEED_PATH.write_bytes(payload)
    seed_sha256 = hashlib.sha256(payload).hexdigest()
    write_taxonomy(seed_sha256, len(rows), len(payload))
    print(f"classified={len(rows)} fallback_music_only={fallback} no_tags={no_tags}")
    print("categories: " + ", ".join(f"{c}={stats[c]}" for c in CATEGORY_ORDER))
    top_subs = sorted(sub_counts.items(), key=lambda kv: -kv[1])[:18]
    print("top subcategories: " + ", ".join(f"{k}={v}" for k, v in top_subs))
    print(f"seed={SEED_PATH} ({len(payload)} bytes) sha256={seed_sha256}")
    print(f"taxonomy={TAXONOMY_PATH}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())