package io.github.frxdwashere.knowly.feature.reader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import io.github.frxdwashere.knowly.core.domain.PresentedQuestion
import io.github.frxdwashere.knowly.core.domain.completed
import io.github.frxdwashere.knowly.core.domain.lesson
import io.github.frxdwashere.knowly.core.domain.opened
import io.github.frxdwashere.knowly.core.domain.present
import io.github.frxdwashere.knowly.core.domain.readTo
import io.github.frxdwashere.knowly.core.domain.withBookmark
import io.github.frxdwashere.knowly.core.domain.withLesson
import io.github.frxdwashere.knowly.core.model.Assessment
import io.github.frxdwashere.knowly.core.model.BinderLabel
import io.github.frxdwashere.knowly.core.model.CheatSheet
import io.github.frxdwashere.knowly.core.model.CheatSheetId
import io.github.frxdwashere.knowly.core.model.Course
import io.github.frxdwashere.knowly.core.model.CourseId
import io.github.frxdwashere.knowly.core.model.CourseProgress
import io.github.frxdwashere.knowly.core.model.Lesson
import io.github.frxdwashere.knowly.core.model.LessonId
import io.github.frxdwashere.knowly.core.model.LessonProgress
import io.github.frxdwashere.knowly.core.model.ModuleId
import io.github.frxdwashere.knowly.core.model.ModuleProgress
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.StudyModule
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.ExportPayload
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.data.library.StructuredLibraryState
import io.github.frxdwashere.knowly.data.library.StructuredSearchHit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Reader ViewModels. Screens render state and forward intents; every
 * write goes through [KnowlyRepository] structured APIs. The demo
 * profile is read-only by construction in the repository (writes return
 * false/null, exports null), and these VMs additionally skip writes in
 * demo so the UI can say so honestly instead of reporting failures.
 */

enum class ReaderMessage {
    SAVED,
    SAVE_FAILED,
    EXPORT_FAILED,
    DELETE_FAILED,
    ANSWER_RECORDED,
    DEMO_NOT_SAVED,
}

abstract class ReaderViewModel : ViewModel() {
    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var message by mutableStateOf<ReaderMessage?>(null)
        protected set

    fun clearMessage() {
        message = null
    }

    protected fun launch(block: suspend () -> Unit): Job = scope.launch {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            onFailure(failure)
        }
    }

    protected open fun onFailure(failure: Exception) {
        message = ReaderMessage.SAVE_FAILED
    }

    /** Binder labels for chips/filter/picker; fail-soft to none. */
    protected suspend fun loadBinderLabels(
        repository: KnowlyRepository,
        profile: AppProfile,
    ): List<BinderLabel> = try {
        repository.binderLabels(profile)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyList()
    }

    override fun onCleared() {
        scope.cancel()
    }
}

enum class LoadPhase { LOADING, READY, NOT_FOUND, FAILED }

// ------------------------------------------------------------ library

class ReaderLibraryViewModel(
    private val repository: KnowlyRepository,
    private val profile: AppProfile,
) : ReaderViewModel() {
    var phase by mutableStateOf(LoadPhase.LOADING)
        private set
    var library by mutableStateOf(StructuredLibraryState())
        private set
    var binderLabels by mutableStateOf<List<BinderLabel>>(emptyList())
        private set
    var query by mutableStateOf("")
        private set
    var hits by mutableStateOf<List<StructuredSearchHit>>(emptyList())
        private set
    var searching by mutableStateOf(false)
        private set
    var searchFailed by mutableStateOf(false)
        private set

    private var searchJob: Job? = null

    init {
        scope.launch {
            binderLabels = loadBinderLabels(repository, profile)
        }
        scope.launch {
            try {
                repository.observeStructuredLibrary(profile).collect { state ->
                    library = state
                    phase = LoadPhase.READY
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (phase == LoadPhase.LOADING) phase = LoadPhase.FAILED
            }
        }
    }

    fun retryLoad() {
        phase = LoadPhase.LOADING
        launch {
            library = repository.structuredLibrary(profile)
            phase = LoadPhase.READY
        }
    }

    override fun onFailure(failure: Exception) {
        if (phase == LoadPhase.LOADING) phase = LoadPhase.FAILED
    }

    fun onQueryChange(value: String) {
        query = value
        searchJob?.cancel()
        if (value.isBlank()) {
            hits = emptyList()
            searching = false
            searchFailed = false
            return
        }
        searching = true
        searchFailed = false
        searchJob = scope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            try {
                hits = repository.searchStructured(profile, value.trim())
                searching = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                searching = false
                searchFailed = true
            }
        }
    }

    fun retrySearch() = onQueryChange(query)

    /**
     * Resolve a hit to a destination. Block hits need the owning
     * course/module loaded to find the containing lesson (see
     * [blockDestination]); unresolvable hits report NOT_FOUND phase
     * only via [message] and stay put.
     */
    fun openHit(hit: StructuredSearchHit, onDestination: (ReaderDestination) -> Unit) {
        val direct = destinationForHit(hit)
        if (direct != null) {
            onDestination(direct)
            return
        }
        val blockId = hit.childId
        if (hit.entityKind != "block" || blockId == null) return
        launch {
            val course = repository.course(profile, CourseId(hit.entityId))
            val module = if (course == null) {
                repository.studyModule(profile, ModuleId(hit.entityId))
            } else {
                null
            }
            val destination = blockDestination(course, module, blockId)
            if (destination != null) {
                onDestination(destination)
            } else {
                message = ReaderMessage.SAVE_FAILED
            }
        }
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 300L
    }
}

