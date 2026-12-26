package io.github.frxdwashere.knowly.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBorder
import io.github.frxdwashere.knowly.core.designsystem.KnowlyMonoTextStyle
import io.github.frxdwashere.knowly.core.designsystem.KnowlyRadius
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.designsystem.wash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Compose rendering for parsed Markdown / LaTeX (see Markdown.kt,
 * Latex.kt). Bound Edition: paper text styles, hairline tables,
 * selection-wash highlights. All sizes are sp-based Material styles so
 * 200% font scale reflows instead of clipping; wide tables/code scroll
 * horizontally rather than truncating.
 */

/**
 * Parsed-node cache for large blocks, process-wide: scrolling a long
 * block out of the LazyColumn disposes it, and without this every
 * scroll-back re-parsed it (behind a blank flash once parsing moved
 * off the main thread). Byte-budgeted via [markdownCacheCostBytes];
 * small blocks never enter it — they parse synchronously below.
 */
private data class MarkdownCacheKey(
    val markdown: String,
    val highlights: List<String>,
)

private class CachedMarkdown(
    val nodes: List<MdNode>,
    val costBytes: Long,
)

private val markdownParseCache = ByteLruCache<MarkdownCacheKey, CachedMarkdown>(
    maxBytes = 2L * 1024 * 1024,
    sizeOf = { it.costBytes },
)

@Composable
fun MarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    highlights: List<String> = emptyList(),
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = LocalKnowlyPalette.current.foreground,
    onOpenUrl: ((String) -> Unit)? = null,
) {
    if (!shouldParseMarkdownOffMain(markdown, highlights)) {
        val nodes = remember(markdown, highlights) {
            parseMarkdown(markdown, highlights)
        }
        MarkdownNodes(nodes, modifier, style, color, onOpenUrl)
        return
    }
    // Large block: parse on Default instead of stalling the frame it
    // scrolls in on. A cache hit renders on the first frame; a miss
    // renders empty for the parse, never the previous block's nodes
    // (the key check — produceState keeps its value across key
    // changes) and never raw Markdown as a placeholder.
    val key = remember(markdown, highlights) {
        MarkdownCacheKey(markdown, highlights)
    }
    val cached = remember(key) { markdownParseCache.get(key)?.nodes }
    val parsed by produceState<Pair<MarkdownCacheKey, List<MdNode>>?>(
        initialValue = cached?.let { key to it },
        key,
    ) {
        if (value?.first != key) {
            // produceState ignores initialValue on a key change, so
            // re-check the cache here before paying for a parse.
            markdownParseCache.get(key)?.let { hit ->
                value = key to hit.nodes
                return@produceState
            }
            val nodes = withContext(Dispatchers.Default) {
                parseMarkdown(markdown, highlights)
            }
            markdownParseCache.put(
                key,
                CachedMarkdown(
                    nodes,
                    markdownCacheCostBytes(markdown, highlights),
                ),
            )
            value = key to nodes
        }
    }
    val nodes = parsed?.takeIf { it.first == key }?.second ?: emptyList()
    MarkdownNodes(nodes, modifier, style, color, onOpenUrl)
}

