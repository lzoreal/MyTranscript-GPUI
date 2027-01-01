package com.myt.nshhost

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Native ASR bridge for the Android host.
 *
 * Engine selection (honest, no fabricated results):
 * 1. Vosk via reflection (`org.vosk.Model`/`Recognizer`) when the library is present AND the
 *    old Android model layout `files/vosk/model` is ready (`am/final.mdl` + `conf/model.conf`);
 *    each Vosk `result` phrase becomes a timed segment (word timestamps from Vosk).
 * 2. Android system speech recognizer (API 33+, audio-source extras) preferring the on-device
 *    recognizer (`createOnDeviceSpeechRecognizer`) or offline mode (`EXTRA_PREFER_OFFLINE`).
 *    The system API returns only text (no word/segment timestamps), so the transcript is one
 *    real segment spanning `[0, durationSecs]`; timestamps are coarse but never invented.
 * 3. Otherwise `status` reports `ok:false` with the concrete missing requirement and `start`
 *    fails with `engine_unavailable`.
 *
 * Audio input is decoded to 16 kHz mono WAV via HostMedia (MediaExtractor/MediaCodec) on a
 * worker thread; jobs expose phase/pct/atSecs through poll and can be cancelled.
 */
internal object HostAsr {
    private const val MAX_JOBS = 24
    private val jobs = ConcurrentHashMap<String, AsrJob>()
    private val sequence = AtomicLong(0)
    private val speechBusy = AtomicBoolean(false)

    private data class Detection(val ok: Boolean, val backend: String, val version: String, val reason: String)

    private class AsrJob(
        val jobId: String,
        val model: String,
        val language: String,
        val maxSecs: Double,
    ) {
        var state = "running"
        var phase = "prepare"
        var pct = 0.02
        var atSecs = 0.0
        var durationSecs = 0.0
        val segments = ArrayList<Triple<Double, Double, String>>()
        var errorCode = ""
        var error = ""
        @Volatile var cancelled = false

        fun finish(nextState: String, nextPhase: String, code: String = "", message: String = "") {
            synchronized(this) {
                state = nextState
                phase = nextPhase
                if (nextState == "done") pct = 1.0
                errorCode = code
                error = message
            }
        }

        fun finishError(code: String, message: String) = finish("error", "error", code, message)

        fun finishDone() = finish("done", "done")

        fun snapshot(): Map<String, Any?> = synchronized(this) {
            val segs = segments.map { (t, end, text) ->
                linkedMapOf<String, Any?>("t" to t, "end" to end, "text" to text)
            }
            val map = LinkedHashMap<String, Any?>()
            map["jobId"] = jobId
            map["state"] = state
            map["phase"] = phase
            map["pct"] = pct.coerceIn(0.0, 1.0)
            map["atSecs"] = atSecs.coerceAtLeast(0.0)
            map["durationSecs"] = durationSecs.coerceAtLeast(0.0)
            map["segments"] = segs
            map["errorCode"] = errorCode
            map["error"] = error
            map["model"] = model
            map["language"] = language
            map
        }
    }

