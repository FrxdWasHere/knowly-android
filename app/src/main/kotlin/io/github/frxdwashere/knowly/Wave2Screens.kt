package io.github.frxdwashere.knowly

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBanner
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEmptyState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPageHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.auth.AccountAuthGateway
import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.AuthState
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.model.CheatSheetId
import io.github.frxdwashere.knowly.core.model.CourseId
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckQuestion
import io.github.frxdwashere.knowly.core.model.ModuleId
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.data.library.PaperExamGradeQuestion
import io.github.frxdwashere.knowly.data.library.PaperPrintConfig
import io.github.frxdwashere.knowly.data.library.db.AchievementUnlockEntity
import io.github.frxdwashere.knowly.data.library.db.ExamAttemptEntity
import io.github.frxdwashere.knowly.data.library.db.FocusBlockEntity
import io.github.frxdwashere.knowly.data.library.db.KnowlyDatabase
import io.github.frxdwashere.knowly.data.library.db.LearningPathEntity
import io.github.frxdwashere.knowly.data.library.db.StudySittingSnapshotEntity
import io.github.frxdwashere.knowly.feature.notebooks.data.FileBundleMediaStore
import io.github.frxdwashere.knowly.feature.notebooks.data.FileNotebookStore
import io.github.frxdwashere.knowly.feature.notebooks.data.NotebookLibrary
import io.github.frxdwashere.knowly.feature.notebooks.media.AndroidNotebookAudioPlayer
import io.github.frxdwashere.knowly.feature.notebooks.media.AndroidNotebookAudioRecorder
import io.github.frxdwashere.knowly.feature.notebooks.media.AndroidNotebookImageImporter
import io.github.frxdwashere.knowly.feature.notebooks.media.AndroidNotebookPdfImporter
import io.github.frxdwashere.knowly.feature.notebooks.ui.NotebookController
import io.github.frxdwashere.knowly.feature.notebooks.ui.NotebookEditorScreen
import io.github.frxdwashere.knowly.feature.notebooks.ui.NotebookLibraryScreen
import io.github.frxdwashere.knowly.feature.print.builders.PreservedPrintQuestion
import io.github.frxdwashere.knowly.feature.print.builders.PrintDocumentBuilders
import io.github.frxdwashere.knowly.feature.print.model.CustomPaperSize
import io.github.frxdwashere.knowly.feature.print.model.DeckPrintMode
import io.github.frxdwashere.knowly.feature.print.model.ExamHeader
import io.github.frxdwashere.knowly.feature.print.model.HeaderAlign
import io.github.frxdwashere.knowly.feature.print.model.NumberStyle
import io.github.frxdwashere.knowly.feature.print.model.OptionCase
import io.github.frxdwashere.knowly.feature.print.model.PaperFontScale
import io.github.frxdwashere.knowly.feature.print.model.PaperOrientation
import io.github.frxdwashere.knowly.feature.print.model.PaperSizeId
import io.github.frxdwashere.knowly.feature.print.model.PaperTypeface
import io.github.frxdwashere.knowly.feature.print.model.PrintDocument
import io.github.frxdwashere.knowly.feature.print.model.PrintMarginsMm
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import io.github.frxdwashere.knowly.feature.print.model.PrintStyle
import io.github.frxdwashere.knowly.feature.print.ui.PrintStudioScreen
import io.github.frxdwashere.knowly.feature.social.AccountCallbacks
import io.github.frxdwashere.knowly.feature.social.AccountScreen
import io.github.frxdwashere.knowly.feature.social.AccountUiState
import io.github.frxdwashere.knowly.feature.social.BulletinPost
import io.github.frxdwashere.knowly.feature.social.ChatDrafts
import io.github.frxdwashere.knowly.feature.social.ChatMediaError
import io.github.frxdwashere.knowly.feature.social.ChatMessage
import io.github.frxdwashere.knowly.feature.social.SharedPrefsChatDraftStore
import io.github.frxdwashere.knowly.feature.social.ChatRealtimeHandle
import io.github.frxdwashere.knowly.feature.social.ACTIVITY_PAGE_SIZE
import io.github.frxdwashere.knowly.feature.social.DuelRoute
import io.github.frxdwashere.knowly.feature.social.FriendLookupError
import io.github.frxdwashere.knowly.feature.social.FriendLookupKind
import io.github.frxdwashere.knowly.feature.social.LiveRoomRoute
import io.github.frxdwashere.knowly.feature.social.LoginScreen
import io.github.frxdwashere.knowly.feature.social.PasswordResetScreen
import io.github.frxdwashere.knowly.feature.social.ReportReason
import io.github.frxdwashere.knowly.feature.social.ReportTargetKind
import io.github.frxdwashere.knowly.feature.social.SocialCallbacks
import io.github.frxdwashere.knowly.feature.social.SocialNotificationCounts
import io.github.frxdwashere.knowly.feature.social.SocialRealtime
import io.github.frxdwashere.knowly.feature.social.SocialRepository
import io.github.frxdwashere.knowly.feature.social.SocialScreen
import io.github.frxdwashere.knowly.feature.social.StreakRacesScreen
import io.github.frxdwashere.knowly.feature.social.StudyRoomRoute
import io.github.frxdwashere.knowly.feature.social.SocialUiState
import io.github.frxdwashere.knowly.feature.social.LeagueHistorySnapshot
import io.github.frxdwashere.knowly.feature.social.LeagueSyncResult
import io.github.frxdwashere.knowly.feature.social.DuelWinBonusRecorder
import io.github.frxdwashere.knowly.feature.social.LiveRoomSessionRecorder
import io.github.frxdwashere.knowly.feature.social.ShareCreateCard
import io.github.frxdwashere.knowly.feature.social.PublicProfileError
import io.github.frxdwashere.knowly.feature.social.PublicProfileUiState
import io.github.frxdwashere.knowly.feature.social.PublishedDeck
import io.github.frxdwashere.knowly.feature.social.ShareOpenError
import io.github.frxdwashere.knowly.feature.social.SocialProfile
import io.github.frxdwashere.knowly.feature.social.SharedResource
import io.github.frxdwashere.knowly.feature.social.SocialException
import io.github.frxdwashere.knowly.feature.social.SocialFailure
import io.github.frxdwashere.knowly.feature.studysystems.DrillPhase
import io.github.frxdwashere.knowly.feature.studysystems.ExamAttemptRecord
import io.github.frxdwashere.knowly.feature.studysystems.KnowlyStudySystemsRepository
import io.github.frxdwashere.knowly.feature.studysystems.LearningPath
import io.github.frxdwashere.knowly.feature.studysystems.PathNode
import io.github.frxdwashere.knowly.feature.studysystems.PathNodeState
import io.github.frxdwashere.knowly.feature.studysystems.SittingMode
import io.github.frxdwashere.knowly.feature.studysystems.SittingPhase
import io.github.frxdwashere.knowly.feature.studysystems.StudyStrings
import io.github.frxdwashere.knowly.feature.studysystems.StudySystemsController
import io.github.frxdwashere.knowly.feature.studysystems.StudySystemsStore
import io.github.frxdwashere.knowly.feature.studysystems.conceptDrillEntries
import io.github.frxdwashere.knowly.feature.studysystems.derivePoolLearningPath
import io.github.frxdwashere.knowly.feature.studysystems.evaluateAchievements
import io.github.frxdwashere.knowly.feature.studysystems.libraryStats
import io.github.frxdwashere.knowly.feature.studysystems.questionBankEntries
import io.github.frxdwashere.knowly.feature.studysystems.repairPoolLearningPath
import io.github.frxdwashere.knowly.feature.studysystems.shouldChimeFocusPhaseChange
import io.github.frxdwashere.knowly.feature.studysystems.tagDrillEntries
import io.github.frxdwashere.knowly.feature.studysystems.ui.AchievementsScreen
import io.github.frxdwashere.knowly.feature.studysystems.ui.ArenaQueueScreen
import io.github.frxdwashere.knowly.feature.studysystems.ui.CardBrowserScreen
import io.github.frxdwashere.knowly.feature.studysystems.ui.CramQueueScreen
import io.github.frxdwashere.knowly.feature.studysystems.ui.DrillSittingScreen
import io.github.frxdwashere.knowly.feature.studysystems.ui.ExamPaperStrings
import io.github.frxdwashere.knowly.feature.studysystems.ui.ExamPracticeStrings
import io.github.frxdwashere.knowly.feature.studysystems.ui.ExamQueueScreen
import io.github.frxdwashere.knowly.feature.studysystems.ui.FocusQueueScreen
import io.github.frxdwashere.knowly.feature.studysystems.ui.LearningPathScreen
import io.github.frxdwashere.knowly.feature.studysystems.ui.LeechesScreen
import io.github.frxdwashere.knowly.feature.studysystems.ui.QuestionBankScreen
import io.github.frxdwashere.knowly.feature.studysystems.ui.RepairQueueScreen
import io.github.frxdwashere.knowly.feature.studysystems.ui.SittingScreen
import io.github.frxdwashere.knowly.feature.studysystems.ui.StatsScreen
import io.github.frxdwashere.knowly.feature.studysystems.ui.StudySurface
import io.github.frxdwashere.knowly.feature.studysystems.ui.StudySystemsHub
import io.github.frxdwashere.knowly.feature.studysystems.ui.TagExplorerScreen
import io.github.frxdwashere.knowly.feature.studysystems.ui.WeakSpotsScreen
import io.github.frxdwashere.knowly.feature.studysystems.ui.playFocusChime
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Wave 2 shell integration: Room-backed study-systems store, the
 * study-systems / notebooks / print routes, and the fail-closed
 * account/social surfaces. No network type is constructed here:
 * gates are closed, config is null, and there is no INTERNET
 * permission in the manifest.
 */
class RoomStudySystemsStore(
    private val database: KnowlyDatabase,
) : StudySystemsStore {
    private fun key(profile: AppProfile): String = profile.name

    override suspend fun saveSnapshot(profile: AppProfile, snapshot: String) {
        database.studySystemsDao().upsertSnapshot(
            StudySittingSnapshotEntity(key(profile), snapshot, System.currentTimeMillis()),
        )
    }

    override suspend fun loadSnapshot(profile: AppProfile): String? =
        database.studySystemsDao().snapshot(key(profile))

    override suspend fun clearSnapshot(profile: AppProfile) {
        database.studySystemsDao().clearSnapshot(key(profile))
    }

    override suspend fun recordExamAttempt(profile: AppProfile, attempt: ExamAttemptRecord) {
        database.studySystemsDao().insertExamAttempt(
            ExamAttemptEntity(
                sessionId = attempt.sessionId,
                profile = key(profile),
                deckIdsJson = buildJsonArray {
                    attempt.deckIds.forEach { add(JsonPrimitive(it)) }
                }.toString(),
                total = attempt.total,
                correct = attempt.correct,
                accuracyPercent = attempt.accuracyPercent,
                passed = attempt.passed,
                durationMs = attempt.durationMs,
                finishedAtMs = attempt.finishedAtMs,
            ),
        )
    }

    override suspend fun examAttempts(profile: AppProfile): List<ExamAttemptRecord> =
        database.studySystemsDao().examAttempts(key(profile)).map { row ->
            ExamAttemptRecord(
                sessionId = row.sessionId,
                deckIds = runCatching {
                    Json.parseToJsonElement(row.deckIdsJson).jsonArray
                        .mapNotNull { it.jsonPrimitive.contentOrNull }
                }.getOrDefault(emptyList()),
                total = row.total,
                correct = row.correct,
                accuracyPercent = row.accuracyPercent,
                passed = row.passed,
                durationMs = row.durationMs,
                finishedAtMs = row.finishedAtMs,
            )
        }

    override suspend fun savePath(profile: AppProfile, path: LearningPath) {
        val nodes = buildJsonArray {
            path.nodes.forEach { node ->
                add(
                    buildJsonObject {
                        put("id", node.id)
                        put("title", node.title)
                        putJsonArray("cardKeys") {
                            node.cardKeys.forEach { add(JsonPrimitive(it)) }
                        }
                    },
                )
            }
        }
        database.studySystemsDao().upsertPath(
            LearningPathEntity(
                profile = key(profile),
                pathId = path.id,
                deckId = path.deckId,
                title = path.title,
                nodesJson = nodes.toString(),
                updatedAtMs = System.currentTimeMillis(),
            ),
        )
    }

    override suspend fun loadPaths(profile: AppProfile): List<LearningPath> =
        database.studySystemsDao().paths(key(profile)).map { row ->
            val nodes = runCatching {
                Json.parseToJsonElement(row.nodesJson).jsonArray.map { element ->
                    val obj: JsonObject = element.jsonObject
                    val keys: JsonArray = obj["cardKeys"]?.jsonArray ?: JsonArray(emptyList())
                    PathNode(
                        id = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        cardKeys = keys.mapNotNull { it.jsonPrimitive.contentOrNull },
                        // State/progress are derived on repair, never trusted.
                        state = PathNodeState.LOCKED,
                        doneCards = 0,
                        weakCards = 0,
                        estimatedMinutes = 1,
                    )
                }
            }.getOrDefault(emptyList())
            LearningPath(row.pathId, row.deckId, row.title, nodes)
        }

    override suspend fun recordAchievementUnlocks(
        profile: AppProfile,
        ids: List<String>,
        unlockedAtMs: Long,
    ): List<String> {
        val fresh = mutableListOf<String>()
        for (id in ids) {
            val rowId = database.studySystemsDao().insertUnlock(
                AchievementUnlockEntity(key(profile), id, unlockedAtMs),
            )
            if (rowId != -1L) fresh += id
        }
        return fresh
    }

    override suspend fun achievementUnlocks(profile: AppProfile): Map<String, Long> =
        database.studySystemsDao().unlocks(key(profile))
            .associate { it.achievementId to it.unlockedAtMs }

    override suspend fun recordFocusBlock(
        profile: AppProfile,
        workMs: Long,
        finishedAtMs: Long,
    ) {
        if (workMs <= 0) return
        database.studySystemsDao().insertFocusBlock(
            FocusBlockEntity(profile = key(profile), workMs = workMs, finishedAtMs = finishedAtMs),
        )
    }

    override suspend fun focusWorkMsTotal(profile: AppProfile): Long =
        database.studySystemsDao().focusWorkMsTotal(key(profile))
}