// ------------------------------------------------------------ course detail

class CourseDetailViewModel(
    private val repository: KnowlyRepository,
    private val profile: AppProfile,
    private val courseId: CourseId,
) : ReaderViewModel() {
    val isDemo: Boolean get() = profile == AppProfile.DEMO

    var phase by mutableStateOf(LoadPhase.LOADING)
        private set
    var course by mutableStateOf<Course?>(null)
        private set
    var progress by mutableStateOf<CourseProgress?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    /** Preserved exam-grade question count per assessment id. */
    var assessmentExamCounts by mutableStateOf<Map<String, Int>>(emptyMap())
        private set
    /** Preserved exam-grade checkpoint count per lesson id. */
    var lessonExamCounts by mutableStateOf<Map<String, Int>>(emptyMap())
        private set
    var binderLabels by mutableStateOf<List<BinderLabel>>(emptyList())
        private set

    init {
        load()
    }

    fun load() {
        if (course == null) phase = LoadPhase.LOADING
        launch {
            val loaded = repository.course(profile, courseId)
            if (loaded == null) {
                phase = LoadPhase.NOT_FOUND
                return@launch
            }
            course = loaded
            binderLabels = loadBinderLabels(repository, profile)
            // One blob read for both pools; the deck pool is
            // never strict-parsed for a course-detail count.
            val preserved = repository
                .preservedExamQuestionsInContainers(
                    profile, setOf("lesson", "assessment"),
                )
            assessmentExamCounts = preserved
                .filter { it.container == "assessment" }
                .groupingBy { it.containerId }.eachCount()
            lessonExamCounts = preserved
                .filter { it.container == "lesson" }
                .groupingBy { it.containerId }.eachCount()
            progress = repository.courseProgress(profile, courseId)
            phase = LoadPhase.READY
        }
    }

    override fun onFailure(failure: Exception) {
        busy = false
        if (course == null) phase = LoadPhase.FAILED else super.onFailure(failure)
    }

    fun toggleFavorite() {
        val current = course ?: return
        if (isDemo) {
            message = ReaderMessage.DEMO_NOT_SAVED
            return
        }
        busy = true
        launch {
            val ok = repository.setCourseFavorite(
                profile, courseId, !current.favorite,
            )
            busy = false
            if (ok) {
                course = current.copy(favorite = !current.favorite)
            } else {
                message = ReaderMessage.SAVE_FAILED
            }
        }
    }

    /** Label picker toggle: optimistic, rolled back on failure. */
    fun setLabelIds(labelIds: List<String>) {
        val current = course ?: return
        if (isDemo) {
            message = ReaderMessage.DEMO_NOT_SAVED
            return
        }
        course = current.copy(labelIds = labelIds)
        launch {
            val ok = repository.setCourseLabelIds(
                profile, courseId.value, labelIds,
            )
            if (!ok) {
                course = current
                message = ReaderMessage.SAVE_FAILED
            }
        }
    }

    fun export(onPayload: (ExportPayload) -> Unit) {
        if (isDemo) {
            message = ReaderMessage.DEMO_NOT_SAVED
            return
        }
        busy = true
        launch {
            val payload = repository.exportCourse(profile, courseId)
            busy = false
            if (payload != null) {
                onPayload(payload)
            } else {
                message = ReaderMessage.EXPORT_FAILED
            }
        }
    }

    fun delete(onDeleted: () -> Unit) {
        if (isDemo) {
            message = ReaderMessage.DEMO_NOT_SAVED
            return
        }
        busy = true
        launch {
            val ok = repository.deleteCourse(profile, courseId)
            busy = false
            if (ok) onDeleted() else message = ReaderMessage.DELETE_FAILED
        }
    }
}

