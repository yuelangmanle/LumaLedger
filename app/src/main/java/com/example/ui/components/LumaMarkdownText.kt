package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.LocalLumaColors

enum class MarkdownTableAlign {
    LEFT, CENTER, RIGHT
}

@Immutable
sealed interface MarkdownBlock {
    @Immutable
    data class Heading(val level: Int, val text: String) : MarkdownBlock

    @Immutable
    data class Paragraph(val text: String) : MarkdownBlock

    @Immutable
    data class BulletItem(val indent: Int, val text: String) : MarkdownBlock

    @Immutable
    data class NumberedItem(val indexLabel: String, val text: String) : MarkdownBlock

    @Immutable
    data class Quote(val text: String) : MarkdownBlock

    @Immutable
    data class Table(
        val headers: List<String>,
        val alignments: List<MarkdownTableAlign>,
        val rows: List<List<String>>
    ) : MarkdownBlock

    @Immutable
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock

    @Immutable
    data object Divider : MarkdownBlock
}

/**
 * Pure-Kotlin, streaming-safe Markdown + GFM Table parser.
 * Strips raw heading hashes (`###`), bold/italic markers (`**`, `*`), list markers,
 * horizontal rules (`---`), blockquotes (`>`), fenced code blocks, and renders pipe tables cleanly.
 */
object LumaMarkdownParser {

    private val HEADING_REGEX = Regex("^\\s*(#{1,6})\\s+(.+?)\\s*#*$")
    private val DIVIDER_REGEX = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")
    private val BULLET_REGEX = Regex("^(\\s*)[-*+•]\\s+(.*)$")
    private val NUMBERED_REGEX = Regex("^\\s*(\\d+[.)、])\\s+(.*)$")
    private val TABLE_SEP_CELL_REGEX = Regex("^:?-{2,}:?$")
    private val LINK_REGEX = Regex("\\[([^\\]]+)]\\(([^)]+)\\)")

