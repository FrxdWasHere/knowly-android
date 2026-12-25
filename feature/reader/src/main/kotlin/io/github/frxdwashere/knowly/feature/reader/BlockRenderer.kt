package io.github.frxdwashere.knowly.feature.reader

import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBanner
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBorder
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEyebrow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcon
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIconButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyMonoTextStyle
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyRadius
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySkeleton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.designsystem.wash
import io.github.frxdwashere.knowly.core.model.BlockType
import io.github.frxdwashere.knowly.core.model.CalloutTone
import io.github.frxdwashere.knowly.core.model.ContentBlock
import io.github.frxdwashere.knowly.core.model.ContentBlockData
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Renderer for all 17 structured block types plus the unknown/future
 * fallback. Unknown blocks are labelled with their wire type and their
 * raw payload stays viewable and preserved (export re-emits it from the
 * data layer); damaged/empty blocks get an honest note, never invented
 * content. Bound Edition cards/eyebrows throughout; every interactive
 * element is a real button/chip with a 48dp target.
 */

data class BlockRenderContext(
    val questionFor: (QuestionId) -> Question?,
    val onCheckpointAnswered: (Question, Boolean) -> Unit,
    val onOpenDeck: (String) -> Unit,
    /** Base seed for checkpoint presentation shuffles in this reader. */
    val seedBase: Int = 0,
    /**
     * Exam-grade checkpoint question preserved from web (20 types
     * beyond the nine deck types), by question id. When present it
     * sits inline through the Proper Exam input/grading.
     */
    val examQuestionFor: (String) -> ExamQuestion? = { null },
    /** Earned fraction 0-1 for an exam-grade checkpoint answer. */
    val onExamCheckpointAnswered: (ExamQuestion, Double) -> Unit =
        { _, _ -> },
)

@Composable
fun ContentBlockView(
    block: ContentBlock,
    context: BlockRenderContext,
    modifier: Modifier = Modifier,
    bookmarked: Boolean = false,
    onToggleBookmark: (() -> Unit)? = null,
) {
    Row(modifier = modifier.fillMaxWidth()) {
        Box(modifier = Modifier.weight(1f)) {
            BlockBody(block, context)
        }
        if (onToggleBookmark != null) {
            KnowlyIconButton(
                icon = KnowlyIcons.Bookmark,
                contentDescription = stringResource(
                    if (bookmarked) {
                        R.string.reader_bookmark_remove
                    } else {
                        R.string.reader_bookmark_add
                    },
                ),
                onClick = onToggleBookmark,
                tint = if (bookmarked) {
                    LocalKnowlyPalette.current.primary
                } else {
                    LocalKnowlyPalette.current.mutedForeground
                },
            )
        }
    }
}

@Composable
private fun BlockBody(block: ContentBlock, context: BlockRenderContext) {
    if (!block.hasDisplayableContent()) {
        EmptyBlockNote(block)
        return
    }
    when (block.type) {
        null -> UnknownBlockView(block)
        BlockType.MARKDOWN -> Column(
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        ) {
            block.title?.takeIf { it.isNotBlank() }?.let { BlockTitle(it) }
            MarkdownText(
                markdown = block.markdown.orEmpty(),
                highlights = block.highlightedText,
            )
        }
        BlockType.CALLOUT -> CalloutBlock(block)
        BlockType.EXAMPLE -> KnowlyCard(
            variant = KnowlyCardVariant.Quiet,
            contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
        ) {
            KnowlyEyebrow(
                text = block.title?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.reader_example_heading),
            )
            Spacer(Modifier.height(KnowlySpacing.Sm))
            MarkdownText(
                markdown = block.markdown.orEmpty(),
                highlights = block.highlightedText,
            )
        }
        BlockType.IMAGE -> ImageBlock(block)
        BlockType.CHECKPOINT -> CheckpointBlock(block, context)
        BlockType.DIVIDER -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = KnowlySpacing.Xs)
                .height(KnowlyBorder.Hairline)
                .background(LocalKnowlyPalette.current.border)
                .clearAndSetSemantics { },
        )
        BlockType.ACTIVITY -> ActivityBlock(block, context)
        BlockType.TIMELINE -> structured(block) { data ->
            if (data is ContentBlockData.Timeline) {
                TimelineBlock(block, data)
            } else {
                UnknownBlockView(block)
            }
        }
        BlockType.WORKED_PROBLEM -> structured(block) { data ->
            if (data is ContentBlockData.WorkedProblem) {
                WorkedProblemBlock(block, data)
            } else {
                UnknownBlockView(block)
            }
        }
        BlockType.COMPARISON_TABLE -> structured(block) { data ->
            if (data is ContentBlockData.ComparisonTable) {
                ComparisonTableBlock(block, data)
            } else {
                UnknownBlockView(block)
            }
        }
        BlockType.FLOWCHART -> structured(block) { data ->
            if (data is ContentBlockData.Flowchart) {
                FlowchartBlock(block, data)
            } else {
                UnknownBlockView(block)
            }
        }
        BlockType.CHART -> structured(block) { data ->
            if (data is ContentBlockData.Chart) {
                ChartBlock(block, data)
            } else {
                UnknownBlockView(block)
            }
        }
        BlockType.READING_PASSAGE -> structured(block) { data ->
            if (data is ContentBlockData.ReadingPassage) {
                ReadingPassageBlock(block, data)
            } else {
                UnknownBlockView(block)
            }
        }
        BlockType.VOCABULARY -> structured(block) { data ->
            if (data is ContentBlockData.Vocabulary) {
                VocabularyBlock(block, data)
            } else {
                UnknownBlockView(block)
            }
        }
        BlockType.FORMULA -> structured(block) { data ->
            if (data is ContentBlockData.Formula) {
                FormulaBlock(block, data)
            } else {
                UnknownBlockView(block)
            }
        }
        BlockType.MIND_MAP -> structured(block) { data ->
            if (data is ContentBlockData.MindMap) {
                MindMapBlock(block, data)
            } else {
                UnknownBlockView(block)
            }
        }
        BlockType.SCENARIO -> structured(block) { data ->
            if (data is ContentBlockData.Scenario) {
                ScenarioBlock(block, data)
            } else {
                UnknownBlockView(block)
            }
        }
    }
}

