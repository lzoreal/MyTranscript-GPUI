//! 两张分享图：当前句分享卡（1080×1080）与金句卡（1080×1350）。
//!
//! 两处都在真壳的 canvas 2D 里画：
//! - `shareCurrentCue()`（`06-catalog-feeds-search.js`）：1080×1080，#101216 底、左侧 #e9c46a 竖条、
//!   英文 52px 粗体、中文 40px、底部一条 1px 分隔线，再写时间码 / 节目名 / `MyTranscript · 逐词字幕`。
//! - `studyOpenQuoteCard()`（`apps/windows/builtin-plugins/study/ui.js:1734`）：1080×1350，
//!   三色渐变底 + 右下金色光晕 + 顶部金色竖条与 `MYTRANSCRIPT · 金句卡片` 眉标、
//!   58px 衬线金句（最多 7 行 / 行高 82）、36px 中文（最多 4 行 / 行高 56）、
//!   靠近底部一条 900×2 金线、时间戳 30px、集名 28px（最多 2 行）、站点名 24px（截 34 字）。
//!
//! 平台能力声明：GPUI 侧没有 canvas 2D，文本光栅化必须借系统能力。此处显式走 Windows
//! 的 System.Drawing（PowerShell 一段脚本），只在 Windows 生效；其它平台直接返回 Err，
//! 由调用方降级成「复制文本」并如实提示。

use std::path::{Path, PathBuf};

/// 画哪种卡。几何与配色完全不同，所以每种卡一段脚本，而不是参数化到一处。
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Kind {
    /// 播放器「分享当前句」：1080×1080。
    Share,
    /// AI 学英语「生成卡片」：1080×1350（真壳 `studyOpenQuoteCard`）。
    Quote,
}

/// 一种卡的静态规格。**加新卡型只动三处**：`Kind` 加变体、写一个 `*_script`、
/// 在 `SPECS` 里加一行——不要再往 `render_to` 里堆 `match` 分支。
pub struct Spec {
    /// 画布尺寸（单测拿 PNG 的 IHDR 对着它核，最容易犯的错是抄错尺寸）。
    pub w: u32,
    pub h: u32,
    /// 整段 PowerShell（含 `PRELUDE` / `TYPESET` 与收尾落盘）。
    script: fn(&Card<'_>, &Path) -> String,
}

static SPECS: &[(Kind, Spec)] = &[
    (
        Kind::Share,
        Spec {
            w: 1080,
            h: 1080,
            script: share_script,
        },
    ),
    (
        Kind::Quote,
        Spec {
            w: 1080,
            h: 1350,
            script: quote_script,
        },
    ),
];

impl Kind {
    /// 所有已注册的卡型（单测按这张表遍历，漏注册会被立刻发现）。
    pub const ALL: &'static [Kind] = &[Kind::Share, Kind::Quote];

    pub fn spec(self) -> &'static Spec {
        SPECS
            .iter()
            .find(|(kind, _)| *kind == self)
            .map(|(_, spec)| spec)
            .expect("Kind 没在 SPECS 里注册")
    }
}

/// 卡片内容（真壳两段 canvas 里用到的全部字段）。
pub struct Card<'a> {
    pub kind: Kind,
    pub show: &'a str,
    /// 集名：只有金句卡用（`host.player.state.current.title`）。
    pub title: &'a str,
    pub en: &'a str,
    pub zh: &'a str,
    pub time: &'a str,
    pub stem: String,
}

fn b64(s: &str) -> String {
    const T: &[u8] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let bytes = s.as_bytes();
    let mut out = String::with_capacity(bytes.len().div_ceil(3) * 4);
    for chunk in bytes.chunks(3) {
        let b = [
            chunk[0],
            *chunk.get(1).unwrap_or(&0),
            *chunk.get(2).unwrap_or(&0),
        ];
        let n = (b[0] as u32) << 16 | (b[1] as u32) << 8 | b[2] as u32;
        out.push(T[(n >> 18) as usize & 63] as char);
        out.push(T[(n >> 12) as usize & 63] as char);
        out.push(if chunk.len() > 1 {
            T[(n >> 6) as usize & 63] as char
        } else {
            '='
        });
        out.push(if chunk.len() > 2 {
            T[n as usize & 63] as char
        } else {
            '='
        });
    }
    out
}