    // Pure-Kotlin bounded LRU cache (unit-test safe without Android LruCache stub issues)
    private const val MAX_CACHE_ENTRIES = 160
    private val cacheLock = Any()
    private val parseCache = object : LinkedHashMap<String, List<MarkdownBlock>>(MAX_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<MarkdownBlock>>?): Boolean {
            return size > MAX_CACHE_ENTRIES
        }
    }

    fun clearCache() {
        synchronized(cacheLock) { parseCache.clear() }
    }

    fun parse(raw: String): List<MarkdownBlock> {
        if (raw.isBlank()) return emptyList()
        synchronized(cacheLock) {
            parseCache[raw]?.let { return it }
        }
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val blocks = ArrayList<MarkdownBlock>()
        val paraBuf = StringBuilder()

        fun flushParagraph() {
            val content = paraBuf.toString().trim()
            if (content.isNotEmpty()) {
                blocks.add(MarkdownBlock.Paragraph(content))
            }
            paraBuf.setLength(0)
        }

        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            // Blank line closes paragraph
            if (trimmed.isEmpty()) {
                flushParagraph()
                i++
                continue
            }

            // Fenced code block ```
            if (trimmed.startsWith("```")) {
                flushParagraph()
                val lang = trimmed.removePrefix("```").trim()
                val codeLines = ArrayList<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    codeLines.add(lines[i])
                    i++
                }
                if (i < lines.size) i++ // consume closing ```
                blocks.add(MarkdownBlock.CodeBlock(lang, codeLines.joinToString("\n")))
                continue
            }

            // GFM Pipe Table: header row + separator row (e.g. | --- | ---: |)
            if (isPotentialTableRow(trimmed) && i + 1 < lines.size && isTableSeparatorRow(lines[i + 1].trim())) {
                flushParagraph()
                val headers = splitTableRow(trimmed)
                val sepCells = splitTableRow(lines[i + 1].trim())
                val alignments = headers.indices.map { idx ->
                    parseAlignment(sepCells.getOrNull(idx).orEmpty())
                }
                val rows = ArrayList<List<String>>()
                i += 2
                while (i < lines.size) {
                    val rowLine = lines[i].trim()
                    if (rowLine.isEmpty() || !isPotentialTableRow(rowLine)) break
                    if (isTableSeparatorRow(rowLine)) {
                        i++
                        continue
                    }
                    val cells = splitTableRow(rowLine)
                    val normalized = List(headers.size) { col -> cells.getOrNull(col).orEmpty() }
                    rows.add(normalized)
                    i++
                }
                if (headers.isNotEmpty()) {
                    blocks.add(MarkdownBlock.Table(headers, alignments, rows))
                }
                continue
            }

            // Horizontal divider (---, ***, ___)
            if (DIVIDER_REGEX.matches(trimmed)) {
                flushParagraph()
                blocks.add(MarkdownBlock.Divider)
                i++
                continue
            }

            // Heading (# .. ######)
            val headingMatch = HEADING_REGEX.matchEntire(line)
            if (headingMatch != null) {
                flushParagraph()
                val level = headingMatch.groupValues[1].length
                val headingText = headingMatch.groupValues[2].trim()
                blocks.add(MarkdownBlock.Heading(level, headingText))
                i++
                continue
            }

            // Blockquote (> ...)
            if (trimmed.startsWith(">")) {
                flushParagraph()
                val quoteLines = ArrayList<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    quoteLines.add(lines[i].trim().removePrefix(">").trim())
                    i++
                }
                val quoteText = quoteLines.filter { it.isNotEmpty() }.joinToString("\n")
                if (quoteText.isNotEmpty()) {
                    blocks.add(MarkdownBlock.Quote(quoteText))
                }
                continue
            }

            // Bullet list item (- / * / + / •)
            val bulletMatch = BULLET_REGEX.matchEntire(line)
            if (bulletMatch != null) {
                flushParagraph()
                val indentSpaces = bulletMatch.groupValues[1].length
                val indentLevel = (indentSpaces / 2).coerceIn(0, 2)
                blocks.add(MarkdownBlock.BulletItem(indentLevel, bulletMatch.groupValues[2].trim()))
                i++
                continue
            }

            // Numbered list item (1. / 2) / 3、)
            val numberedMatch = NUMBERED_REGEX.matchEntire(line)
            if (numberedMatch != null) {
                flushParagraph()
                blocks.add(
                    MarkdownBlock.NumberedItem(
                        indexLabel = numberedMatch.groupValues[1],
                        text = numberedMatch.groupValues[2].trim()
                    )
                )
                i++
                continue
            }

            // Default: accumulate paragraph lines
            if (paraBuf.isNotEmpty()) paraBuf.append('\n')
            paraBuf.append(trimmed)
            i++
        }

        flushParagraph()
        synchronized(cacheLock) {
            parseCache[raw] = blocks
        }
        return blocks
    }

    private fun isPotentialTableRow(trimmed: String): Boolean {
        if (!trimmed.contains('|')) return false
        val cells = splitTableRow(trimmed)
        return cells.size >= 2
    }

    private fun isTableSeparatorRow(trimmed: String): Boolean {
        if (!trimmed.contains('|') || !trimmed.contains('-')) return false
        val cells = splitTableRow(trimmed)
        if (cells.size < 2) return false
        return cells.all { cell ->
            val clean = cell.replace(" ", "")
            clean.isNotEmpty() && TABLE_SEP_CELL_REGEX.matches(clean)
        }
    }

    private fun splitTableRow(trimmed: String): List<String> {
        val core = trimmed.removePrefix("|").removeSuffix("|")
        return core.split('|').map { it.trim() }
    }

    private fun parseAlignment(sepCell: String): MarkdownTableAlign {
        val clean = sepCell.trim()
        val left = clean.startsWith(":")
        val right = clean.endsWith(":")
        return when {
            left && right -> MarkdownTableAlign.CENTER
            right -> MarkdownTableAlign.RIGHT
            else -> MarkdownTableAlign.LEFT
        }
    }

    /**
     * Parses inline Markdown (`**bold**`, `__bold__`, `*italic*`, `` `code` ``, `~~strike~~`, `[label](url)`)
     * into an [AnnotatedString] with zero leaked raw syntax tokens.
     */
    fun parseInline(
        raw: String,
        boldColor: Color,
        codeTextColor: Color,
        codeBgColor: Color,
        linkColor: Color
    ): AnnotatedString = buildAnnotatedString {
        // Normalize markdown links [text](url) -> text before styling so links never leak brackets
        val text = raw
            .replace(LINK_REGEX, "$1")
            .replace("<br>", "\n", ignoreCase = true)
            .replace("<br/>", "\n", ignoreCase = true)
            .replace("<br />", "\n", ignoreCase = true)

        var idx = 0
        val len = text.length
        while (idx < len) {
            // Escaped punctuation \* \# \_
            if (text[idx] == '\\' && idx + 1 < len && text[idx + 1] in charArrayOf('*', '_', '#', '`', '~', '|')) {
                append(text[idx + 1])
                idx += 2
                continue
            }

            // Inline code `code`
            if (text[idx] == '`') {
                val end = text.indexOf('`', idx + 1)
                if (end > idx + 1) {
                    val startPos = length
                    append(" ${text.substring(idx + 1, end)} ")
                    addStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.5.sp,
                            color = codeTextColor,
                            background = codeBgColor,
                            fontWeight = FontWeight.Medium
                        ),
                        startPos,
                        length
                    )
                    idx = end + 1
                    continue
                }
            }

            // Bold **text** or __text__
            if ((text.startsWith("**", idx) || text.startsWith("__", idx))) {
                val marker = text.substring(idx, idx + 2)
                val end = text.indexOf(marker, idx + 2)
                if (end > idx + 2) {
                    val inner = text.substring(idx + 2, end)
                    val startPos = length
                    append(inner)
                    addStyle(
                        SpanStyle(
                            fontWeight = FontWeight.SemiBold,
                            color = boldColor
                        ),
                        startPos,
                        length
                    )
                    idx = end + 2
                    continue
                } else {
                    // Streaming incomplete ** — hide stray marker cleanly instead of flashing raw **
                    idx += 2
                    continue
                }
            }

            // Strikethrough ~~text~~
            if (text.startsWith("~~", idx)) {
                val end = text.indexOf("~~", idx + 2)
                if (end > idx + 2) {
                    val startPos = length
                    append(text.substring(idx + 2, end))
                    addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), startPos, length)
                    idx = end + 2
                    continue
                }
            }

            // Italic *text* (only when not surrounded by spaces like "3 * 5")
            if (text[idx] == '*' && idx + 1 < len && text[idx + 1] != ' ' && text[idx + 1] != '*') {
                val end = text.indexOf('*', idx + 1)
                if (end > idx + 1 && text[end - 1] != ' ') {
                    val startPos = length
                    append(text.substring(idx + 1, end))
                    addStyle(SpanStyle(fontStyle = FontStyle.Italic), startPos, length)
                    idx = end + 1
                    continue
                }
            }

            // Highlight inline #tag badges lightly
            if (text[idx] == '#' && (idx == 0 || text[idx - 1].isWhitespace())) {
                var end = idx + 1
                while (end < len && !text[end].isWhitespace() && text[end] !in charArrayOf('，', '。', '、', ',', '.', '；', ';', ')', '）')) {
                    end++
                }
                if (end > idx + 1 && end - idx <= 14) {
                    val startPos = length
                    append(text.substring(idx, end))
                    addStyle(SpanStyle(color = linkColor, fontWeight = FontWeight.Medium), startPos, length)
                    idx = end
                    continue
                }
            }

            append(text[idx])
            idx++
        }
    }
}

