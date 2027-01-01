package com.myt.cover.theme.expressive

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.myt.cover.feature.ui.ShareCardSaver
import com.myt.cover.theme.schema.BackgroundFit
import com.myt.cover.theme.schema.ResolvedTheme
import com.myt.cover.theme.schema.ThemeMode
import com.myt.cover.theme.schema.ThemeResolveResult
import com.myt.cover.theme.schema.ThemeSchema
import com.myt.cover.theme.schema.ThemeColor
import com.myt.cover.theme.store.StoredTheme
import com.myt.cover.theme.store.ThemeStore
import com.myt.cover.theme.store.ThemeStyleSlot
import java.io.File

/** 主题竖版分享卡（1080×1920）：按主题解析结果画出真实配色、骨架与资源背景。 */
internal object ThemeShareCard {
    const val W = 1080
    const val H = 1920

    fun buildAndShare(context: Context, theme: StoredTheme, preferDark: Boolean): Boolean {
        val bitmap = render(context, theme, preferDark) ?: return false
        return ShareCardSaver.saveAndSharePng(
            context,
            "theme-${theme.id}",
            theme.name,
            "MyTranscript",
            bitmap,
        )
    }

    /** 分享卡实际生效的播放器/歌词样式：当前主题自身声明优先，若为独立槽位来源则叠加槽位主题样式。 */
    internal fun styleSpecs(
        context: Context,
        theme: StoredTheme,
        resolved: ResolvedTheme,
    ): Pair<com.myt.cover.theme.schema.PlayerStyleSpec?, com.myt.cover.theme.schema.LyricStyleSpec?> {
        runCatching { ThemeStore.ensure(context) }
        fun slotProvider(slot: ThemeStyleSlot): ResolvedTheme? {
            if (ThemeStore.state.activeId != theme.id) return null
            val source = ThemeStore.effectiveStyleTheme(slot) ?: return null
            return (ThemeSchema.resolve(source.themeJson, resolved.mode) as? ThemeResolveResult.Ok)?.theme
        }
        val playerSpec = overlayExPlayerTheme(resolved, slotProvider(ThemeStyleSlot.Player))?.playerStyle
        val lyricSpec = overlayExLyricTheme(resolved, slotProvider(ThemeStyleSlot.Lyric))?.lyricStyle
        return playerSpec to lyricSpec
    }