/// 画卡并落盘（默认写到「下载」目录，等价真壳浏览器下载），返回写出的文件路径。
pub fn render(card: &Card<'_>) -> crate::error::AppResult<PathBuf> {
    let out = std::env::var_os("USERPROFILE")
        .map(PathBuf::from)
        .map(|h| h.join("Downloads"))
        .unwrap_or_else(std::env::temp_dir);
    render_to(card, &out)
}

/// 画卡并落盘到指定目录。
///
/// 金句卡要「先预览、再决定下载」（真壳 `#quoteCardWrap` 浮层），
/// 所以预览阶段落在缓存目录，「下载 PNG」时才拷进「下载」目录。
pub fn render_to(card: &Card<'_>, out: &Path) -> crate::error::AppResult<PathBuf> {
    if !cfg!(windows) {
        return Err("分享图需要 Windows 的 System.Drawing".into());
    }
    let out = out.to_path_buf();
    let _ = std::fs::create_dir_all(&out);
    let path = out.join(format!("{}.png", card.stem));
    let spec = card.kind.spec();
    let script = (spec.script)(card, &path);
    run(&script)?;
    if !path.exists() {
        return Err("分享图没有落盘".into());
    }
    Ok(path)
}

/// 两段脚本共用的引导：读 base64 文本、装 Drawing、写文件后释放。
const PRELUDE: &str = r#"
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$enc = [Text.Encoding]::UTF8
function S($b) { $enc.GetString([Convert]::FromBase64String($b)) }
"#;

/// 文字排版用的公共函数：真壳 `studyWrapCanvasText` 的同口径换行（有空格按词断，
/// 无空格按字断，超行数时末行裁一个字补 `…`）。
///
/// `base()` 把 canvas 的 **baseline** 换成 `DrawString` 需要的 **top**：
/// 用字体族的 `GetCellAscent / GetEmHeight` 算真实上沿，避免按经验系数偏 2–3px。
const TYPESET: &str = r#"
$fmt = New-Object System.Drawing.StringFormat
$fmt.FormatFlags = [System.Drawing.StringFormatFlags]::MeasureTrailingSpaces
function Base($font, $y, $style) {
  $fam = $font.FontFamily
  $asc = $fam.GetCellAscent($style) / $fam.GetEmHeight($style)
  return [single]($y - $asc * $font.Size)
}
function Wrap($text, $font, $limit, $maxLines) {
  $raw = ([string]$text).Trim()
  if ($raw.Length -eq 0) { return @() }
  $byWord = $raw -match '\s'
  $units = if ($byWord) { $raw -split '\s+' } else { $raw.ToCharArray() | ForEach-Object { [string]$_ } }
  $lines = New-Object System.Collections.Generic.List[string]
  $line = ''
  foreach ($u in $units) {
    if ($line -eq '' -and $g.MeasureString($u, $font).Width -gt $limit) {
      foreach ($ch in $u.ToCharArray()) {
        $trial = if ($line -ne '') { $line + $ch } else { [string]$ch }
        if ($line -ne '' -and $g.MeasureString($trial, $font).Width -gt $limit) { $lines.Add($line); $line = [string]$ch }
        else { $line = $trial }
      }
      continue
    }
    $trial = if ($line -ne '') { $line + $(if ($byWord) { ' ' } else { '' }) + $u } else { $u }
    if ($line -ne '' -and $g.MeasureString($trial, $font).Width -gt $limit) { $lines.Add($line); $line = $u }
    else { $line = $trial }
  }
  if ($line -ne '') { $lines.Add($line) }
  if ($maxLines -gt 0 -and $lines.Count -gt $maxLines) {
    $kept = $lines.GetRange(0, $maxLines)
    $last = $kept[$maxLines - 1]
    $kept[$maxLines - 1] = $last.Substring(0, [Math]::Max(0, $last.Length - 1)) + '…'
    return $kept
  }
  return $lines
}
"#;