@Composable
private fun structured(
    block: ContentBlock,
    content: @Composable (ContentBlockData) -> Unit,
) {
    val data = block.data
    if (data == null || data is ContentBlockData.Unknown) {
        UnknownBlockView(block)
    } else {
        content(data)
    }
}

@Composable
private fun BlockTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun BlockHeading(
    block: ContentBlock,
    fallbackRes: Int,
) {
    KnowlyEyebrow(
        text = block.title?.takeIf { it.isNotBlank() }
            ?: stringResource(fallbackRes),
    )
}

@Composable
private fun EmptyBlockNote(block: ContentBlock) {
    KnowlyBanner(
        title = stringResource(
            R.string.reader_unknown_block_title,
            block.typeName.ifBlank { "?" },
        ),
        body = stringResource(R.string.reader_empty_block),
        status = KnowlyStatus.Warning,
    )
}

/** Labelled fallback: wire type + explanation + raw payload on demand. */
@Composable
fun UnknownBlockView(block: ContentBlock, modifier: Modifier = Modifier) {
    var showRaw by remember(block.id) { mutableStateOf(false) }
    val raw = (block.data as? ContentBlockData.Unknown)?.rawJson
        ?: listOfNotNull(
            block.title?.let { "title: $it" },
            block.markdown?.let { "markdown: $it" },
            block.url?.let { "url: $it" },
            block.questionId?.let { "questionId: ${it.value}" },
            block.deckId?.let { "deckId: ${it.value}" },
        ).joinToString("\n")
    KnowlyCard(modifier = modifier, variant = KnowlyCardVariant.Outline) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            KnowlyIcon(
                icon = KnowlyIcons.TriangleAlert,
                tint = LocalKnowlyPalette.current.warning,
            )
            Spacer(Modifier.width(KnowlySpacing.Xs))
            Text(
                text = stringResource(
                    R.string.reader_unknown_block_title,
                    block.typeName.ifBlank { "unknown" },
                ),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() },
            )
        }
        Spacer(Modifier.height(KnowlySpacing.Sm))
        Text(
            text = stringResource(R.string.reader_unknown_block_body),
            style = MaterialTheme.typography.bodyMedium,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
        if (raw.isNotBlank()) {
            Spacer(Modifier.height(KnowlySpacing.Sm))
            KnowlyButton(
                text = stringResource(
                    if (showRaw) {
                        R.string.reader_hide_raw
                    } else {
                        R.string.reader_show_raw
                    },
                ),
                variant = KnowlyButtonVariant.Ghost,
                onClick = { showRaw = !showRaw },
            )
            if (showRaw) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            LocalKnowlyPalette.current.surface2,
                            RoundedCornerShape(KnowlyRadius.Md),
                        )
                        .horizontalScroll(rememberScrollState())
                        .padding(KnowlySpacing.Sm),
                ) {
                    Text(text = raw, style = KnowlyMonoTextStyle)
                }
            }
        }
    }
}

