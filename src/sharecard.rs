//! 分享当前句 → 1080×1080 分享图。
//!
//! 真壳（`06-catalog-feeds-search.js` 的 `shareCurrentCue()`）在 canvas 上画一张 1080×1080 的卡片：
//! #101216 底、左侧 #e9c46a 竖条、英文 52px 粗体、中文 40px、底部一条 1px 分隔线，
//! 再写时间码 / 节目名 / `MyTranscript · 逐词字幕`，`toBlob` 后下载成 `cue-<秒>.png`。
//!
//! 平台能力声明：GPUI 侧没有 canvas 2D，文本光栅化必须借系统能力。此处显式走 Windows
//! 的 System.Drawing（PowerShell 一段脚本），只在 Windows 生效；其它平台直接返回 Err，
//! 由调用方降级成「复制文本」并如实提示。

use std::path::PathBuf;

/// 卡片内容（真壳 canvas 里用到的全部字段）。
pub struct Card<'a> {
    pub show: &'a str,
    pub en: &'a str,
    pub zh: &'a str,
    pub time: &'a str,
    pub stem: String,
}

fn b64(s: &str) -> String {
    const T: &[u8] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let bytes = s.as_bytes();
    let mut out = String::with_capacity((bytes.len() + 2) / 3 * 4);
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
pub fn render(card: &Card<'_>) -> Result<PathBuf, String> {
    let out = std::env::var_os("USERPROFILE")
        .map(PathBuf::from)
        .map(|h| h.join("Downloads"))
        .unwrap_or_else(std::env::temp_dir);
    render_to(card, &out)
}

/// 画卡并落盘到指定目录。
///
/// 金句卡要「先预览、再决定下载」（真壳 `#quoteCardWrap` 浮层），
/// 所以预览阶段落在缓存目录，点「下载 PNG」时才拷进「下载」目录。
pub fn render_to(card: &Card<'_>, out: &std::path::Path) -> Result<PathBuf, String> {
    if !cfg!(windows) {
        return Err("分享图需要 Windows 的 System.Drawing".into());
    }
    let out = out.to_path_buf();
    let _ = std::fs::create_dir_all(&out);
    let path = out.join(format!("{}.png", card.stem));

    // 文本走 base64，避免任何引号/换行/中文编码问题。
    let script = format!(
        r#"
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$enc = [Text.Encoding]::UTF8
function S($b) {{ $enc.GetString([Convert]::FromBase64String($b)) }}
$en = S('{en}')
$zh = S('{zh}')
$time = S('{time}')
$show = S('{show}')
$W = 1080; $H = 1080
$bmp = New-Object System.Drawing.Bitmap $W, $H
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.SmoothingMode = 'AntiAlias'
$g.TextRenderingHint = 'ClearTypeGridFit'
$bg = New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml('#101216'))
$g.FillRectangle($bg, 0, 0, $W, $H)
$ac = New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml('#e9c46a'))
$g.FillRectangle($ac, 72, 96, 10, 96)
$ink = New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml('#f4f1ea'))
$sub = New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml('#9fb0c7'))
$foot = New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml('#5c6a7d'))
$linePen = New-Object System.Drawing.Pen ([System.Drawing.ColorTranslator]::FromHtml('#4a5568'), 1)
$fmt = New-Object System.Drawing.StringFormat
$fmt.Trimming = 'None'
$maxW = 880
function Wrap($text, $font, $limit) {{
  $lines = @(); $cur = ''
  foreach ($ch in $text.ToCharArray()) {{
    $try = $cur + $ch
    if ($g.MeasureString($try, $font).Width -gt $limit) {{ $lines += $cur; $cur = [string]$ch }} else {{ $cur = $try }}
  }}
  if ($cur.Length -gt 0) {{ $lines += $cur }}
  return $lines
}}
$fEn = [System.Drawing.Font]::new('Microsoft YaHei', [single]52, [System.Drawing.FontStyle]::Bold, [System.Drawing.GraphicsUnit]::Pixel)
$linesEn = @(Wrap $en $fEn $maxW); if ($linesEn.Count -gt 5) {{ $linesEn = $linesEn[0..4] }}
$y = 300
foreach ($l in $linesEn) {{ if ($l) {{ $g.DrawString($l, $fEn, $ink, 82, $y); $y += 74 }} }}
$y += 22
if ($zh.Length -gt 0) {{
  $fZh = [System.Drawing.Font]::new('Microsoft YaHei', [single]40, [System.Drawing.FontStyle]::Regular, [System.Drawing.GraphicsUnit]::Pixel)
  $linesZh = @(Wrap $zh $fZh $maxW); if ($linesZh.Count -gt 4) {{ $linesZh = $linesZh[0..3] }}
  foreach ($l in $linesZh) {{ if ($l) {{ $g.DrawString($l, $fZh, $sub, 82, $y); $y += 60 }} }}
}}
$g.DrawLine($linePen, 82, ($H - 210), (82 + 916), ($H - 210))
$fTime = [System.Drawing.Font]::new('Microsoft YaHei', [single]26, [System.Drawing.FontStyle]::Bold, [System.Drawing.GraphicsUnit]::Pixel)
$g.DrawString($time, $fTime, $ac, 82, ($H - 176))
$fShow = [System.Drawing.Font]::new('Microsoft YaHei', [single]26, [System.Drawing.FontStyle]::Regular, [System.Drawing.GraphicsUnit]::Pixel)
$g.DrawString($show, $fShow, $sub, 82, ($H - 130))
$fFoot = [System.Drawing.Font]::new('Microsoft YaHei', [single]22, [System.Drawing.FontStyle]::Regular, [System.Drawing.GraphicsUnit]::Pixel)
$g.DrawString('MyTranscript · 逐词字幕', $fFoot, $foot, 82, ($H - 84))
$g.Dispose()
$bmp.Save('{out}', [System.Drawing.Imaging.ImageFormat]::Png)
$bmp.Dispose()
"#,
        en = b64(card.en),
        zh = b64(card.zh),
        time = b64(card.time),
        show = b64(card.show),
        out = path.display().to_string().replace('\\', "/"),
    );

    let dir = std::env::temp_dir().join("myt-share");
    std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    let ps1 = dir.join("card.ps1");
    // PowerShell 5.1 按 ANSI 读 .ps1：带 BOM 才不会被当成 GBK，中文用户目录才不会乱码成非法路径
    let mut bytes = vec![0xEF, 0xBB, 0xBF];
    bytes.extend_from_slice(script.as_bytes());
    std::fs::write(&ps1, bytes).map_err(|e| e.to_string())?;

    let st = std::process::Command::new("powershell")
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
            .to_string());
    }
    if !path.exists() {
        return Err("分享图没有落盘".into());
    }
    Ok(path)
}
