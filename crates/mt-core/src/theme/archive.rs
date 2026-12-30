//! 主题归档与加密容器：多主题单文件包、密码加解密、资源清单与只读/资源引用辅助。
//!
//! 纯数据与纯算法，不碰文件系统：目录读写、zip、CLI/桌面/Android 落盘由上层完成。
//! 加密格式与 Android 端实现保持逐字节一致：
//! 口令经 PBKDF2-HMAC-SHA256（`iterations` 次，64 字节密钥材料，前 32 字节 AES 密钥、
//! 后 32 字节 HMAC 密钥）派生；正文用 AES-256-CTR；外层 HMAC-SHA256 覆盖固定域标签 +
//! 迭代次数 + salt + iv + 密文（encrypt-then-MAC），任何篡改或口令错误统一报同一错误。

use std::collections::{BTreeMap, BTreeSet};
use std::fmt;
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

use serde::{Deserialize, Serialize};

use super::extras::ThemeAsset;
use super::{Issue, ThemeSpec};

/// 单文件主题归档的格式标识。
pub const ARCHIVE_FORMAT: &str = "myt-theme-archive";
/// 加密信封的格式标识。
pub const ENVELOPE_FORMAT: &str = "myt-theme-envelope";
/// 加密信封版本。
pub const ENVELOPE_VERSION: u32 = 1;
/// 默认 PBKDF2 迭代次数。
pub const DEFAULT_ITERATIONS: u32 = 60_000;
/// PBKDF2 迭代次数上限（防恶意文件拖死导入）。
pub const MAX_ITERATIONS: u32 = 5_000_000;

const ENVELOPE_KDF: &str = "pbkdf2-hmac-sha256";
const ENVELOPE_CIPHER: &str = "aes-256-ctr";
const ENVELOPE_MAC: &str = "hmac-sha256";
const MAC_DOMAIN: &[u8] = b"myt-theme-envelope-v1";

/// 归档/加密/清单解析错误。
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum ArchiveError {
    BadFormat(String),
    WrongPassword,
    Crypto(String),
    Base64(String),
    Json(String),
    InvalidManifest(String),
    MissingAsset(String),
    AssetMismatch(String),
}

impl fmt::Display for ArchiveError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::BadFormat(m) => write!(f, "{m}"),
            Self::WrongPassword => f.write_str("密码错误或文件已损坏"),
            Self::Crypto(m) => write!(f, "加密失败：{m}"),
            Self::Base64(m) => write!(f, "base64 解码失败：{m}"),
            Self::Json(m) => write!(f, "JSON 解析失败：{m}"),
            Self::InvalidManifest(m) => write!(f, "主题包清单无效：{m}"),
            Self::MissingAsset(m) => write!(f, "缺少资源：{m}"),
            Self::AssetMismatch(m) => write!(f, "资源校验失败：{m}"),
        }
    }
}

impl std::error::Error for ArchiveError {}

// ---------------- base64 ----------------

const B64: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

pub fn b64_encode(data: &[u8]) -> String {
    let mut out = String::with_capacity(data.len().div_ceil(3) * 4);
    for chunk in data.chunks(3) {
        let b0 = u32::from(chunk[0]);
        let b1 = u32::from(*chunk.get(1).unwrap_or(&0));
        let b2 = u32::from(*chunk.get(2).unwrap_or(&0));
        let n = (b0 << 16) | (b1 << 8) | b2;
        out.push(B64[(n >> 18) as usize & 63] as char);
        out.push(B64[(n >> 12) as usize & 63] as char);
        if chunk.len() > 1 {
            out.push(B64[(n >> 6) as usize & 63] as char);
        } else {
            out.push('=');
        }
        if chunk.len() > 2 {
            out.push(B64[n as usize & 63] as char);
        } else {
            out.push('=');
        }
    }
    out
}

fn b64_val(c: u8) -> Option<u8> {
    match c {
        b'A'..=b'Z' => Some(c - b'A'),
        b'a'..=b'z' => Some(c - b'a' + 26),
        b'0'..=b'9' => Some(c - b'0' + 52),
        b'+' => Some(62),
        b'/' => Some(63),
        _ => None,
    }
}