/// 「分享当前句」卡：1080×1080（真壳 `shareCurrentCue`）。
fn share_script(card: &Card<'_>, path: &Path) -> String {
    format!(
        r#"{PRELUDE}
$en = S('{en}')
$zh = S('{zh}')
$time = S('{time}')
$show = S('{show}')
$W = 1080; $H = 1080
$bmp = New-Object System.Drawing.Bitmap $W, $H
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.SmoothingMode = 'AntiAlias'
$g.TextRenderingHint = 'ClearTypeGridFit'
{TYPESET}
$bg = New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml('#101216'))
$g.FillRectangle($bg, 0, 0, $W, $H)
$ac = New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml('#e9c46a'))
$g.FillRectangle($ac, 72, 96, 10, 96)
$ink = New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml('#f4f1ea'))
$sub = New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml('#9fb0c7'))
$foot = New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml('#5c6a7d'))
$linePen = New-Object System.Drawing.Pen ([System.Drawing.ColorTranslator]::FromHtml('#4a5568'), 1)
$maxW = 880
$fEn = [System.Drawing.Font]::new('Microsoft YaHei', [single]52, [System.Drawing.FontStyle]::Bold, [System.Drawing.GraphicsUnit]::Pixel)
$y = 300
foreach ($l in (Wrap $en $fEn $maxW 5)) {{ if ($l) {{ $g.DrawString($l, $fEn, $ink, [single]82, (Base $fEn $y ([System.Drawing.FontStyle]::Bold))); $y += 74 }} }}
$y += 22
if ($zh.Length -gt 0) {{
  $fZh = [System.Drawing.Font]::new('Microsoft YaHei', [single]40, [System.Drawing.FontStyle]::Regular, [System.Drawing.GraphicsUnit]::Pixel)
  foreach ($l in (Wrap $zh $fZh $maxW 4)) {{ if ($l) {{ $g.DrawString($l, $fZh, $sub, [single]82, (Base $fZh $y ([System.Drawing.FontStyle]::Regular))); $y += 60 }} }}
}}
$g.DrawLine($linePen, 82, ($H - 210), (82 + 916), ($H - 210))
$fTime = [System.Drawing.Font]::new('Microsoft YaHei', [single]26, [System.Drawing.FontStyle]::Bold, [System.Drawing.GraphicsUnit]::Pixel)
$g.DrawString($time, $fTime, $ac, [single]82, (Base $fTime ($H - 176) ([System.Drawing.FontStyle]::Bold)))
$fShow = [System.Drawing.Font]::new('Microsoft YaHei', [single]26, [System.Drawing.FontStyle]::Regular, [System.Drawing.GraphicsUnit]::Pixel)
$g.DrawString($show, $fShow, $sub, [single]82, (Base $fShow ($H - 130) ([System.Drawing.FontStyle]::Regular)))
$fFoot = [System.Drawing.Font]::new('Microsoft YaHei', [single]22, [System.Drawing.FontStyle]::Regular, [System.Drawing.GraphicsUnit]::Pixel)
$g.DrawString('MyTranscript · 逐词字幕', $fFoot, $foot, [single]82, (Base $fFoot ($H - 84) ([System.Drawing.FontStyle]::Regular)))
$g.Dispose()
$bmp.Save('{out}', [System.Drawing.Imaging.ImageFormat]::Png)
$bmp.Dispose()
"#,
        en = b64(card.en),
        zh = b64(card.zh),
        time = b64(card.time),
        show = b64(card.show),
        out = path.display().to_string().replace('\\', "/"),
    )
}

