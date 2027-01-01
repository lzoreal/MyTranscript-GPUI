package com.myt.cover.data

import com.myt.cover.rust.RustCore
import org.w3c.dom.Element
import org.xml.sax.EntityResolver
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import java.io.StringReader
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

data class OpmlFeed(
    val title: String,
    val xmlUrl: String,
    val htmlUrl: String = "",
)

/**
 * OPML 订阅清单的纯 JVM 读写：优先走共享 Rust 内核（`mt_mobile::opml`，轻量标签扫描器），
 * 内核不可用 / 失败时回退 JDK/Android 自带的 DOM 解析器与字符串拼接实现。
 */
object OpmlCodec {
    internal const val MAX_OPML_CHARS = 2_000_000

    private fun requireSize(xml: String) {
        require(xml.isNotBlank()) { "OPML 文件为空" }
        require(xml.length <= MAX_OPML_CHARS) { "OPML 文件过大（超过 $MAX_OPML_CHARS 字符）" }
    }

    fun parse(xml: String): List<OpmlFeed> {
        requireSize(xml)
        RustCore.opmlParse(xml)?.let { return it }
        return parseKotlin(xml)
    }

    private fun requireFeature(factory: DocumentBuilderFactory, name: String, value: Boolean) {
        try {
            factory.setFeature(name, value)
        } catch (t: Throwable) {
            throw IllegalArgumentException("XML 解析器不支持安全特性 $name，已拒绝解析", t)
        }
    }

    /** 纯 Kotlin/dom 解析（回退与自检参照）：DOCTYPE/外部实体/XInclude 全部 fail-closed。 */
    internal fun parseKotlin(xml: String): List<OpmlFeed> {
        requireSize(xml)
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
        factory.isValidating = false
        factory.isExpandEntityReferences = false
        // 安全特性必须全部生效；任一不受支持就拒绝解析，不能静默回退到不安全默认值。
        requireFeature(factory, XMLConstants.FEATURE_SECURE_PROCESSING, true)
        requireFeature(factory, "http://apache.org/xml/features/disallow-doctype-decl", true)
        requireFeature(factory, "http://xml.org/sax/features/external-general-entities", false)
        requireFeature(factory, "http://xml.org/sax/features/external-parameter-entities", false)
        requireFeature(factory, "http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        try {
            factory.isXIncludeAware = false
        } catch (t: Throwable) {
            throw IllegalArgumentException("XML 解析器不支持关闭 XInclude，已拒绝解析", t)
        }
        val builder = factory.newDocumentBuilder()
        builder.setEntityResolver(EntityResolver { _, _ -> throw SAXException("OPML 禁止解析外部实体") })
        val doc = builder.parse(InputSource(StringReader(xml)))
        val nodes = doc.getElementsByTagName("outline")
        val feeds = ArrayList<OpmlFeed>()
        val seen = HashSet<String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            val xmlUrl = el.getAttribute("xmlUrl").trim().ifEmpty { el.getAttribute("xmlurl").trim() }
            if (xmlUrl.isEmpty()) continue
            if (!seen.add(xmlUrl)) continue
            val title = el.getAttribute("title").trim().ifEmpty { el.getAttribute("text").trim() }.ifEmpty { xmlUrl }
            val htmlUrl = el.getAttribute("htmlUrl").trim().ifEmpty { el.getAttribute("htmlurl").trim() }
            feeds.add(OpmlFeed(title, xmlUrl, htmlUrl))
        }
        return feeds
    }

    fun build(title: String, feeds: List<OpmlFeed>): String =
        RustCore.opmlBuild(title, feeds) ?: buildKotlin(title, feeds)

    /** 纯 Kotlin 拼接（回退与自检参照）。 */
    internal fun buildKotlin(title: String, feeds: List<OpmlFeed>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<opml version=\"2.0\">\n")
        sb.append("  <head>\n    <title>").append(escape(title)).append("</title>\n  </head>\n")
        sb.append("  <body>\n")
        feeds.forEach { f ->
            sb.append("    <outline type=\"rss\" text=\"").append(escape(f.title)).append("\"")
            sb.append(" title=\"").append(escape(f.title)).append("\"")
            sb.append(" xmlUrl=\"").append(escape(f.xmlUrl)).append("\"")
            if (f.htmlUrl.isNotBlank()) sb.append(" htmlUrl=\"").append(escape(f.htmlUrl)).append("\"")
            sb.append(" />\n")
        }
        sb.append("  </body>\n</opml>\n")
        return sb.toString()
    }

    private fun escape(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}