    fun render(context: Context, theme: StoredTheme, preferDark: Boolean): Bitmap? {
        val modes = if (preferDark) {
            listOf(ThemeMode.Dark, ThemeMode.Light)
        } else {
            listOf(ThemeMode.Light, ThemeMode.Dark)
        }
        val resolved = modes.firstNotNullOfOrNull { mode ->
            (ThemeSchema.resolve(theme.themeJson, mode) as? ThemeResolveResult.Ok)?.theme
        } ?: return null
        val (playerSpec, lyricSpec) = styleSpecs(context, theme, resolved)
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val t = resolved.tokens
        fun argb(name: String): Int = ThemeColor.toArgb(t.colorHex(name)).toInt()
        val bg = argb("bg")
        val panel = argb("panel")
        val panel2 = argb("panel2")
        val ink = argb("ink")
        val muted = argb("muted")
        val line = argb("line")
        val accent = argb("accent")
        val accent2 = argb("accent2")
        val onAccent = argb("on_accent")
        val nav = argb("nav")
        val navMuted = argb("nav_muted")
        val dark = resolved.dark

        c.drawColor(bg)
        val assetsDir = File(context.filesDir, "themes/${theme.id}/assets")
        val backgroundLayer = resolved.background.forMode(dark)
        if (backgroundLayer != null) {
            val asset = resolved.asset(backgroundLayer.asset)
            val file = asset?.let { File(assetsDir, it.path) }
            val bmpBg = file?.takeIf { it.isFile }?.let { runCatching { BitmapFactory.decodeFile(it.absolutePath) }.getOrNull() }
            if (bmpBg != null) {
                drawFit(c, bmpBg, 0f, 0f, W.toFloat(), H.toFloat(), backgroundLayer.fit, backgroundLayer.opacity)
                bmpBg.recycle()
            }
            if (backgroundLayer.dim > 0f) {
                c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), fill(Color.argb((backgroundLayer.dim * 255).toInt().coerceIn(0, 255), 0, 0, 0)))
            }
        }

        // 顶部品牌与模式标记
        val label = textPaint(ink, 34f, true)
        val soft = textPaint(muted, 30f, false)
        c.drawCircle(92f, 122f, 18f, fill(accent))
        c.drawText("MyTranscript", 128f, 134f, label)
        val modeText = if (dark) "深色" else "浅色"
        val modePaint = textPaint(onAccent, 28f, true)
        val modeW = modePaint.measureText(modeText) + 56f
        c.drawRoundRect(RectF(W - 72f - modeW, 88f, W - 72f, 152f), 32f, 32f, fill(accent))
        c.drawText(modeText, W - 72f - modeW + 28f, 131f, modePaint)

        // 主题名称 / 作者
        val title = textPaint(ink, 84f, true)
        val maxTitle = 900f
        var titleSize = 84f
        var titlePaint = title
        while (titlePaint.measureText(resolved.name) > maxTitle && titleSize > 44f) {
            titleSize -= 4f
            titlePaint = textPaint(ink, titleSize, true)
        }
        c.drawText(resolved.name, 72f, 310f, titlePaint)
        val authorLine = if (theme.author.isBlank()) theme.id else "${theme.author} · ${theme.id}"
        c.drawText(authorLine, 72f, 370f, soft)

        // 应用窗口
        val wx = 72f
        val wy = 430f
        val ww = W - 144f
        val wh = 1140f
        c.drawRoundRect(RectF(wx + 8f, wy + 16f, wx + ww + 8f, wy + wh + 16f), 48f, 48f, fill(Color.argb(if (dark) 80 else 28, 0, 0, 0)))
        c.drawRoundRect(RectF(wx, wy, wx + ww, wy + wh), 48f, 48f, fill(panel))
        c.drawRoundRect(RectF(wx, wy, wx + ww, wy + wh), 48f, 48f, stroke(line, 2f))

        val side = resolved.layout.shell == "side"
        val navW = if (side) 220f else 0f
        val navH = if (side) wh else 96f
        if (side) {
            c.save()
            c.clipRect(wx, wy, wx + navW, wy + wh)
            c.drawRect(wx, wy, wx + navW, wy + wh, fill(nav))
            c.drawLine(wx + navW, wy, wx + navW, wy + wh, stroke(line, 2f))
            c.restore()
            c.drawCircle(wx + 48f, wy + 58f, 16f, fill(accent))
            c.drawRoundRect(RectF(wx + 76f, wy + 48f, wx + 160f, wy + 68f), 10f, 10f, fill(ink, 0.8f))
            for (i in 0..4) {
                val y = wy + 120f + i * 78f
                if (i == 0) {
                    c.drawRoundRect(RectF(wx + 20f, y, wx + navW - 20f, y + 56f), 16f, 16f, fill(accent, 0.18f))
                }
                c.drawRoundRect(RectF(wx + 42f, y + 22f, wx + 46f, y + 36f), 2f, 2f, fill(if (i == 0) accent else navMuted))
                c.drawRoundRect(RectF(wx + 62f, y + 22f, wx + navW - 46f - i * 12f, y + 34f), 6f, 6f, fill(if (i == 0) ink else navMuted, 0.85f))
            }
        } else {
            c.save()
            c.clipRect(wx, wy, wx + ww, wy + navH)
            c.drawRect(wx, wy, wx + ww, wy + navH, fill(nav))
            c.drawLine(wx, wy + navH, wx + ww, wy + navH, stroke(line, 2f))
            c.restore()
            c.drawCircle(wx + 48f, wy + 48f, 16f, fill(accent))
            for (i in 0..3) {
                c.drawRoundRect(RectF(wx + 160f + i * 130f, wy + 38f, wx + 248f + i * 130f, wy + 56f), 8f, 8f, fill(if (i == 0) ink else navMuted, 0.8f))
            }
        }

        val ox = wx + navW + 36f
        val oy = wy + if (side) 0f else navH
        val cw = ww - navW - 72f
        val top = oy + 56f
        // 头部标题条 + 搜索胶囊
        c.drawRoundRect(RectF(ox, top, ox + 260f, top + 30f), 12f, 12f, fill(ink, 0.9f))
        c.drawRoundRect(RectF(ox, top + 46f, ox + 170f, top + 58f), 6f, 6f, fill(muted, 0.7f))
        c.drawRoundRect(RectF(ox + cw - 230f, top - 8f, ox + cw, top + 48f), 28f, 28f, fill(panel2))
        c.drawRoundRect(RectF(ox + cw - 230f, top - 8f, ox + cw, top + 48f), 28f, 28f, stroke(line, 2f))
        c.drawRoundRect(RectF(ox + cw - 208f, top + 14f, ox + cw - 120f, top + 26f), 6f, 6f, fill(muted, 0.7f))

        val bodyTop = top + 96f
        val bodyH = wh - (bodyTop - wy) - if (lyricSpec != null) 224f else 170f
        val cardBgPaint = cardBackgroundPaint(resolved.cardBackground?.asset?.let { resolved.asset(it) }?.let { File(assetsDir, it.path) })
        fun card(x: Float, y: Float, w: Float, h: Float, highlight: Boolean) {
            c.drawRoundRect(RectF(x, y, x + w, y + h), 28f, 28f, fill(panel2))
            if (cardBgPaint != null) {
                c.drawRoundRect(RectF(x + 2f, y + 2f, x + w - 2f, y + h - 2f), 26f, 26f, cardBgPaint)
            }
            c.drawRoundRect(RectF(x, y, x + w, y + h), 28f, 28f, stroke(line, 2f))
            if (highlight) {
                c.drawRoundRect(RectF(x + 24f, y + 24f, x + 108f, y + 62f), 19f, 19f, fill(accent))
                c.drawRoundRect(RectF(x + 48f, y + 36f, x + 74f, y + 50f), 4f, 4f, fill(onAccent, 0.95f))
            }
            c.drawRoundRect(RectF(x + 24f, y + h - 54f, x + w * 0.62f, y + h - 38f), 8f, 8f, fill(ink, 0.78f))
            c.drawRoundRect(RectF(x + 24f, y + h - 30f, x + w * 0.4f, y + h - 20f), 5f, 5f, fill(muted, 0.65f))
        }

        when (resolved.layout.home) {
            "editorial" -> {
                val col = (cw - 32f) / 3f
                for (i in 0..2) {
                    val x = ox + i * (col + 16f)
                    card(x, bodyTop, col, 260f, i == 0)
                    c.drawRoundRect(RectF(x + 16f, bodyTop + 282f, x + col - 36f, bodyTop + 298f), 8f, 8f, fill(ink, 0.8f))
                    c.drawRoundRect(RectF(x + 16f, bodyTop + 316f, x + col - 76f, bodyTop + 328f), 6f, 6f, fill(muted, 0.6f))
                    card(x, bodyTop + 352f, col, 200f, false)
                }
            }
            "shelf" -> {
                val size = (cw - 48f) / 4f
                for (i in 0..3) {
                    val x = ox + i * (size + 16f)
                    c.drawRoundRect(RectF(x, bodyTop, x + size, bodyTop + size), 26f, 26f, fill(panel2))
                    c.drawRoundRect(RectF(x, bodyTop, x + size, bodyTop + size), 26f, 26f, stroke(line, 2f))
                    val shader = LinearGradient(x, bodyTop, x + size, bodyTop + size, accent, accent2, Shader.TileMode.CLAMP)
                    c.drawRoundRect(RectF(x + 8f, bodyTop + 8f, x + size - 8f, bodyTop + size - 8f), 20f, 20f, fill(shader))
                    c.drawRoundRect(RectF(x, bodyTop + size + 18f, x + size * 0.72f, bodyTop + size + 34f), 8f, 8f, fill(ink, 0.78f))
                    c.drawRoundRect(RectF(x, bodyTop + size + 48f, x + size * 0.48f, bodyTop + size + 60f), 6f, 6f, fill(muted, 0.6f))
                }
                for (i in 0..3) {
                    val x = ox + i * (size + 16f)
                    card(x, bodyTop + size + 110f, size, 240f, false)
                }
            }
            "console" -> {
                val listW = cw * 0.4f
                c.drawRoundRect(RectF(ox, bodyTop, ox + listW, bodyTop + bodyH), 28f, 28f, fill(panel2))
                c.drawRoundRect(RectF(ox, bodyTop, ox + listW, bodyTop + bodyH), 28f, 28f, stroke(line, 2f))
                for (i in 0..6) {
                    val y = bodyTop + 26f + i * 88f
                    if (i == 1) c.drawRoundRect(RectF(ox + 14f, y, ox + listW - 14f, y + 72f), 18f, 18f, fill(accent, 0.18f))
                    c.drawRoundRect(RectF(ox + 32f, y + 14f, ox + 76f, y + 58f), 12f, 12f, fill(accent2, 0.8f))
                    c.drawRoundRect(RectF(ox + 92f, y + 20f, ox + listW - 44f, y + 34f), 7f, 7f, fill(ink, 0.8f))
                    c.drawRoundRect(RectF(ox + 92f, y + 44f, ox + listW - 96f, y + 54f), 5f, 5f, fill(muted, 0.6f))
                }
                val rx = ox + listW + 20f
                val rw = cw - listW - 20f
                c.drawRoundRect(RectF(rx, bodyTop, rx + rw, bodyTop + bodyH), 28f, 28f, fill(panel2))
                c.drawRoundRect(RectF(rx, bodyTop, rx + rw, bodyTop + bodyH), 28f, 28f, stroke(line, 2f))
                val shader = LinearGradient(rx + 28f, bodyTop + 28f, rx + 240f, bodyTop + 240f, accent, accent2, Shader.TileMode.CLAMP)
                c.drawRoundRect(RectF(rx + 28f, bodyTop + 28f, rx + 228f, bodyTop + 228f), 24f, 24f, fill(shader))
                c.drawRoundRect(RectF(rx + 264f, bodyTop + 40f, rx + rw - 48f, bodyTop + 66f), 13f, 13f, fill(ink, 0.85f))
                c.drawRoundRect(RectF(rx + 264f, bodyTop + 84f, rx + rw - 120f, bodyTop + 98f), 7f, 7f, fill(muted, 0.65f))
                for (i in 0..4) {
                    c.drawRoundRect(RectF(rx + 264f, bodyTop + 140f + i * 34f, rx + rw - 80f - i * 24f, bodyTop + 152f + i * 34f), 6f, 6f, fill(muted, 0.5f))
                }
            }
            "spotlight" -> {
                c.drawRoundRect(RectF(ox, bodyTop, ox + cw, bodyTop + 330f), 34f, 34f, fill(accent, 0.26f))
                c.drawRoundRect(RectF(ox, bodyTop, ox + cw, bodyTop + 330f), 34f, 34f, stroke(accent, 2f))
                val shader = LinearGradient(ox + 36f, bodyTop + 36f, ox + 280f, bodyTop + 280f, accent, accent2, Shader.TileMode.CLAMP)
                c.drawRoundRect(RectF(ox + 36f, bodyTop + 36f, ox + 286f, bodyTop + 286f), 28f, 28f, fill(shader))
                c.drawRoundRect(RectF(ox + 330f, bodyTop + 66f, ox + cw - 120f, bodyTop + 98f), 16f, 16f, fill(ink, 0.9f))
                c.drawRoundRect(RectF(ox + 330f, bodyTop + 124f, ox + cw - 240f, bodyTop + 142f), 9f, 9f, fill(ink, 0.65f))
                c.drawRoundRect(RectF(ox + 330f, bodyTop + 184f, ox + 490f, bodyTop + 244f), 30f, 30f, fill(accent))
                val cw3 = (cw - 32f) / 3f
                for (i in 0..2) card(ox + i * (cw3 + 16f), bodyTop + 362f, cw3, 280f, false)
            }
            "terminal" -> {
                c.drawRoundRect(RectF(ox, bodyTop, ox + cw, bodyTop + bodyH), 18f, 18f, fill(bg))
                c.drawRoundRect(RectF(ox, bodyTop, ox + cw, bodyTop + bodyH), 18f, 18f, stroke(accent, 2f))
                for (i in 0..11) {
                    val y = bodyTop + 36f + i * 58f
                    val len = 180f + ((i * 79) % 360)
                    c.drawRoundRect(RectF(ox + 36f, y, ox + 36f + len, y + 16f), 8f, 8f, fill(if (i % 4 == 0) accent else ink, if (i % 4 == 0) 0.85f else 0.55f))
                    c.drawRoundRect(RectF(ox + cw - 160f, y, ox + cw - 36f, y + 16f), 8f, 8f, fill(muted, 0.5f))
                }
            }
            "glass" -> {
                val half = (cw - 20f) / 2f
                for (i in 0..3) {
                    val x = ox + (i % 2) * (half + 20f)
                    val y = bodyTop + (i / 2) * 290f
                    c.drawRoundRect(RectF(x, y, x + half, y + 266f), 36f, 36f, fill(panel2, 0.65f))
                    c.drawRoundRect(RectF(x, y, x + half, y + 266f), 36f, 36f, stroke(ink, 0.16f))
                    c.drawRoundRect(RectF(x + 28f, y + 28f, x + 136f, y + 136f), 28f, 28f, fill(accent, 0.9f))
                    c.drawRoundRect(RectF(x + 160f, y + 44f, x + half - 40f, y + 62f), 9f, 9f, fill(ink, 0.85f))
                    c.drawRoundRect(RectF(x + 160f, y + 78f, x + half - 90f, y + 90f), 6f, 6f, fill(muted, 0.65f))
                    c.drawRoundRect(RectF(x + 28f, y + 178f, x + half - 64f, y + 192f), 7f, 7f, fill(ink, 0.55f))
                    c.drawRoundRect(RectF(x + 28f, y + 210f, x + half - 140f, y + 222f), 6f, 6f, fill(muted, 0.5f))
                }
            }
            else -> {
                val cw3 = (cw - 32f) / 3f
                for (i in 0..2) card(ox + i * (cw3 + 16f), bodyTop, cw3, 260f, i == 0)
                for (i in 0..2) card(ox + i * (cw3 + 16f), bodyTop + 288f, cw3, 300f, false)
            }
        }

        val dockY = wy + wh - 140f
        val dockX = ox
        val dockW = cw
        // 歌词样式预览：仅当前主题或独立歌词槽位声明了 lyric_style 时绘制。
        if (lyricSpec != null) {
            val layout = lyricSpec.layout.trim().lowercase()
            val alignStart = lyricSpec.align.trim().equals("left", ignoreCase = true)
            val highlight = lyricSpec.highlight.trim().lowercase()
            val effect = lyricSpec.effect.trim().lowercase()
            val intensity = lyricSpec.effectIntensity.coerceIn(0f, 1f)
            val curSize = 30f * lyricSpec.sizes.current.coerceIn(0.8f, 1.6f)
            val otherSize = 26f * lyricSpec.sizes.other.coerceIn(0.8f, 1.4f)
            val curText = "灯火阑珊 风从窗边经过"
            val nextText = "我们在夜色里慢慢醒来"
            val curPaint = textPaint(if (highlight == "none") ink else accent, curSize, layout == "focus" || layout == "paper")
            val nextPaint = textPaint(muted, otherSize, false)
            fun aligned(text: String, p: Paint, splitShift: Float): Float = if (alignStart) {
                ox + splitShift
            } else {
                ox + (cw - p.measureText(text)) / 2f
            }
            if (effect != "none") {
                curPaint.setShadowLayer(6f + 14f * intensity, 0f, 0f, accent)
                nextPaint.setShadowLayer(4f + 8f * intensity, 0f, 2f, accent2)
            }
            if (highlight == "gradient") {
                val startX = aligned(curText, curPaint, 0f)
                curPaint.shader = LinearGradient(startX, 0f, startX + curPaint.measureText(curText), 0f, accent, accent2, Shader.TileMode.CLAMP)
            }
            val curX = aligned(curText, curPaint, cw * 0.06f)
            val nextX = aligned(nextText, nextPaint, cw * 0.06f)
            val curY = dockY - 68f
            val nextY = dockY - 26f
            c.drawText(nextText, nextX, nextY, nextPaint)
            c.drawText(curText, curX, curY, curPaint)
            if (highlight == "line" || highlight == "word" || highlight == "word_sweep") {
                val lineY = curY + 8f
                c.drawRoundRect(
                    RectF(curX, lineY, curX + curPaint.measureText(curText), lineY + 4f),
                    2f, 2f, fill(if (highlight == "word_sweep") accent2 else accent, 0.85f),
                )
            }
        }

        // 底部播放器（跟随 player_style / 独立播放器样式槽位）
        c.drawRoundRect(RectF(dockX, dockY, dockX + dockW, dockY + 104f), 30f, 30f, fill(panel2, 0.96f))
        c.drawRoundRect(RectF(dockX, dockY, dockX + dockW, dockY + 104f), 30f, 30f, stroke(line, 2f))
        when (playerSpec?.cover?.trim()?.lowercase()) {
            "hidden" -> Unit
            "circle" -> {
                c.drawCircle(dockX + 52f, dockY + 52f, 38f, fill(accent))
            }
            "disc" -> {
                c.drawCircle(dockX + 52f, dockY + 52f, 38f, fill(accent))
                c.drawCircle(dockX + 52f, dockY + 52f, 12f, fill(panel2))
            }
            else -> c.drawRoundRect(RectF(dockX + 14f, dockY + 14f, dockX + 90f, dockY + 90f), 18f, 18f, fill(accent))
        }
        c.drawRoundRect(RectF(dockX + 112f, dockY + 32f, dockX + 300f, dockY + 48f), 8f, 8f, fill(ink, 0.85f))
        c.drawRoundRect(RectF(dockX + 112f, dockY + 60f, dockX + 230f, dockY + 72f), 6f, 6f, fill(muted, 0.65f))
        val tx = dockX + 340f
        val tw = dockW - 340f - 130f
        when (playerSpec?.progress?.trim()?.lowercase()) {
            "hidden" -> Unit
            "segmented" -> {
                val count = 8
                val gap = 10f
                val segW = (tw - gap * (count - 1)) / count
                for (i in 0 until count) {
                    val sx = tx + i * (segW + gap)
                    val on = i < 3
                    c.drawRoundRect(RectF(sx, dockY + 48f, sx + segW, dockY + 56f), 4f, 4f, fill(if (on) accent else argb("track"), 0.95f))
                }
            }
            "waveform" -> {
                val bars = 24
                val gap = 6f
                val barW = (tw - gap * (bars - 1)) / bars
                val heights = intArrayOf(8, 14, 22, 12, 18, 28, 16, 10, 20, 26, 14, 8)
                for (i in 0 until bars) {
                    val bh = heights[i % heights.size].toFloat()
                    val sx = tx + i * (barW + gap)
                    c.drawRoundRect(RectF(sx, dockY + 52f - bh / 2f, sx + barW, dockY + 52f + bh / 2f), 3f, 3f, fill(if (i < 9) accent else argb("track"), 0.9f))
                }
            }
            else -> {
                c.drawRoundRect(RectF(tx, dockY + 48f, tx + tw, dockY + 56f), 4f, 4f, fill(argb("track"), 0.9f))
                c.drawRoundRect(RectF(tx, dockY + 48f, tx + tw * 0.36f, dockY + 56f), 4f, 4f, fill(accent))
                c.drawCircle(tx + tw * 0.36f, dockY + 52f, 10f, fill(accent))
            }
        }
        val controls = playerSpec?.controls ?: listOf("prev", "play", "next")
        val extraControls = controls.count { it != "play" }
        for (i in 0 until (extraControls - 1).coerceAtLeast(0).coerceAtMost(3)) {
            c.drawCircle(dockX + dockW - 56f - (i + 1) * 34f, dockY + 52f, 8f, fill(accent, 0.38f))
        }
        c.drawCircle(dockX + dockW - 56f, dockY + 52f, 24f, fill(accent))
        c.drawRoundRect(RectF(dockX + dockW - 64f, dockY + 42f, dockX + dockW - 48f, dockY + 62f), 4f, 4f, fill(onAccent, 0.95f))

        // 色板
        val swatchY = 1640f
        val names = listOf("bg", "panel", "ink", "accent", "accent2")
        val sw = (W - 144f) / names.size
        for ((i, name) in names.withIndex()) {
            val cx = 72f + i * sw + sw / 2f
            c.drawCircle(cx, swatchY + 36f, 34f, fill(argb(name)))
            c.drawCircle(cx, swatchY + 36f, 34f, stroke(line, 2f))
            val p = textPaint(muted, 24f, false)
            val labelText = name.uppercase()
            c.drawText(labelText, cx - p.measureText(labelText) / 2f, swatchY + 104f, p)
        }

        // 底部标识
        val foot = textPaint(muted, 26f, false)
        val footer = "theme/${theme.id}"
        c.drawText(footer, (W - foot.measureText(footer)) / 2f, H - 86f, foot)

        return bmp
    }

    private fun fill(color: Int, alpha: Float = 1f): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        this.alpha = (Color.alpha(color) * alpha.clamp01()).toInt()
        style = Paint.Style.FILL
    }

    private fun fill(shader: Shader): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.shader = shader
        style = Paint.Style.FILL
    }

    private fun stroke(color: Int, width: Float, alpha: Float = 1f): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        this.alpha = (Color.alpha(color) * alpha.clamp01()).toInt()
        style = Paint.Style.STROKE
        strokeWidth = width
    }

    private fun textPaint(color: Int, size: Float, bold: Boolean): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = size
        typeface = if (bold) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
    }

    private fun Float.clamp01(): Float = coerceIn(0f, 1f)

    private fun cardBackgroundPaint(file: File?): Paint? {
        if (file == null || !file.isFile) return null
        val bmp = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull() ?: return null
        val shader = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        return Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.shader = shader
            alpha = 160
            style = Paint.Style.FILL
        }
    }

    private fun drawFit(
        c: Canvas,
        bmp: Bitmap,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        fit: BackgroundFit,
        opacity: Float,
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            alpha = (255 * opacity.coerceIn(0f, 1f)).toInt()
            isFilterBitmap = true
        }
        val dst = RectF(x, y, x + w, y + h)
        when (fit) {
            BackgroundFit.Tile -> {
                val shader = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                paint.shader = shader
                c.drawRect(dst, paint)
            }
            BackgroundFit.Stretch -> {
                c.drawBitmap(bmp, null, dst, paint)
            }
            BackgroundFit.Cover, BackgroundFit.Contain -> {
                val scale = if (fit == BackgroundFit.Cover) {
                    maxOf(w / bmp.width, h / bmp.height)
                } else {
                    minOf(w / bmp.width, h / bmp.height)
                }
                val dw = bmp.width * scale
                val dh = bmp.height * scale
                val left = x + (w - dw) / 2f
                val top = y + (h - dh) / 2f
                val save = c.save()
                c.clipRect(dst)
                c.drawBitmap(bmp, null, RectF(left, top, left + dw, top + dh), paint)
                c.restoreToCount(save)
            }
        }
    }
}