pub fn b64_decode(text: &str) -> Result<Vec<u8>, ArchiveError> {
    let raw: Vec<u8> = text.bytes().filter(|b| !b.is_ascii_whitespace()).collect();
    if !raw.len().is_multiple_of(4) {
        return Err(ArchiveError::Base64("长度不是 4 的倍数".into()));
    }
    let mut out = Vec::with_capacity(raw.len() / 4 * 3);
    for (i, chunk) in raw.chunks(4).enumerate() {
        let last = i + 1 == raw.len() / 4;
        let pad = chunk.iter().filter(|&&c| c == b'=').count();
        if pad > 2 || (pad > 0 && !last) {
            return Err(ArchiveError::Base64("填充符位置非法".into()));
        }
        let a = b64_val(chunk[0]).ok_or_else(|| ArchiveError::Base64("非法字符".into()))?;
        let b = b64_val(chunk[1]).ok_or_else(|| ArchiveError::Base64("非法字符".into()))?;
        let c = if chunk[2] == b'=' {
            0
        } else {
            b64_val(chunk[2]).ok_or_else(|| ArchiveError::Base64("非法字符".into()))?
        };
        let d = if chunk[3] == b'=' {
            0
        } else {
            b64_val(chunk[3]).ok_or_else(|| ArchiveError::Base64("非法字符".into()))?
        };
        if (chunk[2] == b'=' && chunk[3] != b'=')
            || (chunk[2] != b'=' && chunk[3] == b'=' && pad != 1)
        {
            return Err(ArchiveError::Base64("填充符位置非法".into()));
        }
        let n = (u32::from(a) << 18) | (u32::from(b) << 12) | (u32::from(c) << 6) | u32::from(d);
        out.push((n >> 16) as u8);
        if chunk[2] != b'=' {
            out.push((n >> 8) as u8);
        }
        if chunk[3] != b'=' {
            out.push(n as u8);
        }
    }
    Ok(out)
}

// ---------------- AES-256-CTR ----------------

const SBOX: [u8; 256] = [
    0x63, 0x7c, 0x77, 0x7b, 0xf2, 0x6b, 0x6f, 0xc5, 0x30, 0x01, 0x67, 0x2b, 0xfe, 0xd7, 0xab, 0x76,
    0xca, 0x82, 0xc9, 0x7d, 0xfa, 0x59, 0x47, 0xf0, 0xad, 0xd4, 0xa2, 0xaf, 0x9c, 0xa4, 0x72, 0xc0,
    0xb7, 0xfd, 0x93, 0x26, 0x36, 0x3f, 0xf7, 0xcc, 0x34, 0xa5, 0xe5, 0xf1, 0x71, 0xd8, 0x31, 0x15,
    0x04, 0xc7, 0x23, 0xc3, 0x18, 0x96, 0x05, 0x9a, 0x07, 0x12, 0x80, 0xe2, 0xeb, 0x27, 0xb2, 0x75,
    0x09, 0x83, 0x2c, 0x1a, 0x1b, 0x6e, 0x5a, 0xa0, 0x52, 0x3b, 0xd6, 0xb3, 0x29, 0xe3, 0x2f, 0x84,
    0x53, 0xd1, 0x00, 0xed, 0x20, 0xfc, 0xb1, 0x5b, 0x6a, 0xcb, 0xbe, 0x39, 0x4a, 0x4c, 0x58, 0xcf,
    0xd0, 0xef, 0xaa, 0xfb, 0x43, 0x4d, 0x33, 0x85, 0x45, 0xf9, 0x02, 0x7f, 0x50, 0x3c, 0x9f, 0xa8,
    0x51, 0xa3, 0x40, 0x8f, 0x92, 0x9d, 0x38, 0xf5, 0xbc, 0xb6, 0xda, 0x21, 0x10, 0xff, 0xf3, 0xd2,
    0xcd, 0x0c, 0x13, 0xec, 0x5f, 0x97, 0x44, 0x17, 0xc4, 0xa7, 0x7e, 0x3d, 0x64, 0x5d, 0x19, 0x73,
    0x60, 0x81, 0x4f, 0xdc, 0x22, 0x2a, 0x90, 0x88, 0x46, 0xee, 0xb8, 0x14, 0xde, 0x5e, 0x0b, 0xdb,
    0xe0, 0x32, 0x3a, 0x0a, 0x49, 0x06, 0x24, 0x5c, 0xc2, 0xd3, 0xac, 0x62, 0x91, 0x95, 0xe4, 0x79,
    0xe7, 0xc8, 0x37, 0x6d, 0x8d, 0xd5, 0x4e, 0xa9, 0x6c, 0x56, 0xf4, 0xea, 0x65, 0x7a, 0xae, 0x08,
    0xba, 0x78, 0x25, 0x2e, 0x1c, 0xa6, 0xb4, 0xc6, 0xe8, 0xdd, 0x74, 0x1f, 0x4b, 0xbd, 0x8b, 0x8a,
    0x70, 0x3e, 0xb5, 0x66, 0x48, 0x03, 0xf6, 0x0e, 0x61, 0x35, 0x57, 0xb9, 0x86, 0xc1, 0x1d, 0x9e,
    0xe1, 0xf8, 0x98, 0x11, 0x69, 0xd9, 0x8e, 0x94, 0x9b, 0x1e, 0x87, 0xe9, 0xce, 0x55, 0x28, 0xdf,
    0x8c, 0xa1, 0x89, 0x0d, 0xbf, 0xe6, 0x42, 0x68, 0x41, 0x99, 0x2d, 0x0f, 0xb0, 0x54, 0xbb, 0x16,
];

const RCON: [u8; 7] = [0x01, 0x02, 0x04, 0x08, 0x10, 0x20, 0x40];

