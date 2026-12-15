//! 学英语纯逻辑的单测（原 study_ai.rs 尾部整块搬过来）。
use super::*;

#[test]
fn episode_text_matches_shell_layout() {
    // 真壳 `studyEpisodeText` 的版式：五段 + 时间码行；驼峰与蛇形字段都要能读
    let v: Value = serde_json::json!({
        "summary": "  这一集聊了办公室里的派对委员会。 ",
        "ads": [
            { "start": 12.0, "end": 47.0, "label": "赞助口播" },
            { "start": 61.0, "end": 75.0 }
        ],
        "topics": [
            { "start": 0.0, "title": "开场", "summary": "互相介绍" },
            { "start": "12:30", "title": "派对筹备" }
        ],
        "keyPoints": ["三个方法", "两个例子"]
    });
    let text = episode_text(&v, "The Party Planning Committee");
    let want = "\
# The Party Planning Committee

## 内容摘要
这一集聊了办公室里的派对委员会。

## 广告点
- 00:12–00:47 赞助口播
- 01:01–01:15 广告

## 主题时间戳
- [00:00] 开场 — 互相介绍
- [12:30] 派对筹备

## 重点
- 三个方法
- 两个例子";
    assert_eq!(text, want);

    // 蛇形老档（我们早期的 hard_sentences/key_points）也能读
    let old: Value = serde_json::json!({ "summary": "s", "key_points": ["p"] });
    assert!(episode_text(&old, "").contains("## 重点\n- p"));
    assert!(episode_text(&old, "").starts_with("# 当前单集"));

    // 空数据只留骨架，不 panic
    assert_eq!(
        episode_text(&serde_json::json!({}), "T"),
        "# T\n\n## 内容摘要"
    );
}

#[test]
fn current_parses_full_payload() {
    let raw = r#"{"translation":"我是安吉拉","literal":"我是 安吉拉","explanation":"自我介绍",
    "grammar":[{"point":"be 动词","detail":"I am 缩写"}],
    "vocabulary":[{"word":"Angela","phonetic":"ˈændʒələ","meaning":"人名",
      "example":"I am Angela.","exampleZh":"我是安吉拉。","rootBreakdown":"","rootMeaning":"",
      "sameRootWords":[{"word":"angel","meaning":"天使"}],"memoryHook":"天使名"}],
    "phrases":[{"phrase":"I'm","kind":"collocation","meaning":"我是","example":"I'm here.","exampleZh":"我在这。"}],
    "paraphrase":"我叫安吉拉"}"#;
    let c = parse_current(raw);
    assert_eq!(c.translation, "我是安吉拉");
    assert_eq!(c.grammar.len(), 1);
    assert_eq!(c.vocabulary.len(), 1);
    assert_eq!(c.vocabulary[0].same_root[0].word, "angel");
    assert_eq!(c.phrases[0].kind, "collocation");
    assert_eq!(c.paraphrase, "我叫安吉拉");
    assert!(c.raw.is_empty());
    assert!(!c.is_empty());
}

#[test]
fn current_falls_back_to_raw_on_bad_json() {
    let c = parse_current("抱歉，我只能给你一段话。");
    assert_eq!(c.raw, "抱歉，我只能给你一段话。");
    assert!(c.translation.is_empty());
    assert!(!c.is_empty());
}

#[test]
fn fenced_json_and_chatter_are_tolerated() {
    let c = parse_current("好的：\n```json\n{\"translation\":\"你好\"}\n```");
    assert_eq!(c.translation, "你好");
}

#[test]
fn vocab_without_word_is_dropped_and_caps_apply() {
    let mut items = String::from("[{\"meaning\":\"无词\"}");
    for i in 0..9 {
        items.push_str(&format!(",{{\"word\":\"w{i}\"}}"));
    }
    items.push(']');
    let raw = format!(
        "{{\"vocabulary\":{items},\"phrases\":[{{\"phrase\":\"a\"}},{{\"phrase\":\"b\"}},{{\"phrase\":\"c\"}},{{\"phrase\":\"d\"}}]}}"
    );
    let c = parse_current(&raw);
    assert_eq!(c.vocabulary.len(), 6, "真壳限 6 个词");
    assert_eq!(c.phrases.len(), 3, "真壳限 3 条短语");
    assert_eq!(c.vocabulary[0].word, "w0");
}

#[test]
fn kind_is_normalized_to_four_buckets() {
    assert_eq!(kind_of("Phrasal Verb"), "phrasal-verb");
    assert_eq!(kind_of("collocation"), "collocation");
    assert_eq!(kind_of("我不知道"), "");
    assert_eq!(kind_label("idiom"), "习语");
    assert_eq!(kind_label(""), "");
}

