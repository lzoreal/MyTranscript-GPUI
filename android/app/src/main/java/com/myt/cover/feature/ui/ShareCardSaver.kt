package com.myt.cover.feature.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import com.myt.cover.data.ShareRules
import java.io.File

/** 分享卡落盘与系统分享出口（P2-4）：把 File/FileProvider/Intent 从 ui/ShareSheet 收口到 feature 层。 */
object ShareCardSaver {
    fun saveAndShare(context: Context, episodeId: String, title: String, showName: String, bitmap: Bitmap): Boolean =
        saveAndSharePng(context, episodeId, title, showName, bitmap)

    /** 任意 PNG 分享卡落盘并调起系统分享（主题预览卡等复用同一出口）。 */
    fun saveAndSharePng(context: Context, key: String, title: String, subtitle: String, bitmap: Bitmap): Boolean {
        val dir = File(context.cacheDir, "share-cards").apply { mkdirs() }
        val file = File(dir, ShareRules.shareCardFileName(key))
        val saved = file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        bitmap.recycle()
        if (!saved) return false
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "$title — $subtitle")
            clipData = ClipData.newRawUri("分享卡", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching {
            context.startActivity(Intent.createChooser(intent, "分享"))
            true
        }.getOrDefault(false)
    }
}