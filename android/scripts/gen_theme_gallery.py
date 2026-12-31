#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""生成 MyTranscript 在线样式/主题仓库内容（目录 + 预览图 + 播放器/歌词样式包 + 主题包）。

输出目录默认：android/build/theme-gallery，可直接由 publish_theme_gallery.py 推送到
GitHub 仓库 lzoreal/MyTranscript-Themes。预览图 480x600 WebP，仅用于设置页卡片展示，
真实渲染由 App 端的样式包/主题包驱动。
"""
from __future__ import annotations

import argparse
import base64
import hashlib
import json
import math
import os
import shutil
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

W, H = 480, 600
FONT_REG = r"C:\Windows\Fonts\msyh.ttc"
FONT_BOLD = r"C:\Windows\Fonts\msyhbd.ttc"
FONT_LIGHT = r"C:\Windows\Fonts\msyhl.ttc"
FONT_SERIF = r"C:\Windows\Fonts\simsun.ttc"
if not os.path.exists(FONT_SERIF):
    FONT_SERIF = FONT_REG


def font(size: int, bold: bool = False, light: bool = False, serif: bool = False) -> ImageFont.FreeTypeFont:
    path = FONT_SERIF if serif else (FONT_BOLD if bold else (FONT_LIGHT if light else FONT_REG))
    return ImageFont.truetype(path, size)


def hx(value: str, alpha: int = 255) -> tuple[int, int, int, int]:
    value = value.lstrip("#")
    return int(value[0:2], 16), int(value[2:4], 16), int(value[4:6], 16), alpha


def mix(a: tuple[int, ...], b: tuple[int, ...], t: float) -> tuple[int, int, int, int]:
    return tuple(int(round(a[i] + (b[i] - a[i]) * t)) for i in range(3)) + (255,)


def vgrad(size: tuple[int, int], stops: list[tuple[float, str]]) -> Image.Image:
    w, h = size
    img = Image.new("RGBA", (w, h), (0, 0, 0, 255))
    pix = img.load()
    cols = [(pos, hx(col)) for pos, col in stops]
    for y in range(h):
        t = y / max(1, h - 1)
        for i in range(len(cols) - 1):
            p0, c0 = cols[i]
            p1, c1 = cols[i + 1]
            if p0 <= t <= p1:
                k = (t - p0) / max(1e-6, p1 - p0)
                col = mix(c0, c1, k)
                break
        else:
            col = cols[-1][1]
        for x in range(w):
            pix[x, y] = col
    return img


def glow(img: Image.Image, center: tuple[int, int], radius: int, color: str, alpha: int = 90) -> None:
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    c = hx(color, alpha)
    cx, cy = center
    d.ellipse([cx - radius, cy - radius, cx + radius, cy + radius], fill=c)
    layer = layer.filter(ImageFilter.GaussianBlur(radius * 0.42))
    img.alpha_composite(layer)


def make_art(size: int = 400) -> Image.Image:
    """统一的专辑封面：夜航（深海蓝 + 暖月 + 层叠山丘）。"""
    art = vgrad((size, size), [(0.0, "#12253b"), (0.55, "#27324b"), (1.0, "#472c3f")]).convert("RGBA")
    glow(art, (int(size * 0.72), int(size * 0.28)), int(size * 0.28), "#f6cf8f", 110)
    d = ImageDraw.Draw(art)
    # 月亮
    mx, my, mr = size * 0.72, size * 0.28, size * 0.105
    d.ellipse([mx - mr, my - mr, mx + mr, my + mr], fill=hx("#fff0cf"))
    # 星点
    for sx, sy, r in [(0.18, 0.22, 2), (0.31, 0.36, 1.6), (0.58, 0.14, 1.8), (0.86, 0.44, 1.6), (0.42, 0.18, 1.2)]:
        d.ellipse([sx * size - r, sy * size - r, sx * size + r, sy * size + r], fill=hx("#ffe9c7", 170))
    # 远山 / 近山
    d.polygon([(0, size * 0.70), (size * 0.22, size * 0.55), (size * 0.42, size * 0.68), (size * 0.62, size * 0.52),
               (size, size * 0.68), (size, size), (0, size)], fill=hx("#1a2b38"))
    d.polygon([(0, size * 0.80), (size * 0.30, size * 0.67), (size * 0.55, size * 0.78), (size * 0.78, size * 0.64),
               (size, size * 0.76), (size, size), (0, size)], fill=hx("#0e1a24"))
    # 水面波光
    for i in range(5):
        y = size * (0.84 + i * 0.028)
        x0 = size * (0.14 + i * 0.05)
        d.arc([x0, y - size * 0.02, x0 + size * (0.34 + i * 0.08), y + size * 0.03], 200, 340,
              fill=hx("#d7a36a", 120 - i * 16), width=max(1, size // 160))
    return art.convert("RGB")


ART = make_art(400)


def full_bleed(art: Image.Image, blur: float = 26, darken: int = 116, tint: str | None = None) -> Image.Image:
    bg = art.resize((H, H), Image.Resampling.LANCZOS).crop((0, 0, W, H)).filter(ImageFilter.GaussianBlur(blur))
    bg = bg.convert("RGBA")
    overlay = Image.new("RGBA", (W, H), (0, 0, 0, darken))
    bg.alpha_composite(overlay)
    if tint:
        bg.alpha_composite(Image.new("RGBA", (W, H), hx(tint, 46)))
    return bg


def rounded_paste(base: Image.Image, img: Image.Image, x: int, y: int, w: int, h: int, radius: int,
                  shadow: bool = True, circle: bool = False) -> None:
    if shadow:
        sh = Image.new("RGBA", base.size, (0, 0, 0, 0))
        d = ImageDraw.Draw(sh)
        if circle:
            d.ellipse([x, y + 10, x + w, y + h + 10], fill=(0, 0, 0, 150))
        else:
            d.rounded_rectangle([x, y + 10, x + w, y + h + 10], radius=radius, fill=(0, 0, 0, 150))
        sh = sh.filter(ImageFilter.GaussianBlur(16))
        base.alpha_composite(sh)
    resized = img.resize((w, h), Image.Resampling.LANCZOS).convert("RGBA")
    mask = Image.new("L", (w, h), 0)
    md = ImageDraw.Draw(mask)
    if circle:
        md.ellipse([0, 0, w - 1, h - 1], fill=255)
    else:
        md.rounded_rectangle([0, 0, w - 1, h - 1], radius=radius, fill=255)
    base.paste(resized, (x, y), mask)


def fade_bottom(base: Image.Image, color: str = "#000000", start: float = 0.55, max_alpha: int = 230) -> None:
    layer = Image.new("RGBA", base.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    c = hx(color)
    for y in range(int(H * start), H):
        k = (y - H * start) / max(1e-6, H * (1 - start))
        d.line([(0, y), (W, y)], fill=(c[0], c[1], c[2], int(max_alpha * (k ** 1.3))))
    base.alpha_composite(layer)


def txt(d: ImageDraw.ImageDraw, xy: tuple[float, float], text: str, fnt, fill, anchor: str = "la") -> None:
    d.text(xy, text, font=fnt, fill=fill, anchor=anchor)


def icon_prev(d: ImageDraw.ImageDraw, cx: float, cy: float, s: float, color) -> None:
    d.rectangle([cx - s - 7, cy - s * 0.55, cx - s - 3, cy + s * 0.55], fill=color)
    d.polygon([(cx + s - 1, cy - s * 0.62), (cx - s - 2, cy), (cx + s - 1, cy + s * 0.62)], fill=color)


def icon_next(d: ImageDraw.ImageDraw, cx: float, cy: float, s: float, color) -> None:
    d.rectangle([cx + s + 3, cy - s * 0.55, cx + s + 7, cy + s * 0.55], fill=color)
    d.polygon([(cx - s + 1, cy - s * 0.62), (cx + s + 2, cy), (cx - s + 1, cy + s * 0.62)], fill=color)


def icon_play(d: ImageDraw.ImageDraw, cx: float, cy: float, s: float, color) -> None:
    d.polygon([(cx - s * 0.42, cy - s * 0.66), (cx + s * 0.66, cy), (cx - s * 0.42, cy + s * 0.66)], fill=color)


def progress_line(d: ImageDraw.ImageDraw, x0: int, y: int, x1: int, frac: float, track, fill, dot) -> None:
    d.rounded_rectangle([x0, y - 2, x1, y + 2], radius=2, fill=track)
    xf = x0 + (x1 - x0) * frac
    d.rounded_rectangle([x0, y - 2, xf, y + 2], radius=2, fill=fill)
    d.ellipse([xf - 5, y - 5, xf + 5, y + 5], fill=dot)


def preview_apple() -> Image.Image:
    img = full_bleed(ART, blur=30, darken=140)
    fade_bottom(img, "#07080a", start=0.48, max_alpha=250)
    rounded_paste(img, ART, 60, 50, 360, 360, 12, shadow=True)
    d = ImageDraw.Draw(img)
    txt(d, (60, 430), "夜航", font(23, bold=True), hx("#ffffff"))
    txt(d, (60, 464), "MyTranscript Radio", font(12), hx("#ffffff", 150))
    progress_line(d, 60, 512, 420, 0.44, hx("#ffffff", 50), hx("#f1b576"), hx("#ffffff"))
    txt(d, (60, 526), "1:42", font(10), hx("#ffffff", 130))
    txt(d, (420, 526), "3:58", font(10), hx("#ffffff", 130), anchor="ra")
    y = 563
    icon_prev(d, 176, y, 11, hx("#ffffff", 230))
    d.ellipse([210, y - 26, 270, y + 34], fill=hx("#ffffff"))
    icon_play(d, 243, y + 4, 16, hx("#111418"))
    icon_next(d, 304, y, 11, hx("#ffffff", 230))
    return img


def preview_expressive() -> Image.Image:
    img = vgrad((W, H), [(0.0, "#0b1218"), (0.55, "#0f1a20"), (1.0, "#090d11")]).convert("RGBA")
    glow(img, (86, 150), 170, "#2f7d74", 80)
    glow(img, (410, 360), 180, "#c06a50", 62)
    d = ImageDraw.Draw(img)
    txt(d, (42, 40), "正在播放", font(11), hx("#ffffff", 120))
    rounded_paste(img, ART, 120, 78, 240, 240, 38, shadow=True)
    txt(d, (42, 356), "夜航", font(30, bold=True), hx("#f5f7f6"))
    txt(d, (42, 400), "MyTranscript Radio · 深夜电台", font(12), hx("#ffffff", 135))
    # 波浪进度：左侧已播高亮、右侧未播压暗
    pts = []
    for i in range(0, 397, 4):
        x = 42 + i
        t = i / 396.0
        amp = 7.5 * (1.0 if t < 0.46 else 0.55)
        y = 472 + math.sin(i / 13.5) * amp * math.sin(math.pi * min(1.0, t * 1.08))
        pts.append((x, y))
    for i in range(len(pts) - 1):
        frac = i / (len(pts) - 1)
        col = hx("#7fd6c1") if frac < 0.46 else hx("#ffffff", 46)
        d.line([pts[i], pts[i + 1]], fill=col, width=3)
    # 进度圆点拉长成小圆角柱
    px, py = pts[int(len(pts) * 0.46)]
    d.rounded_rectangle([px - 3, py - 12, px + 3, py + 12], radius=3, fill=hx("#e9fff8"))
    txt(d, (42, 500), "1:42", font(10), hx("#ffffff", 115))
    txt(d, (438, 500), "3:58", font(10), hx("#ffffff", 115), anchor="ra")
    y = 548
    d.rounded_rectangle([96, y - 22, 152, y + 22], radius=16, fill=hx("#ffffff", 26))
    icon_prev(d, 124, y, 10, hx("#ffffff", 230))
    d.rounded_rectangle([190, y - 28, 290, y + 28], radius=28, fill=hx("#7fd6c1"))
    icon_play(d, 237, y, 16, hx("#0b1218"))
    d.rounded_rectangle([328, y - 22, 384, y + 22], radius=16, fill=hx("#ffffff", 26))
    icon_next(d, 356, y, 10, hx("#ffffff", 230))
    return img


def preview_classic() -> Image.Image:
    img = vgrad((W, H), [(0.0, "#f6f2e9"), (1.0, "#ede7da")]).convert("RGBA")
    d = ImageDraw.Draw(img)
    txt(d, (W / 2, 34), "N O W   P L A Y I N G", font(9, bold=True), hx("#6f6555", 190), anchor="mm")
    rounded_paste(img, ART, 130, 66, 220, 220, 6, shadow=True)
    txt(d, (W / 2, 322), "夜航", font(28, bold=True, serif=True), hx("#1e1a15"), anchor="mm")
    txt(d, (W / 2, 360), "MyTranscript Radio", font(13, serif=True), hx("#6d6253"), anchor="mm")
    progress_line(d, 74, 424, 406, 0.44, hx("#1e1a15", 34), hx("#8b5b2e"), hx("#8b5b2e"))
    txt(d, (74, 438), "1:42", font(10), hx("#6d6253"))
    txt(d, (406, 438), "3:58", font(10), hx("#6d6253"), anchor="ra")
    y = 512
    d.ellipse([48, y - 18, 84, y + 18], outline=hx("#1e1a15", 110), width=2)
    icon_prev(d, 66, y, 8, hx("#1e1a15", 190))
    d.ellipse([210, y - 32, 274, y + 32], fill=hx("#1e1a15"))
    icon_play(d, 244, y, 16, hx("#f6f2e9"))
    d.ellipse([400, y - 18, 436, y + 18], outline=hx("#1e1a15", 110), width=2)
    icon_next(d, 418, y, 8, hx("#1e1a15", 190))
    return img


def preview_circle() -> Image.Image:
    img = vgrad((W, H), [(0.0, "#12161d"), (0.6, "#0e1218"), (1.0, "#090b0f")]).convert("RGBA")
    glow(img, (240, 250), 210, "#3c5069", 70)
    d = ImageDraw.Draw(img)
    # 外圈氛围环（极淡，表示唱盘）
    d.ellipse([72, 82, 408, 418], outline=hx("#ffffff", 20), width=2)
    rounded_paste(img, ART, 90, 100, 300, 300, 150, shadow=True, circle=True)
    # 中心轴
    d.ellipse([218, 228, 262, 272], fill=hx("#0d1117"))
    d.ellipse([232, 242, 248, 258], fill=hx("#d6b07a"))
    txt(d, (W / 2, 456), "夜航", font(23, bold=True), hx("#ffffff"), anchor="mm")
    txt(d, (W / 2, 486), "MyTranscript Radio", font(12), hx("#ffffff", 140), anchor="mm")
    progress_line(d, 86, 528, 394, 0.44, hx("#ffffff", 46), hx("#8fb0da"), hx("#ffffff"))
    txt(d, (86, 542), "1:42", font(10), hx("#ffffff", 115))
    txt(d, (394, 542), "3:58", font(10), hx("#ffffff", 115), anchor="ra")
    icon_prev(d, 168, 580, 9, hx("#ffffff", 220))
    d.ellipse([214, 560, 266, 600], fill=hx("#ffffff"))
    icon_play(d, 242, 580, 14, hx("#11151b"))
    icon_next(d, 312, 580, 9, hx("#ffffff", 220))
    return img


def preview_immersive() -> Image.Image:
    img = full_bleed(ART, blur=34, darken=118)
    fade_bottom(img, "#05070a", start=0.5, max_alpha=252)
    rounded_paste(img, ART, 36, 42, 408, 408, 4, shadow=True)
    d = ImageDraw.Draw(img)
    txt(d, (42, 474), "夜航", font(34, bold=True), hx("#ffffff"))
    txt(d, (42, 522), "MyTranscript Radio", font(13), hx("#ffffff", 150))
    progress_line(d, 42, 558, 438, 0.44, hx("#ffffff", 42), hx("#f1b576"), hx("#ffffff"))
    return img


LYRICS = ["长亭外，古道边", "芳草碧连天", "晚风拂柳笛声残", "夕阳山外山"]


def lyric_canvas(bg: tuple[str, str] | None = None, art_bg: bool = False, tint: str | None = None) -> Image.Image:
    if art_bg:
        img = full_bleed(ART, blur=30, darken=150, tint=tint)
        fade_bottom(img, "#000000", start=0.2, max_alpha=120)
        return img
    c0, c1 = bg or ("#121419", "#090a0d")
    return vgrad((W, H), [(0.0, c0), (1.0, c1)]).convert("RGBA")


def preview_lyric_auto() -> Image.Image:
    img = lyric_canvas(art_bg=True, tint="#2b3a63")
    d = ImageDraw.Draw(img)
    # 跟随播放页：只呈现居中的 Apple 式明暗层级，背景随封面变化
    for i, (text, y, active) in enumerate([(LYRICS[0], 224, False), (LYRICS[1], 300, True), (LYRICS[2], 384, False), (LYRICS[3], 452, False)]):
        if active:
            txt(d, (W / 2, y), text, font(31, bold=True), hx("#ffffff"), anchor="mm")
        else:
            alpha = 120 if i in (0, 2) else 66
            txt(d, (W / 2, y), text, font(23), hx("#ffffff", alpha), anchor="mm")
    return img


def preview_lyric_apple() -> Image.Image:
    img = lyric_canvas(("#14151a", "#08090b"))
    d = ImageDraw.Draw(img)
    for i, (text, y, active) in enumerate([(LYRICS[0], 224, False), (LYRICS[1], 300, True), (LYRICS[2], 384, False), (LYRICS[3], 452, False)]):
        if active:
            txt(d, (W / 2, y), text, font(32, bold=True), hx("#ffffff"), anchor="mm")
        else:
            alpha = 112 if i in (0, 2) else 62
            txt(d, (W / 2, y), text, font(23), hx("#ffffff", alpha), anchor="mm")
    return img


def preview_lyric_expressive() -> Image.Image:
    img = vgrad((W, H), [(0.0, "#0c1519"), (0.55, "#0f1d20"), (1.0, "#0a0f11")]).convert("RGBA")
    glow(img, (70, 280), 190, "#2f8d7e", 64)
    d = ImageDraw.Draw(img)
    txt(d, (46, 150), LYRICS[0], font(24), hx("#ffffff", 104))
    # 当前句：逐词扫亮（前两字主色、后半句亮白）
    active = LYRICS[1]
    f_active = font(36, bold=True)
    prefix, rest = active[:2], active[2:]
    x0, y0 = 46, 214
    txt(d, (x0, y0), prefix, f_active, hx("#7fd6c1"))
    pw = d.textlength(prefix, font=f_active)
    txt(d, (x0 + pw, y0), rest, f_active, hx("#f4fffb"))
    txt(d, (46, 310), LYRICS[2], font(24), hx("#ffffff", 96))
    txt(d, (46, 366), LYRICS[3], font(24), hx("#ffffff", 72))
    return img


def preview_lyric_classic() -> Image.Image:
    img = vgrad((W, H), [(0.0, "#f6f2e9"), (1.0, "#ebe4d6")]).convert("RGBA")
    d = ImageDraw.Draw(img)
    rows = [("0:12", LYRICS[0], 176, False), ("0:28", LYRICS[1], 256, True), ("0:44", LYRICS[2], 344, False), ("1:02", LYRICS[3], 410, False)]
    for ts, text, y, active in rows:
        txt(d, (36, y + (5 if active else 0)), ts, font(11, serif=True), hx("#8b7e6b", 200))
        if active:
            txt(d, (104, y), text, font(34, bold=True, serif=True), hx("#1e1a15"))
        else:
            txt(d, (104, y + 4), text, font(25, serif=True), hx("#1e1a15", 112))
    return img


def preview_lyric_circle() -> Image.Image:
    img = vgrad((W, H), [(0.0, "#121829"), (0.55, "#0f131f"), (1.0, "#090b12")]).convert("RGBA")
    glow(img, (240, 300), 200, "#7a5f95", 62)
    d = ImageDraw.Draw(img)
    for i, (text, y, active) in enumerate([(LYRICS[0], 220, False), (LYRICS[1], 300, True), (LYRICS[2], 384, False), (LYRICS[3], 452, False)]):
        if active:
            txt(d, (W / 2, y), text, font(35, bold=True), hx("#f0a9be"), anchor="mm")
        else:
            alpha = 88 if i in (0, 2) else 48
            txt(d, (W / 2, y), text, font(24), hx("#ffffff", alpha), anchor="mm")
    return img


def preview_lyric_immersive() -> Image.Image:
    img = vgrad((W, H), [(0.0, "#06080b"), (0.55, "#0a0d12"), (1.0, "#040507")]).convert("RGBA")
    glow(img, (240, 302), 150, "#d4a265", 84)
    d = ImageDraw.Draw(img)
    txt(d, (W / 2, 204), LYRICS[0], font(22), hx("#ffffff", 42), anchor="mm")
    txt(d, (W / 2, 302), LYRICS[1], font(40, bold=True), hx("#fff8ec"), anchor="mm")
    txt(d, (W / 2, 402), LYRICS[2], font(22), hx("#ffffff", 46), anchor="mm")
    txt(d, (W / 2, 458), LYRICS[3], font(22), hx("#ffffff", 34), anchor="mm")
    return img


THEMES = [
    {
        "id": "paper-moon", "name": "纸月", "serif": True,
        "light": {"bg": "#f4efe6", "panel": "#fffaf0", "ink": "#241f18", "accent": "#8b5a2b"},
        "dark": {"bg": "#17130f", "panel": "#221c16", "ink": "#efe4d2", "accent": "#d9a15b"},
        "effect": ("grain", 0.12), "radius": 10, "card": 18,
    },
    {
        "id": "celadon", "name": "青瓷", "serif": True,
        "light": {"bg": "#eef2ec", "panel": "#f8faf5", "ink": "#1c2621", "accent": "#3f6b58"},
        "dark": {"bg": "#0f1613", "panel": "#18221d", "ink": "#dfe9e3", "accent": "#87b8a1"},
        "effect": ("glow", 0.35), "radius": 14, "card": 22,
    },
    {
        "id": "midnight-ink", "name": "夜墨", "serif": False,
        "light": {"bg": "#f2f4f8", "panel": "#ffffff", "ink": "#141a24", "accent": "#3c5e9c"},
        "dark": {"bg": "#0a0d13", "panel": "#121824", "ink": "#e6ebf4", "accent": "#7fa3e0"},
        "effect": ("glow", 0.30), "radius": 14, "card": 20,
    },
    {
        "id": "sakura-night", "name": "绯夜", "serif": False,
        "light": {"bg": "#faf1f3", "panel": "#fff8f9", "ink": "#2b1a20", "accent": "#b04468"},
        "dark": {"bg": "#160f14", "panel": "#22161d", "ink": "#f3e3ea", "accent": "#e58aa7"},
        "effect": ("grain", 0.16), "radius": 16, "card": 24,
    },
]


def mix_theme(light: str, dark: str, t: float, alpha: int = 255) -> tuple[int, int, int, int]:
    l = hx(light)
    dd = hx(dark)
    return tuple(int(l[i] + (dd[i] - l[i]) * t) for i in range(3)) + (alpha,)


def preview_theme(theme: dict) -> Image.Image:
    dark = theme["dark"]
    light = theme["light"]
    bg = dark["bg"]
    panel = dark["panel"]
    ink = dark["ink"]
    accent = dark["accent"]
    serif = theme["serif"]
    img = vgrad((W, H), [(0.0, bg), (1.0, mix(panel, "#000000", 0.25)[:3] if False else bg)]).convert("RGBA")
    # 背景微光：主题色 accent 从右下晕开
    rgb = hx(accent)
    glow(img, (400, 90), 190, "#%02x%02x%02x" % rgb[:3], 58 if theme["effect"][0] == "glow" else 34)
    d = ImageDraw.Draw(img)
    # 状态栏
    txt(d, (30, 22), "9:41", font(12, bold=True, serif=serif), hx(ink, 210))
    for i in range(3):
        d.ellipse([W - 84 + i * 14, 28, W - 77 + i * 14, 35], fill=hx(ink, 150 - i * 25))
    # 标题
    txt(d, (30, 58), "我的播客", font(27, bold=True, serif=serif), hx(ink))
    txt(d, (30, 98), "继续收听", font(12, serif=serif), hx(ink, 150))
    # Hero 卡片
    panel_rgba = hx(panel)
    hero = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    hd = ImageDraw.Draw(hero)
    hd.rounded_rectangle([26, 124, W - 26, 354], radius=theme["card"], fill=panel_rgba)
    img.alpha_composite(hero)
    rounded_paste(img, ART, 44, 144, 148, 148, 14, shadow=False)
    txt(d, (212, 154), "夜航", font(20, bold=True, serif=serif), hx(ink))
    txt(d, (212, 186), "深夜电台 · 第 12 期", font(11, serif=serif), hx(ink, 150))
    # 播放胶囊
    d.rounded_rectangle([212, 226, 316, 262], radius=18, fill=hx(accent))
    icon_play(d, 234, 244, 8, hx(panel))
    txt(d, (252, 244), "继续播放", font(11, bold=True), hx(panel), anchor="lm")
    # 迷你进度
    progress_line(d, 44, 318, W - 44, 0.36, hx(ink, 36), hx(accent), hx(accent))
    # 列表两项
    rows = [("城市夜行", "42 分钟", 0), ("海边来信", "28 分钟", 1)]
    for title, meta, idx in rows:
        y = 386 + idx * 78
        card = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        cd = ImageDraw.Draw(card)
        cd.rounded_rectangle([26, y, W - 26, y + 62], radius=max(10, theme["card"] - 6), fill=hx(panel, 210))
        img.alpha_composite(card)
        art2 = ART.rotate(-10 + idx * 20, resample=Image.Resampling.BICUBIC, expand=False)
        rounded_paste(img, art2, 40, y + 8, 46, 46, 10, shadow=False)
        txt(d, (102, y + 12), title, font(14, bold=True, serif=serif), hx(ink))
        txt(d, (102, y + 36), meta, font(10.5, serif=serif), hx(ink, 140))
        txt(d, (W - 44, y + 31), "›", font(22, serif=serif), hx(ink, 120), anchor="mm")
    # 底部 Dock 胶囊
    dock = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    dd = ImageDraw.Draw(dock)
    dd.rounded_rectangle([58, 540, W - 58, 584], radius=22, fill=hx(panel, 235))
    img.alpha_composite(dock)
    for i, col in enumerate([hx(accent), hx(ink, 120), hx(ink, 70)]):
        cx = 116 + i * 86
        d.ellipse([cx - 6, 556, cx + 6, 568], fill=col)
    return img


# ------------------------------ 包定义 ------------------------------

PLAYER_STYLES = [
    ("apple", "Apple", "apple", preview_apple),
    ("expressive", "表现力", "expressive", preview_expressive),
    ("classic", "经典", "classic", preview_classic),
    ("circle", "圆封面", "circle", preview_circle),
    ("immersive", "沉浸", "immersive", preview_immersive),
]

# 与 App 内置五套歌词预设一一对应的数据化描述（Auto 另由 auto 包跟随播放器）。
LYRIC_STYLES = [
    ("auto", "跟随播放器", "auto", True, None, preview_lyric_auto),
    ("apple", "Apple", "apple", False, {
        "layout": "scroll", "align": "center", "highlight": "line", "effect": "none",
        "effect_intensity": 0.0, "sizes": {"current": 1.22, "other": 0.88},
    }, preview_lyric_apple),
    ("expressive", "表现力", "expressive", False, {
        "layout": "split", "align": "left", "highlight": "word_sweep", "effect": "none",
        "effect_intensity": 0.0, "sizes": {"current": 1.28, "other": 0.92},
    }, preview_lyric_expressive),
    ("classic", "经典", "classic", False, {
        "layout": "paper", "align": "left", "highlight": "line", "effect": "none",
        "effect_intensity": 0.0, "sizes": {"current": 1.12, "other": 0.94},
    }, preview_lyric_classic),
    ("circle", "圆封面", "circle", False, {
        "layout": "paper", "align": "center", "highlight": "gradient", "effect": "none",
        "effect_intensity": 0.0, "sizes": {"current": 1.32, "other": 0.86},
    }, preview_lyric_circle),
    ("immersive", "沉浸", "immersive", False, {
        "layout": "scroll", "align": "center", "highlight": "line", "effect": "glow",
        "effect_intensity": 0.42, "sizes": {"current": 1.46, "other": 0.80},
    }, preview_lyric_immersive),
]


def save_webp(img: Image.Image, path: Path) -> None:
    """预览图以 base64 JSON 封装：jsDelivr 只直出 .json/.js/.css，非 JSON 会 301 到 raw.githubusercontent，
    国内网络下 raw 经常超时。`.webp.json` 仍只是「预览图」，由 App 解码展示。"""
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(".tmp.webp")
    img.convert("RGB").save(tmp, "WEBP", quality=88, method=6)
    raw = tmp.read_bytes()
    tmp.unlink(missing_ok=True)
    payload = json.dumps({
        "schema": 1,
        "mime": "image/webp",
        "data": base64.b64encode(raw).decode("ascii"),
    }, separators=(",", ":")) + "\n"
    path.write_text(payload, encoding="utf-8")


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def build(out_dir: Path) -> None:
    if out_dir.exists():
        shutil.rmtree(out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    items = []

    # 播放页样式包 + 预览
    for pid, name, style, preview_fn in PLAYER_STYLES:
        preview_rel = f"previews/player/{pid}.webp.json"
        save_webp(preview_fn(), out_dir / preview_rel)
        pkg = {
            "schema": 1,
            "kind": "player",
            "id": pid,
            "name": name,
            "style": style,
        }
        data = (json.dumps(pkg, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
        pkg_rel = f"packages/player/{pid}.json"
        (out_dir / pkg_rel).parent.mkdir(parents=True, exist_ok=True)
        (out_dir / pkg_rel).write_bytes(data)
        items.append({
            "kind": "player", "id": pid, "name": name, "author": "MyTranscript", "version": 1,
            "preview": preview_rel, "download": pkg_rel, "size": len(data), "sha256": sha256_bytes(data),
        })

    # 歌词样式包 + 预览
    for lid, name, style, follow, spec, preview_fn in LYRIC_STYLES:
        preview_rel = f"previews/lyric/{lid}.webp.json"
        save_webp(preview_fn(), out_dir / preview_rel)
        pkg = {
            "schema": 1,
            "kind": "lyric",
            "id": lid,
            "name": name,
            "style": style,
            "follow_player": follow,
        }
        if spec is not None:
            pkg["lyric_style"] = spec
        data = (json.dumps(pkg, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
        pkg_rel = f"packages/lyric/{lid}.json"
        (out_dir / pkg_rel).parent.mkdir(parents=True, exist_ok=True)
        (out_dir / pkg_rel).write_bytes(data)
        items.append({
            "kind": "lyric", "id": lid, "name": name, "author": "MyTranscript", "version": 1,
            "preview": preview_rel, "download": pkg_rel, "size": len(data), "sha256": sha256_bytes(data),
        })

    # 主题包（单个 theme.json，ThemeStore.importTheme 直接支持；保持 .json 以便 jsDelivr 直出）+ 预览
    for theme in THEMES:
        tid = theme["id"]
        preview_rel = f"previews/theme/{tid}.webp.json"
        save_webp(preview_theme(theme), out_dir / preview_rel)
        spec = {
            "schema": 2,
            "id": tid,
            "name": theme["name"],
            "author": "MyTranscript",
            "readonly": False,
            "light": theme["light"],
            "dark": theme["dark"],
            "style": {
                "radius": theme["radius"],
                "card_radius": theme["card"],
                "serif": theme["serif"],
                "shadow": 0.7,
            },
            "effects": {
                "background": theme["effect"][0],
                "intensity": theme["effect"][1],
            },
        }
        theme_json = (json.dumps(spec, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
        pkg_rel = f"packages/theme/{tid}.json"
        pkg_path = out_dir / pkg_rel
        pkg_path.parent.mkdir(parents=True, exist_ok=True)
        pkg_path.write_bytes(theme_json)
        data = theme_json
        items.append({
            "kind": "theme", "id": tid, "name": theme["name"], "author": "MyTranscript", "version": 1,
            "preview": preview_rel, "download": pkg_rel, "size": len(data), "sha256": sha256_bytes(data),
        })

    catalog = {
        "schema": 1,
        "updated_at": "2026-12-31T00:00:00+08:00",
        "items": items,
    }
    (out_dir / "catalog.json").write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"generated {len(items)} items in {out_dir}")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", default=str(Path(__file__).resolve().parents[1] / "build" / "theme-gallery"))
    args = parser.parse_args()
    build(Path(args.out))


if __name__ == "__main__":
    main()