@Composable
private fun CalloutBlock(block: ContentBlock) {
    val palette = LocalKnowlyPalette.current
    // containerFill: a resting callout painted with a dark
    // *Container field is a static surface-hover grey box and every
    // tone reads identical; the accent wash keeps the tone.
    val (container, onContainer, icon, labelRes) = when (block.tone) {
        CalloutTone.TIP -> CalloutStyle(
            palette.containerFill(palette.success, palette.successContainer),
            palette.onSuccessContainer,
            KnowlyIcons.Sparkles, R.string.reader_callout_tip,
        )
        CalloutTone.WARNING -> CalloutStyle(
            palette.containerFill(palette.warning, palette.warningContainer),
            palette.onWarningContainer,
            KnowlyIcons.TriangleAlert, R.string.reader_callout_warning,
        )
        CalloutTone.DEFINITION -> CalloutStyle(
            palette.containerFill(palette.primary, palette.primaryContainer),
            palette.onPrimaryContainer,
            KnowlyIcons.BookOpen, R.string.reader_callout_definition,
        )
        CalloutTone.INFO, null -> CalloutStyle(
            palette.containerFill(palette.accent, palette.accentContainer),
            palette.onAccentContainer,
            KnowlyIcons.Info, R.string.reader_callout_info,
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(container, RoundedCornerShape(KnowlyRadius.Card))
            .border(
                KnowlyBorder.Hairline, palette.border,
                RoundedCornerShape(KnowlyRadius.Card),
            )
            .padding(KnowlySpacing.CardPaddingRoomy),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            KnowlyIcon(icon = icon, tint = onContainer)
            Spacer(Modifier.width(KnowlySpacing.Xs))
            Text(
                text = block.title?.takeIf { it.isNotBlank() }
                    ?: stringResource(labelRes),
                style = MaterialTheme.typography.titleSmall,
                color = onContainer,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() },
            )
        }
        MarkdownText(
            markdown = block.markdown.orEmpty(),
            highlights = block.highlightedText,
            color = onContainer,
        )
    }
}

private data class CalloutStyle(
    val container: Color,
    val onContainer: Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val labelRes: Int,
)

@Composable
private fun CheckpointBlock(block: ContentBlock, context: BlockRenderContext) {
    // Distinct but uncrowded: a coral rule down the side and roomy
    // padding mark "pause and answer" without another competing
    // coloured box in the reading column.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .fillMaxHeight()
                .background(
                    LocalKnowlyPalette.current.primary,
                    RoundedCornerShape(percent = 50),
                )
                .clearAndSetSemantics { },
        )
        Spacer(Modifier.width(KnowlySpacing.Sm))
        Box(modifier = Modifier.weight(1f)) {
    KnowlyCard(
            variant = KnowlyCardVariant.Flat,
            contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
        ) {
        KnowlyEyebrow(
            text = block.title?.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.reader_checkpoint_heading),
        )
        Spacer(Modifier.height(KnowlySpacing.Md))
        val question = block.questionId?.let(context.questionFor)
        val examQuestion = block.questionId?.value
            ?.let(context.examQuestionFor)
        if (question == null && examQuestion != null) {
            val filipino = androidx.compose.ui.platform
                .LocalConfiguration.current.locales[0].language
                .startsWith("fil")
            io.github.frxdwashere.knowly.feature.studysystems.ui
                .ExamQuestionPractice(
                    question = examQuestion,
                    seed = context.seedBase + block.id.value.hashCode(),
                    onAnswered = { fraction ->
                        context.onExamCheckpointAnswered(
                            examQuestion, fraction,
                        )
                    },
                    strings = if (filipino) {
                        io.github.frxdwashere.knowly.feature.studysystems
                            .ui.ExamPaperStrings.Filipino
                    } else {
                        io.github.frxdwashere.knowly.feature.studysystems
                            .ui.ExamPaperStrings.English
                    },
                    practiceStrings = if (filipino) {
                        io.github.frxdwashere.knowly.feature.studysystems
                            .ui.ExamPracticeStrings.Filipino
                    } else {
                        io.github.frxdwashere.knowly.feature.studysystems
                            .ui.ExamPracticeStrings.English
                    },
                )
        } else if (question == null) {
            Text(
                text = stringResource(R.string.reader_question_missing_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(R.string.reader_question_missing_body),
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKnowlyPalette.current.mutedForeground,
            )
        } else {
            CheckpointQuestionView(
                question = question,
                seed = context.seedBase + block.id.value.hashCode(),
                onAnswered = { correct ->
                    context.onCheckpointAnswered(question, correct)
                },
            )
        }
    }
        }
    }
}

@Composable
private fun ActivityBlock(block: ContentBlock, context: BlockRenderContext) {
    KnowlyCard(
            variant = KnowlyCardVariant.Quiet,
            contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
        ) {
        KnowlyEyebrow(
            text = block.title?.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.reader_activity_heading),
        )
        Spacer(Modifier.height(KnowlySpacing.Sm))
        if (!block.markdown.isNullOrBlank()) {
            MarkdownText(
                markdown = block.markdown.orEmpty(),
                highlights = block.highlightedText,
            )
            Spacer(Modifier.height(KnowlySpacing.Sm))
        } else {
            Text(
                text = stringResource(R.string.reader_activity_body),
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(Modifier.height(KnowlySpacing.Sm))
        }
        val deckId = block.deckId?.value
        if (deckId.isNullOrBlank()) {
            Text(
                text = stringResource(R.string.reader_deck_missing),
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKnowlyPalette.current.mutedForeground,
            )
        } else {
            KnowlyPrimaryButton(
                text = stringResource(R.string.reader_open_linked_deck),
                leadingIcon = KnowlyIcons.Layers,
                onClick = { context.onOpenDeck(deckId) },
            )
        }
    }
}