// ------------------------------------------------------------ lesson reader

class LessonReaderViewModel(
    private val repository: KnowlyRepository,
    private val profile: AppProfile,
    private val courseId: CourseId,
    private val lessonId: LessonId,
) : ReaderViewModel() {
    val isDemo: Boolean get() = profile == AppProfile.DEMO

    var phase by mutableStateOf(LoadPhase.LOADING)
        private set
    var course by mutableStateOf<Course?>(null)
        private set
    var lesson by mutableStateOf<Lesson?>(null)
        private set
    var progress by mutableStateOf<CourseProgress?>(null)
        private set
    var saving by mutableStateOf(false)
        private set

    /** Exam-grade checkpoint questions preserved from web, by id. */
    var examQuestions by mutableStateOf<Map<String, ExamQuestion>>(
        emptyMap(),
    )
        private set

    val lessonProgress: LessonProgress
        get() = progress?.lesson(lessonId) ?: LessonProgress()

    private var readSaveJob: Job? = null
    private var lastSavedFraction: Double = 0.0

    init {
        load()
    }

    fun load() {
        if (lesson == null) phase = LoadPhase.LOADING
        launch {
            val loadedCourse = repository.course(profile, courseId)
            val loadedLesson = loadedCourse?.lesson(lessonId)
            if (loadedCourse == null || loadedLesson == null) {
                phase = LoadPhase.NOT_FOUND
                return@launch
            }
            course = loadedCourse
            lesson = loadedLesson
            examQuestions = repository.preservedExamQuestions(
                profile, container = "lesson",
                containerId = lessonId.value,
            ).associate { it.question.id to it.question }
            progress = repository.courseProgress(profile, courseId)
                ?: CourseProgress(courseId)
            lastSavedFraction = lessonProgress.readFraction ?: 0.0
            phase = LoadPhase.READY
            if (!isDemo) {
                val now = System.currentTimeMillis()
                persist(progress!!.withLesson(lessonId, now) { it.opened(now) })
            }
        }
    }

    override fun onFailure(failure: Exception) {
        saving = false
        if (lesson == null) phase = LoadPhase.FAILED else super.onFailure(failure)
    }

    private suspend fun persist(updated: CourseProgress) {
        progress = updated
        if (isDemo) return
        saving = true
        val ok = repository.saveCourseProgress(profile, updated)
        saving = false
        if (!ok) message = ReaderMessage.SAVE_FAILED
    }

    /** Scroll progress; throttled, monotone (domain readTo only grows). */
    fun onReadFraction(rawFraction: Double) {
        // Whole-percent steps (see quantizeReadFraction): finer
        // scroll updates only recompose the reader, invisibly.
        val fraction = quantizeReadFraction(rawFraction)
        val current = progress ?: return
        val existing = lessonProgress.readFraction ?: 0.0
        if (fraction <= existing + READ_EPSILON && fraction < 1.0) return
        val now = System.currentTimeMillis()
        val updated = current.withLesson(lessonId, now) {
            it.readTo(fraction, now)
        }
        progress = updated
        if (isDemo) return
        if (fraction - lastSavedFraction < READ_SAVE_STEP && fraction < 1.0) {
            return
        }
        readSaveJob?.cancel()
        readSaveJob = launch {
            delay(READ_SAVE_DEBOUNCE_MS)
            lastSavedFraction = fraction
            persist(progress ?: updated)
        }
    }

    fun markComplete() {
        val current = progress ?: return
        if (isDemo) {
            val now = System.currentTimeMillis()
            progress = current.withLesson(lessonId, now) { it.completed(now) }
            message = ReaderMessage.DEMO_NOT_SAVED
            return
        }
        val now = System.currentTimeMillis()
        launch {
            persist(current.withLesson(lessonId, now) { it.completed(now) })
            if (message == null) message = ReaderMessage.SAVED
        }
    }

    fun toggleBookmark(blockId: String) {
        val current = progress ?: return
        val bookmarked = blockId !in lessonProgress.bookmarks
        val now = System.currentTimeMillis()
        val updated = current.withLesson(lessonId, now) {
            it.withBookmark(blockId, bookmarked)
        }
        if (isDemo) {
            progress = updated
            message = ReaderMessage.DEMO_NOT_SAVED
            return
        }
        launch { persist(updated) }
    }

    fun saveNotes(notes: String) {
        val current = progress ?: return
        val now = System.currentTimeMillis()
        val updated = current.withLesson(lessonId, now) {
            it.copy(notes = notes.takeIf { text -> text.isNotBlank() })
        }
        if (isDemo) {
            progress = updated
            message = ReaderMessage.DEMO_NOT_SAVED
            return
        }
        launch {
            persist(updated)
            if (message == null) message = ReaderMessage.SAVED
        }
    }

    /**
     * Record an exam-grade checkpoint answer. Fraction >= 0.5 counts
     * correct for the checkpoint stat/SRS, matching partial credit.
     */
    fun recordExamCheckpoint(question: ExamQuestion, fraction: Double) {
        if (isDemo) {
            message = ReaderMessage.DEMO_NOT_SAVED
            return
        }
        launch {
            val updated = repository.recordCourseCheckpointAnswer(
                profile, courseId, lessonId,
                QuestionId(question.id), fraction >= 0.5,
            )
            if (updated != null) {
                progress = updated
                message = ReaderMessage.ANSWER_RECORDED
            } else {
                message = ReaderMessage.SAVE_FAILED
            }
        }
    }

    /** Record a checkpoint answer (stat + checkpoint SRS in repository). */
    fun recordCheckpoint(question: Question, correct: Boolean) {
        if (isDemo) {
            message = ReaderMessage.DEMO_NOT_SAVED
            return
        }
        launch {
            val updated = repository.recordCourseCheckpointAnswer(
                profile, courseId, lessonId, question.id, correct,
            )
            if (updated != null) {
                progress = updated
                message = ReaderMessage.ANSWER_RECORDED
            } else {
                message = ReaderMessage.SAVE_FAILED
            }
        }
    }

    private companion object {
        const val READ_EPSILON = 0.001
        const val READ_SAVE_STEP = 0.05
        const val READ_SAVE_DEBOUNCE_MS = 600L
    }
}