/**
 * Native Compose Liquid-Glass Markdown + GFM Table Renderer for the AI Financial Advisor.
 */
@Composable
fun LumaMarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    baseTextStyle: TextStyle = MaterialTheme.typography.bodyMedium.copy(
        lineHeight = 22.sp,
        fontFeatureSettings = "tnum"
    ),
    textColor: Color = LocalLumaColors.current.textPrimary
) {
    val luma = LocalLumaColors.current
    val blocks = remember(markdown) { LumaMarkdownParser.parse(markdown) }

    val boldColor = luma.textPrimary
    val codeTextColor = luma.champagne
    val codeBgColor = luma.champagne.copy(alpha = if (luma.isDark) 0.16f else 0.11f)
    val linkColor = luma.champagne

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
            blocks.forEach { block ->
                when (block) {
                    is MarkdownBlock.Heading -> {
                        val headingStyle = when (block.level) {
                            1 -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, lineHeight = 24.sp)
                            2 -> MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, lineHeight = 22.sp)
                            else -> MaterialTheme.typography.labelLarge.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                lineHeight = 20.sp
                            )
                        }
                        val annotated = remember(block.text, boldColor, codeTextColor, codeBgColor, linkColor) {
                            LumaMarkdownParser.parseInline(block.text, boldColor, codeTextColor, codeBgColor, linkColor)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = if (block.level <= 2) 4.dp else 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            if (block.level <= 2) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(if (block.level == 1) 18.dp else 15.dp)
                                        .clip(CircleShape)
                                        .background(luma.champagne)
                                )
                            }
                            Text(
                                text = annotated,
                                style = headingStyle,
                                color = luma.textPrimary
                            )
                        }
                    }

                    is MarkdownBlock.Paragraph -> {
                        val annotated = remember(block.text, boldColor, codeTextColor, codeBgColor, linkColor) {
                            LumaMarkdownParser.parseInline(block.text, boldColor, codeTextColor, codeBgColor, linkColor)
                        }
                        Text(
                            text = annotated,
                            style = baseTextStyle,
                            color = textColor
                        )
                    }

                    is MarkdownBlock.BulletItem -> {
                        val annotated = remember(block.text, boldColor, codeTextColor, codeBgColor, linkColor) {
                            LumaMarkdownParser.parseInline(block.text, boldColor, codeTextColor, codeBgColor, linkColor)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = (block.indent * 14).dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 8.dp)
                                    .size(if (block.indent == 0) 5.5.dp else 4.5.dp)
                                    .clip(CircleShape)
                                    .background(if (block.indent == 0) luma.champagne else luma.textTertiary)
                            )
                            Text(
                                text = annotated,
                                style = baseTextStyle,
                                color = textColor,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    is MarkdownBlock.NumberedItem -> {
                        val annotated = remember(block.text, boldColor, codeTextColor, codeBgColor, linkColor) {
                            LumaMarkdownParser.parseInline(block.text, boldColor, codeTextColor, codeBgColor, linkColor)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Text(
                                text = block.indexLabel,
                                style = baseTextStyle.copy(fontWeight = FontWeight.SemiBold),
                                color = luma.champagne
                            )
                            Text(
                                text = annotated,
                                style = baseTextStyle,
                                color = textColor,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    is MarkdownBlock.Quote -> {
                        val annotated = remember(block.text, boldColor, codeTextColor, codeBgColor, linkColor) {
                            LumaMarkdownParser.parseInline(block.text, boldColor, codeTextColor, codeBgColor, linkColor)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                                .clip(RoundedCornerShape(10.dp))
                                .background(luma.champagne.copy(alpha = if (luma.isDark) 0.11f else 0.08f))
                                .padding(end = 10.dp, top = 8.dp, bottom = 8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .fillMaxHeight()
                                    .clip(CircleShape)
                                    .background(luma.champagne)
                            )
                            Spacer(Modifier.width(9.dp))
                            Text(
                                text = annotated,
                                style = baseTextStyle.copy(fontSize = 13.sp, lineHeight = 20.sp),
                                color = luma.textSecondary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    is MarkdownBlock.Table -> {
                        LumaMarkdownTableCard(
                            table = block,
                            boldColor = boldColor,
                            codeTextColor = codeTextColor,
                            codeBgColor = codeBgColor,
                            linkColor = linkColor
                        )
                    }

                    is MarkdownBlock.CodeBlock -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (luma.isDark) Color(0xFF0D1320) else Color(0xFFF2F4F8))
                                .border(0.65.dp, luma.glassBorderSubtle, RoundedCornerShape(12.dp))
                                .padding(10.dp)
                        ) {
                            if (block.language.isNotBlank()) {
                                Text(
                                    text = block.language.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = luma.textTertiary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.height(4.dp))
                            }
                            Text(
                                text = block.code,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    lineHeight = 18.sp
                                ),
                                color = luma.textPrimary,
                                modifier = Modifier.horizontalScroll(rememberScrollState())
                            )
                        }
                    }

                    MarkdownBlock.Divider -> {
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 2.dp),
                            thickness = 0.75.dp,
                            color = luma.hairline
                        )
                    }
                }
            }
        }
}