fn aes256_expand(key: &[u8; 32]) -> [[u8; 16]; 15] {
    let mut w = [[0u8; 4]; 60];
    for i in 0..8 {
        w[i] = [key[4 * i], key[4 * i + 1], key[4 * i + 2], key[4 * i + 3]];
    }
    for i in 8..60 {
        let mut t = w[i - 1];
        if i % 8 == 0 {
            t = [t[1], t[2], t[3], t[0]];
            for b in &mut t {
                *b = SBOX[*b as usize];
            }
            t[0] ^= RCON[i / 8 - 1];
        } else if i % 8 == 4 {
            for b in &mut t {
                *b = SBOX[*b as usize];
            }
        }
        for j in 0..4 {
            w[i][j] = w[i - 8][j] ^ t[j];
        }
    }
    let mut keys = [[0u8; 16]; 15];
    for (r, rk) in keys.iter_mut().enumerate() {
        for c in 0..4 {
            for row in 0..4 {
                rk[4 * c + row] = w[4 * r + c][row];
            }
        }
    }
    keys
}

fn xtime(x: u8) -> u8 {
    (x << 1) ^ if x & 0x80 != 0 { 0x1b } else { 0 }
}

fn aes256_encrypt_block(keys: &[[u8; 16]; 15], input: &[u8; 16]) -> [u8; 16] {
    let mut s = *input;
    let add_key = |s: &mut [u8; 16], k: &[u8; 16]| {
        for i in 0..16 {
            s[i] ^= k[i];
        }
    };
    let sub_shift = |s: &mut [u8; 16]| {
        for b in s.iter_mut() {
            *b = SBOX[*b as usize];
        }
        let old = *s;
        for r in 1..4 {
            for c in 0..4 {
                s[r + 4 * c] = old[r + 4 * ((c + r) % 4)];
            }
        }
    };
    let mix = |s: &mut [u8; 16]| {
        for c in 0..4 {
            let i = 4 * c;
            let (a0, a1, a2, a3) = (s[i], s[i + 1], s[i + 2], s[i + 3]);
            let t = a0 ^ a1 ^ a2 ^ a3;
            s[i] = a0 ^ t ^ xtime(a0 ^ a1);
            s[i + 1] = a1 ^ t ^ xtime(a1 ^ a2);
            s[i + 2] = a2 ^ t ^ xtime(a2 ^ a3);
            s[i + 3] = a3 ^ t ^ xtime(a3 ^ a0);
        }
    };
    add_key(&mut s, &keys[0]);
    for key in keys.iter().take(14).skip(1) {
        sub_shift(&mut s);
        mix(&mut s);
        add_key(&mut s, key);
    }
    sub_shift(&mut s);
    add_key(&mut s, &keys[14]);
    s
}

fn aes256_ctr(key: &[u8; 32], iv: &[u8; 16], data: &[u8]) -> Vec<u8> {
    let keys = aes256_expand(key);
    let mut counter = *iv;
    let mut out = Vec::with_capacity(data.len());
    for chunk in data.chunks(16) {
        let stream = aes256_encrypt_block(&keys, &counter);
        for (i, b) in chunk.iter().enumerate() {
            out.push(b ^ stream[i]);
        }
        // JCA AES/CTR 从右到左按大端进位（与 128 位大端加一一致）。
        for i in (0..16).rev() {
            counter[i] = counter[i].wrapping_add(1);
            if counter[i] != 0 {
                break;
            }
        }
    }
    out
}

// ---------------- HMAC / PBKDF2 ----------------

// mt-core 不允许引入第三方加密依赖；这里内置标准 SHA-256（FIPS 180-4），
// 由下方 HMAC/PBKDF2 已知向量测试与主题归档往返测试共同锁定正确性。
const SHA256_K: [u32; 64] = [
    0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
    0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
    0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
    0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
    0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
    0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
    0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
    0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
];

struct Sha256 {
    state: [u32; 8],
    buf: [u8; 64],
    buf_len: usize,
    len_bits: u64,
}

impl Sha256 {
    fn new() -> Self {
        Self {
            state: [
                0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab,
                0x5be0cd19,
            ],
            buf: [0u8; 64],
            buf_len: 0,
            len_bits: 0,
        }
    }

    fn compress(&mut self, block: &[u8; 64]) {
        let mut w = [0u32; 64];
        for (i, chunk) in block.as_chunks::<4>().0.iter().enumerate() {
            w[i] = u32::from_be_bytes(*chunk);
        }
        for i in 16..64 {
            let s0 = w[i - 15].rotate_right(7) ^ w[i - 15].rotate_right(18) ^ (w[i - 15] >> 3);
            let s1 = w[i - 2].rotate_right(17) ^ w[i - 2].rotate_right(19) ^ (w[i - 2] >> 10);
            w[i] = w[i - 16]
                .wrapping_add(s0)
                .wrapping_add(w[i - 7])
                .wrapping_add(s1);
        }
        let [mut a, mut b, mut c, mut d, mut e, mut f, mut g, mut h] = self.state;
        for i in 0..64 {
            let s1 = e.rotate_right(6) ^ e.rotate_right(11) ^ e.rotate_right(25);
            let ch = (e & f) ^ (!e & g);
            let t1 = h
                .wrapping_add(s1)
                .wrapping_add(ch)
                .wrapping_add(SHA256_K[i])
                .wrapping_add(w[i]);
            let s0 = a.rotate_right(2) ^ a.rotate_right(13) ^ a.rotate_right(22);
            let maj = (a & b) ^ (a & c) ^ (b & c);
            let t2 = s0.wrapping_add(maj);
            h = g;
            g = f;
            f = e;
            e = d.wrapping_add(t1);
            d = c;
            c = b;
            b = a;
            a = t1.wrapping_add(t2);
        }
        self.state[0] = self.state[0].wrapping_add(a);
        self.state[1] = self.state[1].wrapping_add(b);
        self.state[2] = self.state[2].wrapping_add(c);
        self.state[3] = self.state[3].wrapping_add(d);
        self.state[4] = self.state[4].wrapping_add(e);
        self.state[5] = self.state[5].wrapping_add(f);
        self.state[6] = self.state[6].wrapping_add(g);
        self.state[7] = self.state[7].wrapping_add(h);
    }