// ------------------------------------------------------------ module reader

class ModuleReaderViewModel(
    private val repository: KnowlyRepository,
    private val profile: AppProfile,
    private val moduleId: ModuleId,
) : ReaderViewModel() {
    val isDemo: Boolean get() = profile == AppProfile.DEMO

    var phase by mutableStateOf(LoadPhase.LOADING)
        private set
    var module by mutableStateOf<StudyModule?>(null)
        private set
    var progress by mutableStateOf<ModuleProgress?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var saving by mutableStateOf(false)
        private set

    /** Exam-grade checkpoint questions preserved from web, by id. */
    var examQuestions by mutableStateOf<Map<String, ExamQuestion>>(
        emptyMap(),
    )
        private set
    var binderLabels by mutableStateOf<List<BinderLabel>>(emptyList())
        private set

    private var readSaveJob: Job? = null
    private var lastSavedFraction: Double = 0.0

    init {
        load()
    }

    fun load() {
        if (module == null) phase = LoadPhase.LOADING
        launch {
            val loaded = repository.studyModule(profile, moduleId)
            if (loaded == null) {
                phase = LoadPhase.NOT_FOUND
                return@launch
            }
            module = loaded
            binderLabels = loadBinderLabels(repository, profile)
            examQuestions = repository.preservedExamQuestions(
                profile, container = "module",
                containerId = moduleId.value,
            ).associate { it.question.id to it.question }
            progress = repository.moduleProgress(profile, moduleId)
                ?: ModuleProgress(moduleId)
            lastSavedFraction = progress?.readFraction ?: 0.0
            phase = LoadPhase.READY
            if (!isDemo) {
                persist(progress!!.opened(System.currentTimeMillis()))
            }
        }
    }

    override fun onFailure(failure: Exception) {
        busy = false
        saving = false
        if (module == null) phase = LoadPhase.FAILED else super.onFailure(failure)
    }

    private suspend fun persist(updated: ModuleProgress) {
        progress = updated
        if (isDemo) return
        saving = true
        val ok = repository.saveModuleProgress(profile, updated)
        saving = false
        if (!ok) message = ReaderMessage.SAVE_FAILED
    }

    fun onReadFraction(rawFraction: Double) {
        val fraction = quantizeReadFraction(rawFraction)
        val current = progress ?: return
        val existing = current.readFraction ?: 0.0
        if (fraction <= existing + 0.001 && fraction < 1.0) return
        val updated = current.readTo(fraction, System.currentTimeMillis())
        progress = updated
        if (isDemo) return
        if (fraction - lastSavedFraction < 0.05 && fraction < 1.0) return
        readSaveJob?.cancel()
        readSaveJob = launch {
            delay(600L)
            lastSavedFraction = fraction
            persist(progress ?: updated)
        }
    }

    fun markComplete() {
        val current = progress ?: return
        val updated = current.completed(System.currentTimeMillis())
        if (isDemo) {
            progress = updated
            message = ReaderMessage.DEMO_NOT_SAVED
            return
        }
        launch {
            persist(updated)
            if (message == null) message = ReaderMessage.SAVED
        }
    }

    fun toggleBookmark(blockId: String) {
        val current = progress ?: return
        val updated = current.withBookmark(
            blockId, blockId !in current.bookmarks,
        )
        if (isDemo) {
            progress = updated
            message = ReaderMessage.DEMO_NOT_SAVED
            return
        }
        launch { persist(updated) }
    }

    fun saveNotes(notes: String) {
        val current = progress ?: return
        val updated = current.copy(
            notes = notes.takeIf { it.isNotBlank() },
        )
        if (isDemo) {
            progress = updated
            message = ReaderMessage.DEMO_NOT_SAVED
            return
        }
        launch {
            persist(updated)
            if (message == null) message = ReaderMessage.SAVED
        }
    }

    /** Exam-grade checkpoint answer; >= 0.5 counts correct. */
    fun recordExamCheckpoint(question: ExamQuestion, fraction: Double) {
        if (isDemo) {
            message = ReaderMessage.DEMO_NOT_SAVED
            return
        }
        launch {
            val updated = repository.recordModuleCheckpointAnswer(
                profile, moduleId,
                QuestionId(question.id), fraction >= 0.5,
            )
            if (updated != null) {
                progress = updated
                message = ReaderMessage.ANSWER_RECORDED
            } else {
                message = ReaderMessage.SAVE_FAILED
            }
        }
    }

    fun recordCheckpoint(question: Question, correct: Boolean) {
        if (isDemo) {
            message = ReaderMessage.DEMO_NOT_SAVED
            return
        }
        launch {
            val updated = repository.recordModuleCheckpointAnswer(
                profile, moduleId, question.id, correct,
            )
            if (updated != null) {
                progress = updated
                message = ReaderMessage.ANSWER_RECORDED
            } else {
                message = ReaderMessage.SAVE_FAILED
            }
        }
    }

    fun toggleFavorite() {
        val current = module ?: return
        if (isDemo) {
            message = ReaderMessage.DEMO_NOT_SAVED
            return
        }
        busy = true
        launch {
            val ok = repository.setModuleFavorite(
                profile, moduleId, !current.favorite,
            )
            busy = false
            if (ok) {
                module = current.copy(favorite = !current.favorite)
            } else {
                message = ReaderMessage.SAVE_FAILED
            }
        }
    }

    /** Label picker toggle: optimistic, rolled back on failure. */
    fun setLabelIds(labelIds: List<String>) {
        val current = module ?: return
        if (isDemo) {
            message = ReaderMessage.DEMO_NOT_SAVED
            return
        }
        module = current.copy(labelIds = labelIds)
        launch {
            val ok = repository.setModuleLabelIds(
                profile, moduleId.value, labelIds,
            )
            if (!ok) {
                module = current
                message = ReaderMessage.SAVE_FAILED
            }
        }
    }

    fun export(onPayload: (ExportPayload) -> Unit) {
        if (isDemo) {
            message = ReaderMessage.DEMO_NOT_SAVED
            return
        }
        busy = true
        launch {
            val payload = repository.exportModule(profile, moduleId)
            busy = false
            if (payload != null) {
                onPayload(payload)
            } else {
                message = ReaderMessage.EXPORT_FAILED
            }
        }
    }

    fun delete(onDeleted: () -> Unit) {
        if (isDemo) {
            message = ReaderMessage.DEMO_NOT_SAVED
            return
        }
        busy = true
        launch {
            val ok = repository.deleteModule(profile, moduleId)
            busy = false
            if (ok) onDeleted() else message = ReaderMessage.DELETE_FAILED
        }
    }
}

