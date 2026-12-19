package io.github.frxdwashere.knowly.core.model

/**
 * A deck of questions plus its per-question study state.
 *
 * [srs] is keyed by question id; a question with no entry is brand new and
 * always due. [masteredIds], [bookmarks], [suspended], [notes] and [srs]
 * keys are pruned to existing question ids by the import/restore layer.
 * Learning-path data is intentionally not modelled here for 0.1 (cut-line
 * out); it round-trips through backup preservation, not the domain model.
 */
data class Deck(
    val id: DeckId,
    val title: String,
    val subject: String = "General",
    val description: String? = null,
    /** Colour token as stored on the wire (e.g. `var(--deck-1)`); UI resolves it. */
    val color: String = "",
    val tags: List<String> = emptyList(),
    val createdAtMs: Long = 0L,
    val lastStudiedAtMs: Long? = null,
    val favorite: Boolean = false,
    val isSTEM: Boolean? = null,
    val needsEquations: Boolean? = null,
    val needsGraphs: Boolean? = null,
    val questions: List<Question> = emptyList(),
    val masteredIds: Set<QuestionId> = emptySet(),
    val bookmarks: Set<QuestionId> = emptySet(),
    val suspended: Set<QuestionId> = emptySet(),
    val notes: Map<QuestionId, String> = emptyMap(),
    val srs: Map<QuestionId, SrsCard> = emptyMap(),
    val labelIds: List<String> = emptyList(),
    val linkedModuleIds: List<String> = emptyList(),
) {
    fun question(id: QuestionId): Question? = questions.firstOrNull { it.id == id }

    /** Questions that can be studied (not suspended), in authored order. */
    val activeQuestions: List<Question>
        get() = questions.filter { it.id !in suspended }
}
