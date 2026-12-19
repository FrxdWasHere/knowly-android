package io.github.frxdwashere.knowly.core.model

/** The nine Knowly question types, wire names as in deck/backup JSON. */
enum class QuestionType(val wireName: String) {
    MULTIPLE_CHOICE("multiple-choice"),
    MULTIPLE_SELECT("multiple-select"),
    TRUE_FALSE("true-false"),
    FILL_BLANK("fill-blank"),
    SHORT_ANSWER("short-answer"),
    FLASHCARD("flashcard"),
    MATCHING("matching"),
    ORDERING("ordering"),
    WORD_BANK("word-bank"),
    ;

    companion object {
        fun fromWireName(name: String): QuestionType? =
            entries.firstOrNull { it.wireName == name }
    }
}
