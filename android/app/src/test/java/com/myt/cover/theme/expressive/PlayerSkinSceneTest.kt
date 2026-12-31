package com.myt.cover.theme.expressive

import com.myt.cover.theme.store.ThemeStore
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 声明式播放器皮肤：场景解析、内置预设资源、GLB 读取器与主题包自动登记。 */
class PlayerSkinSceneTest {

    private fun assetFile(rel: String): File {
        val candidates = listOf(
            File("src/main/assets/$rel"),
            File("app/src/main/assets/$rel"),
        )
        return candidates.firstOrNull { it.isFile } ?: error("missing test asset $rel")
    }

    @Test
    fun parsesCeladonLayeredPresetWithSpinAndSwing() {
        val raw = assetFile("skins/celadon_turntable/scene.json").readText()
        val scene = PlayerSkinSceneParser.parse(raw)
        assertNotNull(scene)
        scene!!
        assertEquals("青瓷唱机", scene.name)
        assertEquals(SkinLayout.Stage, scene.layout)
        val ids = scene.layers.map { it.id }
        assertTrue(ids.containsAll(listOf("board", "platter", "disc_light", "hub", "tonearm")))
        val platter = scene.layers.first { it.id == "platter" }
        assertEquals(SkinLayerType.Container, platter.type)
        assertTrue(platter.animations.any { it.kind == SkinAnimKind.Spin && it.degPerSec > 0f })
        assertEquals(2, platter.children.size)
        val cover = platter.children.first { it.type == SkinLayerType.Cover }
        assertEquals("circle", cover.coverShape)
        val tonearm = scene.layers.first { it.id == "tonearm" }
        assertTrue(tonearm.fit == "fill")
        val swing = tonearm.animations.first { it.kind == SkinAnimKind.Swing }
        assertTrue(swing.pausedDeg < swing.playingDeg)
        // 所有内置贴图都在 APK assets 里真实存在。
        val refs = mutableListOf<String>()
        fun collect(layer: SkinLayer) {
            layer.asset?.let { refs.add(it) }
            layer.children.forEach(::collect)
        }
        scene.layers.forEach(::collect)
        assertTrue(refs.isNotEmpty())
        for (ref in refs) {
            assertTrue("missing skin asset $ref", assetFile("skins/celadon_turntable/$ref").length() > 0L)
        }
    }

    @Test
    fun parses3dPresetAndGlbModel() {
        val raw = assetFile("skins/vinyl_3d/scene.json").readText()
        val scene = PlayerSkinSceneParser.parse(raw)!!
        val model = scene.layers.first { it.type == SkinLayerType.Model }
        assertEquals("vinyl3d.glb", model.asset)
        assertEquals(28f, model.animations.first { it.kind == SkinAnimKind.Spin }.degPerSec)
        val glb = assetFile("skins/vinyl_3d/${model.asset}").readBytes()
        assertTrue(glb.size > 1000)
        val parsed = SkinGltfCodec.load(glb, decodeBitmap = { null })
        assertNotNull(parsed)
        parsed!!
        assertTrue(parsed.primitives.isNotEmpty())
        val prim = parsed.primitives.first()
        assertTrue(prim.positions.size >= 3 * 3)
        assertEquals(prim.positions.size, prim.normals.size)
        assertEquals(prim.positions.size / 3 * 2, prim.uvs.size)
        assertTrue(prim.indices.size % 3 == 0)
        assertTrue(prim.indices.all { it >= 0 && it < prim.positions.size / 3 })
        assertTrue(prim.material != null)
        assertEquals(1f, prim.material!!.baseColorFactor[3])
        // 归一化后所有顶点应落在半径 0.5 的包围球内。
        var maxR2 = 0f
        var i = 0
        while (i < prim.positions.size) {
            val x = prim.positions[i]; val y = prim.positions[i + 1]; val z = prim.positions[i + 2]
            maxR2 = maxOf(maxR2, x * x + y * y + z * z)
            i += 3
        }
        assertTrue("maxR2=$maxR2", maxR2 in 0.20f..0.26f)
    }