#[test]
fn clock_accepts_numbers_and_colons() {
    assert_eq!(clock_seconds(&serde_json::json!(83)), Some(83.0));
    assert_eq!(clock_seconds(&serde_json::json!("1:23")), Some(83.0));
    assert_eq!(
        clock_seconds(&serde_json::json!("[01:02:03]")),
        Some(3723.0)
    );
    assert_eq!(clock_seconds(&serde_json::json!("随便")), None);
    assert_eq!(clock_seconds(&serde_json::json!(-5)), Some(0.0));
}

#[test]
fn episode_parses_topics_ads_and_hard_sentences() {
    let raw = r#"{"summary":"讲了读书",
    "topics":[{"title":"开场","start":"0:10","end":"2:00","summary":"寒暄"},{"time":"3:00","topic":"读书"}],
    "ads":[{"start":"10:00","end":"10:30","label":"赞助商"}],
    "keyPoints":["要点一",""],
    "hardSentences":[{"en":"It is what it is.","zh":"就这样","why":"习语"}],
    "questions":["为什么读书？"]}"#;
    let e = parse_episode(raw);
    assert_eq!(e.summary, "讲了读书");
    assert_eq!(e.topics.len(), 2);
    assert_eq!(e.topics[0].start, Some(10.0));
    assert_eq!(e.topics[1].title, "读书");
    assert_eq!(e.topics[1].start, Some(180.0));
    assert_eq!(e.ads[0].end, Some(630.0));
    assert_eq!(e.key_points, vec!["要点一".to_string()]);
    assert_eq!(e.hard_sentences[0].why, "习语");
    assert_eq!(e.questions.len(), 1);
}

#[test]
fn answer_keeps_one_to_four_cites() {
    let a = parse_answer(r#"{"answer":"因为他说了","cites":[9,2,"7",2,0]}"#);
    assert_eq!(a.answer, "因为他说了");
    assert_eq!(a.cites, vec![2, 7, 9]);
    let none = parse_answer("没有 JSON");
    assert!(none.answer.is_empty());
    assert_eq!(none.raw, "没有 JSON");
}

#[test]
fn prompts_name_every_required_key() {
    let sys = current_system(lang_name("zh-CN"));
    for k in [
        "translation",
        "literal",
        "explanation",
        "grammar",
        "vocabulary",
        "phrases",
        "paraphrase",
        "Simplified Chinese",
    ] {
        assert!(sys.contains(k), "提示词漏了 {k}");
    }
    let u = current_user("t", "p", "n", "show", "ep");
    let v: Value = serde_json::from_str(&u).unwrap();
    assert_eq!(v["target"], "t");
    assert_eq!(v["previous"], "p");
}

#[test]
fn ask_context_sends_whole_short_transcript() {
    let cues: Vec<(f64, String)> = (0..5)
        .map(|i| (i as f64 * 10.0, format!("line {i}")))
        .collect();
    let ctx = ask_context(&cues, "随便问问");
    assert!(ctx.full);
    assert_eq!(ctx.count, 5);
    assert!(ctx.text.starts_with("#0 [00:00] line 0"));
    assert!(ctx.text.contains("#4 [00:40] line 4"));
}

#[test]
fn ask_context_picks_matching_chunks_when_long() {
    // 真壳是 `字符≤12000 || 行≤360` 才整篇：要两边都超才会分块
    let cues: Vec<(f64, String)> = (0..400)
        .map(|i| {
            if i == 200 {
                (
                    i as f64,
                    "unique topic about sourdough starter and how it rises".to_string(),
                )
            } else {
                (
                    i as f64,
                    format!("filler line number {i} that pads the transcript out"),
                )
            }
        })
        .collect();
    let ctx = ask_context(&cues, "What is sourdough?");
    assert!(!ctx.full);
    assert_eq!(ctx.count, 400);
    assert!(ctx.text.contains("sourdough"), "{}", &ctx.text[..200]);
    // 命中段必在，且 8 段按行号还原顺序（真壳先按分排序再 sort by from）
    assert!(
        ctx.text
            .contains("#200 [03:20] unique topic about sourdough"),
        "{}",
        &ctx.text[..80]
    );
    assert!(ctx.text.contains("\n…\n"));
}

#[test]
fn ask_suggestions_adds_current_sentence() {
    let s = ask_suggestions("I am Angela Kinsey from The Office.");
    assert_eq!(s.len(), 4);
    assert!(s[3].starts_with("「I am Angela Kinsey"));
    assert!(s[3].ends_with("」在上下文里是什么意思？"));
    assert_eq!(ask_suggestions("  ").len(), 3);
}

#[test]
fn ask_prompt_forbids_invention() {
    let sys = ask_system("Simplified Chinese");
    assert!(sys.contains("#<line number> [mm:ss]"));
    assert!(sys.contains("cites"));
    assert!(sys.contains("Never invent"));
}

#[test]
fn episode_acc_dedupes_and_sorts() {
    let a = parse_episode(
        r#"{"summary":"第一块","topics":[{"title":"开场","start":"1:00","end":"2:00"}],
        "keyPoints":["要点A"],"vocabulary":[{"word":"Apple"}],"phrases":[{"phrase":"kind of"}],
        "hardSentences":[{"en":"So to speak."}],"questions":["问1"]}"#,
    );
    let b = parse_episode(
        r#"{"summary":"第二块","topics":[{"title":"开场","start":"1:00"},{"title":"中段","start":"0:20"}],
        "keyPoints":["要点A","要点B"],"vocabulary":[{"word":"apple"},{"word":"pear"}],
        "phrases":[{"phrase":"Kind Of"}],"hardSentences":[{"en":"so to speak."}],"questions":["问2"]}"#,
    );
    let mut acc = EpisodeAcc::default();
    acc.push(a);
    acc.push(b);
    let ep = acc.finish();
    assert_eq!(ep.summary, "第一块\n\n第二块");
    assert_eq!(ep.topics.len(), 2, "重复主题按 标题|起始秒 去掉");
    assert_eq!(ep.topics[0].title, "中段", "按时间升序");
    assert_eq!(ep.key_points, vec!["要点A", "要点B"]);
    assert_eq!(ep.vocabulary.len(), 2, "词按小写去重");
    assert_eq!(ep.phrases.len(), 1);
    assert_eq!(ep.hard_sentences.len(), 1);
    assert_eq!(ep.questions, vec!["问1", "问2"]);
}