    fn update(&mut self, data: &[u8]) {
        self.len_bits = self
            .len_bits
            .wrapping_add((data.len() as u64).wrapping_mul(8));
        let mut offset = 0usize;
        while offset < data.len() {
            let take = (64 - self.buf_len).min(data.len() - offset);
            self.buf[self.buf_len..self.buf_len + take]
                .copy_from_slice(&data[offset..offset + take]);
            self.buf_len += take;
            offset += take;
            if self.buf_len == 64 {
                let block = self.buf;
                self.compress(&block);
                self.buf_len = 0;
            }
        }
    }

    fn finalize(mut self) -> [u8; 32] {
        let bit_len = self.len_bits;
        self.buf[self.buf_len] = 0x80;
        self.buf_len += 1;
        if self.buf_len > 56 {
            for b in &mut self.buf[self.buf_len..] {
                *b = 0;
            }
            let block = self.buf;
            self.compress(&block);
            self.buf_len = 0;
        }
        for b in &mut self.buf[self.buf_len..56] {
            *b = 0;
        }
        self.buf[56..64].copy_from_slice(&bit_len.to_be_bytes());
        let block = self.buf;
        self.compress(&block);
        let mut out = [0u8; 32];
        for (i, word) in self.state.iter().enumerate() {
            out[i * 4..i * 4 + 4].copy_from_slice(&word.to_be_bytes());
        }
        out
    }
}

fn sha256(data: &[u8]) -> [u8; 32] {
    let mut h = Sha256::new();
    h.update(data);
    h.finalize()
}

fn hmac_sha256(key: &[u8], data: &[u8]) -> [u8; 32] {
    let mut k = [0u8; 64];
    if key.len() > 64 {
        k[..32].copy_from_slice(&sha256(key));
    } else {
        k[..key.len()].copy_from_slice(key);
    }
    let mut inner = Sha256::new();
    let mut ipad = [0x36u8; 64];
    for i in 0..64 {
        ipad[i] ^= k[i];
    }
    inner.update(&ipad);
    inner.update(data);
    let inner_hash: [u8; 32] = inner.finalize();
    let mut outer = Sha256::new();
    let mut opad = [0x5cu8; 64];
    for i in 0..64 {
        opad[i] ^= k[i];
    }
    outer.update(&opad);
    outer.update(&inner_hash);
    outer.finalize()
}

fn pbkdf2_hmac_sha256(password: &[u8], salt: &[u8], iterations: u32, out: &mut [u8]) {
    for (block, chunk) in (1u32..).zip(out.chunks_mut(32)) {
        let mut input = Vec::with_capacity(salt.len() + 4);
        input.extend_from_slice(salt);
        input.extend_from_slice(&block.to_be_bytes());
        let mut u = hmac_sha256(password, &input);
        let mut t = u;
        for _ in 1..iterations {
            u = hmac_sha256(password, &u);
            for (a, b) in t.iter_mut().zip(u.iter()) {
                *a ^= *b;
            }
        }
        chunk.copy_from_slice(&t[..chunk.len()]);
    }
}

fn fresh_bytes<const N: usize>() -> [u8; N] {
    static COUNTER: AtomicU64 = AtomicU64::new(0);
    let now = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_nanos();
    let seq = COUNTER.fetch_add(1, Ordering::Relaxed);
    let stack = &seq as *const u64 as usize as u64;
    let mut seed = Vec::with_capacity(64);
    seed.extend_from_slice(&now.to_le_bytes());
    seed.extend_from_slice(&seq.to_le_bytes());
    seed.extend_from_slice(&stack.to_le_bytes());
    seed.extend_from_slice(b"myt-theme-fresh");
    let mut out = [0u8; N];
    let mut filled = 0usize;
    let mut round = 0u32;
    while filled < N {
        let mut h = Sha256::new();
        h.update(&seed);
        h.update(&round.to_be_bytes());
        let digest: [u8; 32] = h.finalize();
        let take = (N - filled).min(32);
        out[filled..filled + take].copy_from_slice(&digest[..take]);
        filled += take;
        round += 1;
    }
    out
}

pub fn fresh_salt() -> [u8; 16] {
    fresh_bytes::<16>()
}

