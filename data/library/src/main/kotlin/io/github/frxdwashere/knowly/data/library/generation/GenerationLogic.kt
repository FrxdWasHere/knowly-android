package io.github.frxdwashere.knowly.data.library.generation

/**
 * Profile-generation lifecycle as pure logic (blueprint section 6).
 *
 * A candidate generation is built beside the active one, validated, then
 * made active by swapping the profile pointer in a single transaction.
 * Readers only query the active generation, so a half-built or failed
 * candidate is never visible and the previous generation stays intact as
 * the recovery point. This file decides; the Room layer executes.
 */

enum class ProfileKind { LOCAL, DEMO, ACCOUNT }

enum class GenerationState { CANDIDATE, ACTIVE, PREVIOUS, RETIRED, FAILED }

enum class GenerationSource { EMPTY, SEED, DECK_IMPORT, BACKUP_RESTORE, MIGRATION }

/** Well-known profile ids for 0.1. Account ids are opaque hashes, seam only. */
object ProfileIds {
    const val LOCAL: String = "local"
    const val DEMO: String = "demo"
}

data class GenerationInfo(
    val generationId: String,
    val profileId: String,
    val state: GenerationState,
    val source: GenerationSource,
    val createdAtMs: Long,
    val deckCount: Int,
    val questionCount: Int,
    /** Pinned generations (manual restore points) are never pruned. */
    val pinned: Boolean = false,
)

data class GenerationPointer(
    val profileId: String,
    val activeGenerationId: String,
    val previousGenerationId: String?,
)

/** Outcome of validating a built candidate before the pointer swap. */
data class CandidateValidation(
    val problems: List<String> = emptyList(),
) {
    val isValid: Boolean get() = problems.isEmpty()
}

object GenerationLogic {

    /**
     * Validate a candidate against what the import plan expected. Counts are
     * recomputed from the built rows, never trusted from an input manifest.
     */
    fun validateCandidate(
        candidate: GenerationInfo,
        expectedDeckCount: Int,
        expectedQuestionCount: Int,
        actualDeckCount: Int,
        actualQuestionCount: Int,
        actualSearchDocumentCount: Int,
        expectedSearchDocumentCount: Int? = null,
    ): CandidateValidation {
        val problems = mutableListOf<String>()
        if (candidate.state != GenerationState.CANDIDATE) {
            problems += "candidate ${candidate.generationId} is ${candidate.state}, not CANDIDATE"
        }
        if (actualDeckCount != expectedDeckCount) {
            problems += "deck count $actualDeckCount != expected $expectedDeckCount"
        }
        if (actualQuestionCount != expectedQuestionCount) {
            problems += "question count $actualQuestionCount != expected $expectedQuestionCount"
        }
        // Deck+question docs plus structured-content docs (v3) when the
        // caller counted them; default keeps the 0.1 decks+questions rule.
        val expectedDocuments = expectedSearchDocumentCount
            ?: (actualDeckCount + actualQuestionCount)
        if (actualSearchDocumentCount != expectedDocuments) {
            problems += "search documents $actualSearchDocumentCount != expected $expectedDocuments"
        }
        if (actualDeckCount < 0 || actualQuestionCount < 0) {
            problems += "negative counts"
        }
        return CandidateValidation(problems)
    }

    /**
     * The pointer after swapping [candidateGenerationId] in: the old active
     * becomes the recovery (previous) generation. Pure; the caller persists
     * this row and the two state changes in the swap transaction.
     */
    fun swapPointer(
        current: GenerationPointer?,
        profileId: String,
        candidateGenerationId: String,
    ): GenerationPointer {
        require(candidateGenerationId.isNotBlank()) { "candidate generation id is blank" }
        require(current == null || current.profileId == profileId) {
            "pointer profile ${current?.profileId} != $profileId"
        }
        require(current?.activeGenerationId != candidateGenerationId) {
            "candidate is already the active generation"
        }
        return GenerationPointer(
            profileId = profileId,
            activeGenerationId = candidateGenerationId,
            previousGenerationId = current?.activeGenerationId,
        )
    }

    /** State a generation moves to when a swap replaces it as active. */
    fun stateAfterSwap(generation: GenerationInfo, newPointer: GenerationPointer): GenerationState =
        when (generation.generationId) {
            newPointer.activeGenerationId -> GenerationState.ACTIVE
            newPointer.previousGenerationId -> GenerationState.PREVIOUS
            else -> GenerationState.RETIRED
        }