#[test]
fn question_that_repeats_a_key_point_is_dropped() {
    let mut acc = EpisodeAcc::default();
    acc.push(parse_episode(
        r#"{"keyPoints":["同一个说法"],"questions":["同一个说法","另一个"]}"#,
    ));
    assert_eq!(acc.finish().questions, vec!["另一个"]);
}

#[test]
fn episode_acc_keeps_raw_as_summary() {
    let mut acc = EpisodeAcc::default();
    acc.push(parse_episode("模型不肯给 JSON"));
    let ep = acc.finish();
    assert_eq!(ep.summary, "模型不肯给 JSON");
}

#[test]
fn ad_ranges_merge_within_three_seconds() {
    let ads = vec![
        Ad {
            start: Some(10.0),
            end: Some(20.0),
            label: "赞助口播".into(),
        },
        Ad {
            start: Some(22.0),
            end: Some(30.0),
            label: String::new(),
        },
        Ad {
            start: Some(60.0),
            end: Some(70.0),
            label: "优惠码".into(),
        },
        Ad {
            start: Some(30.0),
            end: Some(20.0),
            label: "反的".into(),
        },
    ];
    let out = merge_ad_ranges(ads);
    assert_eq!(out.len(), 2);
    assert_eq!(out[0].start, Some(10.0));
    assert_eq!(out[0].end, Some(30.0));
    assert_eq!(out[0].label, "赞助口播");
}

#[test]
fn split_chunks_covers_every_line_once() {
    let lines: Vec<String> = (0..10).map(|i| format!("L{i}")).collect();
    let chunks = split_chunks(&lines, 3);
    assert_eq!(chunks.len(), 3);
    let joined: Vec<&str> = chunks.iter().flat_map(|c| c.lines()).collect();
    assert_eq!(joined.len(), 10);
    assert_eq!(joined[0], "L0");
    assert_eq!(joined[9], "L9");
    assert!(split_chunks(&[], 3).is_empty());
    // 行数少于块数时按行数分
    assert_eq!(split_chunks(&lines[..2], 3).len(), 2);
}
#[test]
fn chapter_chunks_and_parse() {
    let lines: Vec<String> = (0..20)
        .map(|i| format!("#{i} [0{}:{:02}] L{i}", i / 60, i % 60))
        .collect();
    assert_eq!(chunk_count(0), 1);
    assert_eq!(chunk_count(6000), 1);
    assert_eq!(chunk_count(14001), 3);
    let spans = chunk_spans(lines.len(), 3);
    assert_eq!(spans, vec![(0, 7), (7, 14), (14, 20)]);
    // 行号越界（block 1 只认 5..=16）→ 丢掉；标题空的丢掉
    let raw = r#"{"chapters":[{"cue":7,"title":"开场","summary":"报名字"},{"cue":19,"title":"越界"},{"cue":8,"title":""}]}"#;
    let got = parse_chapters(raw, 7, 14, 20);
    assert_eq!(got.len(), 1);
    assert_eq!(got[0].ci, 7);
    assert_eq!(got[0].title, "开场");
    assert_eq!(got[0].summary, "报名字");
}