pub fn fresh_iv() -> [u8; 16] {
    fresh_bytes::<16>()
}

// ---------------- encrypted envelope ----------------

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct Envelope {
    pub format: String,
    pub version: u32,
    pub kdf: String,
    pub iterations: u32,
    pub cipher: String,
    pub mac: String,
    pub salt: String,
    pub iv: String,
    pub data: String,
    pub tag: String,
}

fn mac_input(iterations: u32, salt: &[u8], iv: &[u8], data: &[u8]) -> Vec<u8> {
    let mut v = Vec::with_capacity(MAC_DOMAIN.len() + 4 + salt.len() + iv.len() + data.len());
    v.extend_from_slice(MAC_DOMAIN);
    v.extend_from_slice(&iterations.to_be_bytes());
    v.extend_from_slice(salt);
    v.extend_from_slice(iv);
    v.extend_from_slice(data);
    v
}

/// 用密码加密任意字节，返回 JSON 信封文本（格式固定，跨端可解密）。
pub fn encrypt_envelope(plain: &[u8], password: &str) -> Result<String, ArchiveError> {
    if password.is_empty() {
        return Err(ArchiveError::Crypto("密码不能为空".into()));
    }
    let salt = fresh_salt();
    let iv = fresh_iv();
    encrypt_envelope_with(plain, password, &salt, &iv, DEFAULT_ITERATIONS)
}

/// 指定 salt/iv/迭代次数的确定性加密（测试向量与跨端兼容用）。
pub fn encrypt_envelope_with(
    plain: &[u8],
    password: &str,
    salt: &[u8; 16],
    iv: &[u8; 16],
    iterations: u32,
) -> Result<String, ArchiveError> {
    if password.is_empty() {
        return Err(ArchiveError::Crypto("密码不能为空".into()));
    }
    if iterations == 0 || iterations > MAX_ITERATIONS {
        return Err(ArchiveError::Crypto(format!(
            "迭代次数超出范围：{iterations}"
        )));
    }
    let mut material = [0u8; 64];
    pbkdf2_hmac_sha256(password.as_bytes(), salt, iterations, &mut material);
    let mut enc_key = [0u8; 32];
    let mut mac_key = [0u8; 32];
    enc_key.copy_from_slice(&material[..32]);
    mac_key.copy_from_slice(&material[32..]);
    let data = aes256_ctr(&enc_key, iv, plain);
    let tag = hmac_sha256(&mac_key, &mac_input(iterations, salt, iv, &data));
    let env = Envelope {
        format: ENVELOPE_FORMAT.into(),
        version: ENVELOPE_VERSION,
        kdf: ENVELOPE_KDF.into(),
        iterations,
        cipher: ENVELOPE_CIPHER.into(),
        mac: ENVELOPE_MAC.into(),
        salt: b64_encode(salt),
        iv: b64_encode(iv),
        data: b64_encode(&data),
        tag: b64_encode(&tag),
    };
    serde_json::to_string_pretty(&env).map_err(|e| ArchiveError::Json(e.to_string()))
}

/// 解密信封文本；口令错误、格式不符、MAC 不匹配统一返回 [`ArchiveError::WrongPassword`]。
pub fn decrypt_envelope(text: &str, password: &str) -> Result<Vec<u8>, ArchiveError> {
    let env: Envelope =
        serde_json::from_str(text).map_err(|e| ArchiveError::Json(e.to_string()))?;
    if env.format != ENVELOPE_FORMAT
        || env.version != ENVELOPE_VERSION
        || env.kdf != ENVELOPE_KDF
        || env.cipher != ENVELOPE_CIPHER
        || env.mac != ENVELOPE_MAC
    {
        return Err(ArchiveError::BadFormat("不是受支持的主题加密容器".into()));
    }
    if env.iterations == 0 || env.iterations > MAX_ITERATIONS {
        return Err(ArchiveError::BadFormat(format!(
            "迭代次数超出范围：{}",
            env.iterations
        )));
    }
    let salt = b64_decode(&env.salt)?;
    let iv = b64_decode(&env.iv)?;
    let data = b64_decode(&env.data)?;
    let tag = b64_decode(&env.tag)?;
    if salt.len() != 16 || iv.len() != 16 || tag.len() != 32 {
        return Err(ArchiveError::WrongPassword);
    }
    let mut material = [0u8; 64];
    pbkdf2_hmac_sha256(password.as_bytes(), &salt, env.iterations, &mut material);
    let mut enc_key = [0u8; 32];
    let mut mac_key = [0u8; 32];
    enc_key.copy_from_slice(&material[..32]);
    mac_key.copy_from_slice(&material[32..]);
    let expected = hmac_sha256(&mac_key, &mac_input(env.iterations, &salt, &iv, &data));
    // 常量时间比较
    let mut diff = 0u8;
    for (a, b) in expected.iter().zip(tag.iter()) {
        diff |= a ^ b;
    }
    if diff != 0 {
        return Err(ArchiveError::WrongPassword);
    }
    let mut iv16 = [0u8; 16];
    iv16.copy_from_slice(&iv);
    Ok(aes256_ctr(&enc_key, &iv16, &data))
}

