//! 逐句练习的纯算法。
//!
//! 真壳出处：
//! - `site/player/00-kernel.js:13` `studyNormText`（比较口径）
//! - `apps/windows/builtin-plugins/study/ui.js:935` `studyExerciseTarget`（挖哪个词）
//! - 同上 `1000` `studyCheckExercise`（判对错、算听写正确率）
//!
//! 这三段都不碰 DOM，也不调模型，所以按仓库约定落在领域层，单测覆盖。

/// 比较口径：小写 → 非 `[a-z0-9'’]` 与空白一律变空格 → 压缩空格 → 去首尾。
pub fn norm(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    for ch in text.chars() {
        let c = ch.to_ascii_lowercase();
        match c {
            'a'..='z' | '0'..='9' | '\'' | '’' => out.push(c),
            _ if c.is_whitespace() => out.push(' '),
            _ => out.push(' '),
        }
    }
    out.split_whitespace().collect::<Vec<_>>().join(" ")
}

/// 词只由字母开头、字母 / 撇号 / 连字符组成（真壳 `/^[A-Za-z][A-Za-z'’-]*$/`）。
fn is_word_like(w: &str) -> bool {
    let mut chars = w.chars();
    match chars.next() {
        Some(c) if c.is_ascii_alphabetic() => {}
        _ => return false,
    }
    chars.all(|c| c.is_ascii_alphabetic() || c == '\'' || c == '’' || c == '-')
}

/// 挖空目标词：逐词时间戳里最长的「纯词」；没有就取句子里第一个长度 > 4 的词；
/// 再没有就 `word`（真壳会写出 `____` 空着，这里给个可判定的兜底）。
pub fn target_word<'a, I>(words: I, sentence: &str) -> String
where
    I: IntoIterator<Item = &'a str>,
{
    let mut best = String::new();
    for w in words {
        let w = w.trim();
        if !is_word_like(w) {
            continue;
        }
        if w.chars().count() > best.chars().count() {
            best = w.to_string();
        }
    }
    if !best.is_empty() {
        return best;
    }
    sentence
        .split_whitespace()
        .map(|w| w.trim_matches(|c: char| !c.is_alphanumeric() && c != '\'' && c != '’'))
        .find(|w| w.chars().count() > 4 && w.chars().any(|c| c.is_ascii_alphabetic()))
        .map(|w| w.to_string())
        .unwrap_or_else(|| "word".to_string())
}

/// 把句子里第一次出现的 `target`（不分大小写）换成 `____`；找不到原样返回。
pub fn cloze(sentence: &str, target: &str) -> String {
    if target.is_empty() {
        return sentence.to_string();
    }
    let lower_s = sentence.to_lowercase();
    let lower_t = target.to_lowercase();
    let Some(byte) = lower_s.find(&lower_t) else {
        return sentence.to_string();
    };
    // 小写不改变字节长度之外的映射关系？会：`İ` 之类。用字符前缀反查原串位置更稳。
    let start_chars = lower_s[..byte].chars().count();
    let byte = sentence
        .char_indices()
        .nth(start_chars)
        .map(|(i, _)| i)
        .unwrap_or(0);
    let end = byte + target.len();
    if end > sentence.len() || !sentence.is_char_boundary(end) {
        return sentence.to_string();
    }
    format!("{}____{}", &sentence[..byte], &sentence[end..])
}

/// 填空判定：norm 之后去掉所有空白再比（真壳 `.replace(/\s+/g,'')`）。
pub fn check_cloze(input: &str, target: &str) -> bool {
    let a: String = norm(input).split_whitespace().collect();
    let b: String = norm(target).split_whitespace().collect();
    !b.is_empty() && a == b
}

/// 听写正确率：逐位比词，命中的词数 ÷ 答案词数（真壳 `pct = hit / b.length`）。
pub fn dictation_pct(input: &str, answer: &str) -> u32 {
    let input_norm = norm(input);
    let answer_norm = norm(answer);
    let input_words: Vec<&str> = input_norm.split_whitespace().collect();
    let answer_words: Vec<&str> = answer_norm.split_whitespace().collect();
    if answer_words.is_empty() {
        return 0;
    }
    let hit = input_words
        .iter()
        .enumerate()
        .filter(|(i, w)| answer_words.get(*i).map(|x| *x == **w).unwrap_or(false))
        .count();
    (hit as f32 / answer_words.len() as f32 * 100.).round() as u32
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn norm_matches_shell_rule() {
        assert_eq!(norm("  Hello, World!  "), "hello world");
        assert_eq!(norm("Don’t — stop."), "don’t stop");
        assert_eq!(norm("a  b\tc"), "a b c");
    }

    #[test]
    fn target_prefers_longest_word_like() {
        let words = ["I", "think", "Angela's", "listeners"];
        assert_eq!(
            target_word(words, "I think Angela's listeners"),
            "listeners"
        );
        // 逐词里只有标点 / 数字时，退回句子里的长词
        assert_eq!(target_word(["1", "—"], "we should probably go"), "should");
        // 都没有就兜底
        let empty: [&str; 0] = [];
        assert_eq!(target_word(empty, "hi 42"), "word");
    }

    #[test]
    fn cloze_blanks_first_occurrence_only() {
        assert_eq!(
            cloze("We were on the Office together.", "office"),
            "We were on the ____ together."
        );
        assert_eq!(cloze("no match here", "zebra"), "no match here");
        assert_eq!(cloze("Don’t", "don’t"), "____");
    }

    #[test]
    fn cloze_check_ignores_case_and_space() {
        assert!(check_cloze(" Office ", "office"));
        assert!(check_cloze("the  office", "The Office"));
        assert!(!check_cloze("offic", "office"));
        assert!(!check_cloze("", "office"));
    }

    #[test]
    fn dictation_counts_positional_hits() {
        assert_eq!(
            dictation_pct(
                "We were on the office together",
                "We were on the Office together."
            ),
            100
        );
        // 6 词答案里对上 4 个位置（we / were / on / office），a≠the、句尾无 together
        assert_eq!(
            dictation_pct("we were on a office", "We were on the Office together."),
            67
        );
        assert_eq!(dictation_pct("", "one two"), 0);
    }
}
