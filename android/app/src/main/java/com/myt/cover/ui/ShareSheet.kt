package com.myt.cover.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.myt.cover.AppViewModel
import com.myt.cover.data.ShareRules
import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 单集分享面板，对齐原型 SHEETS.share 四行：
 * 复制单集链接 / 复制当前位置（m:ss） / 系统分享 / 生成分享卡。
 */
@Composable
fun EpisodeShareSheet(vm: AppViewModel, ep: Episode, show: Show) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = vm.playbackState
    val positionSec = if (state.currentMediaId == ep.id) {
        val upper = if (ep.durationSec > 0) ep.durationSec else Int.MAX_VALUE
        (state.positionMs / 1000L).toInt().coerceIn(0, upper)
    } else 0
    val link = remember(ep.id, show.id, ep.audioUrl, show.feedUrl) {
        ShareRules.episodeLink(ep, show)
    }
    val atLink = remember(link, positionSec) { ShareRules.linkAt(ep, show, positionSec) }
    val stamp = ShareRules.fmt(positionSec)
    val text = "${ep.title} — ${show.name}"

    GlassSheet(title = "分享", onDismiss = vm::closeShare) {
        SheetRow(
            label = "复制单集链接",
            supporting = link.shortForSheet(),
        ) {
            if (copyPlainText(context, "单集链接", link)) {
                Toast.makeText(context, "链接已复制", Toast.LENGTH_SHORT).show()
            }
            vm.closeShare()
        }
        SheetRow(
            label = "复制当前位置（$stamp）",
            supporting = atLink.shortForSheet(),
        ) {
            if (copyPlainText(context, "单集当前位置", atLink)) {
                Toast.makeText(context, "已复制带时间戳的链接", Toast.LENGTH_SHORT).show()
            }
            vm.closeShare()
        }
        SheetRow(
            label = "系统分享",
            supporting = "调起系统分享面板发送单集文字",
        ) {
            shareText(context, text)
            vm.closeShare()
        }
        SheetRow(
            label = "生成分享卡",
            supporting = "封面 + 标题 + 时间戳，生成真实 PNG 图片并调用系统分享",
        ) {
            scope.launch {
                val cover = runCatching { vm.coverRepository.load(show) }.getOrNull()?.asAndroidBitmap()
                val ok = withContext(Dispatchers.Main) {
                    runCatching { ShareCardRenderer.buildAndShare(context, ep, show, positionSec, cover) }
                        .getOrDefault(false)
                }
                if (ok) vm.closeShare() else {
                    Toast.makeText(context, "生成分享卡失败", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}

private fun String.shortForSheet(): String =
    if (length <= 76) this else take(73) + "…"

/** 用原生 Canvas 画 1080×1080 分享卡；不依赖截屏权限，也不伪造数据。 */
internal object ShareCardRenderer {
    private const val W = 1080
    private const val H = 1080

    fun buildAndShare(context: Context, ep: Episode, show: Show, positionSec: Int, cover: Bitmap?): Boolean {
        val bitmap = render(ep, show, positionSec, cover)
        val dir = File(context.cacheDir, "share-cards").apply { mkdirs() }
        val file = File(dir, ShareRules.shareCardFileName(ep.id))
        val saved = file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        bitmap.recycle()
        if (!saved) return false
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "${ep.title} — ${show.name}")
            clipData = android.content.ClipData.newRawUri("分享卡", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching {
            context.startActivity(Intent.createChooser(intent, "分享"))
            true
        }.getOrDefault(false)
    }

    fun render(ep: Episode, show: Show, positionSec: Int, cover: Bitmap?): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val c1 = show.c1.toInt() or 0xFF000000.toInt()
        val c2 = show.c2.toInt() or 0xFF000000.toInt()
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, W.toFloat(), H.toFloat(), c1, c2, Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), bg)

        // 顶部柔和光斑 + 底部暗角，保证白字在任意封面色上都可读。
        c.drawCircle(960f, 90f, 300f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(26, 255, 255, 255) })
        c.drawRect(
            0f, 520f, W.toFloat(), H.toFloat(),
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 520f, 0f, H.toFloat(),
                    Color.argb(0, 0, 0, 0), Color.argb(150, 0, 0, 0), Shader.TileMode.CLAMP,
                )
            },
        )

        // 封面：保持比例居中裁切进圆角方块。
        val coverRect = RectF(72f, 84f, 432f, 444f)
        val clip = Path().apply { addRoundRect(coverRect, 36f, 36f, Path.Direction.CW) }
        c.save()
        c.clipPath(clip)
        if (cover != null) {
            val side = minOf(cover.width, cover.height).toFloat()
            val src = RectF(
                (cover.width - side) / 2f, (cover.height - side) / 2f,
                (cover.width + side) / 2f, (cover.height + side) / 2f,
            )
            c.drawBitmap(cover, android.graphics.Rect(src.left.toInt(), src.top.toInt(), src.right.toInt(), src.bottom.toInt()), coverRect, Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            c.drawColor(Color.argb(90, 0, 0, 0))
            c.drawText(
                show.name.take(1).uppercase(),
                252f, 315f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textSize = 150f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                },
            )
        }
        c.restore()

        val brand = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(200, 255, 255, 255)
            textSize = 30f
            letterSpacing = 0.08f
        }
        c.drawText("MYTRANSCRIPT · 分享卡", 472f, 142f, brand)
        val showPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 50f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        c.drawText(show.name.fit(showPaint, 540f), 472f, 224f, showPaint)
        val sub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(205, 255, 255, 255)
            textSize = 32f
        }
        c.drawText(ep.dateLabel.fit(sub, 540f), 472f, 284f, sub)
        val stampPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 44f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val timeText = ShareRules.fmt(positionSec)
        val chip = RectF(472f, 326f, 472f + stampPaint.measureText(timeText) + 56f, 404f)
        c.drawRoundRect(chip, 39f, 39f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(46, 255, 255, 255) })
        c.drawText(timeText, chip.left + 28f, chip.centerY() - (stampPaint.ascent() + stampPaint.descent()) / 2f, stampPaint)

        // 标题最多三行，按宽度真实断行；不截半个单词。
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 62f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        var y = 590f
        var rest = ep.title.trim()
        var lines = 0
        while (rest.isNotEmpty() && lines < 3) {
            val count = titlePaint.breakText(rest, true, 936f, null).coerceAtLeast(1)
            var cut = count
            if (count < rest.length) {
                val space = rest.lastIndexOf(' ', count - 1)
                if (space > count / 2) cut = space
            }
            var line = rest.substring(0, cut).trimEnd()
            rest = rest.substring(cut).trimStart()
            if (lines == 2 && rest.isNotEmpty()) line = line.trimEnd(' ', '.', ',', '，', '。') + "…"
            c.drawText(line, 72f, y, titlePaint)
            y += 80f
            lines++
            if (lines == 3) break
        }

        val meta = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(190, 255, 255, 255)
            textSize = 34f
        }
        val durText = when {
            ep.durationSec >= 3600 -> "${ep.durationSec / 3600} 小时 ${(ep.durationSec % 3600) / 60} 分"
            ep.durationSec >= 60 -> "${ep.durationSec / 60} 分钟"
            ep.durationSec > 0 -> "${ep.durationSec} 秒"
            else -> ""
        }
        if (durText.isNotEmpty()) c.drawText("单集时长 $durText", 72f, y + 44f, meta)

        val foot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 255, 255, 255)
            textSize = 32f
        }
        c.drawText("${show.name} · ${ShareRules.fmt(positionSec)}", 72f, 1012f, foot)
        val footRight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 255, 255, 255)
            textSize = 32f
            textAlign = Paint.Align.RIGHT
        }
        c.drawText("从 ${ShareRules.fmt(positionSec)} 开始听", 1008f, 1012f, footRight)
        return bmp
    }

    private fun String.fit(paint: Paint, maxWidth: Float): String {
        if (paint.measureText(this) <= maxWidth) return this
        var end = length
        while (end > 1 && paint.measureText(substring(0, end) + "…") > maxWidth) end--
        return substring(0, end).trimEnd() + "…"
    }
}