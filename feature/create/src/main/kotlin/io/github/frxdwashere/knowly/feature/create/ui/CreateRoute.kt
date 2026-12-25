package io.github.frxdwashere.knowly.feature.create.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBorder
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyControlSize
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEmptyState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcon
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIconTile
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyMinTarget
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.data.library.StructuredLibraryState
import io.github.frxdwashere.knowly.feature.create.ArtifactKind
import io.github.frxdwashere.knowly.feature.create.CheatSheetDraft
import io.github.frxdwashere.knowly.feature.create.CourseDraft
import io.github.frxdwashere.knowly.feature.create.CreateGateway
import io.github.frxdwashere.knowly.feature.create.DeckDraft
import io.github.frxdwashere.knowly.feature.create.DraftEnvelope
import io.github.frxdwashere.knowly.feature.create.DraftStore
import io.github.frxdwashere.knowly.feature.create.ExamPaperDraft
import io.github.frxdwashere.knowly.feature.create.ForgeNotebookSources
import io.github.frxdwashere.knowly.feature.create.ForgeRequest
import io.github.frxdwashere.knowly.feature.create.ModuleDraft
import io.github.frxdwashere.knowly.feature.create.ProductivityStore
import io.github.frxdwashere.knowly.feature.create.R
import io.github.frxdwashere.knowly.feature.create.RepositoryCreateGateway
import io.github.frxdwashere.knowly.feature.create.artifactKind
import io.github.frxdwashere.knowly.feature.create.decodeCheatSheet
import io.github.frxdwashere.knowly.feature.create.decodeCourse
import io.github.frxdwashere.knowly.feature.create.decodeDeck
import io.github.frxdwashere.knowly.feature.create.decodeExamPaper
import io.github.frxdwashere.knowly.feature.create.decodeModule
import io.github.frxdwashere.knowly.feature.create.draftSlotId
import io.github.frxdwashere.knowly.feature.create.examNumberText
import io.github.frxdwashere.knowly.feature.create.newLocalId
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

/**
 * Create / Forge entry point.
 *
 * Integration contract (see module README): the composition root
 * adds `:feature:create` to settings + app dependencies, routes a
 * nav key here, and supplies app-private stores, e.g.
 * `FileDraftStore(File(filesDir, "create-drafts"))` and
 * `FileProductivityStore(File(filesDir, "productivity.json"))`.
 * Everything inside the route (hub, four editors, Forge,
 * productivity) is self-contained; [onImported] lets the shell
 * refresh library surfaces after a Forge import or editor save.
 */
@Composable
fun CreateRoute(
    repository: KnowlyRepository,
    profile: AppProfile,
    isDemo: Boolean,
    draftStore: DraftStore,
    productivityStore: ProductivityStore,
    onBack: () -> Unit,
    onImported: () -> Unit = {},
    /** Notebook rows for the Forge source picker; null = none offered. */
    notebookSources: ForgeNotebookSources? = null,
    /** Open straight in Forge prefilled (course/module Exam button). */
    initialForgeRequest: ForgeRequest? = null,
    initialForgeSourceKeys: List<String> = emptyList(),
) {
    val gateway = remember(repository) { RepositoryCreateGateway(repository) }
    CreateRouteContent(
        gateway = gateway,
        profile = profile,
        isDemo = isDemo || profile == AppProfile.DEMO,
        draftStore = draftStore,
        productivityStore = productivityStore,
        onBack = onBack,
        onImported = onImported,
        notebookSources = notebookSources,
        initialForgeRequest = initialForgeRequest,
        initialForgeSourceKeys = initialForgeSourceKeys,
    )
}

private sealed interface Destination {
    data object Hub : Destination
    data object Forge : Destination
    data object Productivity : Destination
    data class Deck(val draftId: String, val initial: DeckDraft) : Destination
    data class Module(val draftId: String, val initial: ModuleDraft) : Destination
    data class Course(val draftId: String, val initial: CourseDraft) : Destination
    data class CheatSheet(
        val draftId: String,
        val initial: CheatSheetDraft,
    ) : Destination
    data class Exam(
        val draftId: String,
        val initial: ExamPaperDraft,
    ) : Destination
}

