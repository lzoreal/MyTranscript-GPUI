package com.myt.cover.theme.expressive

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Build
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer

private data class GlPrimitiveBuffers(
    val positions: FloatBuffer,
    val normals: FloatBuffer,
    val uvs: FloatBuffer,
    val indices: ShortBuffer,
    val indexCount: Int,
    val material: SkinGltfMaterial?,
)

/** Compose → GL 线程的共享状态。 */
internal class SkinModelController(initial: SkinGltfModel) {
    var model: SkinGltfModel = initial
    @Volatile var playing: Boolean = false
    @Volatile var motion: Boolean = false
    @Volatile var rotationX: Float = 0f
    @Volatile var rotationY: Float = 0f
    @Volatile var rotationZ: Float = 0f
    @Volatile var spinX: Float = 0f
    @Volatile var spinY: Float = 0f
    @Volatile var spinZ: Float = 0f
    @Volatile var spinDegPerSec: Float = 0f
    @Volatile var zoom: Float = 1f

    private val lock = Object()
    @Volatile private var renderer: GlThread? = null

    fun attach(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
        detach()
        val thread = GlThread(this, surfaceTexture, width.coerceAtLeast(1), height.coerceAtLeast(1))
        renderer = thread
        thread.start()
    }

    fun resize(width: Int, height: Int) {
        if (width > 0 && height > 0) renderer?.requestResize(width, height)
    }

    fun wake() {
        synchronized(lock) { lock.notifyAll() }
    }

    fun detach() {
        val old = renderer ?: return
        renderer = null
        old.stopRequested = true
        old.wake()
        runCatching { old.join(500L) }
    }
}

