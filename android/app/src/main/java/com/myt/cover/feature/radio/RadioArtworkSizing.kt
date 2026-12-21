package com.myt.cover.feature.radio

/** 电台封面加载的尺寸与内存预算规则（纯 Kotlin，便于 JVM 单测）。 */
internal object RadioArtworkSizing {
    /** 电台封面在列表/播放条的最大显示边长，超过则按 2 的幂下采样。 */
    const val MAX_EDGE_PX = 256

    /** 单张网络封面的输入字节上限，避免异常大图整包读入。 */
    const val MAX_INPUT_BYTES = 2L * 1024 * 1024

    /** 进程级封面位图缓存预算（按 bitmap 字节数淘汰，而不是按张数）。 */
    const val MAX_CACHE_BYTES = 10 * 1024 * 1024

    /** 计算 BitmapFactory 的 inSampleSize（2 的幂），使解码后最长边不超过 [maxEdge]。 */
    fun sampleSize(width: Int, height: Int, maxEdge: Int = MAX_EDGE_PX): Int {
        if (width <= 0 || height <= 0 || maxEdge <= 0) return 1
        var sample = 1
        while (width / sample > maxEdge || height / sample > maxEdge) sample *= 2
        return sample
    }

    /** 按 ARGB_8888 估算解码后的位图字节数。 */
    fun bitmapBytes(width: Int, height: Int): Int =
        if (width <= 0 || height <= 0) 0 else width * height * 4
}