@Composable
internal fun CreateRouteContent(
    gateway: CreateGateway,
    profile: AppProfile,
    isDemo: Boolean,
    draftStore: DraftStore,
    productivityStore: ProductivityStore,
    onBack: () -> Unit,
    onImported: () -> Unit,
    notebookSources: ForgeNotebookSources? = null,
    initialForgeRequest: ForgeRequest? = null,
    initialForgeSourceKeys: List<String> = emptyList(),
) {
    var destination by remember(initialForgeRequest) {
        mutableStateOf<Destination>(
            if (initialForgeRequest != null) {
                Destination.Forge
            } else {
                Destination.Hub
            },
        )
    }
    var refreshToken by remember { mutableStateOf(0) }
    val nowMs = remember { { System.currentTimeMillis() } }

    fun session(draftId: String) = EditorSession(
        gateway = gateway,
        profile = profile,
        isDemo = isDemo,
        draftStore = draftStore,
        draftId = draftId,
        nowMs = nowMs,
        onSaved = {
            refreshToken++
            onImported()
        },
        onBack = { destination = Destination.Hub },
    )

    BackHandler(enabled = destination != Destination.Hub) {
        destination = Destination.Hub
    }

    when (val dest = destination) {
        Destination.Hub -> CreateHub(
            gateway = gateway,
            profile = profile,
            isDemo = isDemo,
            draftStore = draftStore,
            refreshToken = refreshToken,
            onBack = onBack,
            onOpen = { destination = it },
        )
        Destination.Forge -> ForgeScreen(
            gateway = gateway,
            profile = profile,
            isDemo = isDemo,
            onBack = { destination = Destination.Hub },
            onImported = {
                refreshToken++
                onImported()
                destination = Destination.Hub
            },
            notebookSources = notebookSources,
            initialRequest = initialForgeRequest,
            initialSourceKeys = initialForgeSourceKeys,
        )
        Destination.Productivity -> {
            var library by remember { mutableStateOf<LibraryState?>(null) }
            var structured by remember {
                mutableStateOf<StructuredLibraryState?>(null)
            }
            LaunchedEffect(profile, refreshToken) {
                library = runCatching { gateway.library(profile) }.getOrNull()
                structured = runCatching {
                    gateway.structuredLibrary(profile)
                }.getOrNull()
            }
            val lib = library
            val struct = structured
            if (lib == null || struct == null) {
                CreatePage(
                    title = stringResource(R.string.cr_productivity_title),
                    onBack = { destination = Destination.Hub },
                ) {
                    item(key = "loading") {
                        Text(
                            text = stringResource(R.string.cr_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = LocalKnowlyPalette.current.mutedForeground,
                        )
                    }
                }
            } else {
                val today = remember { LocalDate.now() }
                val formatter = remember {
                    DateTimeFormatter.ofPattern("yyyy-MM-dd")
                }
                ProductivityScreen(
                    gateway = gateway,
                    profile = profile,
                    library = lib,
                    structured = struct,
                    store = productivityStore,
                    todayKey = today.format(formatter),
                    recentDayKeys = (27 downTo 0).map { offset ->
                        today.minusDays(offset.toLong()).format(formatter)
                    },
                    nowMs = nowMs,
                    onBack = { destination = Destination.Hub },
                )
            }
        }
        is Destination.Deck -> DeckEditor(session(dest.draftId), dest.initial)
        is Destination.Module -> ModuleEditor(session(dest.draftId), dest.initial)
        is Destination.Course -> CourseEditor(session(dest.draftId), dest.initial)
        is Destination.CheatSheet ->
            CheatSheetEditor(session(dest.draftId), dest.initial)
        is Destination.Exam ->
            ExamPaperEditor(session(dest.draftId), dest.initial)
    }
}

/** Hub load failures; rendered from string resources, never
 * raw exception text (which also vanished when message was null). */
private enum class CreateLoadError { NOT_FOUND, FAILED }

@Composable
private fun CreateHub(
    gateway: CreateGateway,
    profile: AppProfile,
    isDemo: Boolean,
    draftStore: DraftStore,
    refreshToken: Int,
    onBack: () -> Unit,
    onOpen: (Destination) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var library by remember { mutableStateOf<LibraryState?>(null) }
    var structured by remember { mutableStateOf<StructuredLibraryState?>(null) }
    var drafts by remember { mutableStateOf<List<DraftEnvelope>>(emptyList()) }
    var exams by remember {
        mutableStateOf<List<io.github.frxdwashere.knowly.core.model.Exam>>(
            emptyList(),
        )
    }
    var loadError by remember {
        mutableStateOf<CreateLoadError?>(null)
    }
    var opening by remember { mutableStateOf(false) }

    LaunchedEffect(profile, refreshToken) {
        loadError = null
        library = runCatching { gateway.library(profile) }
            .onFailure { loadError = CreateLoadError.FAILED }
            .getOrNull()
        structured = runCatching { gateway.structuredLibrary(profile) }
            .getOrNull()
        drafts = runCatching { draftStore.list() }.getOrDefault(emptyList())
        exams = runCatching { gateway.exams(profile) }
            .getOrDefault(emptyList())
    }

    fun openExisting(kind: ArtifactKind, id: String) {
        if (opening) return
        opening = true
        loadError = null
        scope.launch {
            try {
                // A recovered autosave for this artifact wins over the
                // stored copy: it is the user's latest work.
                val slot = draftSlotId(kind, id, id)
                val recovered = draftStore.load(slot)
                val destination = when (kind) {
                    ArtifactKind.DECK -> {
                        val draft = recovered?.decodeDeck()
                            ?: gateway.loadDeckDraft(profile, id)
                        draft?.let { Destination.Deck(slot, it) }
                    }
                    ArtifactKind.MODULE -> {
                        val draft = recovered?.decodeModule()
                            ?: gateway.loadModuleDraft(profile, id)
                        draft?.let { Destination.Module(slot, it) }
                    }
                    ArtifactKind.COURSE -> {
                        val draft = recovered?.decodeCourse()
                            ?: gateway.loadCourseDraft(profile, id)
                        draft?.let { Destination.Course(slot, it) }
                    }
                    ArtifactKind.CHEAT_SHEET -> {
                        val draft = recovered?.decodeCheatSheet()
                            ?: gateway.loadCheatSheetDraft(profile, id)
                        draft?.let { Destination.CheatSheet(slot, it) }
                    }
                    ArtifactKind.EXAM -> {
                        val draft = recovered?.decodeExamPaper()
                            ?: gateway.loadExamDraft(profile, id)
                        draft?.let { Destination.Exam(slot, it) }
                    }
                }
                if (destination != null) {
                    onOpen(destination)
                } else {
                    loadError = CreateLoadError.NOT_FOUND
                }
            } catch (e: Exception) {
                loadError = CreateLoadError.FAILED
            } finally {
                opening = false
            }
        }
    }

    fun resumeDraft(envelope: DraftEnvelope) {
        val destination = when (envelope.artifactKind()) {
            ArtifactKind.DECK -> envelope.decodeDeck()
                ?.let { Destination.Deck(envelope.draftId, it) }
            ArtifactKind.MODULE -> envelope.decodeModule()
                ?.let { Destination.Module(envelope.draftId, it) }
            ArtifactKind.COURSE -> envelope.decodeCourse()
                ?.let { Destination.Course(envelope.draftId, it) }
            ArtifactKind.CHEAT_SHEET -> envelope.decodeCheatSheet()
                ?.let { Destination.CheatSheet(envelope.draftId, it) }
            ArtifactKind.EXAM -> envelope.decodeExamPaper()
                ?.let { Destination.Exam(envelope.draftId, it) }
            null -> null
        }
        if (destination != null) onOpen(destination)
    }

    CreatePage(
        title = stringResource(R.string.cr_hub_title),
        description = stringResource(R.string.cr_hub_description),
        eyebrow = stringResource(R.string.cr_create_eyebrow),
        onBack = onBack,
    ) {
        if (isDemo) {
            item(key = "demo") {
                StatusMessage(
                    title = stringResource(R.string.cr_demo_cannot_save_title),
                    body = stringResource(R.string.cr_demo_cannot_save_body),
                    status = KnowlyStatus.Warning,
                )
            }
        }
        if (loadError != null) {
            item(key = "error") {
                StatusMessage(
                    title = stringResource(R.string.cr_load_failed_title),
                    body = stringResource(
                        if (loadError == CreateLoadError.NOT_FOUND) {
                            R.string.cr_not_found_body
                        } else {
                            R.string.cr_load_failed_body
                        },
                    ),
                    status = KnowlyStatus.Destructive,
                )
            }
        }
        item(key = "new") {
            // Clear primary action: what to create, as airy type
            // tiles (two across, one across at large font / narrow
            // width) instead of seven equal competing rows.
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
                KnowlySectionHeader(
                    text = stringResource(R.string.cr_create_new),
                )
                val choices: List<@Composable (Modifier) -> Unit> = listOf(
                    { modifier ->
                        HubCard(
                            icon = KnowlyIcons.Layers,
                            title = stringResource(R.string.cr_new_deck),
                            body = stringResource(R.string.cr_new_deck_body),
                            modifier = modifier,
                            onClick = {
                                val sessionId = newLocalId("new-deck")
                                onOpen(
                                    Destination.Deck(
                                        draftSlotId(
                                            ArtifactKind.DECK, null, sessionId,
                                        ),
                                        DeckDraft(),
                                    ),
                                )
                            },
                        )
                    },
                    { modifier ->
                        HubCard(
                            icon = KnowlyIcons.BookOpen,
                            title = stringResource(R.string.cr_new_module),
                            body = stringResource(R.string.cr_new_module_body),
                            modifier = modifier,
                            onClick = {
                                val draft = ModuleDraft()
                                onOpen(
                                    Destination.Module(
                                        draftSlotId(
                                            ArtifactKind.MODULE,
                                            draft.id, draft.id,
                                        ),
                                        draft,
                                    ),
                                )
                            },
                        )
                    },
                    { modifier ->
                        HubCard(
                            icon = KnowlyIcons.GraduationCap,
                            title = stringResource(R.string.cr_new_course),
                            body = stringResource(R.string.cr_new_course_body),
                            modifier = modifier,
                            onClick = {
                                val draft = CourseDraft()
                                onOpen(
                                    Destination.Course(
                                        draftSlotId(
                                            ArtifactKind.COURSE,
                                            draft.id, draft.id,
                                        ),
                                        draft,
                                    ),
                                )
                            },
                        )
                    },
                    { modifier ->
                        HubCard(
                            icon = KnowlyIcons.ListChecks,
                            title = stringResource(R.string.cr_new_cheat_sheet),
                            body = stringResource(
                                R.string.cr_new_cheat_sheet_body,
                            ),
                            modifier = modifier,
                            onClick = {
                                val draft = CheatSheetDraft()
                                onOpen(
                                    Destination.CheatSheet(
                                        draftSlotId(
                                            ArtifactKind.CHEAT_SHEET,
                                            draft.id, draft.id,
                                        ),
                                        draft,
                                    ),
                                )
                            },
                        )
                    },
                    { modifier ->
                        HubCard(
                            icon = KnowlyIcons.Award,
                            title = stringResource(R.string.cr_new_exam),
                            body = stringResource(R.string.cr_new_exam_body),
                            modifier = modifier,
                            onClick = {
                                val draft = ExamPaperDraft()
                                onOpen(
                                    Destination.Exam(
                                        draftSlotId(
                                            ArtifactKind.EXAM,
                                            draft.id, draft.id,
                                        ),
                                        draft,
                                    ),
                                )
                            },
                        )
                    },
                )
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val columns = if (
                        maxWidth < 340.dp ||
                        LocalDensity.current.fontScale >= 1.4f
                    ) {
                        1
                    } else {
                        2
                    }
                    Column(
                        verticalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Md),
                    ) {
                        choices.chunked(columns).forEach { rowChoices ->
                            Row(
                                horizontalArrangement =
                                    Arrangement.spacedBy(KnowlySpacing.Md),
                            ) {
                                rowChoices.forEach { choice ->
                                    choice(Modifier.weight(1f))
                                }
                                repeat(columns - rowChoices.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
        item(key = "forge") {
            // Forge is the one hero: bigger, sheet elevation, clear
            // call to action — not a sixth equal row.
            KnowlyCard(
                onClick = { onOpen(Destination.Forge) },
                contentDescription = stringResource(R.string.cr_forge_title) +
                    ". " + stringResource(R.string.cr_forge_card_body),
                variant = KnowlyCardVariant.Sheet,
                contentPadding = PaddingValues(
                    KnowlySpacing.CardPaddingRoomy,
                ),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Md),
                ) {
                    KnowlyIconTile(
                        icon = KnowlyIcons.Sparkles,
                        size = 56.dp,
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Xs),
                    ) {
                        Text(
                            text = stringResource(R.string.cr_forge_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = LocalKnowlyPalette.current.foreground,
                        )
                        Text(
                            text = stringResource(R.string.cr_forge_card_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = LocalKnowlyPalette.current.mutedForeground,
                        )
                        KnowlyChip(
                            text = stringResource(
                                R.string.cr_forge_build_prompt,
                            ),
                            selected = true,
                        )
                    }
                    KnowlyIcon(
                        icon = KnowlyIcons.ChevronRight,
                        tint = LocalKnowlyPalette.current.mutedForeground,
                    )
                }
            }
        }
        item(key = "productivity") {
            ExistingRow(
                title = stringResource(R.string.cr_productivity_title),
                subtitle = stringResource(R.string.cr_productivity_card_body),
                enabled = true,
                actionText = stringResource(R.string.cr_open),
                onClick = { onOpen(Destination.Productivity) },
            )
        }
        if (drafts.isNotEmpty()) {
            item(key = "drafts") {
                Column(
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
                ) {
                    KnowlySectionHeader(
                        text = stringResource(R.string.cr_recovered_drafts),
                    )
                    Text(
                        text = stringResource(R.string.cr_recovered_drafts_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalKnowlyPalette.current.mutedForeground,
                    )
                    drafts.forEach { envelope ->
                        KnowlyCard(variant = KnowlyCardVariant.Flat) {
                            Column(
                                verticalArrangement = Arrangement
                                    .spacedBy(KnowlySpacing.Sm),
                            ) {
                                Text(
                                    text = envelope.title.ifBlank {
                                        stringResource(R.string.cr_untitled)
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = LocalKnowlyPalette.current.foreground,
                                )
                                Text(
                                    text = kindLabel(envelope.artifactKind()),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = LocalKnowlyPalette.current
                                        .mutedForeground,
                                )
                                ButtonRow {
                                    KnowlyButton(
                                        text = stringResource(R.string.cr_resume),
                                        onClick = { resumeDraft(envelope) },
                                        variant = KnowlyButtonVariant.Primary,
                                        size = KnowlyControlSize.Small,
                                    )
                                    KnowlyButton(
                                        text = stringResource(R.string.cr_discard),
                                        onClick = {
                                            scope.launch {
                                                draftStore.delete(envelope.draftId)
                                                drafts = draftStore.list()
                                            }
                                        },
                                        variant = KnowlyButtonVariant.Ghost,
                                        size = KnowlyControlSize.Small,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        item(key = "existing") {
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
                KnowlySectionHeader(
                    text = stringResource(R.string.cr_edit_existing),
                )
                Spacer(Modifier.height(KnowlySpacing.Xs))
                val lib = library
                val struct = structured
                if (lib == null && struct == null) {
                    Text(
                        text = stringResource(R.string.cr_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalKnowlyPalette.current.mutedForeground,
                    )
                } else if (
                    lib?.decks.isNullOrEmpty() &&
                    struct?.courses.isNullOrEmpty() &&
                    struct?.modules.isNullOrEmpty() &&
                    struct?.cheatSheets.isNullOrEmpty() &&
                    exams.isEmpty()
                ) {
                    KnowlyEmptyState(
                        title = stringResource(R.string.cr_nothing_to_edit_title),
                        body = stringResource(R.string.cr_nothing_to_edit_body),
                        icon = KnowlyIcons.Inbox,
                    )
                } else {
                    lib?.decks?.forEach { deck ->
                        ExistingRow(
                            title = deck.title,
                            subtitle = stringResource(
                                R.string.cr_existing_deck_meta,
                                deck.subject,
                                pluralStringResource(
                                    R.plurals.cr_count_questions,
                                    deck.cardCount, deck.cardCount,
                                ),
                            ),
                            enabled = !opening,
                            onClick = {
                                openExisting(ArtifactKind.DECK, deck.id.value)
                            },
                        )
                    }
                    struct?.modules?.forEach { module ->
                        ExistingRow(
                            title = module.title,
                            subtitle = stringResource(
                                R.string.cr_existing_module_meta,
                                module.subject,
                                pluralStringResource(
                                    R.plurals.cr_count_blocks,
                                    module.blockCount, module.blockCount,
                                ),
                                pluralStringResource(
                                    R.plurals.cr_count_checkpoints,
                                    module.checkpointCount,
                                    module.checkpointCount,
                                ),
                            ),
                            enabled = !opening,
                            onClick = {
                                openExisting(ArtifactKind.MODULE, module.id.value)
                            },
                        )
                    }
                    struct?.courses?.forEach { course ->
                        ExistingRow(
                            title = course.title,
                            subtitle = stringResource(
                                R.string.cr_existing_course_meta,
                                course.subject,
                                pluralStringResource(
                                    R.plurals.cr_count_lessons,
                                    course.lessonCount, course.lessonCount,
                                ),
                                pluralStringResource(
                                    R.plurals.cr_count_checkpoints,
                                    course.checkpointCount,
                                    course.checkpointCount,
                                ),
                            ),
                            enabled = !opening,
                            onClick = {
                                openExisting(ArtifactKind.COURSE, course.id.value)
                            },
                        )
                    }
                    exams.forEach { exam ->
                        ExistingRow(
                            title = exam.title,
                            subtitle = stringResource(
                                R.string.cr_existing_exam_meta,
                                exam.subject,
                                pluralStringResource(
                                    R.plurals.cr_count_questions,
                                    exam.questions.size, exam.questions.size,
                                ),
                                pluralStringResource(
                                    R.plurals.cr_count_marks,
                                    if (exam.totalPoints == 1.0) 1 else 2,
                                    examNumberText(exam.totalPoints),
                                ),
                            ),
                            enabled = !opening,
                            onClick = {
                                openExisting(ArtifactKind.EXAM, exam.id)
                            },
                        )
                    }
                    struct?.cheatSheets?.forEach { sheet ->
                        ExistingRow(
                            title = sheet.title,
                            subtitle = stringResource(
                                R.string.cr_existing_cheat_meta,
                                sheet.subject,
                                pluralStringResource(
                                    R.plurals.cr_count_sections,
                                    sheet.sectionCount, sheet.sectionCount,
                                ),
                                pluralStringResource(
                                    R.plurals.cr_count_points,
                                    sheet.pointCount, sheet.pointCount,
                                ),
                            ),
                            enabled = !opening,
                            onClick = {
                                openExisting(
                                    ArtifactKind.CHEAT_SHEET, sheet.id.value,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

/** Airy create-type tile: icon on top, title, one calm line. */
@Composable
private fun HubCard(
    icon: ImageVector,
    title: String,
    body: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    KnowlyCard(
        modifier = modifier,
        onClick = onClick,
        contentDescription = "$title. $body",
        variant = KnowlyCardVariant.Flat,
        contentPadding = PaddingValues(KnowlySpacing.Lg),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
            KnowlyIconTile(icon = icon, size = 48.dp)
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = LocalKnowlyPalette.current.foreground,
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKnowlyPalette.current.mutedForeground,
            )
        }
    }
}

/**
 * De-carded list row: title/body and the action label on the paper
 * with a hairline below — a long edit list reads as one list, not
 * a stack of competing cards. 48dp floor, merged semantics.
 */
@Composable
private fun ExistingRow(
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit,
    actionText: String? = null,
) {
    val palette = LocalKnowlyPalette.current
    val action = actionText ?: stringResource(R.string.cr_edit)
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = KnowlyMinTarget)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(color = palette.primary),
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                )
                .semantics(mergeDescendants = true) {
                    contentDescription = "$title. $subtitle"
                }
                .padding(vertical = KnowlySpacing.Md),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xxs),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.foreground,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.mutedForeground,
                )
            }
            Text(
                text = action,
                style = MaterialTheme.typography.labelLarge,
                color = palette.primary,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(KnowlyBorder.Hairline)
                .background(palette.border),
        )
    }
}

@Composable
private fun kindLabel(kind: ArtifactKind?): String = stringResource(
    when (kind) {
        ArtifactKind.DECK -> R.string.cr_kind_deck
        ArtifactKind.MODULE -> R.string.cr_kind_module
        ArtifactKind.COURSE -> R.string.cr_kind_course
        ArtifactKind.CHEAT_SHEET -> R.string.cr_kind_cheat_sheet
        ArtifactKind.EXAM -> R.string.cr_kind_exam
        null -> R.string.cr_kind_unknown
    },
)