@Composable
private fun LumaMarkdownTableCard(
    table: MarkdownBlock.Table,
    boldColor: Color,
    codeTextColor: Color,
    codeBgColor: Color,
    linkColor: Color
) {
    val luma = LocalLumaColors.current
    val hScroll = rememberScrollState()
    val colCount = table.headers.size.coerceAtLeast(1)

    // Estimate balanced column widths from header + cell character length so tables stay crisp & readable
    val colWidthsDp = remember(table) {
        List(colCount) { col ->
            val maxChars = maxOf(
                table.headers.getOrNull(col)?.length ?: 0,
                table.rows.maxOfOrNull { it.getOrNull(col)?.length ?: 0 } ?: 0
            )
            when {
                maxChars <= 4 -> 72.dp
                maxChars <= 8 -> 96.dp
                maxChars <= 14 -> 124.dp
                maxChars <= 22 -> 158.dp
                else -> 196.dp
            }
        }
    }

    val headerBg = luma.champagne.copy(alpha = if (luma.isDark) 0.16f else 0.11f)
    val evenRowBg = if (luma.isDark) Color(0xFF141B29) else Color(0xFFFFFFFF)
    val oddRowBg = if (luma.isDark) Color(0xFF192234) else Color(0xFFF7F8FB)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(evenRowBg)
            .border(0.75.dp, luma.glassBorderSubtle, RoundedCornerShape(14.dp))
    ) {
        // Proportionally expand columns to fill full card width when table is narrower than container
        val availableWidth = (maxWidth - 8.dp).coerceAtLeast(120.dp)
        val rawTotalWidth = remember(colWidthsDp) {
            colWidthsDp.fold(0.dp) { acc, w -> acc + w }.coerceAtLeast(1.dp)
        }
        val finalColWidths = remember(colWidthsDp, availableWidth, rawTotalWidth) {
            if (rawTotalWidth < availableWidth) {
                val scale = availableWidth.value / rawTotalWidth.value
                colWidthsDp.map { (it.value * scale).dp }
            } else {
                colWidthsDp
            }
        }

        Column(modifier = Modifier.horizontalScroll(hScroll)) {
            // Header Row
            Row(
                modifier = Modifier
                    .background(headerBg)
                    .padding(vertical = 9.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                table.headers.forEachIndexed { colIdx, header ->
                    val align = when (table.alignments.getOrNull(colIdx)) {
                        MarkdownTableAlign.CENTER -> TextAlign.Center
                        MarkdownTableAlign.RIGHT -> TextAlign.End
                        else -> TextAlign.Start
                    }
                    val parsed = remember(header, boldColor, codeTextColor, codeBgColor, linkColor) {
                        LumaMarkdownParser.parseInline(header, boldColor, codeTextColor, codeBgColor, linkColor)
                    }
                    Text(
                        text = parsed,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = luma.textPrimary,
                        textAlign = align,
                        modifier = Modifier
                            .widthIn(min = finalColWidths[colIdx], max = finalColWidths[colIdx])
                            .padding(horizontal = 8.dp)
                    )
                }
            }

            HorizontalDivider(thickness = 0.75.dp, color = luma.glassBorderSubtle)

            // Data Rows
            table.rows.forEachIndexed { rowIdx, rowCells ->
                Row(
                    modifier = Modifier
                        .background(if (rowIdx % 2 == 0) evenRowBg else oddRowBg)
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (colIdx in 0 until colCount) {
                        val cellText = rowCells.getOrNull(colIdx).orEmpty()
                        val align = when (table.alignments.getOrNull(colIdx)) {
                            MarkdownTableAlign.CENTER -> TextAlign.Center
                            MarkdownTableAlign.RIGHT -> TextAlign.End
                            else -> TextAlign.Start
                        }
                        val parsed = remember(cellText, boldColor, codeTextColor, codeBgColor, linkColor) {
                            LumaMarkdownParser.parseInline(cellText, boldColor, codeTextColor, codeBgColor, linkColor)
                        }
                        Text(
                            text = parsed,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                fontFeatureSettings = "tnum"
                            ),
                            color = luma.textPrimary,
                            textAlign = align,
                            modifier = Modifier
                                .widthIn(min = finalColWidths[colIdx], max = finalColWidths[colIdx])
                                .padding(horizontal = 8.dp)
                        )
                    }
                }
                if (rowIdx < table.rows.lastIndex) {
                    HorizontalDivider(thickness = 0.5.dp, color = luma.hairline)
                }
            }
        }
    }
}
