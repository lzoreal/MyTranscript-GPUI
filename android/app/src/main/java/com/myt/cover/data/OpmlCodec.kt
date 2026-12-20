package com.myt.cover.data

import com.myt.cover.rust.RustCore
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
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

    fun parse(xml: String): List<OpmlFeed> {
        require(xml.isNotBlank()) { "OPML 文件为空" }
        RustCore.opmlParse(xml)?.let { return it }
        return parseKotlin(xml)
    }

    /** 纯 Kotlin/dom 解析（回退与自检参照）。 */
    internal fun parseKotlin(xml: String): List<OpmlFeed> {
        require(xml.isNotBlank()) { "OPML 文件为空" }
        val factory = DocumentBuilderFactory.newInstance()
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        factory.isExpandEntityReferences = false
        val builder = factory.newDocumentBuilder()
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