#[test]
fn quote_parse_and_merge() {
    let raw = r#"{"quotes":[{"cue":3,"reason":"金句"},{"cue":3,"reason":"重复"},{"cue":99,"reason":"越界"}]}"#;
    let got = parse_quotes(raw, 1, 6, 10);
    assert_eq!(got.len(), 1);
    assert_eq!(got[0].reason, "金句");
    let merged = merge_quotes(
        vec![
            Quote {
                ci: 5,
                reason: "b".into(),
            },
            Quote {
                ci: 2,
                reason: "a".into(),
            },
            Quote {
                ci: 5,
                reason: "dup".into(),
            },
        ],
        8,
    );
    assert_eq!(merged.len(), 2);
    assert_eq!(merged[0].ci, 2);
    assert_eq!(merged[1].reason, "b");
    assert_eq!(merge_chapters(Vec::new(), 18).len(), 0);
}

#[test]
fn terms_and_text_marks() {
    let data = serde_json::json!({
        "vocabulary": [
            { "word": "bff", "kind": "" },
            { "word": "  ", "kind": "slang" }
        ],
        "phrases": [
            { "phrase": "best friends", "kind": "collocation" },
            { "phrase": "and I'm", "kind": "固定搭配" }
        ]
    });
    let t = terms_of_data(&data);
    assert_eq!(t.len(), 3);
    assert_eq!(t[0].0, "bff");
    assert_eq!(kind_class(&t[1].1), Some("collocation"));
    // 中文 kind（真壳模型偶尔回中文）也算「有 kind」→ phrase 兜底
    assert_eq!(kind_class(&t[2].1), Some("phrase"));
    assert_eq!(kind_class(""), None);
    assert_eq!(kind_class("Phrasal Verb"), Some("phrasal"));

    let mut map = std::collections::HashMap::new();
    // 表内 key 用 `clean`（与宿主 `cleanWord` 同口径：空格会被删掉）
    for (t, k) in terms_of_data(&data) {
        if let Some(key) = crate::study::clean(&t) {
            map.insert(key, k);
        }
    }
    assert_eq!(
        map.get("bestfriends").map(|s| s.as_str()),
        Some("collocation")
    );
    // 撇号是保留字符（真壳 `cleanWord` 只删字母/撇号/连字符以外的），所以
    // 「and I'm」的 key 是 `andi'm` —— 空格没了，撇号还在
    assert_eq!(map.get("andi'm").map(|s| s.as_str()), Some("固定搭配"));
    assert_eq!(map.get("bff").map(|s| s.as_str()), Some(""));
    let words: Vec<String> = ["we", "were", "best", "friends"]
        .iter()
        .map(|s| s.to_string())
        .collect();
    let hits = match_terms(&words, &map);
    // 前两个词不命中；后两个被「best friends」（key `bestfriends`）整段标上
    assert!(hits[0].is_none() && hits[1].is_none());
    assert_eq!(hits[2].as_ref().unwrap().0, "bestfriends");
    assert_eq!(hits[3].as_ref().unwrap().1, "collocation");
    // 空表：全是 None，不 panic
    assert!(
        match_terms(&words, &std::collections::HashMap::new())
            .iter()
            .all(|h| h.is_none())
    );
}

#[test]
fn marks_on_real_sentence() {
    let mut map = std::collections::HashMap::new();
    for (w, k) in [
        ("Office", "slang"),
        ("together", "idiom"),
        ("were", "phrasal verb"),
        ("best friends", "collocation"),
        ("We were", "固定搭配"),
    ] {
        map.insert(crate::study::clean(w).unwrap(), k.to_string());
    }
    let words: Vec<String> = [
        "We",
        "were",
        "on",
        "The",
        "Office",
        "together,",
        "and",
        "we're",
        "best",
        "friends.",
    ]
    .iter()
    .map(|s| s.to_string())
    .collect();
    let hits = match_terms(&words, &map);
    let got: Vec<String> = hits
        .iter()
        .enumerate()
        .map(|(i, h)| match h {
            Some((k, kind)) => format!("{}:{}|{}", i, k, kind),
            None => format!("{}:-", i),
        })
        .collect();
    println!("{}", got.join(" "));
    assert!(hits[6].is_none(), "and 不该命中");
    assert!(hits[7].is_none(), "we're 不该命中");
}
