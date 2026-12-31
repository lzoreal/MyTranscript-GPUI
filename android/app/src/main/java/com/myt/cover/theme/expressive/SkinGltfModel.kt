package com.myt.cover.theme.expressive

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * 轻量 glTF 2.0 / GLB 读取器（仅静态网格 + baseColor 贴图）。
 *
 * 支持：单场景节点层级（matrix 或 TRS）、三角形图元、POSITION/NORMAL/TEXCOORD_0/indices、
 * 内嵌或外部 buffer/image（GLB BIN、data URI、相对路径）。动画、蒙皮、Morph 不解析；
 * 旋转等由场景节点的 `animations` 驱动。
 */
class SkinGltfMaterial(
    val baseColorFactor: FloatArray,
    val texture: Bitmap?,
    val alphaMode: String,
    val doubleSided: Boolean,
)

class SkinGltfPrimitive(
    val positions: FloatArray,
    val normals: FloatArray,
    val uvs: FloatArray,
    val indices: IntArray,
    val material: SkinGltfMaterial?,
)

class SkinGltfModel(val primitives: List<SkinGltfPrimitive>)

object SkinGltfCodec {
    private const val MAX_PRIMITIVES = 64
    private const val MAX_VERTICES = 600_000

    fun load(
        bytes: ByteArray,
        readRelative: (String) -> ByteArray? = { null },
        decodeBitmap: (ByteArray) -> Bitmap? = { BitmapFactory.decodeByteArray(it, 0, it.size) },
    ): SkinGltfModel? {
        val parsed = parseContainer(bytes, readRelative) ?: return null
        return parseGltf(parsed.first, parsed.second, readRelative, decodeBitmap)
    }