// ------------------------------------------------------------ image

private sealed interface ImageState {
    data object Loading : ImageState
    data class Loaded(val bitmap: ImageBitmap) : ImageState
    data object Failed : ImageState
}

/**
 * Decoded-image cache, process-wide: scrolling an image block out of
 * the LazyColumn disposes it, and without this every scroll-back
 * re-downloaded and re-decoded it behind a skeleton flash. Budget is
 * a sixteenth of the heap, clamped so low-end devices keep a small
 * cache and large heaps do not hoard bitmaps.
 */
private val imageBitmapCache = ByteLruCache<String, ImageBitmap>(
    maxBytes = (Runtime.getRuntime().maxMemory() / 16)
        .coerceIn(8L * 1024 * 1024, 32L * 1024 * 1024),
    sizeOf = { bitmap -> bitmap.width.toLong() * bitmap.height * 4 },
)

/**
 * Process-wide image loading: duplicate blocks/scroll-backs share one
 * in-flight download+decode (single-flight), and a failed source is
 * not retried on every scroll-back (60s negative cache). The scope
 * outlives composition so scrolling away does not cancel a load
 * other blocks await; it lands in [imageBitmapCache] instead.
 */
private val imageLoader = SingleFlightLoader<String, ImageBitmap?>(
    CoroutineScope(SupervisorJob() + Dispatchers.IO),
)
private val imageFailures = ImageFailureCache(ttlMs = 60_000L)

@Composable
private fun ImageBlock(block: ContentBlock) {
    val url = block.url.orEmpty()
    val androidContext = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val key = remember(url) { imageCacheKey(url) }
    // Cache hit renders on the first frame: no skeleton, no reload.
    // A recently failed source renders its fallback at once instead
    // of re-downloading behind a skeleton on every scroll-back.
    var state by remember(url) {
        mutableStateOf<ImageState>(
            imageBitmapCache.get(key)?.let { ImageState.Loaded(it) }
                ?: if (imageFailures.isFailed(key, System.currentTimeMillis())) {
                    ImageState.Failed
                } else {
                    ImageState.Loading
                },
        )
    }
    LaunchedEffect(url) {
        if (state !is ImageState.Loading) return@LaunchedEffect
        val appContext = androidContext.applicationContext
        val bitmap = imageLoader.load(key) {
            imageBitmapCache.get(key)
                ?: loadImageBitmap(appContext, url)?.also { decoded ->
                    imageBitmapCache.put(key, decoded)
                    imageFailures.clear(key)
                } ?: run {
                    imageFailures.record(key, System.currentTimeMillis())
                    null
                }
        }
        state = bitmap?.let { ImageState.Loaded(it) } ?: ImageState.Failed
    }
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        block.title?.takeIf { it.isNotBlank() }?.let { BlockTitle(it) }
        when (val current = state) {
            ImageState.Loading -> KnowlySkeleton(
                modifier = Modifier.fillMaxWidth(),
                height = 180.dp,
            )
            is ImageState.Loaded -> Image(
                bitmap = current.bitmap,
                contentDescription = block.alt?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.reader_image_fallback_alt),
                contentScale = ContentScale.FillWidth,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(KnowlyRadius.Card))
                    .border(
                        KnowlyBorder.Hairline,
                        LocalKnowlyPalette.current.border,
                        RoundedCornerShape(KnowlyRadius.Card),
                    ),
            )
            ImageState.Failed -> KnowlyCard(variant = KnowlyCardVariant.Outline) {
                Text(
                    text = block.alt?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.reader_image_fallback_alt),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(KnowlySpacing.Xxs))
                Text(
                    text = stringResource(R.string.reader_image_unavailable),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalKnowlyPalette.current.mutedForeground,
                )
                Spacer(Modifier.height(KnowlySpacing.Sm))
                Text(text = url, style = KnowlyMonoTextStyle)
                Spacer(Modifier.height(KnowlySpacing.Sm))
                KnowlySecondaryButton(
                    text = stringResource(R.string.reader_image_open),
                    onClick = { runCatching { uriHandler.openUri(url) } },
                )
            }
        }
        block.caption?.takeIf { it.isNotBlank() }?.let { caption ->
            Text(
                text = caption,
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKnowlyPalette.current.mutedForeground,
                fontStyle = FontStyle.Italic,
            )
        }
    }
}

/**
 * Load http(s)/content/file/data-URI images; null on any failure.
 * Every source is capped while reading (never after materialising),
 * and decoding is bounds-first with sampling to the display budget
 * in ReaderImage.kt instead of allocating the full-size bitmap.
 */