/// 文本是否是加密信封（按 JSON 字段粗判，供导入路径选择是否要密码）。
pub fn text_looks_encrypted(text: &str) -> bool {
    text.trim_start().starts_with('{')
        && serde_json::from_str::<serde_json::Value>(text)
            .ok()
            .and_then(|v| v.get("format").and_then(|f| f.as_str()).map(str::to_string))
            .is_some_and(|f| f == ENVELOPE_FORMAT)
}

// ---------------- single-file theme archive ----------------

/// 归档里的一套主题：`spec` 即 `theme.json`，资源按相对路径存 base64，预览 PNG 可选。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct ThemeArchiveEntry {
    pub spec: ThemeSpec,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub preview_png: Option<String>,
    #[serde(default, skip_serializing_if = "BTreeMap::is_empty")]
    pub assets: BTreeMap<String, String>,
}

impl ThemeArchiveEntry {
    pub fn new(
        spec: ThemeSpec,
        asset_files: BTreeMap<String, Vec<u8>>,
        preview_png: Option<Vec<u8>>,
    ) -> Self {
        Self {
            spec,
            preview_png: preview_png.map(|b| b64_encode(&b)),
            assets: asset_files
                .into_iter()
                .map(|(k, v)| (k, b64_encode(&v)))
                .collect(),
        }
    }

    pub fn asset_bytes(&self, path: &str) -> Result<Option<Vec<u8>>, ArchiveError> {
        match self.assets.get(path) {
            Some(b64) => Ok(Some(b64_decode(b64)?)),
            None => Ok(None),
        }
    }

    pub fn preview_bytes(&self) -> Result<Option<Vec<u8>>, ArchiveError> {
        match &self.preview_png {
            Some(b64) => Ok(Some(b64_decode(b64)?)),
            None => Ok(None),
        }
    }

    /// 校验声明资源齐全且 `bytes` / `sha256` 与归档内容一致。
    pub fn validate(&self) -> Vec<Issue> {
        let mut issues = Vec::new();
        let prefix = self.spec.id.clone();
        for asset in &self.spec.assets {
            let Some(b64) = self.assets.get(&asset.path) else {
                issues.push(Issue::error(
                    format!("{prefix}.assets.{}", asset.id),
                    format!("归档缺少资源文件 {}", asset.path),
                ));
                continue;
            };
            let Ok(data) = b64_decode(b64) else {
                issues.push(Issue::error(
                    format!("{prefix}.assets.{}", asset.id),
                    "资源 base64 解码失败",
                ));
                continue;
            };
            if let Some(expected) = asset.bytes
                && data.len() as u64 != expected
            {
                issues.push(Issue::error(
                    format!("{prefix}.assets.{}", asset.id),
                    format!("资源大小不符：期望 {expected}，实际 {}", data.len()),
                ));
            }
            if let Some(expected) = &asset.sha256 {
                let mut hex = String::with_capacity(64);
                for b in sha256(&data) {
                    use std::fmt::Write as _;
                    let _ = write!(&mut hex, "{b:02x}");
                }
                if !hex.eq_ignore_ascii_case(expected) {
                    issues.push(Issue::error(
                        format!("{prefix}.assets.{}", asset.id),
                        "资源 sha256 不匹配",
                    ));
                }
            }
        }
        issues
    }
}

/// 单文件归档：一个或多个主题 + 各自资源与可选预览。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct ThemeArchive {
    pub format: String,
    pub version: u32,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub active: Option<String>,
    pub themes: Vec<ThemeArchiveEntry>,
}

impl ThemeArchive {
    pub fn new(themes: Vec<ThemeArchiveEntry>, active: Option<String>) -> Self {
        Self {
            format: ARCHIVE_FORMAT.into(),
            version: 1,
            active,
            themes,
        }
    }

    pub fn parse(text: &str) -> Result<Self, ArchiveError> {
        let arc: Self =
            serde_json::from_str(text).map_err(|e| ArchiveError::Json(e.to_string()))?;
        if arc.format != ARCHIVE_FORMAT {
            return Err(ArchiveError::BadFormat(format!(
                "不支持的主题归档格式：{}",
                arc.format
            )));
        }
        if arc.version != 1 {
            return Err(ArchiveError::BadFormat(format!(
                "不支持的主题归档版本：{}",
                arc.version
            )));
        }
        if arc.themes.is_empty() {
            return Err(ArchiveError::BadFormat("主题归档为空".into()));
        }
        let mut seen = BTreeSet::new();
        for t in &arc.themes {
            if !seen.insert(t.spec.id.as_str()) {
                return Err(ArchiveError::BadFormat(format!(
                    "主题归档里有重复 id：{}",
                    t.spec.id
                )));
            }
        }
        Ok(arc)
    }

    pub fn to_json(&self) -> String {
        serde_json::to_string_pretty(self).unwrap_or_default()
    }

    pub fn single(&self) -> Option<&ThemeArchiveEntry> {
        if self.themes.len() == 1 {
            self.themes.first()
        } else {
            None
        }
    }