private class GlThread(
    private val controller: SkinModelController,
    private val surfaceTexture: SurfaceTexture,
    @Volatile private var width: Int,
    @Volatile private var height: Int,
) : Thread("myt-skin-gl") {
    @Volatile var stopRequested: Boolean = false
    private val lock = Object()
    private val dirty = java.util.concurrent.atomic.AtomicBoolean(true)

    fun wake() {
        dirty.set(true)
        synchronized(lock) { lock.notifyAll() }
    }

    fun requestResize(w: Int, h: Int) {
        width = w
        height = h
        wake()
    }

    override fun run() {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) return
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) return
        var config: EGLConfig? = null
        val configAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, 16,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0)
        if (numConfigs[0] > 0) config = configs[0]
        if (config == null) {
            val fallback = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_NONE,
            )
            EGL14.eglChooseConfig(display, fallback, 0, configs, 0, 1, numConfigs, 0)
            if (numConfigs[0] > 0) config = configs[0]
        }
        if (config == null) {
            EGL14.eglTerminate(display)
            return
        }
        val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        val context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
        if (context == EGL14.EGL_NO_CONTEXT) {
            EGL14.eglTerminate(display)
            return
        }
        surfaceTexture.setDefaultBufferSize(width, height)
        val surface: EGLSurface = runCatching {
            EGL14.eglCreateWindowSurface(display, config, surfaceTexture, intArrayOf(EGL14.EGL_NONE), 0)
        }.getOrNull() ?: run {
            EGL14.eglDestroyContext(display, context)
            EGL14.eglTerminate(display)
            return
        }
        if (surface == EGL14.EGL_NO_SURFACE || !EGL14.eglMakeCurrent(display, surface, surface, context)) {
            runCatching { EGL14.eglDestroySurface(display, surface) }
            EGL14.eglDestroyContext(display, context)
            EGL14.eglTerminate(display)
            return
        }
        var program = 0
        var buffers: List<GlPrimitiveBuffers> = emptyList()
        val textures = ArrayList<Pair<Int, Bitmap>>()
        try {
            program = buildProgram()
            buffers = buildPrimitiveBuffers(controller.model)
            for ((index, prim) in buffers.withIndex()) {
                val texture = prim.material?.texture
                if (texture != null && !texture.isRecycled) {
                    val ids = IntArray(1)
                    GLES20.glGenTextures(1, ids, 0)
                    if (ids[0] != 0) {
                        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
                        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                        runCatching { GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, texture, 0) }
                        textures.add(ids[0] to texture)
                    }
                }
                if (index == 0 || texture == null) Unit
            }
            val textureByMaterial = HashMap<SkinGltfMaterial?, Int>()
            // 材质与纹理一一对应（同一材质共享纹理）；按 buffers 顺序建立索引。
            var textureCursor = 0
            for ((index, prim) in buffers.withIndex()) {
                if (prim.material?.texture != null) {
                    val id = textures.getOrNull(textureCursor)?.first
                    textureCursor += 1
                    if (id != null) textureByMaterial.putIfAbsent(prim.material, id)
                }
            }
            val proj = FloatArray(16)
            val view = FloatArray(16)
            val model = FloatArray(16)
            val mvp = FloatArray(16)
            val modelRot = FloatArray(16)
            val positionHandle = GLES20.glGetAttribLocation(program, "aPos")
            val normalHandle = GLES20.glGetAttribLocation(program, "aNormal")
            val uvHandle = GLES20.glGetAttribLocation(program, "aUv")
            val mvpHandle = GLES20.glGetUniformLocation(program, "uMvp")
            val modelHandle = GLES20.glGetUniformLocation(program, "uModel")
            val colorHandle = GLES20.glGetUniformLocation(program, "uColor")
            val texHandle = GLES20.glGetUniformLocation(program, "uTex")
            val hasTexHandle = GLES20.glGetUniformLocation(program, "uHasTex")

            var lastNanos = System.nanoTime()
            var playSec = 0.0
            while (!stopRequested) {
                val now = System.nanoTime()
                val dt = ((now - lastNanos) / 1_000_000_000.0).coerceIn(0.0, 0.1)
                lastNanos = now
                val active = controller.motion && controller.playing && kotlin.math.abs(controller.spinDegPerSec) > 0.01f
                if (active) {
                    playSec += dt
                    dirty.set(false)
                } else if (!dirty.getAndSet(false)) {
                    // 暂停/静止时阻塞等待状态更新，不空转也不耗电。
                    synchronized(lock) {
                        while (!stopRequested && !dirty.get()) {
                            runCatching { lock.wait(250L) }
                        }
                    }
                    lastNanos = System.nanoTime()
                    continue
                }
                if (stopRequested) break

                val w = width.coerceAtLeast(1)
                val h = height.coerceAtLeast(1)
                GLES20.glViewport(0, 0, w, h)
                GLES20.glClearColor(0f, 0f, 0f, 0f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
                GLES20.glEnable(GLES20.GL_DEPTH_TEST)
                GLES20.glDepthFunc(GLES20.GL_LEQUAL)
                GLES20.glDisable(GLES20.GL_CULL_FACE)
                GLES20.glUseProgram(program)

                Matrix.perspectiveM(proj, 0, 36f, w.toFloat() / h.toFloat(), 0.1f, 20f)
                Matrix.setLookAtM(view, 0, 0f, 0f, 2.25f, 0f, 0f, 0f, 0f, 1f, 0f)
                Matrix.setIdentityM(model, 0)
                val spinAngle = (playSec * controller.spinDegPerSec).toFloat()
                val rx = controller.rotationX + controller.spinX * spinAngle
                val ry = controller.rotationY + controller.spinY * spinAngle
                val rz = controller.rotationZ + controller.spinZ * spinAngle
                if (rx != 0f) Matrix.rotateM(model, 0, rx, 1f, 0f, 0f)
                if (ry != 0f) Matrix.rotateM(model, 0, ry, 0f, 1f, 0f)
                if (rz != 0f) Matrix.rotateM(model, 0, rz, 0f, 0f, 1f)
                val zoom = controller.zoom.coerceIn(0.2f, 4f)
                if (zoom != 1f) Matrix.scaleM(model, 0, zoom, zoom, zoom)
                System.arraycopy(model, 0, modelRot, 0, 16)
                Matrix.multiplyMM(mvp, 0, view, 0, model, 0)
                Matrix.multiplyMM(mvp, 0, proj, 0, mvp, 0)
                GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvp, 0)
                GLES20.glUniformMatrix4fv(modelHandle, 1, false, modelRot, 0)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glUniform1i(texHandle, 0)

                // 不透明先画，再画半透明，减少透明边缘穿插。
                val order = buffers.sortedBy { if (it.material?.alphaMode == "BLEND") 1 else 0 }
                for (prim in order) {
                    val material = prim.material
                    val alphaMode = material?.alphaMode ?: "OPAQUE"
                    val factor = material?.baseColorFactor ?: floatArrayOf(1f, 1f, 1f, 1f)
                    val blend = alphaMode == "BLEND" || factor[3] < 0.999f
                    if (blend) {
                        GLES20.glEnable(GLES20.GL_BLEND)
                        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
                        GLES20.glDepthMask(false)
                    } else {
                        GLES20.glDisable(GLES20.GL_BLEND)
                        GLES20.glDepthMask(true)
                    }
                    val texId = textureByMaterial[material]
                    if (texId != null) {
                        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
                        GLES20.glUniform1f(hasTexHandle, 1f)
                    } else {
                        GLES20.glUniform1f(hasTexHandle, 0f)
                    }
                    GLES20.glUniform4f(colorHandle, factor[0], factor[1], factor[2], factor[3])
                    GLES20.glEnableVertexAttribArray(positionHandle)
                    GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, 0, prim.positions)
                    GLES20.glEnableVertexAttribArray(normalHandle)
                    GLES20.glVertexAttribPointer(normalHandle, 3, GLES20.GL_FLOAT, false, 0, prim.normals)
                    GLES20.glEnableVertexAttribArray(uvHandle)
                    GLES20.glVertexAttribPointer(uvHandle, 2, GLES20.GL_FLOAT, false, 0, prim.uvs)
                    prim.indices.position(0)
                    GLES20.glDrawElements(GLES20.GL_TRIANGLES, prim.indexCount, GLES20.GL_UNSIGNED_SHORT, prim.indices)
                    GLES20.glDisableVertexAttribArray(positionHandle)
                    GLES20.glDisableVertexAttribArray(normalHandle)
                    GLES20.glDisableVertexAttribArray(uvHandle)
                }
                GLES20.glDepthMask(true)
                GLES20.glDisable(GLES20.GL_BLEND)
                EGL14.eglSwapBuffers(display, surface)
                if (active) {
                    synchronized(lock) { runCatching { lock.wait(16L) } }
                }
            }
        } catch (_: Throwable) {
            // GL 渲染失败时静默退出，Compose 侧保持占位/透明，不影响播放器其余控件。
        } finally {
            for ((id, _) in textures) runCatching { GLES20.glDeleteTextures(1, intArrayOf(id), 0) }
            if (program != 0) runCatching { GLES20.glDeleteProgram(program) }
            runCatching { EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT) }
            runCatching { EGL14.eglDestroySurface(display, surface) }
            runCatching { EGL14.eglDestroyContext(display, context) }
            runCatching { EGL14.eglTerminate(display) }
        }
    }

    private fun buildPrimitiveBuffers(model: SkinGltfModel): List<GlPrimitiveBuffers> {
        val out = ArrayList<GlPrimitiveBuffers>()
        for (prim in model.primitives) {
            val vertexCount = prim.positions.size / 3
            if (vertexCount <= 0 || vertexCount > 65535) continue
            val indices = ShortArray(prim.indices.size) { prim.indices[it].coerceIn(0, vertexCount - 1).toShort() }
            out.add(
                GlPrimitiveBuffers(
                    positions = floatBuffer(prim.positions),
                    normals = floatBuffer(prim.normals),
                    uvs = floatBuffer(prim.uvs),
                    indices = shortBuffer(indices),
                    indexCount = indices.size,
                    material = prim.material,
                )
            )
        }
        return out
    }

    private fun floatBuffer(values: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(values)
            position(0)
        }

    private fun shortBuffer(values: ShortArray): ShortBuffer =
        ByteBuffer.allocateDirect(values.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer().apply {
            put(values)
            position(0)
        }

    private fun buildProgram(): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)
        val link = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, link, 0)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        if (link[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(program)
            GLES20.glDeleteProgram(program)
            throw IllegalStateException("link failed: $log")
        }
        return program
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw IllegalStateException("shader compile failed: $log")
        }
        return shader
    }

    companion object {
        private const val VERTEX_SHADER = """
            uniform mat4 uMvp;
            uniform mat4 uModel;
            attribute vec3 aPos;
            attribute vec3 aNormal;
            attribute vec2 aUv;
            varying vec3 vNormal;
            varying vec2 vUv;
            void main() {
                gl_Position = uMvp * vec4(aPos, 1.0);
                vNormal = (uModel * vec4(aNormal, 0.0)).xyz;
                vUv = aUv;
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform vec4 uColor;
            uniform sampler2D uTex;
            uniform float uHasTex;
            varying vec3 vNormal;
            varying vec2 vUv;
            void main() {
                vec4 base = uColor;
                if (uHasTex > 0.5) base *= texture2D(uTex, vUv);
                vec3 n = normalize(vNormal);
                vec3 light = normalize(vec3(-0.35, 0.55, 1.0));
                float diff = max(dot(n, light), 0.0);
                float rim = pow(1.0 - max(n.z, 0.0), 2.0) * 0.18;
                vec3 col = base.rgb * (0.42 + 0.72 * diff) + vec3(0.88, 0.98, 0.93) * rim;
                gl_FragColor = vec4(col, base.a);
            }
        """
    }
}