private fun loadImageBitmap(
    context: android.content.Context,
    url: String,
): ImageBitmap? = runCatching {
    val bytes: ByteArray = when {
        url.startsWith("data:") -> {
            val base64 = url.substringAfter("base64,", "")
            if (base64.isEmpty()) return null
            // Reject before decoding allocates: base64 expands 3->4.
            if (base64.length > (MAX_IMAGE_BYTES / 3 + 1) * 4) return null
            Base64.decode(base64, Base64.DEFAULT)
        }
        url.startsWith("http://") || url.startsWith("https://") -> {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = true
            try {
                if (connection.responseCode !in 200..299) return null
                connection.inputStream.use { input ->
                    readCapped(input, MAX_IMAGE_BYTES)
                } ?: return null
            } finally {
                connection.disconnect()
            }
        }
        else -> context.contentResolver.openInputStream(Uri.parse(url))
            ?.use { readCapped(it, MAX_IMAGE_BYTES) } ?: return null
    }
    if (bytes.size > MAX_IMAGE_BYTES) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    BitmapFactory.decodeByteArray(
        bytes,
        0,
        bytes.size,
        BitmapFactory.Options().apply {
            inSampleSize = imageSampleSize(bounds.outWidth, bounds.outHeight)
        },
    )?.asImageBitmap()
}.getOrNull()

// ------------------------------------------------------------ structured

