package com.myt.cover.theme.expressive

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Show notes 富文本片段：普通文字 / 外部链接 / 时间戳。 */
internal sealed interface NoteToken {
    data class Txt(val text: String) : NoteToken
    data class Link(val text: String, val url: String) : NoteToken
    data class Ts(val text: String, val sec: Int) : NoteToken
}

private val TS_RE = Regex("""(?<!\d)(?:(\d{1,2}):)?(\d{1,2}):(\d{2})(?!\d)""")
private val URL_RE = Regex("""https?://[^\s<>"']+""")
private val HREF_RE = Regex("""href\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""", RegexOption.IGNORE_CASE)

/** 00:12 / 1:02:03 → 秒；无法解析返回 -1。 */
internal fun parseNoteClock(text: String): Int {
    val m = TS_RE.matchEntire(text.trim()) ?: return -1
    val h = m.groupValues[1].toIntOrNull() ?: 0
    val min = m.groupValues[2].toIntOrNull() ?: return -1
    val sec = m.groupValues[3].toIntOrNull() ?: return -1
    if (sec > 59 || min > 59) return -1
    return h * 3600 + min * 60 + sec
}

private fun decodeHtmlEntities(text: String): String {
    if ('&' !in text) return text
    val out = StringBuilder(text.length)
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c == '&') {
            val semi = text.indexOf(';', i + 1)
            if (semi in (i + 1)..(i + 12)) {
                val body = text.substring(i + 1, semi)
                val decoded: String? = when {
                    body.equals("amp", true) -> "&"
                    body.equals("lt", true) -> "<"
                    body.equals("gt", true) -> ">"
                    body.equals("quot", true) -> "\""
                    body.equals("apos", true) -> "'"
                    body.equals("nbsp", true) -> " "
                    body.equals("mdash", true) -> "—"
                    body.equals("ndash", true) -> "–"
                    body.equals("hellip", true) -> "…"
                    body.startsWith("#x") || body.startsWith("#X") -> body.substring(2).toIntOrNull(16)?.let { codePointToString(it) }
                    body.startsWith("#") -> body.substring(1).toIntOrNull()?.let { codePointToString(it) }
                    else -> null
                }
                if (decoded != null) {
                    out.append(decoded)
                    i = semi + 1
                    continue
                }
            }
        }
        out.append(c)
        i++
    }
    return out.toString()
}

private fun codePointToString(cp: Int): String? = runCatching { String(Character.toChars(cp)) }.getOrNull()

private fun stripTags(html: String): String {
    val noTags = html.replace(Regex("""<[^>]+>"""), "")
    return decodeHtmlEntities(noTags).trim()
}

private fun pushText(text: String, out: MutableList<NoteToken>) {
    var last = 0
    TS_RE.findAll(text).forEach { m ->
        if (m.range.first > last) pushPlain(text.substring(last, m.range.first), out)
        out.add(NoteToken.Ts(m.value, parseNoteClock(m.value)))
        last = m.range.last + 1
    }
    if (last < text.length) pushPlain(text.substring(last), out)
}

private fun pushPlain(text: String, out: MutableList<NoteToken>) {
    var last = 0
    URL_RE.findAll(text).forEach { m ->
        if (m.range.first > last) out.add(NoteToken.Txt(text.substring(last, m.range.first)))
        out.add(NoteToken.Link(m.value, m.value))
        last = m.range.last + 1
    }
    if (last < text.length) out.add(NoteToken.Txt(text.substring(last)))
}

/** 轻量 Show notes HTML → 富文本 token 序列（段落/列表换行、链接、时间戳）。 */
internal fun parseShowNotes(html: String): List<NoteToken> {
    if (html.isBlank()) return emptyList()
    val cleaned = html.replace(Regex("""<(style|script)[^>]*>[\s\S]*?</\1>""", RegexOption.IGNORE_CASE), "")
    val raw = mutableListOf<NoteToken>()
    var i = 0
    val n = cleaned.length
    val textBuf = StringBuilder()
    fun flushText() {
        if (textBuf.isNotEmpty()) {
            pushText(decodeHtmlEntities(textBuf.toString()), raw)
            textBuf.setLength(0)
        }
    }
    while (i < n) {
        val c = cleaned[i]
        if (c != '<') {
            textBuf.append(c)
            i++
            continue
        }
        val close = cleaned.indexOf('>', i + 1)
        if (close < 0) {
            textBuf.append(cleaned.substring(i))
            break
        }
        val tag = cleaned.substring(i + 1, close).trim()
        val lower = tag.lowercase()
        if (lower.startsWith("a ") || lower == "a") {
            val hrefMatch = HREF_RE.find(tag)
            val href = hrefMatch?.let { it.groupValues[1].ifEmpty { it.groupValues[2].ifEmpty { it.groupValues[3] } } }.orEmpty()
            val endA = cleaned.indexOf("</a>", close + 1, ignoreCase = true)
            val innerHtml = if (endA >= 0) cleaned.substring(close + 1, endA) else ""
            val label = stripTags(innerHtml).replace(Regex("""\s+"""), " ").trim()
            flushText()
            val ts = extractTsFromHref(href) ?: parseNoteClock(label)
            if (label.isNotEmpty()) {
                when {
                    ts >= 0 -> raw.add(NoteToken.Ts(label, ts))
                    href.isNotBlank() && (href.startsWith("http://") || href.startsWith("https://")) -> raw.add(NoteToken.Link(label, href))
                    else -> raw.add(NoteToken.Txt(label))
                }
            }
            i = if (endA >= 0) endA + 4 else close + 1
            continue
        }
        if (lower.startsWith("br") || lower == "/p" || lower == "/div" || lower == "/li" || lower == "li" || lower == "/h1" || lower == "/h2" || lower == "/h3" || lower == "/blockquote") {
            flushText()
            raw.add(NoteToken.Txt("\n"))
        } else if (lower == "/a") {
            flushText()
        }
        i = close + 1
    }
    flushText()
    // 折叠多余空行，首尾去空白。
    val out = mutableListOf<NoteToken>()
    var newlines = 0
    for (tok in raw) {
        if (tok is NoteToken.Txt) {
            var s = tok.text.replace('\u00A0', ' ')
            if (s.isBlank() && s.contains('\n')) s = "\n"
            if (s == "\n") {
                newlines++
                if (newlines <= 2 && out.isNotEmpty()) out.add(NoteToken.Txt("\n"))
                continue
            }
            newlines = 0
            val trimmedStart = if (out.isEmpty()) s.trimStart() else s
            if (trimmedStart.isNotEmpty()) out.add(NoteToken.Txt(trimmedStart))
        } else {
            newlines = 0
            out.add(tok)
        }
    }
    while (out.isNotEmpty() && out.last() is NoteToken.Txt && (out.last() as NoteToken.Txt).text.isBlank()) out.removeAt(out.lastIndex)
    return out
}