    @Test
    fun parserClampsAndSkipsInvalidLayers() {
        val raw = """
            {
              "schema": 1,
              "name": "dirty",
              "layout": "full",
              "background": "#102030",
              "layers": [
                { "id": "bad", "type": "script" },
                { "id": "rect", "type": "shape", "x": 9, "y": -9, "w": 5, "h": 5, "alpha": 3,
                  "shape": "circle", "fill": "accent", "gradient": ["#000000", "#ffffff"] },
                { "id": "txt", "type": "text", "binding": "title", "font_size": 99, "font_weight": 2000, "max_lines": 99 },
                { "id": "box", "type": "container", "w": 0.5, "h": 0.5, "children": [
                  { "id": "child", "type": "cover", "shape": "rounded" }
                ], "animations": [
                  { "kind": "nope" }, { "kind": "spin", "deg_per_sec": 99999 }
                ] }
              ]
            }
        """.trimIndent()
        val scene = PlayerSkinSceneParser.parse(raw)!!
        assertEquals(SkinLayout.Full, scene.layout)
        assertEquals(3, scene.layers.size)
        val rect = scene.layers.first { it.id == "rect" }
        assertEquals(4f, rect.x)
        assertEquals(-4f, rect.y)
        assertEquals(1f, rect.alpha)
        assertEquals(SkinShapeKind.Circle, rect.shape)
        assertEquals(2, rect.gradient.size)
        val txt = scene.layers.first { it.id == "txt" }
        assertEquals(0.5f, txt.fontSize)
        assertEquals(900, txt.fontWeight)
        assertEquals(8, txt.maxLines)
        val box = scene.layers.first { it.id == "box" }
        assertEquals(720f, box.animations.single().degPerSec)
        assertEquals("rounded", box.children.single().coverShape)
    }

    @Test
    fun invalidSchemaOrEmptyLayersRejected() {
        assertEquals(null, PlayerSkinSceneParser.parse("{}"))
        assertEquals(null, PlayerSkinSceneParser.parse("{ not json"))
        assertEquals(
            null,
            PlayerSkinSceneParser.parse("""{"schema":2,"layers":[{"id":"a","type":"image","asset":"a.png"}]}"""),
        )
    }

    @Test
    fun registerUndeclaredSkinAssetsAddsFilesUnderSkinFolder() {
        val themeJson = """
            {"schema":2,"id":"skin-theme","name":"Skin Theme",
             "light":{"bg":"#ffffff","panel":"#f2f2f2","ink":"#111111","accent":"#2255cc"},
             "dark":{"bg":"#101010","panel":"#1c1c1c","ink":"#f5f5f5","accent":"#77aaff"},
             "assets":[{"id":"bg","kind":"image","path":"bg.png","bytes":2,"sha256":"abc"}]}
        """.trimIndent()
        val files = mapOf(
            "assets/skin/scene.json" to """{"schema":1,"layers":[]}""".toByteArray(),
            "assets/skin/disc.png" to byteArrayOf(1, 2, 3, 4),
            "assets/other.txt" to "ignored".toByteArray(),
        )
        val out = ThemeStore.registerUndeclaredSkinAssets(themeJson, files)
        val root = JSONObject(out)
        val assets = root.getJSONArray("assets")
        assertEquals(3, assets.length())
        val paths = (0 until assets.length()).map { assets.getJSONObject(it).getString("path") }.toSet()
        assertTrue(paths.containsAll(setOf("bg.png", "skin/scene.json", "skin/disc.png")))
        assertTrue(!paths.contains("other.txt"))
        val sceneAsset = (0 until assets.length()).map { assets.getJSONObject(it) }
            .first { it.getString("path") == "skin/scene.json" }
        assertEquals("image", sceneAsset.getString("kind"))
        assertEquals("""{"schema":1,"layers":[]}""".length, sceneAsset.getInt("bytes"))
        assertTrue(sceneAsset.getString("sha256").length == 64)
        // 再次登记不应重复追加。
        val out2 = ThemeStore.registerUndeclaredSkinAssets(out, files)
        assertEquals(3, JSONObject(out2).getJSONArray("assets").length())
    }
}