@Composable
internal fun Wave2BackBar(onBack: () -> Unit) {
    KnowlySecondaryButton(
        text = stringResource(R.string.w2_back),
        onClick = onBack,
        fillWidth = false,
        // Shell applies statusBars ∪ displayCutout insets; only the
        // local breathing room remains here (no double padding).
        modifier = Modifier.padding(start = 12.dp, top = 8.dp),
    )
}

/**
 * Sitting seed for a study-systems surface.
 *
 * The DEMO profile is seeded sample content and the profile the
 * QA crawl / study smoke drive, so its seed is a fixed constant
 * (salted per surface so exam/cram/arena/focus/drill do not all
 * deal the same shuffle of a shared pool): the queue preview and
 * the sitting it starts are identical on every visit and every
 * run, which is what makes the 11-exam-sitting pixel frame
 * reproducible (previously a wall-clock seed dealt a fresh
 * Question 1 from the demo pool each run). Real profiles keep
 * the wall-clock seed, so a fresh shuffle per visit is unchanged
 * for actual study.
 */
internal const val DEMO_SITTING_SEED: Int = 0x4B4E4F57 // "KNOW"

internal fun sittingSeed(
    profile: AppProfile,
    surface: StudySurface,
    nowMs: Long = System.currentTimeMillis(),
): Int = if (profile == AppProfile.DEMO) {
    // Golden-ratio salt per surface, as in SittingEngine's
    // per-question seed mixing.
    DEMO_SITTING_SEED xor (surface.ordinal * -1640531527)
} else {
    nowMs.toInt()
}

@Composable
internal fun StudySystemsRoute(
    repository: KnowlyRepository,
    database: KnowlyDatabase,
    profile: AppProfile,
    languageTag: String,
    initialSurface: String,
    onBack: () -> Unit,
) {
    val strings = remember(languageTag) { StudyStrings.forTag(languageTag) }
    val store = remember(database) { RoomStudySystemsStore(database) }
    val controller = remember(repository, store, profile) {
        StudySystemsController(KnowlyStudySystemsRepository(repository, store), profile)
    }
    val scope = rememberCoroutineScope()
    val library by controller.library.collectAsStateWithLifecycle()
    val sitting by controller.sitting.collectAsStateWithLifecycle()
    val drill by controller.drill.collectAsStateWithLifecycle()
    var surface by remember(initialSurface, profile) {
        mutableStateOf(
            runCatching { StudySurface.valueOf(initialSurface) }.getOrNull(),
        )
    }
    var sittingVisible by remember(profile) { mutableStateOf(false) }
    var restored by remember(profile) { mutableStateOf(false) }
    var loadFailed by remember(profile) { mutableStateOf(false) }
    // Tick state is held, never read in this route's composition
    // while a sitting is visible: SittingScreen reads it through
    // the provider in its countdown leaf only, so the 1s tick no
    // longer recomposes the whole route/sitting each second.
    // Non-sitting surfaces below read the value directly; they are
    // not composed while the timer runs.
    val nowMsState = remember { mutableLongStateOf(System.currentTimeMillis()) }
    val nowMsProvider = remember(nowMsState) { { nowMsState.longValue } }
    var unlocks by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    // Focus chime toggle: session state, default on (web focus.tsx
    // keeps it in page state, not a persisted setting).
    var focusChimeOn by remember { mutableStateOf(true) }

    LaunchedEffect(controller) {
        try {
            controller.load()
            val resumed = controller.restoreSitting()
            restored = (resumed != null && !resumed.isComplete) ||
                (controller.drill.value?.isComplete == false)
            unlocks = store.achievementUnlocks(profile)
            // Persist any live-earned achievements (idempotent).
            val lib = controller.library.value
            if (lib != null) {
                val earned = evaluateAchievements(lib.progress, lib.decks, lib.examGrade)
                    .filter { it.unlocked }.map { it.id }
                if (earned.isNotEmpty()) {
                    store.recordAchievementUnlocks(
                        profile, earned, System.currentTimeMillis(),
                    )
                    unlocks = store.achievementUnlocks(profile)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            loadFailed = true
        }
    }

    // 1s host timer: exam auto-submit, Arena timeout, Focus rollover
    // (heterogeneous drill/mode sitting and legacy native alike).
    LaunchedEffect(
        sittingVisible, sitting?.sessionId, sitting?.isComplete,
        drill?.sessionId, drill?.isComplete,
    ) {
        if (!sittingVisible) return@LaunchedEffect
        controller.tick(System.currentTimeMillis())
        while (true) {
            delay(1_000)
            nowMsState.longValue = System.currentTimeMillis()
            val drillWasBreak = controller.drill.value
                ?.takeIf { it.mode == SittingMode.FOCUS }
                ?.let { it.phase == DrillPhase.BREAK }
            val sittingWasBreak = controller.sitting.value
                ?.takeIf { it.config.mode == SittingMode.FOCUS }
                ?.let { it.phase == SittingPhase.BREAK }
            controller.tick(nowMsState.longValue)
            // Web beeps only when the timer rolls a phase over;
            // manual Skip phase / Resume never reach this path.
            val drillIsBreak = controller.drill.value
                ?.takeIf { it.mode == SittingMode.FOCUS }
                ?.let { it.phase == DrillPhase.BREAK }
            val sittingIsBreak = controller.sitting.value
                ?.takeIf { it.config.mode == SittingMode.FOCUS }
                ?.let { it.phase == SittingPhase.BREAK }
            if ((drillWasBreak != null && drillIsBreak != null &&
                    shouldChimeFocusPhaseChange(
                        drillWasBreak, drillIsBreak, focusChimeOn,
                    )) ||
                (sittingWasBreak != null && sittingIsBreak != null &&
                    shouldChimeFocusPhaseChange(
                        sittingWasBreak, sittingIsBreak, focusChimeOn,
                    ))
            ) {
                playFocusChime()
            }
            if (controller.sitting.value?.isComplete == true ||
                controller.drill.value?.isComplete == true
            ) break
        }
    }

    // Commit a completed sitting exactly once (controller + data layer
    // are both idempotent), then refresh unlocks.
    LaunchedEffect(sitting?.isComplete, sitting?.sessionId) {
        val state = sitting ?: return@LaunchedEffect
        if (!state.isComplete) return@LaunchedEffect
        try {
            val today = LocalDate.now()
            controller.commitCompleted(
                todayKey = today.toString(),
                yesterdayKey = today.minusDays(1).toString(),
                nowMs = System.currentTimeMillis(),
            )
            unlocks = store.achievementUnlocks(profile)
            restored = false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Commit is replay-safe; Done/back keeps the result visible
            // and a later visit retries through restore/commit.
        }
    }

    // Commit a completed heterogeneous drill exactly once.
    LaunchedEffect(drill?.isComplete, drill?.sessionId) {
        val state = drill ?: return@LaunchedEffect
        if (!state.isComplete) return@LaunchedEffect
        try {
            val today = LocalDate.now()
            controller.commitCompletedDrill(
                todayKey = today.toString(),
                yesterdayKey = today.minusDays(1).toString(),
                nowMs = System.currentTimeMillis(),
            )
            unlocks = store.achievementUnlocks(profile)
            restored = false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Replay-safe; a later visit retries through restore.
        }
    }

    fun startSitting(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
                sittingVisible = true
                restored = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                loadFailed = true
            }
        }
    }

    BackHandler {
        when {
            sittingVisible -> sittingVisible = false
            surface != null -> surface = null
            else -> onBack()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Wave2BackBar {
            when {
                sittingVisible -> sittingVisible = false
                surface != null -> surface = null
                else -> onBack()
            }
        }
        val lib = library
        when {
            loadFailed && lib == null -> KnowlyEmptyState(
                title = stringResource(R.string.w2_load_failed),
                body = stringResource(R.string.w2_load_failed),
            )
            lib == null -> Text(
                text = stringResource(R.string.w2_loading),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(KnowlySpacing.GutterCompact),
            )
            sittingVisible && drill != null -> DrillSittingScreen(
                state = drill!!,
                strings = strings,
                examStrings = if (strings.filipino) {
                    ExamPaperStrings.Filipino
                } else {
                    ExamPaperStrings.English
                },
                practiceStrings = if (strings.filipino) {
                    ExamPracticeStrings.Filipino
                } else {
                    ExamPracticeStrings.English
                },
                onAnswer = { submission ->
                    scope.launch {
                        controller.answerDrill(
                            submission, System.currentTimeMillis(),
                        )
                    }
                },
                onSkip = {
                    scope.launch {
                        controller.skipDrill(System.currentTimeMillis())
                    }
                },
                onSelfMark = { mark ->
                    scope.launch {
                        controller.selfMarkDrill(
                            mark, System.currentTimeMillis(),
                        )
                    }
                },
                onNext = {
                    scope.launch {
                        controller.nextDrill(System.currentTimeMillis())
                    }
                },
                onFinishEarly = {
                    scope.launch {
                        controller.finishDrillEarly(
                            System.currentTimeMillis(),
                        )
                    }
                },
                onDraft = { submission ->
                    scope.launch { controller.draftDrill(submission) }
                },
                onFlag = { scope.launch { controller.flagDrill() } },
                onGoTo = { index ->
                    scope.launch {
                        controller.goToDrill(
                            index, System.currentTimeMillis(),
                        )
                    }
                },
                onSubmitExam = {
                    scope.launch {
                        controller.submitDrillExam(
                            System.currentTimeMillis(),
                        )
                    }
                },
                onResume = {
                    scope.launch {
                        controller.resumeDrillBreak(
                            System.currentTimeMillis(),
                        )
                    }
                },
                onSkipPhase = {
                    scope.launch {
                        controller.skipDrillFocusPhase(
                            System.currentTimeMillis(),
                        )
                    }
                },
                chimeOn = focusChimeOn,
                onToggleChime = { focusChimeOn = !focusChimeOn },
                nowMsProvider = nowMsProvider,
                onDone = {
                    sittingVisible = false
                    surface = null
                    scope.launch { runCatching { controller.load() } }
                },
            )
            sittingVisible && sitting != null -> SittingScreen(
                state = sitting!!,
                strings = strings,
                nowMsProvider = nowMsProvider,
                onDraft = { submission -> scope.launch { controller.draft(submission) } },
                onAnswer = { submission ->
                    scope.launch {
                        controller.answer(submission, System.currentTimeMillis())
                    }
                },
                onSkip = { scope.launch { controller.skip(System.currentTimeMillis()) } },
                onNext = { scope.launch { controller.next(System.currentTimeMillis()) } },
                onFlag = { scope.launch { controller.flag() } },
                onGoTo = { index ->
                    scope.launch { controller.goTo(index, System.currentTimeMillis()) }
                },
                onSubmitExam = {
                    scope.launch { controller.submitExam(System.currentTimeMillis()) }
                },
                onFinishEarly = {
                    scope.launch { controller.finishEarly(System.currentTimeMillis()) }
                },
                onResume = {
                    scope.launch { controller.resumeBreak(System.currentTimeMillis()) }
                },
                onSkipPhase = {
                    scope.launch {
                        controller.skipFocusPhase(
                            System.currentTimeMillis(),
                        )
                    }
                },
                chimeOn = focusChimeOn,
                onToggleChime = { focusChimeOn = !focusChimeOn },
                onDone = {
                    sittingVisible = false
                    surface = null
                    scope.launch { runCatching { controller.load() } }
                },
            )
            surface == null -> Column {
                if (restored) {
                    KnowlyBanner(
                        title = stringResource(R.string.w2_resume_sitting),
                        actionText = stringResource(R.string.w2_start),
                        onAction = { sittingVisible = true },
                        modifier = Modifier.padding(horizontal = KnowlySpacing.GutterCompact),
                    )
                    Spacer(Modifier.height(KnowlySpacing.Sm))
                }
                StudySystemsHub(
                    library = lib,
                    strings = strings,
                    nowMs = nowMsState.longValue,
                    onOpen = { surface = it },
                )
            }
            else -> when (surface) {
                // Exam / Cram / Arena / Focus preview their whole-pool
                // queue (native + exam-grade) before starting; the
                // seed is minted once per surface visit so the
                // previewed selection is the sitting's queue, and
                // Start carries the whole queue into the
                // heterogeneous mode sitting.
                StudySurface.EXAM -> {
                    val seed = remember(surface, profile) {
                        sittingSeed(profile, StudySurface.EXAM)
                    }
                    ExamQueueScreen(
                        library = lib, strings = strings,
                        nowMs = nowMsState.longValue, seed = seed,
                        onStart = { entries ->
                            startSitting {
                                controller.startModeEntries(
                                    SittingMode.EXAM, entries, seed,
                                    nowMs = System.currentTimeMillis(),
                                    timeLimitMs = 30L * 60_000L,
                                )
                            }
                        },
                    )
                }
                StudySurface.CRAM -> {
                    val seed = remember(surface, profile) {
                        sittingSeed(profile, StudySurface.CRAM)
                    }
                    CramQueueScreen(
                        library = lib, strings = strings,
                        nowMs = nowMsState.longValue, seed = seed,
                        onStart = { entries ->
                            startSitting {
                                controller.startModeEntries(
                                    SittingMode.CRAM, entries, seed,
                                    nowMs = System.currentTimeMillis(),
                                )
                            }
                        },
                    )
                }
                StudySurface.ARENA -> {
                    val seed = remember(surface, profile) {
                        sittingSeed(profile, StudySurface.ARENA)
                    }
                    ArenaQueueScreen(
                        library = lib, strings = strings,
                        nowMs = nowMsState.longValue, seed = seed,
                        onStart = { entries ->
                            startSitting {
                                controller.startModeEntries(
                                    SittingMode.ARENA, entries, seed,
                                    nowMs = System.currentTimeMillis(),
                                )
                            }
                        },
                    )
                }
                StudySurface.FOCUS -> {
                    val seed = remember(surface, profile) {
                        sittingSeed(profile, StudySurface.FOCUS)
                    }
                    FocusQueueScreen(
                        library = lib, strings = strings,
                        nowMs = nowMsState.longValue,
                        onStart = { entries, config ->
                            startSitting {
                                controller.startModeEntries(
                                    SittingMode.FOCUS, entries, seed,
                                    nowMs = System.currentTimeMillis(),
                                    config = config.copy(seed = seed),
                                )
                            }
                        },
                    )
                }
                StudySurface.REPAIR -> RepairQueueScreen(
                    library = lib, strings = strings, nowMs = nowMsState.longValue,
                    onStart = { entries ->
                        startSitting {
                            controller.startDrillEntries(
                                entries,
                                seed = sittingSeed(profile, StudySurface.REPAIR),
                                nowMs = System.currentTimeMillis(),
                            )
                        }
                    },
                )
                StudySurface.LEECHES -> LeechesScreen(
                    library = lib, strings = strings, nowMs = nowMsState.longValue,
                    onDrill = { entries ->
                        startSitting {
                            controller.startDrillEntries(
                                entries,
                                seed = sittingSeed(profile, StudySurface.LEECHES),
                                nowMs = System.currentTimeMillis(),
                            )
                        }
                    },
                    onToggleSuspended = { card ->
                        scope.launch { controller.toggleSuspended(card) }
                    },
                )
                StudySurface.WEAK_SPOTS -> WeakSpotsScreen(
                    library = lib, strings = strings, nowMs = nowMsState.longValue,
                    onDrillConcept = { concept ->
                        // Weak-spot counts and the drill both span
                        // the whole pool, so an exam-grade-only
                        // concept drills. Trimmed match, like the
                        // pool grouping: " Cells " drills as "Cells".
                        val entries = conceptDrillEntries(
                            lib.questionBankEntries(
                                includeSearchHaystack = false,
                            ),
                            concept,
                        )
                        if (entries.isNotEmpty()) startSitting {
                            controller.startDrillEntries(
                                entries,
                                seed = sittingSeed(profile, StudySurface.WEAK_SPOTS),
                                nowMs = System.currentTimeMillis(),
                            )
                        }
                    },
                )
                StudySurface.TAGS -> TagExplorerScreen(
                    library = lib, strings = strings, nowMs = nowMsState.longValue,
                    onOpenTag = { tag ->
                        // Tag counts and the drill both span the
                        // whole pool, so an exam-grade-only tag
                        // drills. Trimmed match, like tagStats:
                        // " bio " drills as "bio".
                        val entries = tagDrillEntries(
                            lib.questionBankEntries(
                                includeSearchHaystack = false,
                            ),
                            tag,
                        )
                        if (entries.isNotEmpty()) startSitting {
                            controller.startDrillEntries(
                                entries,
                                seed = sittingSeed(profile, StudySurface.TAGS),
                                nowMs = System.currentTimeMillis(),
                            )
                        }
                    },
                )
                StudySurface.QUESTION_BANK -> QuestionBankScreen(
                    library = lib, strings = strings, nowMs = nowMsState.longValue,
                    onToggleBookmark = { card ->
                        scope.launch { controller.toggleBookmarked(card) }
                    },
                    onToggleSuspended = { card ->
                        scope.launch { controller.toggleSuspended(card) }
                    },
                )
                StudySurface.CARD_BROWSER -> CardBrowserScreen(
                    library = lib, strings = strings, nowMs = nowMsState.longValue,
                    onToggleBookmark = { card ->
                        scope.launch { controller.toggleBookmarked(card) }
                    },
                    onToggleSuspended = { card ->
                        scope.launch { controller.toggleSuspended(card) }
                    },
                )
                StudySurface.LEARNING_PATH -> {
                    // Whole-pool derivation: exam-grade concepts get
                    // stages and node totals match hub/stats counts,
                    // and the node drill grades the whole node.
                    val entries = remember(lib) {
                        lib.questionBankEntries(
                            includeSearchHaystack = false,
                        )
                    }
                    val path = remember(lib, entries) {
                        derivePoolLearningPath(
                            id = "library",
                            title = strings.learningPath,
                            entries = entries,
                            progress = lib.progress,
                        )
                    }
                    LaunchedEffect(path) {
                        runCatching { store.savePath(profile, path) }
                    }
                    val drillableKeys = remember(entries) {
                        entries.filter { !it.suspended }
                            .mapTo(HashSet()) { it.key }
                    }
                    LearningPathScreen(
                        path = repairPoolLearningPath(path, entries),
                        strings = strings,
                        canStartNode = { node ->
                            node.cardKeys.any { it in drillableKeys }
                        },
                        onStartNode = { keys ->
                            val byKey = entries.associateBy { it.key }
                            val nodeEntries = keys.mapNotNull { byKey[it] }
                                .filter { !it.suspended }
                            if (nodeEntries.isNotEmpty()) startSitting {
                                controller.startDrillEntries(
                                    nodeEntries,
                                    seed = sittingSeed(profile, StudySurface.LEARNING_PATH),
                                    nowMs = System.currentTimeMillis(),
                                )
                            }
                        },
                    )
                }
                StudySurface.ACHIEVEMENTS -> AchievementsScreen(
                    achievements = evaluateAchievements(lib.progress, lib.decks, lib.examGrade)
                        .map { state ->
                            if (state.id in unlocks) state.copy(unlocked = true) else state
                        },
                    strings = strings,
                )
                StudySurface.STATS -> StatsScreen(
                    stats = libraryStats(lib.decks, lib.progress, nowMsState.longValue, examGrade = lib.examGrade),
                    strings = strings,
                )
                null -> Unit
            }
        }
    }
}

// ------------------------------------------------------------ notebooks

private fun notebookRoot(context: Context, profile: AppProfile): File =
    File(context.filesDir, "notebooks-" + profile.name.lowercase())

/**
 * Write the export file on IO, then launch the chooser on the
 * caller's thread (Main): callers used to wrap the whole function
 * in Dispatchers.IO, which started the chooser off Main, and wrap
 * the library export too — the library hops to IO itself now.
 */
private suspend fun shareNotebookExport(
    context: Context,
    title: String,
    extension: String,
    mime: String,
    bytes: ByteArray,
) {
    val file = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safe = title.replace(Regex("[^A-Za-z0-9 _-]"), "_").ifBlank { "notebook" }
        File(dir, "$safe.$extension").apply { writeBytes(bytes) }
    }
    val uri = FileProvider.getUriForFile(
        context,
        context.packageName + ".fileprovider",
        file,
    )
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TITLE, file.name)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, file.name))
}

