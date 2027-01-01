package com.myt.cover.feature.playback

import com.myt.cover.playback.AudioPcmTap
import com.myt.cover.playback.LiveAsrRules
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * 直播电台的实时识别引擎：不开第二条网络连接，直接从播放器音频输出抽头（[AudioPcmTap]）拿
 * 16 kHz 单声道 PCM，每 5 秒一批喂本机 Vosk。直播流不可预读，所以提前量恒为 0（跟随直播），
 * 行时间戳是「本次会话已识别到的音频秒数」（m:ss），seek 信号不适用。
 */
class AndroidTapLiveAsrEngine(
    private val modelDir: File,
    private val modelReadyCheck: () -> Boolean,
) : LiveAsrEngine {
    private val current = AtomicReference<TapLiveAsrWorker?>(null)

    override fun isModelReady(): Boolean = modelReadyCheck()

    override fun start(request: LiveAsrRequest, listener: LiveAsrListener) {
        val prev = current.getAndSet(null)
        prev?.cancel()
        AudioPcmTap.stop()
        val worker = TapLiveAsrWorker(modelDir, listener, prev?.doneLatch)
        current.set(worker)
        worker.start()
    }

    override fun stop() {
        current.getAndSet(null)?.cancel()
        AudioPcmTap.stop()
    }
}

private class TapLiveAsrWorker(
    private val modelDir: File,
    private val listener: LiveAsrListener,
    private val prevDone: java.util.concurrent.CountDownLatch? = null,
) {
    /** 本会话识别线程退出后才倒计数，保证新旧会话的 Vosk Recognizer 不并存。 */
    val doneLatch = java.util.concurrent.CountDownLatch(1)
    private val cancelled = AtomicBoolean(false)
    private var thread: Thread? = null

    fun start() {
        AudioPcmTap.start()
        thread = Thread({ loop() }, "live-asr-radio").apply {
            isDaemon = true
            start()
        }
    }

    fun cancel() {
        cancelled.set(true)
        thread?.interrupt()
    }

    private fun loop() {
        var recognizer: VoskBatchRecognizer? = null
        try {
            val prev = prevDone
            if (prev != null) {
                runCatching { prev.await(8L, java.util.concurrent.TimeUnit.SECONDS) }
                if (cancelled.get()) return
            }
            recognizer = try {
                VoskBatchRecognizer(modelDir)
            } catch (t: Throwable) {
                if (!cancelled.get()) {
                    AudioPcmTap.stop()
                    listener.onError("模型加载失败：${t.message ?: t.javaClass.simpleName}")
                }
                return
            }
            val batch = ShortArray(LiveAsrRules.CHUNK_SAMPLES)
            var filled = 0
            var batchStartSamples = 0L
            var lastBeat = System.nanoTime() - 1_000_000_000L
            while (!cancelled.get()) {
                // 识别线程落后（模型加载/长尾推理/切台暂停）导致积压超过阈值：丢掉陈旧音频，只保留最近一个批次窗口。
                if (AudioPcmTap.bufferedSamples() > AudioPcmTap.STALE_THRESHOLD_SAMPLES) {
                    AudioPcmTap.dropStale()
                    filled = 0
                }
                val n = AudioPcmTap.read(batch, filled, batch.size - filled)
                if (n > 0) filled += n
                if (filled >= batch.size) {
                    val at = batchStartSamples / TARGET_RATE.toDouble()
                    batchStartSamples += batch.size
                    filled = 0
                    lastBeat = System.nanoTime()
                    if (cancelled.get()) break
                    val rms = LiveAsrRules.rms(batch)
                    if (rms < LiveAsrRules.SILENCE_RMS) {
                        // 静音不送模型，但仍上报心跳（与单集实时识别一致）。
                        listener.onBatch(at, 0.0, "")
                        continue
                    }
                    val texts = try {
                        recognizer.feed(batch)
                    } catch (t: Throwable) {
                        if (!cancelled.get()) {
                            AudioPcmTap.stop()
                            listener.onError(t.message ?: t.javaClass.simpleName)
                        }
                        return
                    }
                    if (cancelled.get()) break
                    if (texts.isEmpty()) {
                        listener.onBatch(at, 0.0, "")
                    } else {
                        texts.forEachIndexed { index, text ->
                            listener.onBatch(if (index == 0) at else at + LiveAsrRules.CHUNK_SEC, 0.0, text)
                        }
                    }
                    continue
                }
                if (n <= 0) {
                    val now = System.nanoTime()
                    if (now - lastBeat >= 400_000_000L) {
                        lastBeat = now
                        if (!cancelled.get()) {
                            listener.onBatch((batchStartSamples + filled) / TARGET_RATE.toDouble(), 0.0, "")
                        }
                    }
                    sleepQuietly(80)
                }
            }
        } catch (_: InterruptedException) {
            // 取消
        } catch (t: Throwable) {
            if (!cancelled.get()) {
                AudioPcmTap.stop()
                listener.onError(t.message ?: t.javaClass.simpleName)
            }
        } finally {
            runCatching { recognizer?.close() }
            doneLatch.countDown()
        }
    }

    private fun sleepQuietly(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
            // 取消时会被 interrupt
        }
    }

    companion object {
        private const val TARGET_RATE = 16_000
    }
}