    private fun parseContainer(bytes: ByteArray, readRelative: (String) -> ByteArray?): Pair<JSONObject, ByteArray?>? {
        if (bytes.size < 12) return null
        val magic = ByteBuffer.wrap(bytes, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
        if (magic == 0x46546C67) { // "glTF"
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            buf.position(4)
            val version = buf.int
            if (version != 2) return null
            buf.int // total length
            var json: JSONObject? = null
            var bin: ByteArray? = null
            while (buf.remaining() >= 8) {
                val len = buf.int
                val type = buf.int
                if (len < 0 || len > buf.remaining()) break
                val chunk = ByteArray(len)
                buf.get(chunk)
                if (type == 0x4E4F534A) { // JSON
                    json = runCatching { JSONObject(String(chunk, Charsets.UTF_8).trim()) }.getOrNull()
                } else if (type == 0x004E4942) { // BIN
                    bin = chunk
                }
            }
            return if (json != null) json to bin else null
        }
        // .gltf JSON with external resources or data URIs
        val json = runCatching { JSONObject(String(bytes, Charsets.UTF_8).trim()) }.getOrNull() ?: return null
        return json to null
    }

    private fun parseGltf(
        root: JSONObject,
        glbBin: ByteArray?,
        readRelative: (String) -> ByteArray?,
        decodeBitmap: (ByteArray) -> Bitmap?,
    ): SkinGltfModel? {
        val buffers = parseBuffers(root, glbBin, readRelative)
        val images = parseImages(root, buffers, readRelative, decodeBitmap)
        val textures = ArrayList<Bitmap?>()
        root.optJSONArray("textures")?.let { arr ->
            for (i in 0 until arr.length()) {
                val src = arr.optJSONObject(i)?.optInt("source", -1) ?: -1
                textures.add(images.getOrNull(src))
            }
        }
        val materials = ArrayList<SkinGltfMaterial>()
        root.optJSONArray("materials")?.let { arr ->
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: run {
                    materials.add(SkinGltfMaterial(floatArrayOf(1f, 1f, 1f, 1f), null, "OPAQUE", false))
                    return@let
                }
                val pbr = m.optJSONObject("pbrMetallicRoughness")
                val factor = pbr?.optJSONArray("baseColorFactor")?.let { readFloatArray(it, 4) }
                    ?: floatArrayOf(1f, 1f, 1f, 1f)
                val texIndex = pbr?.optJSONObject("baseColorTexture")?.optInt("index", -1) ?: -1
                materials.add(
                    SkinGltfMaterial(
                        baseColorFactor = factor,
                        texture = if (texIndex >= 0) textures.getOrNull(texIndex) else null,
                        alphaMode = m.optString("alphaMode", "OPAQUE").uppercase(),
                        doubleSided = m.optBoolean("doubleSided", false),
                    )
                )
            }
        }
        val meshes = ArrayList<JSONArray?>()
        root.optJSONArray("meshes")?.let { arr ->
            for (i in 0 until arr.length()) {
                meshes.add(arr.optJSONObject(i)?.optJSONArray("primitives"))
            }
        }
        val rawPrimitives = ArrayList<Pair<SkinGltfPrimitive, FloatArray>>()
        val nodes = root.optJSONArray("nodes")
        val sceneNodes = root.optJSONArray("scenes")?.optJSONObject(root.optInt("scene", 0))?.optJSONArray("nodes")
        val roots = ArrayList<Int>()
        if (sceneNodes != null) {
            for (i in 0 until sceneNodes.length()) roots.add(sceneNodes.optInt(i, -1))
        } else if (nodes != null) {
            val childSet = HashSet<Int>()
            for (i in 0 until nodes.length()) {
                nodes.optJSONObject(i)?.optJSONArray("children")?.let { c ->
                    for (j in 0 until c.length()) childSet.add(c.optInt(j, -1))
                }
            }
            for (i in 0 until nodes.length()) if (i !in childSet) roots.add(i)
        }
        if (nodes == null || roots.isEmpty()) return null
        var vertexBudget = 0
        fun visit(index: Int, parent: FloatArray, depth: Int) {
            if (depth > 32 || rawPrimitives.size >= MAX_PRIMITIVES) return
            val node = nodes.optJSONObject(index) ?: return
            val local = nodeLocalMatrix(node)
            val world = matMul(parent, local)
            val meshIndex = node.optInt("mesh", -1)
            if (meshIndex in 0 until meshes.size) {
                val prims = meshes[meshIndex]
                if (prims != null) {
                    for (pi in 0 until prims.length()) {
                        if (rawPrimitives.size >= MAX_PRIMITIVES) break
                        val primObj = prims.optJSONObject(pi) ?: continue
                        val prim = readPrimitive(root, primObj, buffers, materials)
                        if (prim != null) {
                            val count = prim.positions.size / 3
                            if (vertexBudget + count > MAX_VERTICES) continue
                            vertexBudget += count
                            rawPrimitives.add(prim to world)
                        }
                    }
                }
            }
            node.optJSONArray("children")?.let { children ->
                for (i in 0 until children.length()) visit(children.optInt(i, -1), world, depth + 1)
            }
        }
        for (r in roots) visit(r, identity(), 0)
        if (rawPrimitives.isEmpty()) return null
        // 应用节点世界矩阵并归一化到半径 0.5 的中心坐标系。
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for ((prim, m) in rawPrimitives) {
            transformAndAccumulate(prim.positions, m, isPoint = true)
            val p = prim.positions
            var i = 0
            while (i < p.size) {
                minX = minOf(minX, p[i]); maxX = maxOf(maxX, p[i])
                minY = minOf(minY, p[i + 1]); maxY = maxOf(maxY, p[i + 1])
                minZ = minOf(minZ, p[i + 2]); maxZ = maxOf(maxZ, p[i + 2])
                i += 3
            }
        }
        val cx = (minX + maxX) * 0.5f
        val cy = (minY + maxY) * 0.5f
        val cz = (minZ + maxZ) * 0.5f
        var radius = 0f
        for ((prim, m) in rawPrimitives) {
            val p = prim.positions
            var i = 0
            while (i < p.size) {
                val dx = p[i] - cx; val dy = p[i + 1] - cy; val dz = p[i + 2] - cz
                radius = maxOf(radius, sqrt(dx * dx + dy * dy + dz * dz))
                i += 3
            }
        }
        val scale = if (radius > 1e-6f) 0.5f / radius else 1f
        val finalPrims = ArrayList<SkinGltfPrimitive>(rawPrimitives.size)
        for ((prim, m) in rawPrimitives) {
            transformAndAccumulate(prim.positions, m, isPoint = true, postCenter = floatArrayOf(cx, cy, cz), postScale = scale)
            if (prim.normals.isNotEmpty()) transformAndAccumulate(prim.normals, m, isPoint = false)
            // 蒙皮/节点变换后仍然缺法线时补一个朝向相机的基础法线。
            val normals = if (prim.normals.isNotEmpty() && prim.normals.size == prim.positions.size) {
                prim.normals
            } else {
                FloatArray(prim.positions.size) { idx -> if (idx % 3 == 2) 1f else 0f }
            }
            finalPrims.add(
                SkinGltfPrimitive(
                    positions = prim.positions,
                    normals = normals,
                    uvs = if (prim.uvs.size == (prim.positions.size / 3) * 2) prim.uvs else FloatArray((prim.positions.size / 3) * 2),
                    indices = prim.indices,
                    material = prim.material,
                )
            )
        }
        return SkinGltfModel(finalPrims)
    }