/// 金句卡：1080×1350（真壳 `studyOpenQuoteCard`，坐标逐条对照 ui.js:1749–1782）。
///
/// 两处字体是平台近似（函数注释里声明，不散在调用点）：真壳首选 `Noto Serif SC` /
/// `Songti SC`，Windows 上没有就落到 `SimSun`（宋体系）；无衬线用真壳列的第二档
/// `Microsoft YaHei`。
fn quote_script(card: &Card<'_>, path: &Path) -> String {
    let show: String = card.show.chars().take(34).collect();
    format!(
        r#"{PRELUDE}
$en = S('{en}')
$zh = S('{zh}')
$stamp = S('{time}')
$title = S('{title}')
$show = S('{show}')
$W = 1080; $H = 1350
$bmp = New-Object System.Drawing.Bitmap $W, $H
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.SmoothingMode = 'AntiAlias'
$g.TextRenderingHint = 'ClearTypeGridFit'
{TYPESET}
# 三色斜向渐变：0 / .55 / 1 三个停点与真壳 createLinearGradient 一致
$c0 = [System.Drawing.ColorTranslator]::FromHtml('#15181f')
$c1 = [System.Drawing.ColorTranslator]::FromHtml('#0e1116')
$c2 = [System.Drawing.ColorTranslator]::FromHtml('#1a2431')
$grad = New-Object System.Drawing.Drawing2D.LinearGradientBrush((New-Object System.Drawing.Point 0, 0), (New-Object System.Drawing.Point $W, $H), $c0, $c2)
$blend = New-Object System.Drawing.Drawing2D.ColorBlend 3
$blend.Colors = [System.Drawing.Color[]]@($c0, $c1, $c2)
$blend.Positions = [single[]]@(0, 0.55, 1)
$grad.InterpolationColors = $blend
$g.FillRectangle($grad, 0, 0, $W, $H)
# 右下金色光晕：arc(920,170,250) => 包围盒 (670,-80,500,500)，10% 不透明
$glow = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(26, 233, 196, 106))
$g.FillEllipse($glow, 670, -80, 500, 500)
$gold = [System.Drawing.ColorTranslator]::FromHtml('#e9c46a')
$ac = New-Object System.Drawing.SolidBrush $gold
$g.FillRectangle($ac, 76, 118, 12, 104)
$eyebrow = New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml('#8b98a9'))
$fEye = [System.Drawing.Font]::new('Microsoft YaHei', [single]24, [System.Drawing.FontStyle]::Bold, [System.Drawing.GraphicsUnit]::Pixel)
$g.DrawString('MYTRANSCRIPT · 金句卡片', $fEye, $eyebrow, [single]108, (Base $fEye 154 ([System.Drawing.FontStyle]::Bold)))
# 金句：58px 衬线、行高 82、最多 7 行、左 84、首行 baseline 372
$ink = New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml('#f6f3ea'))
$fQuote = [System.Drawing.Font]::new('SimSun', [single]58, [System.Drawing.FontStyle]::Bold, [System.Drawing.GraphicsUnit]::Pixel)
$y = 372
foreach ($l in (Wrap $en $fQuote 900 7)) {{
  if ($l) {{ $g.DrawString($l, $fQuote, $ink, [single]84, (Base $fQuote $y ([System.Drawing.FontStyle]::Bold))); $y += 82 }}
}}
$y += 34
if ($zh.Length -gt 0) {{
  $fZh = [System.Drawing.Font]::new('Microsoft YaHei', [single]36, [System.Drawing.FontStyle]::Regular, [System.Drawing.GraphicsUnit]::Pixel)
  $alt = New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml('#a8b5c6'))
  foreach ($l in (Wrap $zh $fZh 900 4)) {{
    if ($l) {{ $g.DrawString($l, $fZh, $alt, [single]84, (Base $fZh $y ([System.Drawing.FontStyle]::Regular))); $y += 56 }}
  }}
}}
# 页脚：900×2 金线（H-250）→ 时间戳 30px（H-190）→ 集名 28px 最多两行（H-140，行高 38）→ 站点名 24px（H-62）
$g.FillRectangle($ac, 84, ($H - 250), 900, 2)
$fStamp = [System.Drawing.Font]::new('Microsoft YaHei', [single]30, [System.Drawing.FontStyle]::Bold, [System.Drawing.GraphicsUnit]::Pixel)
$g.DrawString($stamp, $fStamp, $ac, [single]84, (Base $fStamp ($H - 190) ([System.Drawing.FontStyle]::Bold)))
$fTitle = [System.Drawing.Font]::new('Microsoft YaHei', [single]28, [System.Drawing.FontStyle]::Regular, [System.Drawing.GraphicsUnit]::Pixel)
$titleBr = New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml('#d6dbe4'))
$ty = $H - 140
foreach ($l in (Wrap $title $fTitle 900 2)) {{
  if ($l) {{ $g.DrawString($l, $fTitle, $titleBr, [single]84, (Base $fTitle $ty ([System.Drawing.FontStyle]::Regular))); $ty += 38 }}
}}
$fShow = [System.Drawing.Font]::new('Microsoft YaHei', [single]24, [System.Drawing.FontStyle]::Regular, [System.Drawing.GraphicsUnit]::Pixel)
$dim = New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml('#7d8b9d'))
$g.DrawString($show, $fShow, $dim, [single]84, (Base $fShow ($H - 62) ([System.Drawing.FontStyle]::Regular)))
$g.Dispose()
$bmp.Save('{out}', [System.Drawing.Imaging.ImageFormat]::Png)
$bmp.Dispose()
"#,
        en = b64(card.en),
        zh = b64(card.zh),
        time = b64(card.time),
        title = b64(card.title),
        show = b64(&show),
        out = path.display().to_string().replace('\\', "/"),
    )
}

