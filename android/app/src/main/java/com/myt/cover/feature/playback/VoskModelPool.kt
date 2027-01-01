package com.myt.cover.feature.playback

import org.vosk.Model
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * 进程级 Vosk 模型共享池：
 * 实时识别（单集解码预读 / 电台输出抽头）每次会话都要用同一个只读模型；Model 加载与解包成本高、
 * 且占据大量原生内存，不能随会话反复创建/关闭（快速重开会短暂并存两份模型，低端机有 OOM 风险）。
 * Recognizer 仍按会话独立创建与关闭，Model 常驻到进程结束。
 */
internal object VoskModelPool {
    private val models = ConcurrentHashMap<String, Model>()

    fun acquire(modelDir: File): Model {
        val path = modelDir.absolutePath
        models[path]?.let { return it }
        synchronized(models) {
            models[path]?.let { return it }
            val created = Model(path)
            models[path] = created
            return created
        }
    }

    /** 测试/诊断用：当前已缓存的模型路径数。 */
    fun cachedCount(): Int = models.size
}