// ------------------------------------------------------------ cheat sheet

class CheatSheetViewModel(
    private val repository: KnowlyRepository,
    private val profile: AppProfile,
    private val sheetId: CheatSheetId,
) : ReaderViewModel() {
    val isDemo: Boolean get() = profile == AppProfile.DEMO

    var phase by mutableStateOf(LoadPhase.LOADING)
        private set
    var sheet by mutableStateOf<CheatSheet?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    init {
        load()
    }

    fun load() {
        if (sheet == null) phase = LoadPhase.LOADING
        launch {
            val loaded = repository.cheatSheet(profile, sheetId)
            if (loaded == null) {
                phase = LoadPhase.NOT_FOUND
            } else {
                sheet = loaded
                phase = LoadPhase.READY
            }
        }
    }

    override fun onFailure(failure: Exception) {
        busy = false
        if (sheet == null) phase = LoadPhase.FAILED else super.onFailure(failure)
    }

    fun export(onPayload: (ExportPayload) -> Unit) {
        if (isDemo) {
            message = ReaderMessage.DEMO_NOT_SAVED
            return
        }
        busy = true
        launch {
            val payload = repository.exportCheatSheet(profile, sheetId)
            busy = false
            if (payload != null) {
                onPayload(payload)
            } else {
                message = ReaderMessage.EXPORT_FAILED
            }
        }
    }

    fun delete(onDeleted: () -> Unit) {
        if (isDemo) {
            message = ReaderMessage.DEMO_NOT_SAVED
            return
        }
        busy = true
        launch {
            val ok = repository.deleteCheatSheet(profile, sheetId)
            busy = false
            if (ok) onDeleted() else message = ReaderMessage.DELETE_FAILED
        }
    }
}