private fun loadSkinModel(context: Context, source: PlayerSkinSource, ref: String?): SkinGltfModel? {
    val bytes = readSkinAssetBytes(context, source, ref) ?: return null
    return SkinGltfCodec.load(
        bytes = bytes,
        readRelative = { rel -> readSkinAssetBytes(context, source, rel) },
    )
}

@Composable
internal fun SkinModelLayer(
    context: Context,
    source: PlayerSkinSource,
    layer: SkinLayer,
    isPlaying: Boolean,
    motionOn: Boolean,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val model by produceState<SkinGltfModel?>(initialValue = null, source.id, source.themeAssetsDir, layer.asset) {
        value = withContext(Dispatchers.IO) {
            runCatching { loadSkinModel(context, source, layer.asset) }.getOrNull()
        }
    }
    val inspection = LocalInspectionMode.current
    val isRobolectric = isRobolectricRuntime()
    if (model == null || inspection || isRobolectric) {
        // 模型加载中 / 测试环境：显示一个与 3D 唱片同色的占位圆盘，不让页面出现空洞。
        Box(
            modifier
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        0f to p.primary.copy(alpha = 0.88f),
                        0.55f to p.primaryContainer.copy(alpha = 0.85f),
                        1f to p.surfaceHigh.copy(alpha = 0.9f),
                    )
                )
        )
        return
    }
    val controller = remember(model, source.id, layer.id) { SkinModelController(model!!) }
    controller.rotationX = layer.rotationX
    controller.rotationY = layer.rotationY
    controller.rotationZ = layer.rotationZ
    controller.zoom = layer.zoom
    val spin = layer.animations.firstOrNull { it.kind == SkinAnimKind.Spin }
    controller.spinDegPerSec = spin?.degPerSec ?: 0f
    controller.spinX = if (spin?.axis == "x") 1f else 0f
    controller.spinY = if (spin?.axis == "y") 1f else 0f
    controller.spinZ = if (spin == null || spin.axis == "z") 1f else 0f
    controller.playing = isPlaying
    controller.motion = motionOn
    AndroidView(
        factory = { ctx ->
            TextureView(ctx).apply {
                isOpaque = false
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                        controller.attach(st, w, h)
                    }
                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                        controller.resize(w, h)
                    }
                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        controller.detach()
                        return true
                    }
                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                }
            }
        },
        update = { view ->
            controller.playing = isPlaying
            controller.motion = motionOn
            controller.rotationX = layer.rotationX
            controller.rotationY = layer.rotationY
            controller.rotationZ = layer.rotationZ
            controller.zoom = layer.zoom
            controller.spinDegPerSec = spin?.degPerSec ?: 0f
            controller.wake()
            if (view.width > 0 && view.height > 0) controller.resize(view.width, view.height)
        },
        modifier = modifier,
    )
}