    pub fn validate_all(&self) -> Vec<Issue> {
        let mut out = Vec::new();
        for entry in &self.themes {
            for issue in entry.spec.validate() {
                out.push(issue);
            }
            out.extend(entry.validate());
        }
        if let Some(active) = &self.active
            && !self.themes.iter().any(|t| &t.spec.id == active)
        {
            out.push(Issue::error("active", format!("启用主题不存在：{active}")));
        }
        out
    }
}

/// 读入归档文本：明文直接解析，加密信封按密码解开后再解析。
pub fn read_archive_text(text: &str, password: Option<&str>) -> Result<ThemeArchive, ArchiveError> {
    if text_looks_encrypted(text) {
        let Some(pwd) = password.filter(|p| !p.is_empty()) else {
            return Err(ArchiveError::WrongPassword);
        };
        let plain = decrypt_envelope(text, pwd)?;
        let plain = String::from_utf8(plain)
            .map_err(|_| ArchiveError::BadFormat("解密结果不是 UTF-8 文本".into()))?;
        ThemeArchive::parse(&plain)
    } else {
        ThemeArchive::parse(text)
    }
}

/// 把归档序列化成文本；提供密码时包成加密信封。
pub fn write_archive_text(
    archive: &ThemeArchive,
    password: Option<&str>,
) -> Result<String, ArchiveError> {
    let plain = archive.to_json();
    match password.filter(|p| !p.is_empty()) {
        Some(pwd) => encrypt_envelope(plain.as_bytes(), pwd),
        None => Ok(plain),
    }
}

// ---------------- directory bundle manifest ----------------

/// 目录主题包清单的格式版本，与主题文件 `schema` 版本解耦。
const BUNDLE_MANIFEST_SCHEMA: u32 = 1;

fn default_schema_u32() -> u32 {
    BUNDLE_MANIFEST_SCHEMA
}

fn default_manifest_kind() -> String {
    "theme".into()
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct BundleThemeRef {
    pub id: String,
    #[serde(default)]
    pub name: String,
    pub dir: String,
}

/// 目录主题包的 `manifest.json`：单主题（缺省 `kind:"theme"`）或多主题（`kind:"multi-theme"`）。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct BundleManifest {
    #[serde(default = "default_schema_u32")]
    pub schema: u32,
    #[serde(default = "default_manifest_kind")]
    pub kind: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub id: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub name: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub author: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub theme: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub preview: Option<String>,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub assets: Vec<ThemeAsset>,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub themes: Vec<BundleThemeRef>,
}

fn check_rel_path(path: &str) -> Result<(), String> {
    let p = path.trim();
    if p.is_empty() {
        return Err("路径不能为空".into());
    }
    if p.contains('\\') || p.starts_with('/') || p.contains(':') {
        return Err(format!("必须是相对路径且用 / 分隔：{path}"));
    }
    if p.chars().any(char::is_control) {
        return Err(format!("路径包含控制字符：{path}"));
    }
    if p.split('/').any(|s| s.is_empty() || s == "." || s == "..") {
        return Err(format!("路径包含非法段：{path}"));
    }
    Ok(())
}

impl BundleManifest {
    pub fn single(
        id: &str,
        name: &str,
        author: &str,
        assets: Vec<ThemeAsset>,
        preview: Option<&str>,
    ) -> Self {
        Self {
            schema: BUNDLE_MANIFEST_SCHEMA,
            kind: "theme".into(),
            id: Some(id.into()),
            name: Some(name.into()),
            author: Some(author.into()),
            theme: Some("theme.json".into()),
            preview: preview.map(str::to_string),
            assets,
            themes: Vec::new(),
        }
    }

    pub fn multi(themes: Vec<BundleThemeRef>) -> Self {
        Self {
            schema: BUNDLE_MANIFEST_SCHEMA,
            kind: "multi-theme".into(),
            id: None,
            name: None,
            author: None,
            theme: None,
            preview: None,
            assets: Vec::new(),
            themes,
        }
    }

    pub fn is_multi(&self) -> bool {
        self.kind == "multi-theme"
    }

    pub fn parse(text: &str) -> Result<Self, ArchiveError> {
        let m: Self = serde_json::from_str(text).map_err(|e| ArchiveError::Json(e.to_string()))?;
        m.validate().map_err(ArchiveError::InvalidManifest)?;
        Ok(m)
    }

    pub fn validate(&self) -> Result<(), String> {
        if self.schema != BUNDLE_MANIFEST_SCHEMA {
            return Err(format!(
                "只支持 manifest schema {BUNDLE_MANIFEST_SCHEMA}，收到 {}",
                self.schema
            ));
        }
        match self.kind.as_str() {
            "theme" => {
                if let Some(theme) = &self.theme {
                    check_rel_path(theme)?;
                }
                if let Some(preview) = &self.preview {
                    check_rel_path(preview)?;
                }
            }
            "multi-theme" => {
                if self.themes.is_empty() {
                    return Err("多主题清单的 themes 不能为空".into());
                }
                let mut ids = BTreeSet::new();
                for entry in &self.themes {
                    if entry.id.trim().is_empty() {
                        return Err("多主题条目缺少 id".into());
                    }
                    if !ids.insert(entry.id.as_str()) {
                        return Err(format!("多主题条目 id 重复：{}", entry.id));
                    }
                    check_rel_path(&entry.dir)?;
                }
            }
            other => return Err(format!("未知主题包类型：{other}")),
        }
        Ok(())
    }