@Composable
private fun TimelineBlock(
    block: ContentBlock,
    data: ContentBlockData.Timeline,
) {
    val palette = LocalKnowlyPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        BlockHeading(block, R.string.reader_timeline_heading)
        data.events.forEach { event ->
            Row(modifier = Modifier.fillMaxWidth()) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(20.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(palette.primary, CircleShape)
                            .clearAndSetSemantics { },
                    )
                    Box(
                        modifier = Modifier
                            .width(2.dp)
                            .heightIn(min = 24.dp)
                            .weight(1f, fill = false)
                            .background(palette.border)
                            .clearAndSetSemantics { },
                    )
                }
                Spacer(Modifier.width(KnowlySpacing.Xs))
                Column(modifier = Modifier.weight(1f)) {
                    if (event.date.isNotBlank()) {
                        Text(
                            text = event.date,
                            style = KnowlyMonoTextStyle,
                            color = palette.primary,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    MarkdownText(
                        markdown = event.label,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    event.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                        MarkdownText(
                            markdown = detail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.mutedForeground,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkedProblemBlock(
    block: ContentBlock,
    data: ContentBlockData.WorkedProblem,
) {
    var hintShown by remember(block.id) { mutableStateOf(false) }
    var answerShown by remember(block.id) { mutableStateOf(false) }
    KnowlyCard(
            variant = KnowlyCardVariant.Flat,
            contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
        ) {
        BlockHeading(block, R.string.reader_worked_problem_heading)
        Spacer(Modifier.height(KnowlySpacing.Sm))
        MarkdownText(markdown = data.problem)
        data.hint?.takeIf { it.isNotBlank() }?.let { hint ->
            Spacer(Modifier.height(KnowlySpacing.Sm))
            if (hintShown) {
                Text(
                    text = stringResource(R.string.reader_hint_label) +
                        ": " + hint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalKnowlyPalette.current.mutedForeground,
                )
            } else {
                KnowlyButton(
                    text = stringResource(R.string.reader_show_hint),
                    variant = KnowlyButtonVariant.Ghost,
                    onClick = { hintShown = true },
                )
            }
        }
        if (data.steps.isNotEmpty()) {
            Spacer(Modifier.height(KnowlySpacing.Sm))
            KnowlyEyebrow(text = stringResource(R.string.reader_steps_heading))
            Spacer(Modifier.height(KnowlySpacing.Sm))
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
                data.steps.forEachIndexed { index, step ->
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "${index + 1}.",
                            style = MaterialTheme.typography.titleMedium,
                            color = LocalKnowlyPalette.current.primary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(32.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            step.title?.takeIf { it.isNotBlank() }?.let { title ->
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            MarkdownText(markdown = step.body)
                        }
                    }
                }
            }
        }
        data.answer?.takeIf { it.isNotBlank() }?.let { answer ->
            Spacer(Modifier.height(KnowlySpacing.Sm))
            if (answerShown) {
                KnowlyEyebrow(text = stringResource(R.string.reader_answer_label))
                Spacer(Modifier.height(KnowlySpacing.Xxs))
                MarkdownText(markdown = answer)
            } else {
                KnowlySecondaryButton(
                    text = stringResource(R.string.reader_show_worked_answer),
                    onClick = { answerShown = true },
                )
            }
        }
    }
}

@Composable
private fun ComparisonTableBlock(
    block: ContentBlock,
    data: ContentBlockData.ComparisonTable,
) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        BlockHeading(block, R.string.reader_comparison_table_heading)
        // Inline parsing is per-cell work; do it once per table, not
        // on every recomposition of the surrounding lesson.
        val table = remember(data) {
            MdNode.Table(
                headers = listOf(emptyList<MdInline>()) +
                    data.columns.map { parseInlines(it) },
                rows = data.rows.map { row ->
                    listOf(listOf(MdInline.Strong(parseInlines(row.label)))) +
                        List(data.columns.size) { index ->
                            parseInlines(row.cells.getOrElse(index) { "" })
                        }
                },
            )
        }
        MarkdownNodes(nodes = listOf(table))
    }
}

@Composable
private fun FlowchartBlock(
    block: ContentBlock,
    data: ContentBlockData.Flowchart,
) {
    val palette = LocalKnowlyPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        BlockHeading(block, R.string.reader_flowchart_heading)
        data.steps.forEachIndexed { index, step ->
            if (index > 0) {
                Text(
                    text = "↓",
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.mutedForeground,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .clearAndSetSemantics { },
                )
            }
            KnowlyCard(
                variant = if (step.kind == "decision") {
                    KnowlyCardVariant.Outline
                } else {
                    KnowlyCardVariant.Quiet
                },
                contentPadding = PaddingValues(KnowlySpacing.Sm),
            ) {
                val kindLabel = when (step.kind) {
                    "start" -> stringResource(R.string.reader_flow_start)
                    "decision" -> stringResource(R.string.reader_flow_decision)
                    "end" -> stringResource(R.string.reader_flow_end)
                    "step" -> stringResource(R.string.reader_flow_step)
                    null -> null
                    else -> step.kind
                }
                if (kindLabel != null) {
                    KnowlyEyebrow(text = kindLabel)
                    Spacer(Modifier.height(KnowlySpacing.Xxs))
                }
                MarkdownText(
                    markdown = step.label,
                    style = MaterialTheme.typography.titleSmall,
                )
                step.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                    MarkdownText(
                        markdown = detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.mutedForeground,
                    )
                }
                step.branch?.takeIf { it.isNotBlank() }?.let { branch ->
                    MarkdownText(
                        markdown = branch,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.accent,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChartBlock(block: ContentBlock, data: ContentBlockData.Chart) {
    val palette = LocalKnowlyPalette.current
    val chart = remember(data) { chartData(data.labels, data.values) }
    val typeLabel = stringResource(
        when (data.chartType) {
            "line" -> R.string.reader_chart_line
            "pie" -> R.string.reader_chart_pie
            else -> R.string.reader_chart_bar
        },
    )
    KnowlyCard(
            variant = KnowlyCardVariant.Flat,
            contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
        ) {
        BlockHeading(block, R.string.reader_chart_heading)
        Spacer(Modifier.height(KnowlySpacing.Sm))
        if (chart.isEmpty()) {
            Text(
                text = stringResource(R.string.reader_empty_block),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.mutedForeground,
            )
        } else {
            val summary = stringResource(
                R.string.reader_chart_summary,
                typeLabel,
                pluralStringResource(
                    R.plurals.reader_count_values, chart.size, chart.size,
                ),
            )
            ChartCanvas(
                chartType = data.chartType,
                data = chart,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .semantics { contentDescription = summary },
            )
            Spacer(Modifier.height(KnowlySpacing.Sm))
            KnowlyEyebrow(text = stringResource(R.string.reader_chart_data_heading))
            Spacer(Modifier.height(KnowlySpacing.Xxs))
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
                chart.forEachIndexed { index, datum ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .background(
                                    palette.deckColor(index),
                                    RoundedCornerShape(3.dp),
                                )
                                .clearAndSetSemantics { },
                        )
                        Spacer(Modifier.width(KnowlySpacing.Xs))
                        Text(
                            text = stringResource(
                                R.string.reader_chart_value,
                                datum.label,
                                formatChartValue(datum.value, data.unit),
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        }
        if (data.questions.isNotEmpty()) {
            Spacer(Modifier.height(KnowlySpacing.Sm))
            KnowlyEyebrow(
                text = stringResource(R.string.reader_block_question_heading),
            )
            data.questions.forEach { question ->
                Spacer(Modifier.height(KnowlySpacing.Sm))
                BlockChoiceQuestionView(question = question)
            }
        }
    }
}

@Composable
private fun ChartCanvas(
    chartType: String,
    data: List<ChartDatum>,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKnowlyPalette.current
    // Memoised: colours/flags were rebuilt on every recomposition
    // and the share scan re-ran inside the draw lambda.
    val colors = remember(data, palette) {
        data.indices.map { palette.deckColor(it) }
    }
    val axisColor = palette.border
    val (hasNegative, hasPositiveShare) = remember(data) {
        data.any { it.value < 0 } to data.any { it.shareOfTotal > 0 }
    }
    Canvas(modifier = modifier) {
        val width = size.width
        val height = size.height
        when {
            chartType == "pie" && !hasNegative &&
                hasPositiveShare -> {
                val diameter = minOf(width, height)
                val topLeft = Offset((width - diameter) / 2f, 0f)
                var startAngle = -90f
                data.forEachIndexed { index, datum ->
                    val sweep = (datum.shareOfTotal * 360.0).toFloat()
                    if (sweep > 0f) {
                        drawArc(
                            color = colors[index],
                            startAngle = startAngle,
                            sweepAngle = sweep,
                            useCenter = true,
                            topLeft = topLeft,
                            size = Size(diameter, diameter),
                        )
                    }
                    startAngle += sweep
                }
            }
            chartType == "line" && data.size > 1 -> {
                val baseline = if (hasNegative) height / 2f else height
                drawLine(axisColor, Offset(0f, baseline), Offset(width, baseline), 2f)
                val stepX = width / (data.size - 1).coerceAtLeast(1)
                val points = data.mapIndexed { index, datum ->
                    val magnitude = (datum.fractionOfMax * (height * 0.45)).toFloat()
                    val y = if (hasNegative) {
                        baseline - magnitude * if (datum.value < 0) -1f else 1f
                    } else {
                        height - (datum.fractionOfMax * height * 0.9).toFloat()
                    }
                    Offset(index * stepX, y.coerceIn(0f, height))
                }
                val path = Path().apply {
                    moveTo(points.first().x, points.first().y)
                    points.drop(1).forEach { lineTo(it.x, it.y) }
                }
                drawPath(path, palette.primary, style = Stroke(width = 4f))
                points.forEachIndexed { index, point ->
                    drawCircle(colors[index], radius = 7f, center = point)
                }
            }
            else -> {
                // Bars (also the honest fallback for unknown chart types
                // and pie data with negative values).
                val baseline = if (hasNegative) height / 2f else height
                drawLine(axisColor, Offset(0f, baseline), Offset(width, baseline), 2f)
                val slot = width / data.size.coerceAtLeast(1)
                val barWidth = slot * 0.6f
                data.forEachIndexed { index, datum ->
                    val maxBar = if (hasNegative) height * 0.45f else height * 0.9f
                    val barHeight = (datum.fractionOfMax * maxBar).toFloat()
                        .coerceAtLeast(2f)
                    val left = index * slot + (slot - barWidth) / 2f
                    val top = if (datum.value < 0) baseline else baseline - barHeight
                    drawRect(
                        color = colors[index],
                        topLeft = Offset(left, top),
                        size = Size(barWidth, barHeight),
                    )
                }
            }
        }
    }
}

@Composable
private fun ReadingPassageBlock(
    block: ContentBlock,
    data: ContentBlockData.ReadingPassage,
) {
    val palette = LocalKnowlyPalette.current
    KnowlyCard(
            variant = KnowlyCardVariant.Quiet,
            contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
        ) {
        BlockHeading(block, R.string.reader_reading_passage_heading)
        Spacer(Modifier.height(KnowlySpacing.Sm))
        val lines = data.passage.lines()
        val offset = data.lineOffset ?: 0
        Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
            lines.forEachIndexed { index, line ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = (offset + index + 1).toString(),
                        style = KnowlyMonoTextStyle,
                        color = palette.mutedForeground,
                        modifier = Modifier
                            .width(36.dp)
                            .clearAndSetSemantics { },
                    )
                    if (line.isBlank()) {
                        Spacer(Modifier.height(KnowlySpacing.Sm))
                    } else {
                        MarkdownText(
                            markdown = line,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        if (data.questions.isNotEmpty()) {
            Spacer(Modifier.height(KnowlySpacing.Sm))
            KnowlyEyebrow(
                text = stringResource(R.string.reader_block_question_heading),
            )
            data.questions.forEach { question ->
                Spacer(Modifier.height(KnowlySpacing.Sm))
                BlockChoiceQuestionView(question = question)
            }
        }
    }
}

@Composable
private fun VocabularyBlock(
    block: ContentBlock,
    data: ContentBlockData.Vocabulary,
) {
    val palette = LocalKnowlyPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        BlockHeading(block, R.string.reader_vocabulary_heading)
        data.entries.forEach { entry ->
            KnowlyCard(
                variant = KnowlyCardVariant.Flat,
                contentPadding = PaddingValues(KnowlySpacing.Sm),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = entry.word,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    entry.pronunciation?.takeIf { it.isNotBlank() }
                        ?.let { pronunciation ->
                            Spacer(Modifier.width(KnowlySpacing.Xs))
                            Text(
                                text = pronunciation,
                                style = KnowlyMonoTextStyle,
                                color = palette.mutedForeground,
                            )
                        }
                }
                Spacer(Modifier.height(KnowlySpacing.Xxs))
                MarkdownText(markdown = entry.definition)
                entry.example?.takeIf { it.isNotBlank() }?.let { example ->
                    Spacer(Modifier.height(KnowlySpacing.Xxs))
                    MarkdownText(
                        markdown = example,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontStyle = FontStyle.Italic,
                        ),
                        color = palette.mutedForeground,
                    )
                }
            }
        }
    }
}

@Composable
private fun FormulaBlock(block: ContentBlock, data: ContentBlockData.Formula) {
    val palette = LocalKnowlyPalette.current
    KnowlyCard(
            variant = KnowlyCardVariant.Flat,
            contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
        ) {
        BlockHeading(block, R.string.reader_formula_heading)
        Spacer(Modifier.height(KnowlySpacing.Sm))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    palette.surface2.wash(palette.surface, 0.5f),
                    RoundedCornerShape(KnowlyRadius.Md),
                )
                .horizontalScroll(rememberScrollState())
                .padding(KnowlySpacing.Md),
            contentAlignment = Alignment.Center,
        ) {
            LatexText(
                latex = data.latex,
                style = MaterialTheme.typography.headlineSmall,
            )
        }
        if (data.variables.isNotEmpty()) {
            Spacer(Modifier.height(KnowlySpacing.Sm))
            KnowlyEyebrow(text = stringResource(R.string.reader_variables_heading))
            Spacer(Modifier.height(KnowlySpacing.Xxs))
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
                data.variables.forEach { variable ->
                    Row(modifier = Modifier.fillMaxWidth()) {
                        LatexText(
                            latex = variable.symbol,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = FontWeight.Bold,
                            ),
                            modifier = Modifier.widthInMin(),
                        )
                        Spacer(Modifier.width(KnowlySpacing.Sm))
                        MarkdownText(
                            markdown = variable.meaning,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        data.example?.takeIf { it.isNotBlank() }?.let { example ->
            Spacer(Modifier.height(KnowlySpacing.Sm))
            KnowlyEyebrow(text = stringResource(R.string.reader_example_heading))
            Spacer(Modifier.height(KnowlySpacing.Xxs))
            MarkdownText(markdown = example)
        }
        Spacer(Modifier.height(KnowlySpacing.Sm))
        Text(
            text = stringResource(R.string.reader_latex_source, data.latex),
            style = KnowlyMonoTextStyle,
            color = palette.mutedForeground,
        )
    }
}

private fun Modifier.widthInMin(): Modifier =
    this.then(Modifier.width(56.dp))

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MindMapBlock(block: ContentBlock, data: ContentBlockData.MindMap) {
    val palette = LocalKnowlyPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        BlockHeading(block, R.string.reader_mind_map_heading)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    palette.containerFill(
                        palette.primary, palette.primaryContainer,
                    ),
                    RoundedCornerShape(KnowlyRadius.Card),
                )
                .border(
                    KnowlyBorder.Hairline, palette.border,
                    RoundedCornerShape(KnowlyRadius.Card),
                )
                .padding(KnowlySpacing.CardPaddingRoomy),
            contentAlignment = Alignment.Center,
        ) {
            MarkdownText(
                markdown = data.center,
                style = MaterialTheme.typography.titleLarge,
                color = palette.onPrimaryContainer,
            )
        }
        data.branches.forEachIndexed { index, branch ->
            KnowlyCard(
                variant = KnowlyCardVariant.Flat,
                contentPadding = PaddingValues(KnowlySpacing.Sm),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .background(
                                palette.deckColor(index),
                                RoundedCornerShape(3.dp),
                            )
                            .clearAndSetSemantics { },
                    )
                    Spacer(Modifier.width(KnowlySpacing.Xs))
                    MarkdownText(
                        markdown = branch.label,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (branch.children.isNotEmpty()) {
                    Spacer(Modifier.height(KnowlySpacing.Sm))
                    FlowRow(
                        horizontalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Sm),
                        verticalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Sm),
                    ) {
                        branch.children.forEach { child ->
                            KnowlyChip(text = child, selected = false)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScenarioBlock(block: ContentBlock, data: ContentBlockData.Scenario) {
    var chosenIndex by remember(block.id) { mutableStateOf<Int?>(null) }
    val palette = LocalKnowlyPalette.current
    KnowlyCard(
            variant = KnowlyCardVariant.Flat,
            contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
        ) {
        BlockHeading(block, R.string.reader_scenario_heading)
        Spacer(Modifier.height(KnowlySpacing.Sm))
        MarkdownText(markdown = data.situation)
        Spacer(Modifier.height(KnowlySpacing.Sm))
        Text(
            text = stringResource(R.string.reader_scenario_choose),
            style = MaterialTheme.typography.bodyMedium,
            color = palette.mutedForeground,
        )
        Spacer(Modifier.height(KnowlySpacing.Sm))
        Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
            data.choices.forEachIndexed { index, choice ->
                io.github.frxdwashere.knowly.core.designsystem.KnowlyOptionRow(
                    text = choice.label,
                    selected = chosenIndex == index,
                    onClick = { chosenIndex = index },
                )
            }
        }
        chosenIndex?.let { index ->
            val choice = data.choices[index]
            Spacer(Modifier.height(KnowlySpacing.Sm))
            val (verdictLabel, verdictColor) = when (choice.verdict) {
                "best" -> stringResource(R.string.reader_verdict_best) to
                    palette.success
                "okay" -> stringResource(R.string.reader_verdict_okay) to
                    palette.warning
                "poor" -> stringResource(R.string.reader_verdict_poor) to
                    palette.destructive
                null -> null to palette.mutedForeground
                else -> choice.verdict to palette.mutedForeground
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            ) {
                if (verdictLabel != null) {
                    Text(
                        text = verdictLabel,
                        style = MaterialTheme.typography.titleSmall,
                        color = verdictColor,
                        fontWeight = FontWeight.Bold,
                    )
                }
                MarkdownText(markdown = choice.outcome)
            }
        }
    }
}
