package io.github.frxdwashere.knowly.core.model

/** Question difficulty, wire names as in deck/backup JSON. */
enum class Difficulty(val wireName: String) {
    EASY("easy"),
    MEDIUM("medium"),
    HARD("hard"),
    ;

    companion object {
        fun fromWireName(name: String): Difficulty? =
            entries.firstOrNull { it.wireName == name }
    }
}