// ------------------------------------------------------------ assessment

enum class AssessmentPhase {
    LOADING, INTRO, ANSWERING, SELF_MARK, SUBMITTED, NOT_FOUND, FAILED,
}

class AssessmentViewModel(
    private val repository: KnowlyRepository,
    private val profile: AppProfile,
    private val courseId: CourseId,
    private val assessmentId: String,
) : ReaderViewModel() {
    val isDemo: Boolean get() = profile == AppProfile.DEMO

    var phase by mutableStateOf(AssessmentPhase.LOADING)
        private set
    var courseTitle by mutableStateOf("")
        private set
    var assessment by mutableStateOf<Assessment?>(null)
        private set
    var presented by mutableStateOf<List<PresentedQuestion>>(emptyList())
        private set
    /** Preserved exam-grade pool sat directly after the regular items. */
    var examQuestions by mutableStateOf<List<ExamQuestion>>(emptyList())
        private set
    var examAnswers by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var selfMarks by mutableStateOf<Map<String, Double>>(emptyMap())
        private set
    var seed by mutableStateOf(0)
        private set
    val totalCount: Int
        get() = (assessment?.questions?.size ?: 0) + examQuestions.size
    var drafts by mutableStateOf<List<AnswerDraft>>(emptyList())
        private set
    var index by mutableStateOf(0)
        private set
    var outcome by mutableStateOf<AssessmentOutcome?>(null)
        private set
    var resultSaved by mutableStateOf<Boolean?>(null)
        private set
    var timedOut by mutableStateOf(false)
        private set
    var startedAtMs by mutableStateOf(0L)
        private set

    init {
        load()
    }

    fun load() {
        if (assessment == null) phase = AssessmentPhase.LOADING
        launch {
            val course = repository.course(profile, courseId)
            val found = course?.assessments?.firstOrNull {
                it.id.value == assessmentId
            }
            if (course == null || found == null) {
                phase = AssessmentPhase.NOT_FOUND
                return@launch
            }
            courseTitle = course.title
            assessment = found
            examQuestions = repository.preservedExamQuestions(
                profile, container = "assessment",
                containerId = assessmentId,
            ).map { it.question }
                .distinctBy { it.id }
            phase = AssessmentPhase.INTRO
        }
    }

    override fun onFailure(failure: Exception) {
        if (assessment == null) {
            phase = AssessmentPhase.FAILED
        } else {
            super.onFailure(failure)
        }
    }

    /** Start (or retake) with a fresh presentation seed per attempt. */
    fun start(nowMs: Long = System.currentTimeMillis()) {
        val current = assessment ?: return
        seed = (nowMs xor assessmentId.hashCode().toLong()).toInt()
        presented = current.questions.mapIndexed { questionIndex, question ->
            present(question, seed + questionIndex * SEED_STRIDE)
        }
        drafts = presented.map(::draftFor)
        examAnswers = emptyMap()
        selfMarks = emptyMap()
        index = 0
        outcome = null
        resultSaved = null
        timedOut = false
        startedAtMs = nowMs
        phase = AssessmentPhase.ANSWERING
    }

    fun updateDraft(draft: AnswerDraft) {
        if (phase != AssessmentPhase.ANSWERING) return
        drafts = drafts.mapIndexed { i, existing ->
            if (i == index) draft else existing
        }
    }

    fun updateExamAnswer(questionId: String, given: String) {
        if (phase != AssessmentPhase.ANSWERING) return
        examAnswers = examAnswers + (questionId to given)
    }

    fun goTo(nextIndex: Int) {
        if (totalCount == 0) return
        index = nextIndex.coerceIn(0, totalCount - 1)
    }

    /** Items awaiting an honest self-mark after submit. */
    val selfMarkQuestions: List<ExamQuestion>
        get() = examQuestions.filter {
            examQuestionNeedsSelfMark(it) &&
                !examAnswers[it.id].isNullOrBlank()
        }

    fun selfMark(questionId: String, fraction: Double) {
        if (phase != AssessmentPhase.SELF_MARK) return
        selfMarks = selfMarks +
            (questionId to fraction.coerceIn(0.0, 1.0))
    }

    /** Finish grading after self-marking; saves the result once. */
    fun finishSelfMark() {
        if (phase != AssessmentPhase.SELF_MARK) return
        if (selfMarkQuestions.any { it.id !in selfMarks }) return
        val current = assessment ?: return
        val result = gradeAssessment(
            current, drafts, examQuestions, examAnswers, selfMarks,
        )
        outcome = result
        phase = AssessmentPhase.SUBMITTED
        saveResult(result)
    }

    fun submit(fromTimeout: Boolean = false) {
        val current = assessment ?: return
        if (phase != AssessmentPhase.ANSWERING) return
        timedOut = fromTimeout
        if (selfMarkQuestions.isNotEmpty()) {
            // Answer keys are revealed only now; grading/saving wait
            // for the honest self-marks so history is appended once.
            phase = AssessmentPhase.SELF_MARK
            return
        }
        val result = gradeAssessment(
            current, drafts, examQuestions, examAnswers, selfMarks,
        )
        outcome = result
        phase = AssessmentPhase.SUBMITTED
        saveResult(result)
    }

    fun retrySaveResult() {
        val result = outcome ?: return
        if (resultSaved == true) return
        saveResult(result)
    }

    private fun saveResult(result: AssessmentOutcome) {
        if (isDemo) {
            resultSaved = false
            message = ReaderMessage.DEMO_NOT_SAVED
            return
        }
        launch {
            val updated = repository.recordAssessmentResult(
                profile, courseId, assessmentId,
                result.earnedMarks, result.possibleMarks,
            )
            resultSaved = updated != null
            if (updated == null) message = ReaderMessage.SAVE_FAILED
        }
    }

    private companion object {
        const val SEED_STRIDE = 1_000_003
    }
}