    private fun parseBuffers(root: JSONObject, glbBin: ByteArray?, readRelative: (String) -> ByteArray?): List<ByteArray?> {
        val out = ArrayList<ByteArray?>()
        root.optJSONArray("buffers")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: run { out.add(null); return@let }
                val uri = o.optString("uri", "")
                val bytes = when {
                    uri.isBlank() -> if (i == 0) glbBin else null
                    uri.startsWith("data:") -> decodeDataUri(uri)
                    else -> readRelative(uri)
                }
                out.add(bytes)
            }
        }
        return out
    }

    private fun parseImages(
        root: JSONObject,
        buffers: List<ByteArray?>,
        readRelative: (String) -> ByteArray?,
        decodeBitmap: (ByteArray) -> Bitmap?,
    ): List<Bitmap?> {
        val out = ArrayList<Bitmap?>()
        root.optJSONArray("images")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: run { out.add(null); return@let }
                val bytes: ByteArray? = if (o.has("bufferView")) {
                    val bv = root.optJSONArray("bufferViews")?.optJSONObject(o.optInt("bufferView", -1))
                    val buf = bv?.optInt("buffer", -1)?.let { buffers.getOrNull(it) }
                    if (bv != null && buf != null) {
                        val off = bv.optInt("byteOffset", 0)
                        val len = bv.optInt("byteLength", 0)
                        if (off >= 0 && len > 0 && off + len <= buf.size) buf.copyOfRange(off, off + len) else null
                    } else null
                } else {
                    val uri = o.optString("uri", "")
                    when {
                        uri.startsWith("data:") -> decodeDataUri(uri)
                        uri.isNotBlank() -> readRelative(uri)
                        else -> null
                    }
                }
                out.add(bytes?.let { runCatching { decodeBitmap(it) }.getOrNull() })
            }
        }
        return out
    }

    private fun readPrimitive(
        root: JSONObject,
        prim: JSONObject,
        buffers: List<ByteArray?>,
        materials: List<SkinGltfMaterial>,
    ): SkinGltfPrimitive? {
        if (prim.optInt("mode", 4) != 4) return null
        val attrs = prim.optJSONObject("attributes") ?: return null
        val posIdx = attrs.optInt("POSITION", -1)
        if (posIdx < 0) return null
        val positions = readAccessor(root, buffers, posIdx, 3)?.first ?: return null
        val normals = attrs.optInt("NORMAL", -1).takeIf { it >= 0 }
            ?.let { readAccessor(root, buffers, it, 3)?.first } ?: FloatArray(0)
        val uvs = attrs.optInt("TEXCOORD_0", -1).takeIf { it >= 0 }
            ?.let { readAccessor(root, buffers, it, 2)?.first } ?: FloatArray(0)
        val idxIdx = prim.optInt("indices", -1)
        val indices = if (idxIdx >= 0) {
            readAccessor(root, buffers, idxIdx, 1)?.first?.let { floats ->
                IntArray(floats.size) { floats[it].toInt() }
            } ?: IntArray(0)
        } else {
            IntArray(positions.size / 3) { it }
        }
        if (indices.isEmpty()) return null
        val matIndex = prim.optInt("material", -1)
        return SkinGltfPrimitive(
            positions = positions,
            normals = normals,
            uvs = uvs,
            indices = indices,
            material = materials.getOrNull(matIndex),
        )
    }

    /** 读取 accessor；返回 (floats, componentCountPerElement)。 */
    private fun readAccessor(root: JSONObject, buffers: List<ByteArray?>, accessorIdx: Int, expectedComps: Int): Pair<FloatArray, Int>? {
        val acc = root.optJSONArray("accessors")?.optJSONObject(accessorIdx) ?: return null
        if (acc.has("sparse")) return null
        val count = acc.optInt("count", 0)
        if (count <= 0) return null
        val compType = acc.optInt("componentType", 0)
        val type = acc.optString("type", "")
        val comps = when (type) {
            "SCALAR" -> 1
            "VEC2" -> 2
            "VEC3" -> 3
            "VEC4" -> 4
            "MAT4" -> 16
            else -> return null
        }
        if (comps != expectedComps) return null
        val normalized = acc.optBoolean("normalized", false)
        val bvIdx = acc.optInt("bufferView", -1)
        if (bvIdx < 0) return Pair(FloatArray(count * comps), comps)
        val bv = root.optJSONArray("bufferViews")?.optJSONObject(bvIdx) ?: return null
        val buf = buffers.getOrNull(bv.optInt("buffer", -1)) ?: return null
        val compSize = when (compType) {
            5120, 5121 -> 1
            5122, 5123 -> 2
            5125, 5126 -> 4
            else -> return null
        }
        val elemSize = compSize * comps
        val stride = bv.optInt("byteStride", 0).takeIf { it > 0 } ?: elemSize
        val base = bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
        if (base < 0 || base + (count - 1) * stride + elemSize > buf.size) return null
        val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
        val out = FloatArray(count * comps)
        var o = 0
        for (i in 0 until count) {
            val elemStart = base + i * stride
            for (c in 0 until comps) {
                val p = elemStart + c * compSize
                val v: Float = when (compType) {
                    5120 -> {
                        val raw = bb.get(p).toInt()
                        if (normalized) (raw / 127f).coerceIn(-1f, 1f) else raw.toFloat()
                    }
                    5121 -> {
                        val raw = bb.get(p).toInt() and 0xFF
                        if (normalized) raw / 255f else raw.toFloat()
                    }
                    5122 -> {
                        val raw = bb.getShort(p).toInt()
                        if (normalized) (raw / 32767f).coerceIn(-1f, 1f) else raw.toFloat()
                    }
                    5123 -> {
                        val raw = bb.getShort(p).toInt() and 0xFFFF
                        if (normalized) raw / 65535f else raw.toFloat()
                    }
                    5125 -> bb.getInt(p).toLong().toFloat()
                    else -> bb.getFloat(p)
                }
                out[o++] = v
            }
        }
        return Pair(out, comps)
    }

    private fun decodeDataUri(uri: String): ByteArray? {
        val comma = uri.indexOf(',')
        if (comma < 0) return null
        val meta = uri.substring(5, comma)
        val data = uri.substring(comma + 1)
        return runCatching {
            if (";base64" in meta) Base64.decode(data, Base64.DEFAULT) else data.toByteArray(Charsets.UTF_8)
        }.getOrNull()
    }

    private fun transformAndAccumulate(
        values: FloatArray,
        m: FloatArray,
        isPoint: Boolean,
        postCenter: FloatArray? = null,
        postScale: Float = 1f,
    ) {
        val step = if (isPoint) 3 else 3
        var i = 0
        while (i + 2 < values.size) {
            val x = values[i]; val y = values[i + 1]; val z = values[i + 2]
            var nx = m[0] * x + m[4] * y + m[8] * z + if (isPoint) m[12] else 0f
            var ny = m[1] * x + m[5] * y + m[9] * z + if (isPoint) m[13] else 0f
            var nz = m[2] * x + m[6] * y + m[10] * z + if (isPoint) m[14] else 0f
            if (isPoint && postCenter != null) {
                nx = (nx - postCenter[0]) * postScale
                ny = (ny - postCenter[1]) * postScale
                nz = (nz - postCenter[2]) * postScale
            } else if (!isPoint) {
                val len = sqrt(nx * nx + ny * ny + nz * nz)
                if (len > 1e-6f) {
                    nx /= len; ny /= len; nz /= len
                }
            }
            values[i] = nx; values[i + 1] = ny; values[i + 2] = nz
            i += step
        }
    }

    private fun readFloatArray(arr: JSONArray, count: Int): FloatArray {
        val out = FloatArray(count) { 1f }
        for (i in 0 until minOf(count, arr.length())) {
            out[i] = (arr.opt(i) as? Number)?.toFloat() ?: out[i]
        }
        return out
    }

    /* ---- 4x4 列主序矩阵（纯 Kotlin，便于 JVM 单测） ---- */

    private fun identity(): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f,
    )

    private fun nodeLocalMatrix(node: JSONObject): FloatArray {
        node.optJSONArray("matrix")?.let { arr ->
            if (arr.length() == 16) return FloatArray(16) { i -> (arr.opt(i) as? Number)?.toFloat() ?: 0f }
        }
        val t = node.optJSONArray("translation")?.let { readFloatArray(it, 3) } ?: floatArrayOf(0f, 0f, 0f)
        val r = node.optJSONArray("rotation")?.let { readFloatArray(it, 4) } ?: floatArrayOf(0f, 0f, 0f, 1f)
        val s = node.optJSONArray("scale")?.let { readFloatArray(it, 3) } ?: floatArrayOf(1f, 1f, 1f)
        val m = quatMatrix(r[0], r[1], r[2], r[3])
        // scale columns
        m[0] *= s[0]; m[1] *= s[0]; m[2] *= s[0]
        m[4] *= s[1]; m[5] *= s[1]; m[6] *= s[1]
        m[8] *= s[2]; m[9] *= s[2]; m[10] *= s[2]
        m[12] = t[0]; m[13] = t[1]; m[14] = t[2]
        return m
    }

    private fun quatMatrix(x: Float, y: Float, z: Float, w: Float): FloatArray {
        val len = sqrt(x * x + y * y + z * z + w * w)
        val qx = if (len > 1e-6f) x / len else 0f
        val qy = if (len > 1e-6f) y / len else 0f
        val qz = if (len > 1e-6f) z / len else 0f
        val qw = if (len > 1e-6f) w / len else 1f
        return floatArrayOf(
            1 - 2 * (qy * qy + qz * qz), 2 * (qx * qy + qz * qw), 2 * (qx * qz - qy * qw), 0f,
            2 * (qx * qy - qz * qw), 1 - 2 * (qx * qx + qz * qz), 2 * (qy * qz + qx * qw), 0f,
            2 * (qx * qz + qy * qw), 2 * (qy * qz - qx * qw), 1 - 2 * (qx * qx + qy * qy), 0f,
            0f, 0f, 0f, 1f,
        )
    }

    private fun matMul(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(16)
        for (c in 0 until 4) {
            for (r in 0 until 4) {
                var sum = 0f
                for (k in 0 until 4) sum += a[k * 4 + r] * b[c * 4 + k]
                out[c * 4 + r] = sum
            }
        }
        return out
    }
}
