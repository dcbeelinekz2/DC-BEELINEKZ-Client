package kz.beelinekz.beedc.util

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp
import java.util.Locale

data class BbCodeSegmentLink(
    val start: Int,
    val end: Int,
    val url: String
)

/**
 * Parses DC++ / forum BBCode (`[b]`, `[i]`, `[u]`, `[s]`, `[color=...]`, `[size=...]`, `[code]`, `[quote]`, `[url]`)
 * and plain DC links (`magnet:`, `dchub://`, `adc://`, `adcs://`, `https://`) into a styled [AnnotatedString].
 */
object BbCodeParser {
    private val TagRegex = Regex("\\[(/?)(b|i|u|s|color|size|url|code|quote)(?:=([^\\]]+))?]", RegexOption.IGNORE_CASE)
    private val BareLinkRegex = Regex(
        "(magnet:\\?[^\\s\\]]+|dchub://[^\\s\\]]+|nmdcs?://[^\\s\\]]+|adcs?://[^\\s\\]]+|https?://[^\\s\\]]+)",
        RegexOption.IGNORE_CASE
    )

    private data class OpenTag(
        val name: String,
        val arg: String?,
        val startOffset: Int
    )

    fun parse(
        input: String,
        linkColor: Color,
        quoteBgColor: Color = Color.Transparent,
        codeBgColor: Color = Color.Transparent,
        onLinkClick: ((String) -> Unit)? = null
    ): AnnotatedString {
        val rawResult = parseToRawSpans(input, linkColor, quoteBgColor, codeBgColor)
        if (onLinkClick == null) return rawResult.annotated

        return buildAnnotatedString {
            append(rawResult.annotated)
            rawResult.links.forEach { link ->
                if (link.start < link.end && link.end <= length) {
                    val annotation = LinkAnnotation.Clickable(
                        tag = link.url,
                        styles = TextLinkStyles(
                            style = SpanStyle(
                                color = linkColor,
                                fontWeight = FontWeight.Medium,
                                textDecoration = TextDecoration.Underline
                            )
                        ),
                        linkInteractionListener = { onLinkClick(link.url) }
                    )
                    addLink(annotation, link.start, link.end)
                }
            }
        }
    }

    internal data class ParsedRaw(
        val annotated: AnnotatedString,
        val links: List<BbCodeSegmentLink>
    )

    internal fun parseToRawSpans(
        input: String,
        linkColor: Color,
        quoteBgColor: Color = Color.Transparent,
        codeBgColor: Color = Color.Transparent
    ): ParsedRaw {
        val builder = AnnotatedString.Builder()
        val stack = ArrayDeque<OpenTag>()
        val links = mutableListOf<BbCodeSegmentLink>()

        var cursor = 0
        for (match in TagRegex.findAll(input)) {
            if (match.range.first > cursor) {
                builder.append(input.substring(cursor, match.range.first))
            }
            val isClosing = match.groupValues[1] == "/"
            val name = match.groupValues[2].lowercase(Locale.ROOT)
            val arg = match.groupValues.getOrNull(3)?.trim()?.ifEmpty { null }

            if (!isClosing) {
                stack.addLast(OpenTag(name, arg, builder.length))
            } else {
                val openIdx = stack.indexOfLast { it.name == name }
                if (openIdx >= 0) {
                    val open = stack.removeAt(openIdx)
                    val endOffset = builder.length
                    if (endOffset > open.startOffset) {
                        applyTagStyle(
                            builder = builder,
                            tag = open,
                            endOffset = endOffset,
                            linkColor = linkColor,
                            quoteBgColor = quoteBgColor,
                            codeBgColor = codeBgColor,
                            links = links
                        )
                    }
                }
                // Unmatched closing tags are gracefully ignored
            }
            cursor = match.range.last + 1
        }
        if (cursor < input.length) {
            builder.append(input.substring(cursor))
        }

        // Auto-close any unclosed tags at end of message (common in DC++ chat!)
        while (stack.isNotEmpty()) {
            val open = stack.removeLast()
            val endOffset = builder.length
            if (endOffset > open.startOffset) {
                applyTagStyle(
                    builder = builder,
                    tag = open,
                    endOffset = endOffset,
                    linkColor = linkColor,
                    quoteBgColor = quoteBgColor,
                    codeBgColor = codeBgColor,
                    links = links
                )
            }
        }

        val plainText = builder.toAnnotatedString().text
        // Add bare links that aren't already covered by an explicit [url] tag
        BareLinkRegex.findAll(plainText).forEach { m ->
            val start = m.range.first
            val end = m.range.last + 1
            val overlapsExisting = links.any { !(end <= it.start || start >= it.end) }
            if (!overlapsExisting) {
                links.add(BbCodeSegmentLink(start, end, m.value))
            }
        }

        return ParsedRaw(builder.toAnnotatedString(), links)
    }