private fun extractTsFromHref(href: String): Int? {
    val h = href.trim()
    if (h.isEmpty()) return null
    val low = h.lowercase()
    val idx = low.indexOf("t=")
    if (idx >= 0) {
        val raw = h.substring(idx + 2).substringBefore('&').substringBefore('#')
        val sec = parseNoteClock(raw) ?: raw.toDoubleOrNull()?.toInt()
        if (sec != null && sec >= 0) return sec
    }
    if (low.startsWith("timestamp:")) {
        val raw = h.substringAfter(':')
        val sec = parseNoteClock(raw) ?: raw.toIntOrNull()
        if (sec != null && sec >= 0) return sec
    }
    if (low.startsWith("#") && low.substring(1).toIntOrNull() != null) return low.substring(1).toInt()
    return null
}

/** Show notes 富文本是否可点（链接 / 时间戳）。 */
internal fun noteTokensInteractive(tokens: List<NoteToken>): Boolean = tokens.any { it !is NoteToken.Txt }

/**
 * Show notes 富文本：链接用下划线主色，时间戳主色加粗且点击跳到该章节；默认折叠 6 行。
 * [html] 为空时退回 [fallback] 纯文本。
 */
@Composable
internal fun ExRichShowNotes(
    html: String,
    fallback: String,
    episodeId: String,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
    topPadding: Dp = 8.dp,
) {
    val p = exPalette()
    val uri = LocalUriHandler.current
    val tokens = remember(html) { parseShowNotes(html) }
    val useRich = tokens.isNotEmpty() && noteTokensInteractive(tokens)
    val display = if (useRich) tokens else remember(fallback) { listOf(NoteToken.Txt(fallback)) }
    if (display.isEmpty() || (display.size == 1 && (display[0] as? NoteToken.Txt)?.text.isNullOrBlank())) return
    var expanded by remember(html, fallback) { mutableStateOf(false) }
    var overflow by remember(html, fallback) { mutableStateOf(false) }
    val annotated = remember(display) {
        buildAnnotatedString {
            display.forEach { tok ->
                when (tok) {
                    is NoteToken.Txt -> append(tok.text)
                    is NoteToken.Ts -> {
                        if (tok.sec >= 0 && episodeId.isNotBlank()) {
                            withLink(
                                LinkAnnotation.Clickable(
                                    tag = "ts:${tok.sec}",
                                    linkInteractionListener = { send(ExIntent.PlayChapter(episodeId, tok.sec)) },
                                )
                            ) {
                                withStyle(SpanStyle(color = p.primary, fontWeight = FontWeight.SemiBold)) {
                                    append(tok.text)
                                }
                            }
                        } else append(tok.text)
                    }
                    is NoteToken.Link -> {
                        withLink(
                            LinkAnnotation.Clickable(
                                tag = "url:${tok.url}",
                                linkInteractionListener = { runCatching { uri.openUri(tok.url) } },
                            )
                        ) {
                            withStyle(SpanStyle(color = p.primary, textDecoration = TextDecoration.Underline)) {
                                append(tok.text)
                            }
                        }
                    }
                }
            }
        }
    }
    Column(modifier.padding(top = topPadding)) {
        Text(
            text = annotated,
            color = p.onSurfaceVariant,
            fontSize = 14.5.sp,
            lineHeight = 23.sp,
            fontFamily = ExFontFamily,
            maxLines = if (expanded) Int.MAX_VALUE else 6,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Start,
            onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow },
            modifier = Modifier.fillMaxWidth(),
        )
        val plainLen = display.sumOf {
            when (it) {
                is NoteToken.Txt -> it.text.length
                is NoteToken.Ts -> it.text.length
                is NoteToken.Link -> it.text.length
            }
        }
        // 与旧 ExShowIntro 同口径：除实际布局溢出外，长文本（>200 字）也提供展开入口。
        if (overflow || expanded || plainLen > 200) {
            ExText(
                text = if (expanded) "收起" else "展开",
                size = 13.sp,
                weight = FontWeight.SemiBold,
                color = p.onSurfaceVariant,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .exClick(onClick = { expanded = !expanded }, pressScale = 0.94f)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
            )
        }
    }
}