    pub fn to_json(&self) -> String {
        serde_json::to_string_pretty(self).unwrap_or_default()
    }
}

/// 主题是否声明为作者只读（解析原始 JSON，供同步/导入路径预判）。
pub fn theme_json_is_readonly(raw: &str) -> bool {
    serde_json::from_str::<serde_json::Value>(raw)
        .ok()
        .and_then(|v| v.get("readonly").and_then(|r| r.as_bool()))
        .unwrap_or(false)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn hex(bytes: &[u8]) -> String {
        let mut s = String::new();
        for b in bytes {
            use std::fmt::Write as _;
            let _ = write!(&mut s, "{b:02x}");
        }
        s
    }

    #[test]
    fn base64_roundtrip_and_rejects_bad_padding() {
        for len in 0..40usize {
            let data: Vec<u8> = (0..len).map(|i| (i * 37 + 11) as u8).collect();
            let enc = b64_encode(&data);
            assert_eq!(b64_decode(&enc).unwrap(), data);
        }
        assert!(b64_decode("A===").is_err());
        assert!(b64_decode("AAAA=").is_err());
        assert!(b64_decode("AA=A").is_err());
        assert!(b64_decode("!!!!").is_err());
    }

    #[test]
    fn aes256_matches_nist_vector() {
        let key: [u8; 32] = [
            0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x09, 0x0a, 0x0b, 0x0c, 0x0d,
            0x0e, 0x0f, 0x10, 0x11, 0x12, 0x13, 0x14, 0x15, 0x16, 0x17, 0x18, 0x19, 0x1a, 0x1b,
            0x1c, 0x1d, 0x1e, 0x1f,
        ];
        let pt: [u8; 16] = [
            0x00, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77, 0x88, 0x99, 0xaa, 0xbb, 0xcc, 0xdd,
            0xee, 0xff,
        ];
        let keys = aes256_expand(&key);
        let ct = aes256_encrypt_block(&keys, &pt);
        assert_eq!(hex(&ct), "8ea2b7ca516745bfeafc49904b496089");
    }

    #[test]
    fn hmac_and_pbkdf2_match_known_vectors() {
        let mac = hmac_sha256(b"key", b"The quick brown fox jumps over the lazy dog");
        assert_eq!(
            hex(&mac),
            "f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8"
        );
        let mut dk = [0u8; 32];
        pbkdf2_hmac_sha256(b"password", b"salt", 1, &mut dk);
        assert_eq!(
            hex(&dk),
            "120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b"
        );
    }

    #[test]
    fn envelope_roundtrip_rejects_wrong_password_and_tamper() {
        let salt = [7u8; 16];
        let iv = [9u8; 16];
        let text = encrypt_envelope_with(b"hello theme", "secret", &salt, &iv, 100).unwrap();
        assert!(text_looks_encrypted(&text));
        assert_eq!(decrypt_envelope(&text, "secret").unwrap(), b"hello theme");
        assert_eq!(
            decrypt_envelope(&text, "wrong").unwrap_err(),
            ArchiveError::WrongPassword
        );
        let mut env: Envelope = serde_json::from_str(&text).unwrap();
        let mut data = b64_decode(&env.data).unwrap();
        data[0] ^= 1;
        env.data = b64_encode(&data);
        let bad = serde_json::to_string(&env).unwrap();
        assert_eq!(
            decrypt_envelope(&bad, "secret").unwrap_err(),
            ArchiveError::WrongPassword
        );
    }

    #[test]
    fn fresh_salt_and_iv_vary() {
        assert_ne!(fresh_salt(), fresh_salt());
        assert_ne!(fresh_iv(), fresh_iv());
    }

    #[test]
    fn bundle_manifest_parses_single_and_multi() {
        let single = BundleManifest::single("a", "A", "me", vec![], Some("preview.png"));
        let parsed = BundleManifest::parse(&single.to_json()).unwrap();
        assert!(!parsed.is_multi());
        let multi = BundleManifest::multi(vec![
            BundleThemeRef {
                id: "a".into(),
                name: "A".into(),
                dir: "a".into(),
            },
            BundleThemeRef {
                id: "b".into(),
                name: "B".into(),
                dir: "b".into(),
            },
        ]);
        let parsed = BundleManifest::parse(&multi.to_json()).unwrap();
        assert!(parsed.is_multi());
        assert_eq!(parsed.themes.len(), 2);
        let bad = BundleManifest::multi(vec![BundleThemeRef {
            id: "a".into(),
            name: "A".into(),
            dir: "../a".into(),
        }]);
        assert!(BundleManifest::parse(&bad.to_json()).is_err());
    }
}