/// 找 PowerShell 解释器。
///
/// 不能只靠 `Command::new("powershell")`：从某些宿主（精简 PATH 的启动器、
/// 带自己 PATH 的 IDE / 沙箱终端）拉起来时 PATH 里没有 System32，直接报
/// `program not found`。先试绝对路径，再退回 PATH 查找。
fn powershell() -> std::ffi::OsString {
    if let Some(root) = std::env::var_os("SystemRoot") {
        let p = std::path::PathBuf::from(root)
            .join("System32")
            .join("WindowsPowerShell")
            .join("v1.0")
            .join("powershell.exe");
        if p.is_file() {
            return p.into_os_string();
        }
    }
    "powershell".into()
}

/// 跑一次 PowerShell。脚本落临时目录，**带 BOM**：PowerShell 5.1 按 ANSI 读 `.ps1`，
/// 不带 BOM 时中文用户目录会乱码成非法路径。
fn run(script: &str) -> crate::error::AppResult<()> {
    let dir = std::env::temp_dir().join("myt-share");
    std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    let ps1 = dir.join("card.ps1");
    let mut bytes = vec![0xEF, 0xBB, 0xBF];
    bytes.extend_from_slice(script.as_bytes());
    std::fs::write(&ps1, bytes).map_err(|e| e.to_string())?;

    let st = std::process::Command::new(powershell())
        .args([
            "-NoProfile",
            "-NonInteractive",
            "-ExecutionPolicy",
            "Bypass",
            "-File",
        ])
        .arg(&ps1)
        .stdout(std::process::Stdio::null())
        .stderr(std::process::Stdio::piped())
        .output()
        .map_err(|e| e.to_string())?;
    if !st.status.success() {
        let msg = String::from_utf8_lossy(&st.stderr);
        return Err(msg
            .lines()
            .next()
            .unwrap_or("System.Drawing 失败")
            .to_string()
            .into());
    }
    Ok(())
}

#[cfg(all(test, windows))]
mod tests {
    use super::*;

    /// 从 PNG 的 IHDR 里读宽高（前 8 字节是签名，随后 4 字节长度 + 4 字节 `IHDR`）。
    fn png_size(p: &Path) -> (u32, u32) {
        let b = std::fs::read(p).expect("读不出 PNG");
        assert_eq!(&b[12..16], b"IHDR", "不是 PNG");
        let w = u32::from_be_bytes([b[16], b[17], b[18], b[19]]);
        let h = u32::from_be_bytes([b[20], b[21], b[22], b[23]]);
        (w, h)
    }

    #[test]
    fn registered_kinds_render_at_their_spec_sizes() {
        // 真壳两张 canvas：分享卡 1080×1080、金句卡 1080×1350（写错尺寸是最容易的回归）。
        // 表里每个 Kind 都要画一遍——新卡型漏注册尺寸也不会溜过门。
        let dir = std::env::temp_dir().join("myt-sharecard-test");
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        assert_eq!(Kind::ALL.len(), SPECS.len(), "Kind::ALL 与 SPECS 没有对齐");
        for &kind in Kind::ALL {
            let spec = kind.spec();
            let card = Card {
                kind,
                show: "Office Ladies",
                title: "The Party Planning Committee",
                en: "Use the promo code OFFICE for twenty percent off your first order.",
                zh: "使用优惠码 OFFICE，首单立减两成。",
                time: "00:09",
                stem: format!("t-{kind:?}"),
            };
            let p = render_to(&card, &dir).expect("画卡失败");
            assert_eq!(
                png_size(&p),
                (spec.w, spec.h),
                "{kind:?} 实际画布与 Spec 不一致"
            );
        }
    }
}
