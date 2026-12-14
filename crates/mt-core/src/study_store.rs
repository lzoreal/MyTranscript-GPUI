//! 学习缓存 + 问答线程（真壳 `myt-study-cache` / `myt-study-ask` 的等价物）。
//!
//! 为什么单独一个模块、单独一个文件：
//!
//! - 这两份数据的生命周期和 `state.json` 不同：缓存可以整份丢掉（最坏重算一次），
//!   问答线程是用户亲手敲的问句（不能丢）。放进 `Saved` 会让每次 5s 写档都多序列化
//!   几十 KB 的分析结果，把后台写档从 8ms 推到 20ms 以上。
//! - 两者又必须**一起**落盘：一次原子写拿到「缓存与线程同一时刻的快照」，
//!   不会出现「缓存写成功、线程写一半」的半截状态。
//!
//! 键的形状与真壳一致（见 `study/ui.js`）：
//!
//! | 键 | 内容 | 备注 |
//! |---|---|---|
//! | `cur:<epId>:<ci>:<hash>` | 当前句分析（`study_ai::Current`） | `hash` 是句子文本指纹，改稿后自动失效 |
//! | `ep:<epId>` | 整集分析（`Study::data.version == 4` 才算完整） | |
//! | `ep:<epId>:partial` | 整集断点（`sig` + `chunks` + `done`） | 续做判定看 `Entry::resume` |
//! | `ch:<epId>` / `q:<epId>` | 章节 / 金句 | |
//!
//! 淘汰规则照真壳：缓存按 `at` 升序丢到 `CACHE_MAX` 键，问答线程按 `at` 丢到 40 集、
//! 每集只留最近 16 轮。

use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};

/// 缓存键上限（真壳 `keys.length > 300` 时丢最老的）。
pub const CACHE_MAX: usize = 300;
/// 问答线程最多保留多少集。
pub const ASK_MAX_EPISODES: usize = 40;
/// 单集最多保留多少轮问答（真壳 `STUDY_ASK_MAX_MESSAGES = 16`）。
pub const ASK_MAX_TURNS: usize = 16;
/// 本文件自己的版本（与 `store::SCHEMA` 无关：缓存整份丢了也不影响用户数据）。
pub const V: u32 = 1;

fn default_v() -> u32 {
    V
}

/// 一条缓存记录。
#[derive(Clone, Debug, Default, Serialize, Deserialize, PartialEq)]
pub struct Entry {
    /// 写入时刻（毫秒），淘汰排序用。
    #[serde(default)]
    pub at: u64,
    /// 请求签名：服务商 + 端点 + 模型 + 语言 + 口径版本拼出来的串。
    #[serde(default)]
    pub sig: String,
    /// partial 用：总共几块。
    #[serde(default)]
    pub chunks: usize,
    /// partial 用：已完成几块。
    #[serde(default)]
    pub done: usize,
    /// 结果本体（`serde_json::Value`，由调用方决定形状）。
    #[serde(default)]
    pub data: serde_json::Value,
}

impl Entry {
    pub fn new(data: serde_json::Value, at: u64) -> Self {
        Self {
            at,
            data,
            ..Self::default()
        }
    }

    /// 带签名的整份结果（章节 / 金句 / 整集都这么存）。
    pub fn signed(data: serde_json::Value, at: u64, sig: &str) -> Self {
        Self {
            sig: sig.to_string(),
            ..Self::new(data, at)
        }
    }

    /// 断点：差一块就丢一块，所以 `done` 必须跟着数据一起写。
    pub fn partial(
        data: serde_json::Value,
        at: u64,
        sig: &str,
        chunks: usize,
        done: usize,
    ) -> Self {
        Self {
            sig: sig.to_string(),
            chunks,
            done: done.min(chunks),
            ..Self::new(data, at)
        }
    }