@Composable
internal fun NotebooksRoute(
    profile: AppProfile,
    onOpenNotebook: (String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val library = remember(context, profile) {
        NotebookLibrary(FileNotebookStore(notebookRoot(context, profile)))
    }
    Column(modifier = Modifier.fillMaxSize()) {
        Wave2BackBar(onBack)
        if (profile == AppProfile.DEMO) {
            KnowlyBanner(
                title = stringResource(R.string.w2_notebooks_demo),
                modifier = Modifier.padding(horizontal = KnowlySpacing.GutterCompact),
            )
            Spacer(Modifier.height(KnowlySpacing.Sm))
        }
        NotebookLibraryScreen(
            library = library,
            onOpenNotebook = onOpenNotebook,
            onExportJson = { id, title ->
                scope.launch {
                    val text = library.exportJson(id)
                    if (text != null) {
                        shareNotebookExport(
                            context, title, "json", "application/json",
                            text.toByteArray(Charsets.UTF_8),
                        )
                    }
                }
            },
            onExportZip = { id, title ->
                scope.launch {
                    val bytes = library.exportZip(id)
                    if (bytes != null) {
                        shareNotebookExport(
                            context, title, "zip", "application/zip", bytes,
                        )
                    }
                }
            },
        )
    }
}

@Composable
internal fun NotebookEditorRoute(
    profile: AppProfile,
    notebookId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val root = remember(context, profile) { notebookRoot(context, profile) }
    val store = remember(root) { FileNotebookStore(root) }
    val mediaStore = remember(root) { FileBundleMediaStore(File(root, "media")) }
    val library = remember(store) { NotebookLibrary(store) }
    val controller = remember(store) { NotebookController(store) }
    LaunchedEffect(controller, notebookId) { controller.open(notebookId) }
    NotebookEditorScreen(
        controller = controller,
        onBack = onBack,
        mediaFileFor = { mediaId -> mediaStore.fileFor(mediaId) },
        imageImporter = remember(context, mediaStore) {
            AndroidNotebookImageImporter(context, mediaStore)
        },
        pdfImporter = remember(context, mediaStore) {
            AndroidNotebookPdfImporter(context, mediaStore)
        },
        audioRecorder = remember(context, mediaStore) {
            AndroidNotebookAudioRecorder(context, mediaStore)
        },
        audioPlayer = remember { AndroidNotebookAudioPlayer() },
        onExportJson = {
            scope.launch {
                val text = library.exportJson(notebookId)
                if (text != null) {
                    shareNotebookExport(
                        context, "notebook", "json", "application/json",
                        text.toByteArray(Charsets.UTF_8),
                    )
                }
            }
        },
        onExportZip = {
            scope.launch {
                val bytes = library.exportZip(notebookId)
                if (bytes != null) {
                    shareNotebookExport(
                        context, "notebook", "zip", "application/zip", bytes,
                    )
                }
            }
        },
    )
}

// ------------------------------------------------------------ print

private data class PrintChoice(val kind: String, val id: String, val title: String)

/**
 * A deck's preserved pool as print entries, from the
 * single-snapshot [KnowlyRepository.deckQuestions] seam: the
 * authored position print interleaves by is the entry's index
 * in the unified authored pool (native + preserved), which is
 * what the stored authored position counted. Legacy
 * unpositioned entries already append in that pool, so their
 * index appends them after the native items exactly as a null
 * position did. Native-typed preserved entries cannot reach
 * print either way: the preserved parse drops non-exam-grade
 * types before either read.
 */
internal fun deckPrintEntries(
    pool: List<DeckQuestion>,
    deckId: String,
): List<PreservedPrintQuestion> =
    pool.mapIndexedNotNull { index, entry ->
        entry.preserved?.let { question ->
            PreservedPrintQuestion(
                question = question,
                position = index,
                container = "deck",
                containerId = deckId,
            )
        }
    }

/**
 * The repository's preserved exam-grade entries as print
 * entries, authored position and container tag intact so
 * print interleaves them where they were authored instead of
 * appending the pool after the native questions. Module /
 * course pools only: the deck pool reads through
 * [deckPrintEntries] instead.
 */
private suspend fun KnowlyRepository.preservedPrintQuestions(
    profile: AppProfile,
    container: String? = null,
    containerId: String? = null,
): List<PreservedPrintQuestion> = preservedExamQuestions(
    profile, container = container, containerId = containerId,
).map {
    PreservedPrintQuestion(
        question = it.question,
        position = it.position,
        container = it.container,
        containerId = it.containerId,
    )
}

/**
 * Saved-paper configuration (web ExamOptions) -> studio options.
 * Web spacing is binary (compact space-y-4 / roomy space-y-7);
 * Android spacing is a percent, mapped 60 / 105 so the ratio
 * survives. Web fontFamily rounded/handwritten/classic have no
 * Android typeface and fall back to the theme face; the stored
 * value itself is preserved on re-save via the base config.
 */
internal fun printOptionsFromPaperConfig(
    config: PaperPrintConfig,
): PrintOptions = PrintOptions(
    paper = PaperSizeId.fromWireName(config.paperSize),
    orientation = if (config.orientation == "landscape") {
        PaperOrientation.LANDSCAPE
    } else {
        PaperOrientation.PORTRAIT
    },
    fontScale = when (config.fontSize) {
        "small" -> PaperFontScale.SMALL
        "large" -> PaperFontScale.LARGE
        else -> PaperFontScale.NORMAL
    },
    fontSizePt = config.fontSizePt,
    typeface = when (config.fontFamily) {
        "sans" -> PaperTypeface.SANS
        "serif" -> PaperTypeface.SERIF
        "mono" -> PaperTypeface.MONO
        else -> PaperTypeface.THEME
    },
    spacingPercent = if (config.spacing == "compact") 60 else 105,
    includeAnswerKey = config.includeAnswerKey,
    margins = PrintMarginsMm(
        top = config.marginTopMm,
        right = config.marginRightMm,
        bottom = config.marginBottomMm,
        left = config.marginLeftMm,
    ),
    customPaper = CustomPaperSize(
        width = config.customWidth,
        height = config.customHeight,
        unitInches = config.customUnit == "in",
    ),
    printStyle = if (config.printStyle == "friendly") {
        PrintStyle.FRIENDLY
    } else {
        PrintStyle.DESIGN
    },
    columns = if (config.columns == 2) 2 else 1,
    numberStyle = when (config.numberStyle) {
        "q" -> NumberStyle.Q
        "paren" -> NumberStyle.PAREN
        else -> NumberStyle.DOT
    },
    optionCase = if (config.optionCase == "lower") {
        OptionCase.LOWER
    } else {
        OptionCase.UPPER
    },
    answerLines = config.answerLines,
    headerAlign = if (config.headerAlign == "center") {
        HeaderAlign.CENTER
    } else {
        HeaderAlign.LEFT
    },
    docThemeId = config.themeId,
    paletteId = config.palette,
    headerText = config.headerText,
)

/**
 * Studio options -> saved-paper configuration. [base] carries
 * the fields the studio has no control for (footer text,
 * instructions, student lines, points) so re-saving a
 * reprint preserves them instead of resetting to defaults.
 * Palette and header text are studio-controlled: clearing the
 * palette clears the save, a blank header stays blank.
 */
internal fun paperConfigFromPrintOptions(
    title: String,
    subject: String,
    options: PrintOptions,
    base: PaperPrintConfig = PaperPrintConfig(),
): PaperPrintConfig = base.copy(
    title = title,
    subject = subject,
    columns = options.columnCount,
    spacing = if (options.spacingPercent < 85) {
        "compact"
    } else {
        "roomy"
    },
    answerLines = options.answerLines,
    includeAnswerKey = options.includeAnswerKey,
    themeId = options.docThemeId ?: base.themeId,
    palette = options.paletteId,
    headerText = options.headerText ?: base.headerText,
    printStyle = if (options.printStyle == PrintStyle.FRIENDLY) {
        "friendly"
    } else {
        "design"
    },
    fontFamily = when (options.typeface) {
        PaperTypeface.SANS -> "sans"
        PaperTypeface.SERIF -> "serif"
        PaperTypeface.MONO -> "mono"
        PaperTypeface.THEME -> base.fontFamily
    },
    fontSize = when (options.fontScale) {
        PaperFontScale.SMALL -> "small"
        PaperFontScale.LARGE -> "large"
        PaperFontScale.NORMAL -> "normal"
    },
    fontSizePt = options.fontSizePt,
    headerAlign = if (options.headerAlign == HeaderAlign.CENTER) {
        "center"
    } else {
        "left"
    },
    numberStyle = when (options.numberStyle) {
        NumberStyle.Q -> "q"
        NumberStyle.PAREN -> "paren"
        NumberStyle.DOT -> "dot"
    },
    optionCase = if (options.optionCase == OptionCase.LOWER) {
        "lower"
    } else {
        "upper"
    },
    paperSize = options.paper.wireName,
    orientation = if (
        options.orientation == PaperOrientation.LANDSCAPE
    ) {
        "landscape"
    } else {
        "portrait"
    },
    marginTopMm = options.margins.top,
    marginRightMm = options.margins.right,
    marginBottomMm = options.margins.bottom,
    marginLeftMm = options.margins.left,
    customWidth = options.customPaper.width,
    customHeight = options.customPaper.height,
    customUnit = if (options.customPaper.unitInches) "in" else "mm",
)

@Composable
internal fun PrintRoute(
    repository: KnowlyRepository,
    profile: AppProfile,
    kind: String,
    id: String,
    onBack: () -> Unit,
    onOpenPrint: (String, String) -> Unit,
    isDemo: Boolean = false,
) {
    val context = LocalContext.current
    var choices by remember(profile) { mutableStateOf<List<PrintChoice>?>(null) }
    var document by remember(kind, id, profile) { mutableStateOf<PrintDocument?>(null) }
    var rebuild by remember(kind, id, profile) {
        mutableStateOf<((PrintOptions) -> PrintDocument)?>(null)
    }
    var loadFailed by remember { mutableStateOf(false) }
    // Reprint (kind "paper"): the saved configuration owns the
    // studio session, so shared print settings are not overwritten.
    var initialOptions by remember(kind, id, profile) {
        mutableStateOf<PrintOptions?>(null)
    }
    // Save-to-shelf (web "Save to paper shelf") for exam-shaped
    // documents; null hides the studio action.
    var saveToShelf by remember(kind, id, profile) {
        mutableStateOf<(suspend (PrintOptions) -> Boolean)?>(null)
    }

    LaunchedEffect(repository, profile, kind, id) {
        try {
            if (kind == "picker" || id.isEmpty()) {
                val state = repository.observeLibrary(profile).first()
                val structured = repository.structuredLibrary(profile)
                choices = state.decks.map {
                    PrintChoice("deck", it.id.value, it.title)
                } + repository.exams(profile).filterNot { it.archived }
                    .map { PrintChoice("proper-exam", it.id, it.title) } +
                    structured.courses.map {
                    PrintChoice("course", it.id.value, it.title)
                } + structured.modules.map {
                    PrintChoice("module", it.id.value, it.title)
                } + structured.cheatSheets.map {
                    PrintChoice("cheat-sheet", it.id.value, it.title)
                }
            } else {
                when (kind) {
                    "deck", "exam", "flashcards" -> {
                        // Wider deckPool() seam: deck, unified
                        // pool, and raw preserved entries from
                        // one snapshot. Preserved exam-grade
                        // questions are part of the deck: print
                        // them too, or every deck surface
                        // undercounts; save-to-shelf carries
                        // each entry's verbatim rawJson.
                        val pool = repository.deckPool(profile, id)
                        if (pool == null) {
                            loadFailed = true
                        } else {
                            val deck = pool.deck
                            val examGradeEntries = deckPrintEntries(
                                pool.questions,
                                deckId = id,
                            )
                            if (!isDemo && kind != "flashcards") {
                                val rawPreserved = pool.preserved
                                saveToShelf = { options ->
                                    repository.savePaperToShelf(
                                        profile = profile,
                                        title = deck.title,
                                        config =
                                            paperConfigFromPrintOptions(
                                                title = deck.title,
                                                subject = deck.subject,
                                                options = options,
                                            ),
                                        questions =
                                            deck.activeQuestions,
                                        examGrade = rawPreserved
                                            .filter {
                                                QuestionId(
                                                    it.question.id,
                                                ) !in deck.suspended
                                            }
                                            .map {
                                                PaperExamGradeQuestion(
                                                    question = it.question,
                                                    rawJson = it.rawJson,
                                                    position = it.position,
                                                )
                                            },
                                        deckIds = listOf(id),
                                    ) != null
                                }
                            }
                            rebuild = { options ->
                                if (kind == "exam") {
                                    PrintDocumentBuilders.exam(
                                        title = deck.title,
                                        subject = deck.subject,
                                        questions = deck.activeQuestions,
                                        options = options,
                                        // exam() has no deck, so
                                        // suspended filtering (deck()
                                        // does its own) happens here.
                                        examGradeEntries = examGradeEntries
                                            .filter {
                                                QuestionId(it.question.id) !in
                                                    deck.suspended
                                            },
                                    )
                                } else {
                                    PrintDocumentBuilders.deck(
                                        deck, options,
                                        examGradeEntries = examGradeEntries,
                                    )
                                }
                            }
                            document = rebuild!!(PrintOptions())
                        }
                    }
                    "paper" -> {
                        // Reprint a saved paper exactly as it was
                        // (web /print?paper=<id>): snapshot
                        // questions + saved configuration, deck
                        // picker hidden by construction.
                        val paper = repository.paperReprint(
                            profile, id,
                        )
                        if (paper == null) {
                            loadFailed = true
                        } else {
                            val config = paper.config
                            initialOptions =
                                printOptionsFromPaperConfig(config)
                            rebuild = { options ->
                                PrintDocumentBuilders.exam(
                                    title = paper.title,
                                    subject = config.subject,
                                    questions = paper.questions,
                                    options = options,
                                    header = ExamHeader(
                                        studentName =
                                            config.studentName,
                                        studentClass =
                                            config.studentClass,
                                        date = config.date,
                                        instructions = config
                                            .instructions
                                            .takeIf {
                                                config
                                                    .showInstructions &&
                                                    it.isNotBlank()
                                            },
                                        showNameLines =
                                            config.showNameLines,
                                    ),
                                    pointsPerQuestion =
                                        config.pointsPerQuestion,
                                    examGradeEntries =
                                        paper.examGrade.map {
                                            PreservedPrintQuestion(
                                                question = it.question,
                                                position = it.position,
                                            )
                                        },
                                    showPoints = config.showPoints,
                                    footerText = config.footerText,
                                    headerText = config.headerText,
                                )
                            }
                            document = rebuild!!(initialOptions!!)
                            if (!isDemo) {
                                saveToShelf = { options ->
                                    repository.savePaperToShelf(
                                        profile = profile,
                                        title = paper.title,
                                        config =
                                            paperConfigFromPrintOptions(
                                                title = paper.title,
                                                subject =
                                                    config.subject,
                                                options = options,
                                                base = config,
                                            ),
                                        questions = paper.questions,
                                        examGrade = paper.examGrade,
                                        deckIds = paper.deckIds,
                                    ) != null
                                }
                            }
                        }
                    }
                    "proper-exam" -> {
                        val exam = repository.exam(profile, id)
                        if (exam == null) {
                            loadFailed = true
                        } else {
                            rebuild = { options ->
                                PrintDocumentBuilders.properExam(
                                    exam = exam,
                                    options = options,
                                )
                            }
                            document = rebuild!!(PrintOptions())
                        }
                    }
                    "module" -> {
                        val module = repository.studyModule(profile, ModuleId(id))
                        if (module == null) {
                            loadFailed = true
                        } else {
                            // Preserved exam-grade checkpoints
                            // print too, or checkpoint blocks
                            // referencing them drop silently.
                            val examGradeEntries =
                                repository.preservedPrintQuestions(
                                    profile,
                                    container = "module",
                                    containerId = id,
                                )
                            rebuild = { options ->
                                PrintDocumentBuilders.module(
                                    module, options,
                                    examGradeEntries = examGradeEntries,
                                )
                            }
                            document = rebuild!!(PrintOptions())
                        }
                    }
                    "course" -> {
                        val course = repository.course(profile, CourseId(id))
                        if (course == null) {
                            loadFailed = true
                        } else {
                            // Lesson checkpoint pools + quiz /
                            // final-exam pools, container-tagged
                            // so each resolves in its own owner.
                            val examGradeEntries =
                                repository.preservedPrintQuestions(
                                    profile, container = "lesson",
                                ) + repository.preservedPrintQuestions(
                                    profile, container = "assessment",
                                )
                            rebuild = { options ->
                                PrintDocumentBuilders.course(
                                    course, options,
                                    examGradeEntries = examGradeEntries,
                                )
                            }
                            document = rebuild!!(PrintOptions())
                        }
                    }
                    "cheat-sheet" -> {
                        val sheet = repository.cheatSheet(profile, CheatSheetId(id))
                        if (sheet == null) {
                            loadFailed = true
                        } else {
                            rebuild = { options ->
                                PrintDocumentBuilders.cheatSheet(sheet, options)
                            }
                            document = rebuild!!(PrintOptions())
                        }
                    }
                    else -> loadFailed = true
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            loadFailed = true
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Wave2BackBar(onBack)
        when {
            loadFailed -> KnowlyEmptyState(
                title = stringResource(R.string.w2_load_failed),
                body = stringResource(R.string.w2_load_failed),
            )
            kind != "picker" && id.isNotEmpty() -> {
                val doc = document
                if (doc == null) {
                    Text(
                        text = stringResource(R.string.w2_loading),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(KnowlySpacing.GutterCompact),
                    )
                } else {
                    // No onBack: Wave2BackBar above is the sole
                    // Back affordance (picker-consistent pill).
                    // Passing onBack also drew the studio's own
                    // arrow under it — duplicate Back in the
                    // 564f525 print-preview frames.
                    PrintStudioScreen(
                        document = doc,
                        initialOptions = initialOptions,
                        rebuildDocument = { options -> rebuild?.invoke(options) ?: doc },
                        onSaveToShelf = saveToShelf,
                        fileProviderAuthority = context.packageName + ".fileprovider",
                        initialDeckPrintMode = when (kind) {
                            "flashcards" -> DeckPrintMode.FLASHCARDS
                            "deck" -> DeckPrintMode.QUESTIONS
                            else -> null
                        },
                    )
                }
            }
            else -> {
                val list = choices
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = KnowlySpacing.GutterCompact),
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                ) {
                    item {
                        KnowlyPageHeader(
                            title = stringResource(R.string.w2_print_title),
                            description = stringResource(R.string.w2_print_body),
                        )
                        Spacer(Modifier.height(KnowlySpacing.Md))
                    }
                    if (list == null) {
                        item {
                            Text(
                                text = stringResource(R.string.w2_loading),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    } else if (list.isEmpty()) {
                        item {
                            KnowlyEmptyState(
                                title = stringResource(R.string.w2_print_title),
                                body = stringResource(R.string.w2_print_empty),
                            )
                        }
                    } else {
                        val groups = list.groupBy { it.kind }
                        for ((groupKind, group) in groups) {
                            item(key = "h-$groupKind") {
                                KnowlySectionHeader(
                                    text = stringResource(
                                        when (groupKind) {
                                            "course" -> R.string.w2_print_courses
                                            "module" -> R.string.w2_print_modules
                                            "cheat-sheet" -> R.string.w2_print_cheat
                                            "proper-exam" -> R.string.w2_print_exams
                                            else -> R.string.w2_print_decks
                                        },
                                    ),
                                )
                            }
                            items(
                                group,
                                key = { it.kind + ":" + it.id },
                                contentType = { "print-choice" },
                            ) { choice ->
                                KnowlyCard(
                                    onClick = { onOpenPrint(choice.kind, choice.id) },
                                    contentDescription = choice.title,
                                    variant = KnowlyCardVariant.Flat,
                                ) {
                                    Text(
                                        text = choice.title,
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                }
                            }
                            if (groupKind == "deck") {
                                items(
                                    group,
                                    key = { "flashcards:" + it.id },
                                    contentType = { "print-choice" },
                                ) { choice ->
                                    KnowlyCard(
                                        onClick = {
                                            onOpenPrint("flashcards", choice.id)
                                        },
                                        contentDescription = choice.title + " flashcards",
                                        variant = KnowlyCardVariant.Flat,
                                    ) {
                                        Text(
                                            text = choice.title + " — " +
                                                stringResource(
                                                    R.string.w2_print_flashcards,
                                                ),
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                    }
                                }
                                items(
                                    group,
                                    key = { "exam:" + it.id },
                                    contentType = { "print-choice" },
                                ) { choice ->
                                    KnowlyCard(
                                        onClick = { onOpenPrint("exam", choice.id) },
                                        contentDescription = choice.title + " exam",
                                        variant = KnowlyCardVariant.Flat,
                                    ) {
                                        Text(
                                            text = choice.title + " — Exam",
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(KnowlySpacing.Xl)) }
                }
            }
        }
    }
}

// ------------------------------------------------------------ live cloud

/**
 * Auth surface state the shell owns (gateway + entry routing) and
 * hands to the login/account routes. [gateOpen] is true only when a
 * valid Supabase public config was compiled in; otherwise the
 * account form stays disabled and honest, local/demo still work.
 */
internal data class AuthSurfaceState(
    val gateOpen: Boolean = false,
    val signedInEmail: String? = null,
    val busy: Boolean = false,
    val error: String? = null,
    val awaitingConfirmationEmail: String? = null,
    val resetLinkSentEmail: String? = null,
    val diagnosticsLine: String = "",
    val liveProofLines: List<String> = emptyList(),
    val liveProofBusy: Boolean = false,
    /** Sync attempt in flight. */
    val syncBusy: Boolean = false,
    /** Last sync outcome line (already localized by the shell). */
    val syncStatusMessage: String? = null,
    /** A sync conflict is waiting for the user's choice. */
    val syncConflictPending: Boolean = false,
    /** Per-side counts for the pending conflict, when known. */
    val syncConflictMine:
        io.github.frxdwashere.knowly.core.sync
            .CloudSnapshotCodec.SnapshotCounts? = null,
    val syncConflictTheirs:
        io.github.frxdwashere.knowly.core.sync
            .CloudSnapshotCodec.SnapshotCounts? = null,
)

private fun AppProfile.kind(): ProfileKind =
    if (this == AppProfile.DEMO) ProfileKind.DEMO else ProfileKind.LOCAL

/**
 * The login page as the shell's entry gate (Fred's ruling: login
 * first; new/local -> onboarding -> dashboard, existing ->
 * dashboard). The shell runs real auth through AccountAuthGateway
 * and only routes on a proved session.
 */
@Composable
internal fun EntryLoginRoute(
    profile: AppProfile,
    auth: AuthSurfaceState,
    onLocalAccount: () -> Unit,
    onExploreDemo: () -> Unit,
    onCreateAccount: (String, String, String) -> Unit,
    onSignInExisting: (String, String) -> Unit,
    onForgotPassword: (String) -> Unit = {},
) {
    LoginScreen(
        state = AccountUiState(
            profileKind = profile.kind(),
            gateOpen = auth.gateOpen,
            authBusy = auth.busy,
            authError = auth.error,
            awaitingConfirmationEmail = auth.awaitingConfirmationEmail,
            resetLinkSentEmail = auth.resetLinkSentEmail,
        ),
        callbacks = AccountCallbacks(
            onLocalAccount = onLocalAccount,
            onExploreDemo = onExploreDemo,
            onCreateAccount = onCreateAccount,
            onSignInExisting = onSignInExisting,
            onForgotPassword = onForgotPassword,
        ),
    )
}

/**
 * Password-entry surface after a reset deep link signed the user
 * in. Full-bleed like login; the shell routes to the dashboard as
 * an existing account once the new password is set, or signs the
 * reset session out to login on cancel.
 */
@Composable
internal fun PasswordResetRoute(
    auth: AuthSurfaceState,
    onSubmitNewPassword: (String, String) -> Unit,
    onCancelPasswordReset: () -> Unit,
) {
    PasswordResetScreen(
        state = AccountUiState(
            gateOpen = auth.gateOpen,
            signedInEmail = auth.signedInEmail,
            authBusy = auth.busy,
            authError = auth.error,
        ),
        callbacks = AccountCallbacks(
            onSubmitNewPassword = onSubmitNewPassword,
            onCancelPasswordReset = onCancelPasswordReset,
        ),
    )
}

@Composable
internal fun AccountRoute(
    profile: AppProfile,
    auth: AuthSurfaceState,
    onBack: () -> Unit,
    onChooseProfile: (AppProfile) -> Unit = {},
    onCreateAccount: (String, String, String) -> Unit = { _, _, _ -> },
    onSignInExisting: (String, String) -> Unit = { _, _ -> },
    onForgotPassword: (String) -> Unit = {},
    onSignOut: () -> Unit = {},
    onRunLiveProof: () -> Unit = {},
    onSyncNow: () -> Unit = {},
    onSyncChoice: (io.github.frxdwashere.knowly.core.sync.ConflictChoice) -> Unit = {},
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Wave2BackBar(onBack)
        Box(modifier = Modifier.weight(1f)) {
        AccountScreen(
            state = AccountUiState(
                profileKind = profile.kind(),
                gateOpen = auth.gateOpen,
                // Live sync (gates removed 2026-12-27): open for
                // signed-in users on a configured build. Conflict
                // choices appear when the sync coordinator reports
                // a pending conflict (nothing overwritten yet).
                syncGateOpen = auth.gateOpen &&
                    auth.signedInEmail != null,
                syncConflictPending = auth.syncConflictPending,
                syncConflictMine = auth.syncConflictMine,
                syncConflictTheirs = auth.syncConflictTheirs,
                syncBusy = auth.syncBusy,
                syncStatusMessage = auth.syncStatusMessage,
                signedInEmail = auth.signedInEmail,
                authBusy = auth.busy,
                authError = auth.error,
                awaitingConfirmationEmail = auth.awaitingConfirmationEmail,
                resetLinkSentEmail = auth.resetLinkSentEmail,
            ),
            callbacks = AccountCallbacks(
                // Explicit profile choice, never a blind toggle:
                // tapping "local" while already local stays local.
                onLocalAccount = { onChooseProfile(AppProfile.LOCAL) },
                onExploreDemo = { onChooseProfile(AppProfile.DEMO) },
                onCreateAccount = onCreateAccount,
                onSignInExisting = onSignInExisting,
                onForgotPassword = onForgotPassword,
                onSignOut = onSignOut,
                onSignOutEverywhere = onSignOut,
                onSyncNow = onSyncNow,
                onSyncChoice = onSyncChoice,
            ),
        )
        }
        if (auth.signedInEmail != null) {
        KnowlyCard(
            modifier = Modifier.fillMaxWidth().padding(KnowlySpacing.GutterCompact),
            variant = KnowlyCardVariant.Flat,
        ) {
            Column(modifier = Modifier.padding(KnowlySpacing.CardPadding)) {
                Text(
                    text = stringResource(R.string.cloud_diagnostics_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                if (auth.diagnosticsLine.isNotEmpty()) {
                    Text(auth.diagnosticsLine, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                }
                auth.liveProofLines.forEach { line ->
                    Text(line, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                }
                Spacer(Modifier.height(KnowlySpacing.Sm))
                KnowlySecondaryButton(
                    text = stringResource(R.string.cloud_live_proof_run),
                    onClick = onRunLiveProof,
                    enabled = !auth.liveProofBusy,
                )
            }
        }
        }
    }
}

/**
 * Live social route (owner ruling 2026-12-27, "Remove gates").
 * Signed-in account users load real friends/chat/rooms/duels/
 * leagues/activity/profile from Supabase via the gateway's
 * [SocialRepository]; every action calls the backend and reloads.
 * Demo/signed-out/unconfigured render the honest sign-in/demo state
 * with zero network calls. Network/auth/RLS failures surface as an
 * error banner with retry — never fake data, never a crash.
 * Private-channel realtime (chat presence/typing, room updates;
 * notifications/friendships at shell level feeding the badge and
 * this route's notificationTick) enhances the route when joins are
 * authorized server-side; until the `realtime.messages` policies
 * are live, joins are rejected and every surface falls back to
 * REST refresh (immediate + 30s poll) with presence/typing hidden.
 * (Web channels remain public, incl. `chat-presence:global`, until
 * Fred merges the private-channel patch.)
 */
@Composable
internal fun SocialRoute(
    profile: AppProfile,
    authGateway: AccountAuthGateway,
    onBack: () -> Unit,
    /**
     * Shell-owned notification state (Track S): the badge counts
     * snapshot, the device last-seen watermark unread is measured
     * against, a tick bumped by the shell's chat-notifications /
     * friendships realtime channels, and the callback that keeps
     * the shell badge in step with this route's REST loads.
     */
    initialNotifications: SocialNotificationCounts =
        SocialNotificationCounts.Zero,
    unreadSinceEpochMs: Long = 0L,
    notificationTick: Int = 0,
    onNotificationsChanged: (SocialNotificationCounts) -> Unit = {},
    /** Local decks for the live-room create picker (Track U). */
    decks: List<Deck> = emptyList(),
    /**
     * Share link from a `knowly://share/<id>` deep link (Track W),
     * opened once the signed-in repository is live. The shell
     * clears it via [onInitialShareLinkConsumed] after handing it
     * over, so a recomposition never re-opens it.
     */
    initialShareLink: String? = null,
    onInitialShareLinkConsumed: () -> Unit = {},
    /**
     * Import a previewed shared deck into the local library
     * (shell owns the deck importer over payloadJson). True only
     * when the deck actually landed; false renders the honest
     * import error. Null hides the import button.
     */
    onImportSharedDeck: (suspend (SharedResource) -> Boolean)? = null,
    /**
     * Finished live-room XP recording (Track Y): shell records
     * the award as a local quiz session once-only. Null = no
     * award attempted.
     */
    onRecordLiveRoomSession: LiveRoomSessionRecorder? = null,
    /**
     * Duel win-bonus recording (Track AA): shell records the
     * +25 award as a local session + lifetime XP grant
     * once-only. Null = no award attempted.
     */
    onRecordDuelWinBonus: DuelWinBonusRecorder? = null,
    /**
     * Local session history for league XP sync (Track Y), read
     * only when league privacy is opted in. Null = sync reads
     * back the stored row without writing a local total.
     */
    leagueHistoryProvider: (suspend () -> LeagueHistorySnapshot)? = null,
    /**
     * Local `Progress.studyDays` for streak-race backfill
     * (Track AG): days studied offline count when the races
     * surface loads. Empty for demo (repository stays null).
     */
    studyDays: Map<String, Int> = emptyMap(),
) {
    val scope = rememberCoroutineScope()
    val authState by authGateway.state.collectAsStateWithLifecycle()
    val signedIn = authState is AuthState.SignedIn
    val live = profile != AppProfile.DEMO && signedIn &&
        authGateway.isConfigured
    var state by remember {
        mutableStateOf(
            SocialUiState(
                profileKind = if (profile == AppProfile.DEMO) {
                    ProfileKind.DEMO
                } else {
                    ProfileKind.LOCAL
                },
                gateOpen = false,
                notifications = initialNotifications,
            ),
        )
    }
    var reloadTick by remember { mutableIntStateOf(0) }
    // Track Y: privacy toggles persist per-device per account
    // (web localStorage parity; no server privacy columns).
    val privacyContext = LocalContext.current
    val privacyStore = remember(privacyContext) {
        SocialPrivacyStore(privacyContext)
    }
    // Track AD: device-local composer drafts (web localStorage
    // parity, keyed by account + thread).
    val chatDrafts = remember(privacyContext) {
        ChatDrafts(SharedPrefsChatDraftStore(privacyContext))
    }
    val voiceRecorder = remember { ChatVoiceRecorder() }
    var voiceThreadId by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) {
        onDispose { voiceRecorder.cancel() }
    }

    fun repository(): SocialRepository? {
        if (!live) return null
        // Signed-in account surface: activate ACCOUNT profile so
        // repository policy allows live calls (demo refused inside).
        if (!authGateway.activateAccountProfile(ProfileKind.LOCAL)) {
            return null
        }
        return authGateway.socialRepository()
    }

    // Display names for chat/bulletin/group authors from every
    // surface already loaded: group members who are not friends
    // still resolve when league/activity/duels/bulletin know
    // them. There is no profiles-by-ids endpoint, so a member
    // known nowhere keeps the honest "Someone" fallback.
    // Previously known names are kept as the base (a removed
    // friend still in a group keeps their name).
    fun knownAuthorNames(): Map<AccountId, String> {
        val names = state.authorNames.toMutableMap()
        fun put(profile: SocialProfile) {
            val name = profile.displayName.ifBlank {
                profile.username
            }
            if (name.isNotBlank()) names[profile.accountId] = name
        }
        state.bulletinPosts.forEach { post ->
            post.authorName?.takeIf { it.isNotBlank() }?.let {
                names[post.authorId] = it
            }
        }
        state.activity.forEach { put(it.actor) }
        state.duels.forEach { put(it.opponent) }
        state.league.forEach { put(it.profile) }
        state.friends.forEach { put(it.profile) }
        state.myProfile?.let { put(it) }
        return names
    }

    suspend fun load(silent: Boolean = false) {
        val repo = repository()
        if (repo == null) {
            state = state.copy(gateOpen = false, loading = false)
            return
        }
        state = state.copy(
            gateOpen = true,
            profileKind = ProfileKind.ACCOUNT,
            loading = !silent,
            loadError = false,
            myAccountId = authGateway.currentSession?.accountId,
        )
        try {
            // Each surface loads independently: one failing table
            // (e.g. RLS/schema drift) must not blank the rest, but
            // the failure is still surfaced, not hidden.
            var failed = false
            suspend fun <T> part(block: suspend () -> T): T? =
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed = true
                    null
                }
            val friends = part { repo.friends() }
            val threads = part { repo.threads() }
            val notifications = part {
                repo.notificationCounts(unreadSinceEpochMs)
            }
            val rooms = part { repo.rooms() }
            val duels = part { repo.duels() }
            // Track Y league sync: on a full load, sync this
            // week's XP from local history first (max-wins,
            // privacy opt-in respected inside syncWeeklyXp), so
            // standings include my current total. Silent reloads
            // only refresh standings. History is read only when
            // opted in — opted out, no XP leaves the device and
            // the tab shows the opt-out banner.
            val accountId = authGateway.currentSession?.accountId
            val privacy = accountId?.let { privacyStore.load(it) }
                ?: state.privacy
            var leagueOptedOut = !privacy.leagueVisible
            if (!silent) {
                val sync = part {
                    val snapshot = if (privacy.leagueVisible) {
                        leagueHistoryProvider?.invoke()
                            ?: LeagueHistorySnapshot()
                    } else {
                        LeagueHistorySnapshot()
                    }
                    repo.syncWeeklyXp(
                        history = snapshot.history,
                        accumulator = snapshot.leagueXpByWeek,
                        privacy = privacy,
                    )
                }
                if (sync != null) {
                    leagueOptedOut = sync is LeagueSyncResult.OptedOut
                }
            }
            val league = part { repo.league() }
            val activity = part { repo.activityPage() }
            val myProfile = part { repo.myProfile() }
            // Track AH bulletin board (friends-only by RLS).
            val bulletin = part { repo.bulletinPosts() }
            // Track AE invite code: created on first ask (web).
            // A failure (no profile row yet / column drift) hides
            // the card instead of failing the whole load — the
            // rest of Social still works without a code.
            val inviteCode = try {
                repo.ensureInviteCode()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (notifications != null) {
                onNotificationsChanged(notifications)
            }
            state = state.copy(
                friends = friends ?: state.friends,
                // Per-thread unread chips come from the same REST
                // counts as the badge — threads() itself carries no
                // server read state, so without this merge its
                // unreadCount would stay a structural zero.
                threads = threads?.map { thread ->
                    thread.copy(
                        unreadCount = notifications
                            ?.unreadByThread?.get(thread.id)
                            // Counts fetch failed: keep the last
                            // honest chip, never zero it on error.
                            ?: state.threads.firstOrNull {
                                it.id == thread.id
                            }?.unreadCount ?: 0,
                    )
                } ?: state.threads,
                notifications = notifications ?: state.notifications,
                rooms = rooms ?: state.rooms,
                duels = duels ?: state.duels,
                league = league ?: state.league,
                leagueOptedOut = leagueOptedOut,
                privacy = privacy,
                activity = activity ?: state.activity,
                activityHasMore = activity?.let {
                    it.size >= ACTIVITY_PAGE_SIZE
                } ?: state.activityHasMore,
                activityLoadingMore = false,
                myInviteCode = inviteCode ?: state.myInviteCode,
                myProfile = myProfile ?: state.myProfile,
                bulletinPosts = bulletin ?: state.bulletinPosts,
                loading = false,
                loadError = failed,
            )
            state = state.copy(authorNames = knownAuthorNames())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state = state.copy(loading = false, loadError = true)
        }
    }

    LaunchedEffect(live, reloadTick) {
        if (live) load() else {
            state = state.copy(gateOpen = false, loading = false)
        }
    }

    // Shell realtime (chat-notifications / friendships) bumped the
    // tick: silent REST reload so an open Social surface shows the
    // new message/request and its counts without a spinner. The
    // initial tick value is the shell snapshot, not an event.
    var seenNotificationTick by remember {
        mutableIntStateOf(notificationTick)
    }
    LaunchedEffect(notificationTick) {
        if (notificationTick != seenNotificationTick) {
            seenNotificationTick = notificationTick
            if (live) load(silent = true)
        }
    }

    // Private-channel realtime, one client per signed-in account.
    // Every callback lands back on REST load() — realtime signals
    // "something changed", the reload is the truth. Join failure
    // (e.g. realtime.messages policies not live yet) triggers the
    // same load immediately and on a 30s poll via SocialRealtime's
    // fallback; presence/typing simply stay empty.
    val myId = authGateway.currentSession?.accountId
    var realtime by remember { mutableStateOf<SocialRealtime?>(null) }
    var chatHandle by remember { mutableStateOf<ChatRealtimeHandle?>(null) }

    DisposableEffect(live, myId) {
        if (!live || myId == null) {
            onDispose { }
        } else {
            // chat-notifications / friendships channels live at
            // shell level (they feed the More/Social badge even
            // when this route is closed) and reach this route as
            // notificationTick; subscribing again here would open
            // duplicate channels for the same topics. This route's
            // own client carries rooms + open-thread presence.
            val rt = repository()?.realtime()
            realtime = rt
            onDispose {
                chatHandle?.close()
                chatHandle = null
                rt?.close()
                if (realtime === rt) realtime = null
                state = state.copy(
                    presentNames = emptyList(),
                    typingNames = emptyList(),
                )
            }
        }
    }

    // Room updates: one study-room channel per listed room (capped;
    // the list is invite-scoped, so this stays small).
    val roomIdsKey = state.rooms.take(20).joinToString(",") { it.id }
    DisposableEffect(realtime, roomIdsKey, myId) {
        val rt = realtime
        if (rt == null || myId == null || roomIdsKey.isEmpty()) {
            onDispose { }
        } else {
            val displayName = state.myProfile?.displayName.orEmpty()
            val handles = roomIdsKey.split(",").map { roomId ->
                rt.studyRoom(
                    roomId = roomId,
                    me = myId,
                    displayName = displayName,
                    onChanged = { scope.launch { load(silent = true) } },
                    onRefresh = { scope.launch { load(silent = true) } },
                )
            }
            onDispose { handles.forEach { it.close() } }
        }
    }

    // Open-thread presence/typing + message changes.
    val openThreadId = state.openThread?.id
    val myDisplayName = state.myProfile?.displayName.orEmpty()
    DisposableEffect(realtime, openThreadId, myId, myDisplayName) {
        val rt = realtime
        if (rt == null || myId == null || openThreadId == null) {
            onDispose { }
        } else {
            fun refreshMessages() {
                scope.launch {
                    val repo = repository() ?: return@launch
                    runCatching {
                        val messages = repo.messages(openThreadId)
                        val reactions = runCatching {
                            repo.reactions(messages.map { it.id })
                        }.getOrDefault(emptyList())
                        messages to reactions
                    }.onSuccess { (messages, reactions) ->
                        if (state.openThread?.id == openThreadId) {
                            state = state.copy(
                                openThreadMessages = messages,
                                openThreadReactions = reactions,
                            )
                        }
                    }
                }
            }
            val handle = rt.chatThread(
                threadId = openThreadId,
                me = myId,
                displayName = myDisplayName,
                privacy = state.privacy,
                onMessagesChanged = { refreshMessages() },
                onThreadChanged = { scope.launch { load(silent = true) } },
                onPresence = { entries ->
                    state = state.copy(
                        presentNames = entries
                            .filter { it.userId != myId.value }
                            .mapNotNull { it.displayName }
                            .distinct(),
                    )
                },
                onTyping = { typing ->
                    state = state.copy(
                        typingNames = typing.map { it.displayName },
                    )
                },
                onRefresh = { refreshMessages() },
            )
            chatHandle = handle
            onDispose {
                handle.close()
                if (chatHandle === handle) chatHandle = null
                state = state.copy(
                    presentNames = emptyList(),
                    typingNames = emptyList(),
                )
            }
        }
    }

    LaunchedEffect(state.privacy) {
        chatHandle?.setPrivacy(state.privacy)
    }

    // Keep joined channels on the current JWT across token rotation.
    LaunchedEffect(realtime) {
        val rt = realtime ?: return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(60_000)
            rt.refreshAuth()
        }
    }

    fun act(block: suspend (SocialRepository) -> Unit) {
        val repo = repository() ?: return
        scope.launch {
            try {
                block(repo)
                state = state.copy(actionError = false)
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state = state.copy(actionError = true, loading = false)
            }
        }
    }

    // Track AC: refresh the open thread's messages + reactions
    // from REST after a chat-depth mutation (and on open). A
    // reactions failure (e.g. chat RPC migration not live yet)
    // must not blank messages that loaded fine, so it degrades
    // to an empty reaction list; the mutation itself still
    // surfaces through act()'s actionError banner.
    suspend fun refreshOpenThread(
        repo: SocialRepository,
        threadId: String,
    ) {
        val messages = repo.messages(threadId)
        val reactions = try {
            repo.reactions(messages.map { it.id })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        if (state.openThread?.id == threadId) {
            state = state.copy(
                openThreadMessages = messages,
                openThreadReactions = reactions,
            )
        }
    }

    fun chatAct(block: suspend (SocialRepository) -> Unit) {
        act { repo ->
            block(repo)
            state.openThread?.id?.let { refreshOpenThread(repo, it) }
        }
    }

    // Track AD: media actions surface the SPECIFIC failure
    // (too large / blocked type / uploads not set up) instead of
    // the generic action banner, and refresh the open thread.
    fun mediaErrorOf(e: Exception): ChatMediaError =
        when ((e as? SocialException)?.failure) {
            SocialFailure.ATTACHMENT_TOO_LARGE ->
                ChatMediaError.TOO_LARGE
            SocialFailure.ATTACHMENT_BLOCKED_TYPE ->
                ChatMediaError.BLOCKED_TYPE
            SocialFailure.ATTACHMENT_UNAVAILABLE ->
                ChatMediaError.UNAVAILABLE
            SocialFailure.ATTACHMENT_INVALID ->
                ChatMediaError.INVALID
            else -> ChatMediaError.FAILED
        }

    fun mediaAct(block: suspend (SocialRepository) -> Unit) {
        val repo = repository() ?: return
        scope.launch {
            try {
                block(repo)
                state = state.copy(
                    chatMediaError = null, actionError = false,
                )
                state.openThread?.id?.let {
                    refreshOpenThread(repo, it)
                }
                load(silent = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state = state.copy(
                    chatMediaError = mediaErrorOf(e),
                    loading = false,
                )
            }
        }
    }

    // System document picker (image/file/video/audio). The
    // caption is the composer draft at tap time; preparation
    // (copy with cap, image re-encode) happens off-main in
    // prepareChatUpload, temp files die after the send settles.
    var pendingAttach by remember {
        mutableStateOf<Pair<String, String>?>(null)
    }
    val attachLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        val pending = pendingAttach
        pendingAttach = null
        if (uri == null || pending == null) {
            return@rememberLauncherForActivityResult
        }
        val (threadId, caption) = pending
        mediaAct { repo ->
            val prepared = prepareChatUpload(privacyContext, uri)
            try {
                repo.sendChatMedia(
                    threadId, prepared.source,
                    caption.takeIf { it.isNotBlank() },
                )
            } finally {
                prepared.cleanup()
            }
        }
    }

    fun stopVoiceAndSend() {
        val threadId = voiceThreadId
        voiceThreadId = null
        state = state.copy(voiceRecording = false)
        val stopped = voiceRecorder.stop()
        if (threadId == null || stopped == null) {
            if (threadId != null) {
                state = state.copy(
                    chatMediaError = ChatMediaError.INVALID,
                )
            }
            return
        }
        val (file, durationMs) = stopped
        mediaAct { repo ->
            try {
                repo.sendVoiceNote(
                    threadId,
                    voiceUploadSource(file, durationMs),
                    durationMs,
                )
            } finally {
                runCatching { file.delete() }
            }
        }
    }

    fun startVoice(threadId: String) {
        if (voiceRecorder.start(privacyContext)) {
            voiceThreadId = threadId
            state = state.copy(
                voiceRecording = true, chatMediaError = null,
            )
        } else {
            state = state.copy(
                chatMediaError = ChatMediaError.FAILED,
            )
        }
    }

    var pendingVoiceThread by remember { mutableStateOf<String?>(null) }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val threadId = pendingVoiceThread
        pendingVoiceThread = null
        if (granted && threadId != null) {
            startVoice(threadId)
        } else if (threadId != null) {
            state = state.copy(
                chatMediaError = ChatMediaError.INVALID,
            )
        }
    }

    fun toggleVoice(threadId: String) {
        if (voiceRecorder.isRecording) {
            stopVoiceAndSend()
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            privacyContext, Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            startVoice(threadId)
        } else {
            pendingVoiceThread = threadId
            micPermissionLauncher.launch(
                Manifest.permission.RECORD_AUDIO,
            )
        }
    }

    // 5-minute voice cap (web): auto stop+send.
    LaunchedEffect(state.voiceRecording) {
        if (state.voiceRecording) {
            kotlinx.coroutines.delay(5 * 60 * 1000L)
            if (voiceRecorder.isRecording) stopVoiceAndSend()
        }
    }

    // Track W: open a pasted/deep-linked share link through the
    // signed-in repository (read_shared_resource RPC). Preview
    // only — importing is the separate explicit action below.
    fun openSharedLink(input: String) {
        val repo = repository()
        if (repo == null) {
            state = state.copy(
                shareOpening = false,
                shareOpenError = ShareOpenError.FAILED,
            )
            return
        }
        state = state.copy(
            shareOpening = true,
            shareOpenError = null,
            sharedResource = null,
            shareImported = false,
            shareImportError = false,
        )
        scope.launch {
            try {
                val resource = repo.openSharedLink(input)
                state = state.copy(
                    shareOpening = false,
                    sharedResource = resource,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: SocialException) {
                state = state.copy(
                    shareOpening = false,
                    shareOpenError = when (e.failure) {
                        SocialFailure.INVALID_SHARE_LINK ->
                            ShareOpenError.INVALID_LINK
                        SocialFailure.SHARE_NOT_FOUND ->
                            ShareOpenError.NOT_FOUND
                        else -> ShareOpenError.FAILED
                    },
                )
            } catch (e: Exception) {
                state = state.copy(
                    shareOpening = false,
                    shareOpenError = ShareOpenError.FAILED,
                )
            }
        }
    }

    fun importSharedResource(resource: SharedResource) {
        val importer = onImportSharedDeck ?: return
        if (state.shareImporting || state.shareImported) return
        state = state.copy(
            shareImporting = true,
            shareImportError = false,
        )
        scope.launch {
            val ok = try {
                importer(resource)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            state = state.copy(
                shareImporting = false,
                shareImported = ok,
                shareImportError = !ok,
            )
        }
    }

    // Track Z public profile: tapping a person shows the known
    // row card immediately in a loading state, then the fresh
    // profile + published decks replace it. A generation counter
    // drops stale responses (close / open another person while a
    // load is in flight never resurrects the old panel).
    var profileLoadGeneration by remember { mutableIntStateOf(0) }

    fun knownProfile(accountId: AccountId): SocialProfile? =
        state.friends.firstOrNull {
            it.profile.accountId == accountId
        }?.profile
            ?: state.league.firstOrNull {
                it.profile.accountId == accountId
            }?.profile
            ?: state.activity.firstOrNull {
                it.actor.accountId == accountId
            }?.actor
            ?: state.duels.firstOrNull {
                it.opponent.accountId == accountId
            }?.opponent
            ?: state.myProfile?.takeIf { it.accountId == accountId }
            ?: state.viewedProfile?.profile?.takeIf {
                it.accountId == accountId
            }

    fun openProfile(accountId: AccountId) {
        val repo = repository()
        val previous = state.viewedProfile?.takeIf {
            it.profile.accountId == accountId
        }
        val known = knownProfile(accountId)
            ?: SocialProfile(accountId, "", "")
        val generation = ++profileLoadGeneration
        // Loading state is immediate and synchronous with the tap:
        // the panel never waits on the network to appear, and a
        // retry keeps already-loaded decks/remix marks on screen.
        state = state.copy(
            viewedProfile = PublicProfileUiState(
                profile = known,
                decks = previous?.decks,
                loading = repo != null,
                error = if (repo == null) {
                    PublicProfileError.FAILED
                } else {
                    null
                },
                decksError = previous?.decksError ?: false,
                recentActivity = previous?.recentActivity
                    ?: state.activity
                        .filter { it.actor.accountId == accountId }
                        .maxByOrNull { it.atEpochMs },
                remixedDeckIds = previous?.remixedDeckIds
                    ?: emptySet(),
            ),
        )
        if (repo == null) return
        scope.launch {
            try {
                val bundle = repo.loadPublicProfile(accountId)
                if (generation != profileLoadGeneration) {
                    return@launch
                }
                val current = state.viewedProfile?.takeIf {
                    it.profile.accountId == accountId
                } ?: return@launch
                state = state.copy(
                    viewedProfile = current.copy(
                        profile = bundle.profile,
                        decks = bundle.decks,
                        loading = false,
                        error = null,
                        decksError = bundle.decksFailed,
                        decksUnavailable = false,
                        recentActivity = bundle.recentActivity
                            ?: current.recentActivity,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: SocialException) {
                if (generation != profileLoadGeneration) {
                    return@launch
                }
                val current = state.viewedProfile?.takeIf {
                    it.profile.accountId == accountId
                } ?: return@launch
                state = state.copy(
                    viewedProfile = current.copy(
                        loading = false,
                        // RLS-hidden / blocked / no such profile
                        // are indistinguishable by design; every
                        // other failure is retryable, never
                        // dressed up as "private".
                        error = if (
                            e.failure ==
                            SocialFailure.PROFILE_NOT_AVAILABLE
                        ) {
                            PublicProfileError.NOT_AVAILABLE
                        } else {
                            PublicProfileError.FAILED
                        },
                    ),
                )
            } catch (e: Exception) {
                if (generation != profileLoadGeneration) {
                    return@launch
                }
                val current = state.viewedProfile?.takeIf {
                    it.profile.accountId == accountId
                } ?: return@launch
                state = state.copy(
                    viewedProfile = current.copy(
                        loading = false,
                        error = PublicProfileError.FAILED,
                    ),
                )
            }
        }
    }

    fun closeProfile() {
        profileLoadGeneration++
        state = state.copy(viewedProfile = null)
    }

    fun remixDeck(deck: PublishedDeck) {
        val repo = repository() ?: return
        val importer = onImportSharedDeck ?: return
        val viewed = state.viewedProfile ?: return
        if (viewed.remixingDeckId != null ||
            deck.id in viewed.remixedDeckIds
        ) {
            return
        }
        state = state.copy(
            viewedProfile = viewed.copy(
                remixingDeckId = deck.id,
                remixErrorDeckId = null,
            ),
        )
        scope.launch {
            // Remix goes through the same shared-deck importer as
            // a share link: fetch the payload copy (fresh question
            // ids + attribution in remixPublishedDeck), then the
            // staged importer validates and confirms. Nothing
            // lands in the library on a damaged/unpublished deck
            // or a failed import — the panel says so per deck.
            val ok = try {
                val resource = repo.remixPublishedDeck(
                    deck.id,
                    owner = viewed.profile,
                )
                importer(resource)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            val current = state.viewedProfile?.takeIf {
                it.profile.accountId == viewed.profile.accountId
            } ?: return@launch
            state = state.copy(
                viewedProfile = current.copy(
                    remixingDeckId = null,
                    remixedDeckIds = if (ok) {
                        current.remixedDeckIds + deck.id
                    } else {
                        current.remixedDeckIds
                    },
                    remixErrorDeckId = if (ok) null else deck.id,
                ),
            )
        }
    }


    // Track AE add-friend: exact-match lookup only (username or
    // invite code, no email/search). Invalid input and not-found
    // are specific inline errors, never the generic banner.
    fun lookupFriend(kind: FriendLookupKind, raw: String) {
        val repo = repository() ?: return
        if (state.lookupBusy) return
        state = state.copy(
            lookupBusy = true,
            lookupError = null,
            lookupResult = null,
            lookupSent = false,
        )
        scope.launch {
            try {
                val found = repo.lookupFriend(kind, raw)
                state = state.copy(
                    lookupBusy = false,
                    lookupResult = found,
                    lookupError = if (found == null) {
                        FriendLookupError.NOT_FOUND
                    } else {
                        null
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: SocialException) {
                state = state.copy(
                    lookupBusy = false,
                    lookupError = when (e.failure) {
                        SocialFailure.INVALID_USERNAME ->
                            FriendLookupError.INVALID_USERNAME
                        SocialFailure.INVALID_INVITE_CODE ->
                            FriendLookupError.INVALID_INVITE_CODE
                        SocialFailure.SELF_ACTION ->
                            FriendLookupError.SELF
                        SocialFailure.DECLINE_COOLDOWN ->
                            FriendLookupError.DECLINE_COOLDOWN
                        SocialFailure.BLOCKED ->
                            FriendLookupError.BLOCKED
                        else -> FriendLookupError.FAILED
                    },
                )
            } catch (e: Exception) {
                state = state.copy(
                    lookupBusy = false,
                    lookupError = FriendLookupError.FAILED,
                )
            }
        }
    }

    fun sendFriendRequest(target: AccountId) {
        val repo = repository() ?: return
        scope.launch {
            try {
                repo.sendFriendRequest(target)
                state = state.copy(
                    lookupSent = true, lookupError = null,
                )
                load(silent = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SocialException) {
                state = state.copy(
                    lookupError = when (e.failure) {
                        SocialFailure.DECLINE_COOLDOWN ->
                            FriendLookupError.DECLINE_COOLDOWN
                        SocialFailure.BLOCKED ->
                            FriendLookupError.BLOCKED
                        SocialFailure.SELF_ACTION ->
                            FriendLookupError.SELF
                        else -> FriendLookupError.FAILED
                    },
                )
            } catch (e: Exception) {
                state = state.copy(
                    lookupError = FriendLookupError.FAILED,
                )
            }
        }
    }

    // Track AE activity paging: strictly-older page appended,
    // deduped by id (a realtime reload can overlap the seam).
    fun loadMoreActivity() {
        val repo = repository() ?: return
        if (state.activityLoadingMore || !state.activityHasMore) {
            return
        }
        val before = state.activity.minOfOrNull { it.atEpochMs }
            ?: return
        state = state.copy(activityLoadingMore = true)
        scope.launch {
            try {
                val page = repo.activityPage(
                    beforeEpochMs = before,
                )
                val known = state.activity.map { it.id }.toSet()
                state = state.copy(
                    activity = state.activity +
                        page.filter { it.id !in known },
                    activityHasMore =
                        page.size >= ACTIVITY_PAGE_SIZE,
                    activityLoadingMore = false,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state = state.copy(
                    activityLoadingMore = false,
                    actionError = true,
                )
            }
        }
    }

    fun deleteActivity(eventId: String) {
        val repo = repository() ?: return
        scope.launch {
            try {
                repo.deleteActivityEvent(eventId)
                // Remove locally; a full reload would drop any
                // older pages already appended via load-more.
                state = state.copy(
                    activity = state.activity
                        .filter { it.id != eventId },
                    actionError = false,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state = state.copy(actionError = true)
            }
        }
    }

    // Deep-linked share: open once live (signed in). Signed out,
    // the shell keeps the link across login (login-first owns the
    // window) and this opens it when the repository goes live.
    LaunchedEffect(initialShareLink, live) {
        val link = initialShareLink ?: return@LaunchedEffect
        if (live) {
            openSharedLink(link)
            onInitialShareLinkConsumed()
        }
    }

    // repository() mints a new SocialRepository per call; remember
    // one instance for the live-room route so its
    // LaunchedEffect(repository) does not reload the room list on
    // every recomposition of this route. Session/profile are read
    // through providers, so token rotation needs no new instance.
    val liveRoomRepository = remember(live, myId) { repository() }

    // Track AG streak races: same remembered-instance rule as
    // the live-room repository (the screen keys its load on the
    // instance). Null for demo/signed-out/unconfigured — the
    // screen renders its gated state, zero network.
    // syncAfterSession is deliberately NOT wired: session
    // finish lives inside feature ViewModels with no gateway
    // seam back to the shell, so there is no clean
    // after-session hook here. Viewing races backfills from
    // studyDays and evaluates (repository.races), which covers
    // the same days on next Social open.
    val streakRaceRepository = remember(live, myId) {
        if (!live) {
            null
        } else if (
            !authGateway.activateAccountProfile(ProfileKind.LOCAL)
        ) {
            null
        } else {
            authGateway.streakRaceRepository()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Wave2BackBar(onBack)
        SocialScreen(
            state = state,
            callbacks = SocialCallbacks(
                onAcceptFriend = { id ->
                    act { it.respondFriendRequest(id, accept = true) }
                },
                onDeclineFriend = { id ->
                    act { it.respondFriendRequest(id, accept = false) }
                },
                onBlock = { id -> act { it.block(id) } },
                onUnblock = { id -> act { it.unblock(id) } },
                onReportUser = { id, reason, details ->
                    act { repo ->
                        repo.report(
                            ReportTargetKind.USER,
                            id.value,
                            reason,
                            details,
                        )
                        state = state.copy(reportSent = true)
                    }
                },
                onOpenThread = { threadId ->
                    val thread = state.threads.firstOrNull {
                        it.id == threadId
                    }
                    act { repo ->
                        state = state.copy(
                            openThread = thread,
                            authorNames = knownAuthorNames(),
                        )
                        refreshOpenThread(repo, threadId)
                    }
                },
                onCloseThread = {
                    state = state.copy(
                        openThread = null,
                        openThreadMessages = emptyList(),
                        openThreadReactions = emptyList(),
                    )
                },
                onSendMessage = { threadId, body ->
                    if (body.isNotBlank()) {
                        act { repo ->
                            repo.sendMessage(threadId, body)
                            refreshOpenThread(repo, threadId)
                        }
                    }
                },
                onTypingChange = { isTyping ->
                    chatHandle?.setTyping(isTyping)
                },
                onJoinRoom = { code ->
                    if (code.isNotBlank()) {
                        act { it.joinRoomByCode(code) }
                    }
                },
                onPrivacyChange = { settings ->
                    // Track Y: toggles persist per-device per
                    // account (web localStorage parity — live
                    // profiles has no privacy columns, so the old
                    // server save could only throw and the opt-in
                    // was unreachable). They gate what this client
                    // sends: league XP, activity events,
                    // presence/typing. Reload so a league opt-in
                    // syncs (or opt-out banner shows) at once.
                    val accountId =
                        authGateway.currentSession?.accountId
                    if (accountId != null) {
                        privacyStore.save(accountId, settings)
                    }
                    state = state.copy(
                        privacy = settings,
                        leagueOptedOut = !settings.leagueVisible,
                    )
                    reloadTick++
                },
                onRetry = { reloadTick++ },
                // Track W share open/import: wired only when live
                // (signed-in account), so demo/signed-out never
                // render a card that cannot work.
                onOpenSharedLink = if (live) {
                    { input: String -> openSharedLink(input) }
                } else {
                    null
                },
                onImportSharedResource = if (
                    live && onImportSharedDeck != null
                ) {
                    { resource: SharedResource ->
                        importSharedResource(resource)
                    }
                } else {
                    null
                },
                // Track Z profile/remix: wired only when live, so
                // demo/signed-out keep the local known-row card
                // with decks honestly unavailable (zero network).
                onOpenProfile = if (live) {
                    { accountId: AccountId ->
                        openProfile(accountId)
                    }
                } else {
                    null
                },
                onCloseProfile = { closeProfile() },
                onRetryProfile = if (live) {
                    {
                        state.viewedProfile?.profile?.accountId
                            ?.let { openProfile(it) }
                    }
                } else {
                    null
                },
                onRemixDeck = if (
                    live && onImportSharedDeck != null
                ) {
                    { deck: PublishedDeck -> remixDeck(deck) }
                } else {
                    null
                },
                // Track AC chat depth: wired only when live, so
                // demo/signed-out never render controls that
                // cannot work (null hides them in SocialScreens).
                // Every mutation refreshes messages + reactions
                // from REST; failures surface via actionError.
                onSendReply = if (live) {
                    { threadId: String, body: String, replyToId: String ->
                        if (body.isNotBlank()) {
                            chatAct { repo ->
                                repo.sendMessage(
                                    threadId, body,
                                    replyToMessageId = replyToId,
                                )
                            }
                        }
                    }
                } else {
                    null
                },
                onToggleReaction = if (live) {
                    { messageId: String, emoji: String ->
                        chatAct { it.toggleReaction(messageId, emoji) }
                    }
                } else {
                    null
                },
                onEditMessage = if (live) {
                    { messageId: String, body: String ->
                        if (body.isNotBlank()) {
                            chatAct { it.editMessage(messageId, body) }
                        }
                    }
                } else {
                    null
                },
                onDeleteMessageForMe = if (live) {
                    { messageId: String ->
                        chatAct { it.deleteMessageForMe(messageId) }
                    }
                } else {
                    null
                },
                onUnsendMessage = if (live) {
                    { message ->
                        chatAct { it.unsendMessage(message) }
                    }
                } else {
                    null
                },
                onSetMessagePin = if (live) {
                    { messageId: String, pinned: Boolean ->
                        chatAct { it.setMessagePin(messageId, pinned) }
                    }
                } else {
                    null
                },
                onSearchChat = if (live) {
                    { query: String ->
                        act { repo ->
                            state = state.copy(
                                chatSearchResults =
                                    repo.searchMessages(query),
                            )
                        }
                    }
                } else {
                    null
                },
                onCreateGroup = if (live) {
                    { title: String, memberIds: List<AccountId> ->
                        act { repo ->
                            val thread =
                                repo.createGroup(title, memberIds)
                            state = state.copy(
                                openThread = thread,
                                authorNames = knownAuthorNames(),
                            )
                            refreshOpenThread(repo, thread.id)
                        }
                    }
                } else {
                    null
                },
                onAddGroupMember = if (live) {
                    { threadId: String, userId: AccountId ->
                        chatAct { repo ->
                            repo.addGroupMember(threadId, userId)
                            // Participant list drives the addable
                            // chips; refresh it from REST so the
                            // added friend drops off at once.
                            repo.threads().firstOrNull {
                                it.id == threadId
                            }?.let { fresh ->
                                if (state.openThread?.id ==
                                    threadId
                                ) {
                                    state = state.copy(
                                        openThread = fresh,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    null
                },
                onSetThreadMuted = if (live) {
                    { threadId: String, muted: Boolean ->
                        act { repo ->
                            repo.setThreadMuted(threadId, muted)
                            // act()'s load() refreshes the thread
                            // list (mute chip); mirror it on the
                            // open thread too.
                            state.openThread?.takeIf {
                                it.id == threadId
                            }?.let { open ->
                                state = state.copy(
                                    openThread =
                                        open.copy(muted = muted),
                                )
                            }
                        }
                    }
                } else {
                    null
                },
                // Track AD chat media: wired only when live.
                // Attach opens the system picker (caption = the
                // draft at tap time); stickers/forward/voice go
                // through mediaAct for specific error banners;
                // thumbnails reuse the remembered repository so
                // its signed-URL cache persists across messages.
                onAttachFile = if (live) {
                    { threadId: String, caption: String ->
                        pendingAttach = threadId to caption
                        attachLauncher.launch(arrayOf("*/*"))
                    }
                } else {
                    null
                },
                onSendSticker = if (live) {
                    { threadId: String, stickerId: String ->
                        mediaAct {
                            it.sendChatSticker(threadId, stickerId)
                        }
                    }
                } else {
                    null
                },
                onToggleVoice = if (live) {
                    { threadId: String -> toggleVoice(threadId) }
                } else {
                    null
                },
                onForwardMessage = if (live) {
                    { message: ChatMessage, destThreadId: String ->
                        mediaAct {
                            it.forwardMessage(message, destThreadId)
                        }
                    }
                } else {
                    null
                },
                onLoadDraft = if (live) {
                    { threadId: String ->
                        authGateway.currentSession?.accountId?.let {
                            chatDrafts.read(it, threadId)
                        }
                    }
                } else {
                    null
                },
                onDraftChange = if (live) {
                    { threadId: String, text: String ->
                        authGateway.currentSession?.accountId?.let {
                            chatDrafts.save(it, threadId, text)
                        }
                        Unit
                    }
                } else {
                    null
                },
                onLoadAttachmentThumbnail = if (live) {
                    { message: ChatMessage ->
                        liveRoomRepository
                            ?.fetchAttachmentThumbnail(message)
                    }
                } else {
                    null
                },
                onOpenAttachment = if (live) {
                    { message: ChatMessage ->
                        val repo = liveRoomRepository
                        if (repo == null) {
                            state = state.copy(
                                chatMediaError =
                                    ChatMediaError.FAILED,
                            )
                        } else {
                            scope.launch {
                                try {
                                    val url = repo
                                        .resolveAttachmentUrl(message)
                                    if (url == null) {
                                        state = state.copy(
                                            chatMediaError =
                                                ChatMediaError.FAILED,
                                        )
                                    } else {
                                        val intent = Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse(url),
                                        )
                                        message.attachmentMeta
                                            ?.mime?.let { mime ->
                                                intent.setDataAndType(
                                                    Uri.parse(url),
                                                    mime,
                                                )
                                            }
                                        privacyContext
                                            .startActivity(intent)
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    state = state.copy(
                                        chatMediaError =
                                            ChatMediaError.FAILED,
                                    )
                                }
                            }
                        }
                        Unit
                    }
                } else {
                    null
                },
                // Track AE friends/activity depth: wired only
                // when live, so demo/signed-out never render
                // controls that cannot work.
                onLookupFriend = if (live) {
                    { kind: FriendLookupKind, raw: String ->
                        lookupFriend(kind, raw)
                    }
                } else {
                    null
                },
                onSendFriendRequest = if (live) {
                    { id: AccountId -> sendFriendRequest(id) }
                } else {
                    null
                },
                onCancelOutgoingRequest = if (live) {
                    { id: AccountId ->
                        act { it.cancelOutgoingRequest(id) }
                    }
                } else {
                    null
                },
                onRemoveFriend = if (live) {
                    { id: AccountId -> act { it.removeFriend(id) } }
                } else {
                    null
                },
                onLoadMoreActivity = if (live) {
                    { loadMoreActivity() }
                } else {
                    null
                },
                onDeleteActivity = if (live) {
                    { eventId: String -> deleteActivity(eventId) }
                } else {
                    null
                },
                // Track AH bulletin + group admin: wired only
                // when live, so demo/signed-out never render
                // controls that cannot work. Every mutation goes
                // through act{} (reload + actionError banner).
                onPostBulletin = if (live) {
                    { body: String ->
                        if (body.isNotBlank()) {
                            act { it.postBulletin(body) }
                        }
                    }
                } else {
                    null
                },
                onDeleteBulletinPost = if (live) {
                    { postId: String ->
                        act { it.deleteBulletinPost(postId) }
                    }
                } else {
                    null
                },
                onReportBulletinPost = if (live) {
                    { post: BulletinPost,
                      reason: ReportReason,
                      details: String? ->
                        act { repo ->
                            repo.reportBulletinPost(
                                post, reason, details,
                            )
                            state = state.copy(reportSent = true)
                        }
                    }
                } else {
                    null
                },
                onRenameGroup = if (live) {
                    { threadId: String, title: String ->
                        act { repo ->
                            val fresh =
                                repo.renameGroup(threadId, title)
                            // Mirror the renamed thread on the
                            // open view; act()'s load() only
                            // refreshes the thread list.
                            state.openThread?.takeIf {
                                it.id == threadId
                            }?.let { open ->
                                state = state.copy(
                                    openThread = fresh.copy(
                                        unreadCount =
                                            open.unreadCount,
                                    ),
                                )
                            }
                        }
                    }
                } else {
                    null
                },
                onRemoveGroupMember = if (live) {
                    { threadId: String, userId: AccountId ->
                        act { repo ->
                            repo.removeGroupMember(threadId, userId)
                            // Participant list drives the member
                            // rows; refresh it from REST so the
                            // removed member drops off at once
                            // (same pattern as add-member).
                            repo.threads().firstOrNull {
                                it.id == threadId
                            }?.let { fresh ->
                                state.openThread?.takeIf {
                                    it.id == threadId
                                }?.let { open ->
                                    state = state.copy(
                                        openThread = fresh.copy(
                                            unreadCount =
                                                open.unreadCount,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                } else {
                    null
                },
                onLeaveGroup = if (live) {
                    { threadId: String ->
                        act { repo ->
                            repo.leaveGroup(threadId)
                            state = state.copy(
                                openThread = null,
                                openThreadMessages = emptyList(),
                                openThreadReactions = emptyList(),
                            )
                        }
                    }
                } else {
                    null
                },
                onDeleteGroup = if (live) {
                    { threadId: String ->
                        act { repo ->
                            repo.deleteGroup(threadId)
                            state = state.copy(
                                openThread = null,
                                openThreadMessages = emptyList(),
                                openThreadReactions = emptyList(),
                            )
                        }
                    }
                } else {
                    null
                },
                // onPickGroupIcon stays null: there is no group
                // icon upload backing (no storage bucket flow
                // for thread icons), so the pick control hides
                // instead of dead-ending. Clearing an existing
                // icon is a plain RPC and is wired.
                onClearGroupIcon = if (live) {
                    { threadId: String ->
                        act { repo ->
                            val fresh = repo.setGroupIcon(
                                threadId, null,
                            )
                            state.openThread?.takeIf {
                                it.id == threadId
                            }?.let { open ->
                                state = state.copy(
                                    openThread = fresh.copy(
                                        unreadCount =
                                            open.unreadCount,
                                    ),
                                )
                            }
                        }
                    }
                } else {
                    null
                },
            ),
            // Track AB study rooms hub+detail under the Rooms
            // tab, above live rooms. Repository is null for
            // demo/signed-out/unconfigured (route renders its
            // honest gated state, zero network).
            studyRoomsContent = {
                StudyRoomRoute(
                    repository = liveRoomRepository,
                    realtime = realtime,
                    myAccountId = myId,
                    displayName = myDisplayName,
                    privacy = state.privacy,
                )
            },
            // Track R live rooms under the Rooms tab. Repository
            // is null for demo/signed-out/unconfigured (route
            // renders its honest unavailable state, zero network).
            // Create picks a local deck and prepares its share-link
            // snapshot (Track U); join-by-code is never called
            // (see LiveRoomRoute).
            liveRoomsContent = {
                LiveRoomRoute(
                    repository = liveRoomRepository,
                    realtime = realtime,
                    myAccountId = myId,
                    displayName = myDisplayName,
                    decks = decks,
                    onRecordLiveRoomSession =
                        if (live) onRecordLiveRoomSession else null,
                    privacy = state.privacy,
                )
            },
            // Track X duels under the Duels tab. Repository is
            // null for demo/signed-out/unconfigured (route renders
            // its honest gated state, zero network). Create picks
            // an accepted friend + local deck and publishes the
            // share snapshot (see DuelRoute).
            duelsContent = {
                DuelRoute(
                    repository = liveRoomRepository,
                    myAccountId = myId,
                    decks = decks,
                    onRecordDuelWinBonus =
                        if (live) onRecordDuelWinBonus else null,
                    privacy = state.privacy,
                )
            },
            // Track AG streak races under the Duels tab, below
            // the duels (competition on one tab). Repository is
            // null for demo/signed-out/unconfigured (screen
            // renders its gated state, zero network); friends +
            // local studyDays drive the create picker and the
            // offline-day backfill on load.
            streakRacesContent = {
                StreakRacesScreen(
                    repository = streakRaceRepository,
                    friends = state.friends,
                    studyDays = studyDays,
                )
            },
            // Track Y share-create: only when live (signed-in
            // account), so demo/signed-out never render a card
            // that cannot create a link.
            shareCreateContent = {
                if (live) {
                    ShareCreateCard(
                        decks = decks,
                        onCreate = { request ->
                            val repo = repository()
                                ?: throw IllegalStateException(
                                    "share-create requires sign-in",
                                )
                            repo.createDeckShareLink(
                                deck = request.deck,
                                visibility = request.visibility,
                                allowedEmails = request.allowedEmails,
                                expiresAtEpochMs =
                                    request.expiresAtEpochMs,
                            )
                        },
                    )
                }
            },
        )
    }
}