    /**
     * Generations safe to delete under retention: never the active or
     * previous generation, never a candidate still being built, never
     * pinned. FAILED candidates and RETIRED generations go first (oldest
     * first); PREVIOUS generations beyond [keepPrevious] also go.
     */
    fun selectGenerationsToPrune(
        generations: List<GenerationInfo>,
        pointer: GenerationPointer?,
        keepPrevious: Int = 1,
        maxGenerations: Int = 4,
    ): List<String> {
        val protectedIds = setOfNotNull(
            pointer?.activeGenerationId,
            pointer?.previousGenerationId,
        )
        val previousNewestFirst = generations
            .filter { it.state == GenerationState.PREVIOUS }
            .sortedByDescending { it.createdAtMs }
        val excessPrevious = previousNewestFirst.drop(keepPrevious.coerceAtLeast(0))
            .map { it.generationId }
            .toSet()

        val prunable = generations.filter { generation ->
            generation.generationId !in protectedIds &&
                !generation.pinned &&
                when (generation.state) {
                    GenerationState.FAILED, GenerationState.RETIRED -> true
                    GenerationState.PREVIOUS -> generation.generationId in excessPrevious
                    GenerationState.ACTIVE, GenerationState.CANDIDATE -> false
                }
        }.sortedBy { it.createdAtMs }

        // Only prune down to the cap unless a generation is FAILED/RETIRED,
        // which is always safe to remove.
        var remaining = generations.size
        val selected = mutableListOf<String>()
        for (generation in prunable) {
            val alwaysSafe = generation.state == GenerationState.FAILED ||
                generation.state == GenerationState.RETIRED
            if (alwaysSafe || remaining > maxGenerations) {
                selected += generation.generationId
                remaining--
            }
        }
        return selected
    }

    /**
     * Full state-transition + retention plan for a pointer swap (H2):
     * which generations change state (old active -> PREVIOUS, older
     * PREVIOUS -> RETIRED) and which are pruned afterwards. The Room
     * applier executes this plan inside the swap transaction on every
     * apply/restore, so pruning always has a real caller and retention
     * stays bounded at active + previous + pinned (+ in-flight
     * candidates). FAILED generations stay FAILED until pruned;
     * pinned generations are never pruned.
     */
    data class SwapPlan(
        val pointer: GenerationPointer,
        /** generationId -> new state, only for rows that change. */
        val stateChanges: Map<String, GenerationState>,
        val pruneGenerationIds: List<String>,
    )

    fun planSwap(
        generations: List<GenerationInfo>,
        currentPointer: GenerationPointer?,
        profileId: String,
        candidateGenerationId: String,
        keepPrevious: Int = 1,
        maxGenerations: Int = 4,
    ): SwapPlan {
        val pointer = swapPointer(currentPointer, profileId, candidateGenerationId)
        val stateChanges = LinkedHashMap<String, GenerationState>()
        val afterStates = generations.map { generation ->
            val newState = when {
                generation.generationId == candidateGenerationId ->
                    GenerationState.ACTIVE
                generation.state == GenerationState.FAILED ||
                    generation.state == GenerationState.CANDIDATE ->
                    generation.state
                else -> stateAfterSwap(generation, pointer)
            }
            if (newState != generation.state) {
                stateChanges[generation.generationId] = newState
            }
            generation.copy(state = newState)
        }
        // The candidate may not be in [generations] yet (freshly built);
        // retention counts it either way.
        val counted = if (afterStates.any { it.generationId == candidateGenerationId }) {
            afterStates
        } else {
            afterStates + GenerationInfo(
                generationId = candidateGenerationId,
                profileId = profileId,
                state = GenerationState.ACTIVE,
                source = GenerationSource.BACKUP_RESTORE,
                createdAtMs = Long.MAX_VALUE,
                deckCount = 0,
                questionCount = 0,
            )
        }
        return SwapPlan(
            pointer = pointer,
            stateChanges = stateChanges,
            pruneGenerationIds = selectGenerationsToPrune(
                generations = counted,
                pointer = pointer,
                keepPrevious = keepPrevious,
                maxGenerations = maxGenerations,
            ),
        )
    }

    /**
     * Demo isolation guard: demo content may only be read/written/exported
     * (labelled) inside the demo profile, and real content never inside it.
     * The structural half (no network client exists to construct) lives in
     * DI; this is the data-layer check at profile boundaries.
     */
    fun canAccessProfile(requestedKind: ProfileKind, activeKind: ProfileKind): Boolean =
        requestedKind == activeKind

    fun isDemoProfile(profileId: String, kind: ProfileKind): Boolean =
        kind == ProfileKind.DEMO || profileId == ProfileIds.DEMO
}