    /// 断点续做：签名与块数都对上才认，否则从头来。
    ///
    /// 真壳口径（`ui.js:1160`）：`saved.sig === sig && Number(saved.chunks) === totalChunks`。
    /// 签名里含模型与「口径版本」（`ads-v1` / `phrases-v1`），换模型后旧断点自动作废。
    pub fn resume(&self, sig: &str, chunks: usize) -> usize {
        if chunks > 0 && self.sig == sig && self.chunks == chunks {
            self.done.min(chunks)
        } else {
            0
        }
    }

    /// `data.version` 是否等于 `v`（整集完整版靠它判断，真壳 `data.version === 4`）。
    pub fn is_ver(&self, v: u64) -> bool {
        self.data.get("version").and_then(|x| x.as_u64()) == Some(v)
    }
}

/// 键值缓存。`#[serde(transparent)]` 让它直接是 `{ "<key>": Entry }` 的 JSON 形状。
#[derive(Clone, Debug, Default, Serialize, Deserialize, PartialEq)]
#[serde(transparent)]
pub struct Cache {
    pub map: BTreeMap<String, Entry>,
}

impl Cache {
    pub fn get(&self, key: &str) -> Option<&Entry> {
        self.map.get(key)
    }

    pub fn put(&mut self, key: impl Into<String>, entry: Entry) {
        self.map.insert(key.into(), entry);
        self.prune();
    }

    pub fn remove(&mut self, key: &str) -> Option<Entry> {
        self.map.remove(key)
    }

    pub fn len(&self) -> usize {
        self.map.len()
    }

    pub fn is_empty(&self) -> bool {
        self.map.is_empty()
    }

    pub fn clear(&mut self) {
        self.map.clear();
    }

    /// 超出上限时按 `at` 升序丢最老的；同刻按键序（BTreeMap 天然稳定，测试可复现）。
    pub fn prune(&mut self) {
        if self.map.len() <= CACHE_MAX {
            return;
        }
        let mut keys: Vec<(u64, String)> =
            self.map.iter().map(|(k, e)| (e.at, k.clone())).collect();
        keys.sort();
        let cut = self.map.len() - CACHE_MAX;
        for (_, k) in keys.into_iter().take(cut) {
            self.map.remove(&k);
        }
    }
}

/// 一轮问答（问 + 答 + 引用行号）。
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct Turn {
    #[serde(default)]
    pub q: String,
    #[serde(default)]
    pub a: String,
    /// 引用：句下标（渲染时换 `▶ mm:ss`）。
    #[serde(default)]
    pub cites: Vec<u32>,
    /// 该轮的时刻（毫秒）。
    #[serde(default)]
    pub at: u64,
}

/// 一集的问答线程。
#[derive(Clone, Debug, Default, Serialize, Deserialize)]
pub struct Thread {
    /// 最后活动时刻，用于跨集淘汰。
    #[serde(default)]
    pub at: u64,
    #[serde(default)]
    pub turns: Vec<Turn>,
}

/// 全部问答线程：`{ "<epId>": Thread }`。
#[derive(Clone, Debug, Default, Serialize, Deserialize)]
#[serde(transparent)]
pub struct AskStore {
    pub threads: BTreeMap<String, Thread>,
}

impl AskStore {
    pub fn turns(&self, ep: &str) -> &[Turn] {
        self.threads
            .get(ep)
            .map(|t| t.turns.as_slice())
            .unwrap_or(&[])
    }

    pub fn is_empty(&self) -> bool {
        self.threads.is_empty()
    }

    pub fn clear(&mut self) {
        self.threads.clear();
    }

    /// 追加一轮；超过 16 轮丢最早的。
    pub fn push(&mut self, ep: &str, turn: Turn) {
        self.upsert(ep, turn);
    }