    private fun detect(context: Context): Detection {
        val version = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        val modelDir = File(context.filesDir, "vosk/model")
        val modelReady = File(modelDir, "am/final.mdl").isFile && File(modelDir, "conf/model.conf").isFile
        val voskLib = runCatching { Class.forName("org.vosk.Recognizer") }.isSuccess
        if (voskLib && modelReady) {
            return Detection(true, "vosk", version, "")
        }
        val reasons = ArrayList<String>()
        if (voskLib && !modelReady) {
            reasons.add("已检测到 Vosk 引擎但缺少离线模型（files/vosk/model）")
        }
        if (Build.VERSION.SDK_INT >= 33) {
            val onDevice = Build.VERSION.SDK_INT >= 31 &&
                runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
            val available = onDevice ||
                runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)
            if (available) {
                return Detection(true, if (onDevice) "android-speech-ondevice" else "android-speech", version, "")
            }
            reasons.add("系统没有可用的设备端/语音识别服务")
        } else {
            reasons.add("系统语音识别音频输入需要 Android 13+（API 33）")
        }
        if (!voskLib) reasons.add("未内置 Vosk 引擎")
        return Detection(false, "android-speech", version, reasons.joinToString("；"))
    }

    fun status(context: Context): Map<String, Any?> {
        val d = detect(context)
        return linkedMapOf(
            "ok" to d.ok,
            "backend" to d.backend,
            "version" to d.version,
            "reason" to d.reason,
            "platform" to "android",
        )
    }

    fun start(context: Context, map: Map<String, Any?>?): Map<String, Any?> {
        val d = detect(context)
        if (!d.ok) {
            return linkedMapOf(
                "ok" to false,
                "errorCode" to "engine_unavailable",
                "error" to d.reason.ifBlank { "Android 没有可用的本地语音识别引擎" },
            )
        }
        val model = HostJson.string(map, "model", "small.en").ifBlank { "small.en" }
        val language = HostJson.string(map, "language", "en").ifBlank { "en" }
        val maxSecs = HostJson.double(map, "maxSecs", 0.0).let { if (it.isFinite() && it > 0) it else 0.0 }
        val usesSpeech = d.backend != "vosk"
        if (usesSpeech && context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return linkedMapOf(
                "ok" to false,
                "errorCode" to "permission_denied",
                "error" to "系统语音识别需要录音权限（请先请求 microphone 权限）",
            )
        }
        if (usesSpeech && !speechBusy.compareAndSet(false, true)) {
            return linkedMapOf(
                "ok" to false,
                "errorCode" to "engine_busy",
                "error" to "已有系统语音识别任务正在运行",
            )
        }
        pruneJobs()
        val jobId = "asr-${SystemClock.elapsedRealtime()}-${sequence.incrementAndGet()}"
        val job = AsrJob(jobId, model, language, maxSecs)
        jobs[jobId] = job
        val payload = map?.toMutableMap() ?: HashMap()
        try {
            Thread({ runJob(context.applicationContext, job, payload, d) }, "myt-$jobId").apply {
                isDaemon = true
                start()
            }
        } catch (e: Throwable) {
            jobs.remove(jobId)
            if (usesSpeech) speechBusy.set(false)
            return linkedMapOf(
                "ok" to false,
                "errorCode" to "engine_unavailable",
                "error" to "无法启动转写线程：${e.message ?: "未知错误"}",
            )
        }
        return linkedMapOf("ok" to true, "jobId" to jobId)
    }

    fun poll(jobId: String): Map<String, Any?> {
        val job = jobs[jobId]
        if (job == null) {
            return linkedMapOf(
                "jobId" to jobId,
                "state" to "unknown",
                "phase" to "unknown",
                "pct" to 0.0,
                "atSecs" to 0.0,
                "durationSecs" to 0.0,
                "segments" to emptyList<Any?>(),
                "errorCode" to "job_not_found",
                "error" to "转写任务不存在或已过期",
                "model" to "",
                "language" to "",
            )
        }
        return job.snapshot()
    }

    fun cancel(jobId: String): Boolean {
        val job = jobs[jobId] ?: return false
        val running = synchronized(job) { job.state == "running" }
        if (!running) return false
        job.cancelled = true
        return true
    }

    private fun pruneJobs() {
        if (jobs.size < MAX_JOBS) return
        val finished = jobs.values.filter { synchronized(it) { it.state != "running" } }
        finished.take(maxOf(1, jobs.size - MAX_JOBS + 8)).forEach { jobs.remove(it.jobId) }
    }

    private fun runJob(context: Context, job: AsrJob, payload: Map<String, Any?>, d: Detection) {
        var wav: HostMedia.PreparedWav? = null
        try {
            synchronized(job) {
                job.phase = "decode"
                job.pct = 0.08
            }
            val prepared = try {
                HostMedia.prepareWav16k(context, payload)
            } catch (e: HostMedia.MediaHostException) {
                job.finishError(e.code, e.message ?: "音频解码失败")
                return
            } catch (e: Throwable) {
                job.finishError("decode_failed", "音频解码失败：${e.message ?: "未知错误"}")
                return
            }
            wav = prepared
            var duration = prepared.durationSecs
            if (job.maxSecs > 0 && duration > job.maxSecs) {
                duration = HostAsrRules.truncateWav16k(prepared.file, job.maxSecs) ?: duration
            }
            synchronized(job) {
                job.durationSecs = duration
                job.phase = "transcribe"
                job.pct = 0.15
            }
            if (job.cancelled) {
                job.finish("cancelled", "cancelled", "cancelled", "已取消转写")
                return
            }
            if (d.backend == "vosk") {
                runVosk(context, job, prepared.file)
            } else {
                runSystemSpeech(context, job, prepared.file)
            }
        } catch (e: Throwable) {
            job.finishError("transcription_failed", "转写失败：${e.message ?: e.javaClass.simpleName}")
        } finally {
            wav?.file?.let { runCatching { it.delete() } }
            if (d.backend != "vosk") speechBusy.set(false)
        }
    }

    // ---------- Vosk (reflection) ----------

    private fun runVosk(context: Context, job: AsrJob, wavFile: File) {
        val modelDir = File(context.filesDir, "vosk/model")
        var model: Any? = null
        var recognizer: Any? = null
        try {
            val modelCls = Class.forName("org.vosk.Model")
            val recCls = Class.forName("org.vosk.Recognizer")
            model = modelCls.getConstructor(String::class.java).newInstance(modelDir.absolutePath)
            recognizer = recCls.getConstructor(modelCls, Float::class.javaPrimitiveType).newInstance(model, 16000f)
            recCls.getMethod("setWords", Boolean::class.javaPrimitiveType).invoke(recognizer, true)
            val accept = recCls.getMethod("acceptWaveForm", ShortArray::class.java, Int::class.javaPrimitiveType)
            val getResult = recCls.getMethod("getResult")
            val getFinal = recCls.getMethod("getFinalResult")
            val duration = job.durationSecs
            var processedFrames = 0L
            var lastEnd = 0.0
            var pcmBytes = 0L
            FileInputStream(wavFile).use { input ->
                var skipped = 0
                while (skipped < 44) {
                    val n = input.skip((44 - skipped).toLong())
                    if (n <= 0) break
                    skipped += n.toInt()
                }
                val bytes = ByteArray(8192)
                val samples = ShortArray(4096)
                while (true) {
                    if (job.cancelled) {
                        job.finish("cancelled", "cancelled", "cancelled", "已取消转写")
                        return
                    }
                    val read = input.read(bytes)
                    if (read < 0) break
                    val count = read / 2
                    if (count <= 0) continue
                    for (i in 0 until count) {
                        val lo = bytes[2 * i].toInt() and 0xff
                        val hi = bytes[2 * i + 1].toInt()
                        samples[i] = ((hi shl 8) or lo).toShort()
                    }
                    pcmBytes += count * 2L
                    val ended = accept.invoke(recognizer, samples, count) as Boolean
                    processedFrames += count
                    val atSecs = minOf(duration, processedFrames / 16000.0)
                    synchronized(job) {
                        job.atSecs = atSecs
                        if (duration > 0) job.pct = 0.15 + 0.8 * (atSecs / duration)
                    }
                    if (ended) {
                        val json = getResult.invoke(recognizer) as? String
                        val seg = HostAsrRules.parseVoskResult(json, lastEnd, atSecs)
                        if (seg != null) {
                            synchronized(job) { job.segments.add(Triple(seg.startSecs, seg.endSecs, seg.text)) }
                            lastEnd = seg.endSecs
                        }
                    }
                }
            }
            if (pcmBytes <= 0) {
                job.finishError("decode_failed", "音频解码结果为空")
                return
            }
            val finalJson = getFinal.invoke(recognizer) as? String
            HostAsrRules.parseVoskResult(finalJson, lastEnd, duration)?.let { seg ->
                synchronized(job) { job.segments.add(Triple(seg.startSecs, seg.endSecs, seg.text)) }
            }
            if (job.cancelled) {
                job.finish("cancelled", "cancelled", "cancelled", "已取消转写")
                return
            }
            val empty = synchronized(job) { job.segments.isEmpty() }
            if (empty) {
                job.finishError("no_speech", "未识别到语音内容")
                return
            }
            job.finishDone()
        } catch (e: Throwable) {
            val cause = if (e is InvocationTargetException) e.targetException ?: e else e
            job.finishError("engine_unavailable", "Vosk 转写失败：${cause.message ?: cause.javaClass.simpleName}")
        } finally {
            runCatching { recognizer?.let { it.javaClass.getMethod("close").invoke(it) } }
            runCatching { model?.let { it.javaClass.getMethod("close").invoke(it) } }
        }
    }

    // ---------- Android system SpeechRecognizer ----------

    private fun runSystemSpeech(context: Context, job: AsrJob, wavFile: File) {
        val run = SpeechRun(job)
        HostRuntime.postMain { run.start(context, wavFile) }
        val duration = job.durationSecs
        val timeoutMs = (60_000L + (duration * 1500).toLong()).coerceIn(120_000L, 20 * 60_000L)
        val deadline = System.currentTimeMillis() + timeoutMs
        var finished = false
        var timedOut = false
        while (!finished) {
            finished = run.latch.await(100, TimeUnit.MILLISECONDS)
            if (finished) break
            if (job.cancelled) break
            if (System.currentTimeMillis() >= deadline) {
                timedOut = true
                HostRuntime.postMain { run.close() }
                break
            }
        }
        if (job.cancelled) {
            job.finish("cancelled", "cancelled", "cancelled", "已取消转写")
        } else if (timedOut) {
            job.finishError("timeout", "系统语音识别超时")
        } else if (run.errorCode != null) {
            job.finishError(run.errorCode!!, run.errorMessage ?: "系统语音识别失败")
        } else {
            val text = run.resultText?.trim().orEmpty()
            if (text.isEmpty()) {
                job.finishError("no_speech", "未识别到语音内容")
            } else {
                synchronized(job) {
                    job.atSecs = duration
                    job.segments.add(Triple(0.0, duration, text))
                }
                job.finishDone()
            }
        }
        HostRuntime.postMain { run.close() }
    }

    private class SpeechRun(private val job: AsrJob) : RecognitionListener {
        val latch = CountDownLatch(1)
        @Volatile var resultText: String? = null
        @Volatile var errorCode: String? = null
        @Volatile var errorMessage: String? = null
        private var recognizer: SpeechRecognizer? = null
        private var descriptor: ParcelFileDescriptor? = null
        private var closed = false

        fun start(context: Context, wavFile: File) {
            if (closed) {
                latch.countDown()
                return
            }
            try {
                val onDevice = Build.VERSION.SDK_INT >= 31 &&
                    runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
                val rec = if (onDevice) {
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                } else {
                    SpeechRecognizer.createSpeechRecognizer(context)
                }
                if (rec == null) {
                    fail("speech_unavailable", "无法创建系统语音识别器")
                    return
                }
                recognizer = rec
                rec.setRecognitionListener(this)
                val pfd = ParcelFileDescriptor.open(wavFile, ParcelFileDescriptor.MODE_READ_ONLY)
                descriptor = pfd
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, job.language)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pfd)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000)
                }
                rec.startListening(intent)
            } catch (e: Throwable) {
                fail("recognizer_failed", "无法启动系统语音识别：${e.message ?: "未知错误"}")
            }
        }

        private fun fail(code: String, message: String) {
            if (errorCode == null) {
                errorCode = code
                errorMessage = message
            }
            latch.countDown()
        }

        override fun onReadyForSpeech(params: Bundle?) {
            synchronized(job) { job.pct = maxOf(job.pct, 0.5) }
        }

        override fun onBeginningOfSpeech() {
            synchronized(job) { job.pct = maxOf(job.pct, 0.6) }
        }

        override fun onRmsChanged(rmsdB: Float) {}

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            synchronized(job) { job.pct = maxOf(job.pct, 0.8) }
        }

        override fun onError(error: Int) {
            val (code, message) = HostAsrRules.speechError(error)
            fail(code, message)
        }

        override fun onResults(results: Bundle?) {
            val texts = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val text = texts?.firstOrNull()?.trim().orEmpty()
            resultText = text
            if (text.isEmpty()) fail("no_speech", "未识别到语音内容") else latch.countDown()
        }

        override fun onPartialResults(partialResults: Bundle?) {
            synchronized(job) { job.pct = maxOf(job.pct, 0.75) }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}

        fun close() {
            if (closed) return
            closed = true
            runCatching { recognizer?.cancel() }
            runCatching { recognizer?.destroy() }
            recognizer = null
            runCatching { descriptor?.close() }
            descriptor = null
            latch.countDown()
        }
    }
}