@Composable
fun MarkdownNodes(
    nodes: List<MdNode>,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = LocalKnowlyPalette.current.foreground,
    onOpenUrl: ((String) -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        // Paragraph rhythm: generous air between ideas; line
        // height itself comes from the body styles (15/25).
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        for (node in nodes) {
            when (node) {
                is MdNode.Heading -> Text(
                    text = annotatedInlines(node.inlines, onOpenUrl),
                    style = when (node.level) {
                        1 -> MaterialTheme.typography.headlineMedium
                        2 -> MaterialTheme.typography.headlineSmall
                        3 -> MaterialTheme.typography.titleLarge
                        else -> MaterialTheme.typography.titleMedium
                    },
                    color = color,
                    modifier = Modifier.semantics { heading() },
                )
                is MdNode.Paragraph -> Text(
                    text = annotatedInlines(node.inlines, onOpenUrl),
                    style = style,
                    color = color,
                )
                is MdNode.ListBlock -> Column(
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                ) {
                    node.items.forEachIndexed { index, item ->
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Spacer(Modifier.width((item.level * 16).dp))
                            Text(
                                text = if (node.ordered) {
                                    "${node.start + index}."
                                } else {
                                    "•"
                                },
                                style = style,
                                color = LocalKnowlyPalette.current.primary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.widthIn(min = 28.dp),
                            )
                            Text(
                                text = annotatedInlines(item.inlines, onOpenUrl),
                                style = style,
                                color = color,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                is MdNode.Quote -> Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .background(
                                LocalKnowlyPalette.current.primary,
                                RoundedCornerShape(percent = 50),
                            ),
                    )
                    Spacer(Modifier.width(KnowlySpacing.Md))
                    MarkdownNodes(
                        nodes = node.children,
                        modifier = Modifier.weight(1f),
                        style = style.copy(fontStyle = FontStyle.Italic),
                        color = LocalKnowlyPalette.current.mutedForeground,
                        onOpenUrl = onOpenUrl,
                    )
                }
                is MdNode.CodeBlock -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            LocalKnowlyPalette.current.surface2,
                            RoundedCornerShape(KnowlyRadius.Md),
                        )
                        .border(
                            KnowlyBorder.Hairline,
                            LocalKnowlyPalette.current.border,
                            RoundedCornerShape(KnowlyRadius.Md),
                        )
                        .horizontalScroll(rememberScrollState())
                        .padding(KnowlySpacing.Md),
                ) {
                    Text(
                        text = node.code,
                        style = KnowlyMonoTextStyle,
                        color = LocalKnowlyPalette.current.foreground,
                    )
                }
                is MdNode.Table -> MarkdownTable(node, style, color, onOpenUrl)
                is MdNode.MathBlock -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            LocalKnowlyPalette.current.surface2.wash(
                                LocalKnowlyPalette.current.surface, 0.5f,
                            ),
                            RoundedCornerShape(KnowlyRadius.Md),
                        )
                        .padding(
                            horizontal = KnowlySpacing.Lg,
                            vertical = KnowlySpacing.Md,
                        )
                        .semantics { contentDescription = node.latex },
                ) {
                    LatexText(
                        latex = node.latex,
                        style = MaterialTheme.typography.titleMedium,
                        color = color,
                    )
                }
                MdNode.Rule -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = KnowlySpacing.Xs)
                        .height(KnowlyBorder.Hairline)
                        .background(LocalKnowlyPalette.current.border),
                )
            }
        }
    }
}

@Composable
private fun MarkdownTable(
    table: MdNode.Table,
    style: TextStyle,
    color: Color,
    onOpenUrl: ((String) -> Unit)?,
) {
    val palette = LocalKnowlyPalette.current
    // One width per column for header + body alike (see
    // markdownTableColumnWidthsDp): content-sized cells put every
    // row's column boundaries at a different x. Horizontal cell
    // padding matches too, so header and body text share an edge.
    val columnWidths = remember(table) {
        markdownTableColumnWidthsDp(table)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(
                KnowlyBorder.Hairline, palette.border,
                RoundedCornerShape(KnowlyRadius.Md),
            )
            .horizontalScroll(rememberScrollState()),
    ) {
        Row(modifier = Modifier.background(palette.surface2)) {
            table.headers.forEachIndexed { column, header ->
                Text(
                    text = annotatedInlines(header, onOpenUrl),
                    style = style,
                    fontWeight = FontWeight.Bold,
                    color = color,
                    modifier = Modifier
                        .width(columnWidths[column].dp)
                        .padding(
                            horizontal = KnowlySpacing.Sm,
                            vertical = KnowlySpacing.Sm,
                        ),
                )
            }
        }
        table.rows.forEach { row ->
            Box(
                Modifier
                    // Table width, not fillMaxWidth: inside the
                    // horizontal scroll that is the viewport, so
                    // the rule ended mid-table once scrolled.
                    .width(columnWidths.sum().dp)
                    .height(KnowlyBorder.Hairline)
                    .background(palette.border),
            )
            Row {
                row.forEachIndexed { column, cell ->
                    Text(
                        text = annotatedInlines(cell, onOpenUrl),
                        style = style,
                        color = color,
                        modifier = Modifier
                            .width(
                                columnWidths.getOrElse(column) { 120 }.dp,
                            )
                            .padding(
                                horizontal = KnowlySpacing.Sm,
                                vertical = KnowlySpacing.Xs,
                            ),
                    )
                }
            }
        }
    }
}