    /// 落一轮问答，**同一问句在原地补全**。
    ///
    /// 提问那一刻先把问句写进去（关窗也不丢问题），答案回来时再调一次 ——
    /// 若最后一轮正是这句且还没有答案，就地替换，不能变成两条一样的问句。
    pub fn upsert(&mut self, ep: &str, turn: Turn) {
        let at = turn.at;
        let mut filled = false;
        {
            let t = self.threads.entry(ep.to_string()).or_default();
            t.at = at;
            if let Some(last) = t.turns.last_mut() {
                if last.q == turn.q && last.a.is_empty() {
                    *last = turn.clone();
                    filled = true;
                }
            }
            if !filled {
                t.turns.push(turn);
                if t.turns.len() > ASK_MAX_TURNS {
                    let cut = t.turns.len() - ASK_MAX_TURNS;
                    t.turns.drain(0..cut);
                }
            }
        }
        self.prune();
    }

    /// 超过 40 集时按 `at` 升序丢最老的。
    pub fn prune(&mut self) {
        if self.threads.len() <= ASK_MAX_EPISODES {
            return;
        }
        let mut keys: Vec<(u64, String)> = self
            .threads
            .iter()
            .map(|(k, t)| (t.at, k.clone()))
            .collect();
        keys.sort();
        let cut = self.threads.len() - ASK_MAX_EPISODES;
        for (_, k) in keys.into_iter().take(cut) {
            self.threads.remove(&k);
        }
    }
}

/// 落盘单元：缓存 + 问答线程，一个文件一次原子写。
#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct StudyStore {
    #[serde(default = "default_v")]
    pub v: u32,
    #[serde(default)]
    pub cache: Cache,
    #[serde(default)]
    pub ask: AskStore,
}

impl Default for StudyStore {
    fn default() -> Self {
        Self {
            v: V,
            cache: Cache::default(),
            ask: AskStore::default(),
        }
    }
}

impl StudyStore {
    /// 读档：解析失败由调用方决定（`src/store.rs` 负责隔离坏档）。
    pub fn parse(raw: &str) -> Result<Self, serde_json::Error> {
        let mut s: Self = serde_json::from_str(raw)?;
        s.normalize();
        Ok(s)
    }

    /// 从老/手改的档里读出来后收敛一次（上限、空线程）。
    pub fn normalize(&mut self) {
        if self.v == 0 {
            self.v = V;
        }
        self.cache.prune();
        self.ask.threads.retain(|_, t| !t.turns.is_empty());
        self.ask.prune();
    }