    private fun applyTagStyle(
        builder: AnnotatedString.Builder,
        tag: OpenTag,
        endOffset: Int,
        linkColor: Color,
        quoteBgColor: Color,
        codeBgColor: Color,
        links: MutableList<BbCodeSegmentLink>
    ) {
        when (tag.name) {
            "b" -> builder.addStyle(SpanStyle(fontWeight = FontWeight.Bold), tag.startOffset, endOffset)
            "i" -> builder.addStyle(SpanStyle(fontStyle = FontStyle.Italic), tag.startOffset, endOffset)
            "u" -> builder.addStyle(SpanStyle(textDecoration = TextDecoration.Underline), tag.startOffset, endOffset)
            "s" -> builder.addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), tag.startOffset, endOffset)
            "color" -> {
                parseColor(tag.arg)?.let { col ->
                    builder.addStyle(SpanStyle(color = col), tag.startOffset, endOffset)
                }
            }
            "size" -> {
                val rawNum = tag.arg?.filter { it.isDigit() }?.toFloatOrNull()
                if (rawNum != null) {
                    val spSize = when {
                        rawNum <= 7f -> (10f + rawNum * 1.8f).sp // Forum scale 1..7
                        else -> rawNum.coerceIn(10f, 24f).sp
                    }
                    builder.addStyle(SpanStyle(fontSize = spSize), tag.startOffset, endOffset)
                }
            }
            "code" -> {
                builder.addStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = codeBgColor
                    ),
                    tag.startOffset,
                    endOffset
                )
            }
            "quote" -> {
                builder.addStyle(
                    SpanStyle(
                        fontStyle = FontStyle.Italic,
                        background = quoteBgColor
                    ),
                    tag.startOffset,
                    endOffset
                )
            }
            "url" -> {
                val inner = builder.toAnnotatedString().text.substring(tag.startOffset, endOffset).trim()
                val targetUrl = (tag.arg ?: inner).trim()
                if (isAllowedUrl(targetUrl)) {
                    builder.addStyle(
                        SpanStyle(
                            color = linkColor,
                            textDecoration = TextDecoration.Underline,
                            fontWeight = FontWeight.Medium
                        ),
                        tag.startOffset,
                        endOffset
                    )
                    links.add(BbCodeSegmentLink(tag.startOffset, endOffset, targetUrl))
                }
            }
        }
    }

    private fun isAllowedUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.startsWith("magnet:") ||
            lower.startsWith("dchub://") ||
            lower.startsWith("adc://") ||
            lower.startsWith("adcs://")
    }

    private fun parseColor(raw: String?): Color? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().removeSurrounding("\"").removeSurrounding("'").lowercase(Locale.ROOT)
        val named = when (cleaned) {
            "red" -> Color(0xFFEF5350)
            "green" -> Color(0xFF66BB6A)
            "blue" -> Color(0xFF42A5F5)
            "yellow", "gold" -> Color(0xFFFFC800)
            "orange" -> Color(0xFFFFA726)
            "purple", "violet" -> Color(0xFFAB47BC)
            "cyan", "aqua" -> Color(0xFF26C6DA)
            "pink" -> Color(0xFFEC407A)
            "white" -> Color(0xFFF5F5F5)
            "gray", "grey" -> Color(0xFF9E9E9E)
            "black" -> Color(0xFF1A1A1A)
            else -> null
        }
        if (named != null) return named
        if (!cleaned.startsWith("#")) return null
        val hex = cleaned.removePrefix("#")
        return when (hex.length) {
            3 -> {
                val expanded = "${hex[0]}${hex[0]}${hex[1]}${hex[1]}${hex[2]}${hex[2]}"
                expanded.toLongOrNull(16)?.let { Color(0xFF000000L or it) }
            }
            6 -> hex.toLongOrNull(16)?.let { Color(0xFF000000L or it) }
            8 -> hex.toLongOrNull(16)?.let { Color(it) }
            else -> null
        }
    }
}