/** Readable LaTeX (super/subscripts raised/lowered, symbols resolved). */
@Composable
fun LatexText(
    latex: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = LocalKnowlyPalette.current.foreground,
) {
    val spans = remember(latex) { latexSpans(latex) }
    val annotated = remember(spans) {
        buildAnnotatedString { appendLatexSpans(spans) }
    }
    Text(
        text = annotated,
        style = style,
        color = color,
        modifier = modifier.semantics { contentDescription = latex },
    )
}

internal fun AnnotatedString.Builder.appendLatexSpans(spans: List<LatexSpan>) {
    for (span in spans) {
        when (span.kind) {
            LatexSpanKind.NORMAL -> append(span.text)
            LatexSpanKind.SUPERSCRIPT -> withStyle(
                SpanStyle(
                    baselineShift = BaselineShift.Superscript,
                    fontSize = 0.75.em,
                ),
            ) { append(span.text) }
            LatexSpanKind.SUBSCRIPT -> withStyle(
                SpanStyle(
                    baselineShift = BaselineShift.Subscript,
                    fontSize = 0.75.em,
                ),
            ) { append(span.text) }
        }
    }
}

@Composable
internal fun annotatedInlines(
    inlines: List<MdInline>,
    onOpenUrl: ((String) -> Unit)?,
): AnnotatedString {
    val palette = LocalKnowlyPalette.current
    val uriHandler = LocalUriHandler.current
    return remember(inlines, palette, onOpenUrl) {
        buildAnnotatedString {
            appendInlines(inlines, palette.primary, palette.selection) { url ->
                if (onOpenUrl != null) {
                    onOpenUrl(url)
                } else {
                    runCatching { uriHandler.openUri(url) }
                }
            }
        }
    }
}

private fun AnnotatedString.Builder.appendInlines(
    inlines: List<MdInline>,
    linkColor: Color,
    highlightColor: Color,
    onOpenUrl: (String) -> Unit,
) {
    for (inline in inlines) {
        when (inline) {
            is MdInline.Text -> append(inline.text)
            is MdInline.Strong -> withStyle(
                SpanStyle(fontWeight = FontWeight.Bold),
            ) { appendInlines(inline.children, linkColor, highlightColor, onOpenUrl) }
            is MdInline.Emphasis -> withStyle(
                SpanStyle(fontStyle = FontStyle.Italic),
            ) { appendInlines(inline.children, linkColor, highlightColor, onOpenUrl) }
            is MdInline.Strikethrough -> withStyle(
                SpanStyle(textDecoration = TextDecoration.LineThrough),
            ) { appendInlines(inline.children, linkColor, highlightColor, onOpenUrl) }
            is MdInline.Highlight -> withStyle(
                SpanStyle(
                    background = highlightColor,
                    fontWeight = FontWeight.SemiBold,
                ),
            ) { appendInlines(inline.children, linkColor, highlightColor, onOpenUrl) }
            is MdInline.Code -> withStyle(
                SpanStyle(fontFamily = FontFamily.Monospace),
            ) { append(inline.text) }
            is MdInline.Link -> withLink(
                LinkAnnotation.Clickable(
                    tag = inline.url,
                    styles = TextLinkStyles(
                        style = SpanStyle(
                            color = linkColor,
                            textDecoration = TextDecoration.Underline,
                        ),
                    ),
                ) { onOpenUrl(inline.url) },
            ) {
                appendInlines(inline.label, linkColor, highlightColor, onOpenUrl)
            }
            is MdInline.Image -> withStyle(
                SpanStyle(fontStyle = FontStyle.Italic),
            ) { append(inline.alt.ifBlank { inline.url }) }
            is MdInline.Math -> appendLatexSpans(latexSpans(inline.latex))
        }
    }
}