    pub fn to_json(&self) -> String {
        serde_json::to_string(self).unwrap_or_else(|_| "{}".to_string())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn cache_evicts_oldest() {
        let mut c = Cache::default();
        for i in 0..CACHE_MAX + 5 {
            c.put(format!("k{i}"), Entry::new(json!({ "i": i }), i as u64));
        }
        assert_eq!(c.len(), CACHE_MAX);
        assert!(c.get("k0").is_none(), "最老的必须被淘汰");
        assert!(c.get("k4").is_none());
        assert!(c.get(format!("k{}", CACHE_MAX + 4).as_str()).is_some());
    }

    #[test]
    fn resume_needs_same_sig_and_chunks() {
        let e = Entry::partial(json!({}), 1, "sig-a", 3, 2);
        assert_eq!(e.resume("sig-a", 3), 2);
        assert_eq!(e.resume("sig-b", 3), 0, "换模型/换口径后断点作废");
        assert_eq!(e.resume("sig-a", 4), 0, "字数变了块数会变，旧断点不可用");
        assert_eq!(e.resume("sig-a", 0), 0, "0 块不接受");
    }

    #[test]
    fn partial_done_is_clamped() {
        let e = Entry::partial(json!({}), 1, "s", 3, 9);
        assert_eq!(e.done, 3);
    }

    #[test]
    fn entry_version_gate() {
        let full = Entry::new(json!({ "version": 4, "summary": "x" }), 0);
        assert!(full.is_ver(4));
        assert!(!full.is_ver(3));
        let old = Entry::new(json!({ "summary": "x" }), 0);
        assert!(!old.is_ver(4), "没版本号的老档不算完整");
    }

    #[test]
    fn ask_caps_turns_and_keeps_latest() {
        let mut a = AskStore::default();
        for i in 0..ASK_MAX_TURNS + 4 {
            a.push(
                "ep1",
                Turn {
                    q: format!("q{i}"),
                    a: String::new(),
                    cites: vec![],
                    at: i as u64,
                },
            );
        }
        let turns = a.turns("ep1");
        assert_eq!(turns.len(), ASK_MAX_TURNS);
        assert_eq!(turns[0].q, "q4", "丢最早的四轮");
        assert_eq!(
            turns[ASK_MAX_TURNS - 1].q,
            format!("q{}", ASK_MAX_TURNS + 3)
        );
    }

    #[test]
    fn ask_answer_fills_same_turn() {
        let mut a = AskStore::default();
        // 提问那一刻：只有问句
        a.upsert(
            "e1",
            Turn {
                q: "这集讲什么".into(),
                a: String::new(),
                cites: vec![],
                at: 1,
            },
        );
        assert_eq!(a.turns("e1").len(), 1);
        // 答案回来：同一句就地补全
        a.upsert(
            "e1",
            Turn {
                q: "这集讲什么".into(),
                a: "讲三个人".into(),
                cites: vec![1],
                at: 2,
            },
        );
        let t = a.turns("e1");
        assert_eq!(t.len(), 1, "同一问句不能变成两轮");
        assert_eq!(t[0].a, "讲三个人");
        assert_eq!(t[0].cites, vec![1]);
        // 换了问句才追加
        a.upsert(
            "e1",
            Turn {
                q: "还有呢".into(),
                a: String::new(),
                cites: vec![],
                at: 3,
            },
        );
        assert_eq!(a.turns("e1").len(), 2);
    }

    #[test]
    fn ask_caps_episodes() {
        let mut a = AskStore::default();
        for i in 0..ASK_MAX_EPISODES + 3 {
            a.push(
                &format!("ep{i}"),
                Turn {
                    q: "q".into(),
                    a: String::new(),
                    cites: vec![],
                    at: i as u64,
                },
            );
        }
        assert_eq!(a.threads.len(), ASK_MAX_EPISODES);
        assert!(a.threads.get("ep0").is_none());
        assert!(a.threads.get("ep2").is_none());
        assert!(
            a.threads
                .get(&format!("ep{}", ASK_MAX_EPISODES + 2))
                .is_some()
        );
    }

    #[test]
    fn roundtrip_keeps_both_halves() {
        let mut s = StudyStore {
            v: V,
            ..Default::default()
        };
        s.cache.put(
            "cur:e1:3:abc",
            Entry::new(json!({ "translation": "你好" }), 7),
        );
        s.ask.push(
            "e1",
            Turn {
                q: "这集讲什么".into(),
                a: "讲三个人".into(),
                cites: vec![0, 5],
                at: 9,
            },
        );
        let raw = s.to_json();
        let back = StudyStore::parse(&raw).unwrap();
        assert_eq!(back.cache.len(), 1);
        assert_eq!(back.ask.turns("e1").len(), 1);
        assert_eq!(back.ask.turns("e1")[0].cites, vec![0, 5]);
        assert_eq!(back.v, V);
    }

    #[test]
    fn empty_doc_is_usable() {
        let s = StudyStore::parse("{}").unwrap();
        assert_eq!(s.v, V);
        assert!(s.cache.is_empty());
        assert!(s.ask.is_empty());
    }

    #[test]
    fn normalize_drops_blank_threads() {
        let mut s = StudyStore::parse(
            r#"{"ask":{"e1":{"at":1,"turns":[]},"e2":{"at":2,"turns":[{"q":"x"}]}}}"#,
        )
        .unwrap();
        s.normalize();
        assert!(s.ask.threads.get("e1").is_none());
        assert!(s.ask.threads.get("e2").is_some());
    }
}
