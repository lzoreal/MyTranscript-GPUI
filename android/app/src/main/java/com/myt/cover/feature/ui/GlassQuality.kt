package com.myt.cover.feature.ui

import androidx.compose.runtime.staticCompositionLocalOf
import android.os.Build

/**
 * 玻璃材质分级：与设备 GPU 能力挂钩的本地性能偏好，不参与跨端同步。
 * - AUTO：按系统 API 自动选择（33+ 极致 / 31-32 标准 / 更低关闭）
 * - HIGH：真实后景模糊 + 高饱和 + 边缘折射色散 + 完整 AGSL 高光
 * - STANDARD：真实后景模糊 + 高饱和，关闭边缘折射与部分 AGSL 装饰层
 * - OFF：关闭后景采样/着色器，仅保留调用方原有的半透明底色与描边
 */
enum class GlassQuality(
    val key: String,
    val label: String,
    val summary: String,
) {
    AUTO("auto", "自动", "按设备能力自动选择：Android 13+ 极致 / 12 标准 / 更低关闭"),
    HIGH("high", "极致", "后景模糊 + 高饱和 + 边缘折射与色散 + 完整 AGSL 高光纹理"),
    STANDARD("standard", "标准", "后景模糊 + 高饱和，关闭折射与装饰层以省 GPU"),
    OFF("off", "关闭", "关闭后景采样与着色器，仅保留静态半透明底色和描边"),
    ;

    companion object {
        fun fromKey(raw: String?): GlassQuality =
            entries.firstOrNull { it.key == raw } ?: AUTO
    }
}

/** 将用户选择的档位按系统 API 级别收敛为实际生效档位（纯函数，便于单测）。 */
fun resolveGlassQuality(choice: GlassQuality, sdk: Int = Build.VERSION.SDK_INT): GlassQuality {
    if (choice == GlassQuality.OFF || sdk < 31) return GlassQuality.OFF
    if (choice == GlassQuality.STANDARD) return GlassQuality.STANDARD
    return if (sdk >= 33) GlassQuality.HIGH else GlassQuality.STANDARD
}

val LocalGlassQuality = staticCompositionLocalOf { GlassQuality.AUTO }