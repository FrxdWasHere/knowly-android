package io.github.frxdwashere.knowly.core.model

/**
 * One binder label (web `BinderLabel`, src/lib/labels.ts): a
 * colour-coded tab stuck on decks, courses, modules and papers via
 * their `labelIds`. [color] is the web wire token — one of
 * blue/green/amber/rose/violet/cyan; anything else normalises to
 * blue on read, exactly like web `normalizeLabel`. [emoji] stays
 * null when absent so the backup wire shape round-trips without
 * inventing an empty string.
 */
data class BinderLabel(
    val id: String,
    val name: String,
    val color: String = "blue",
    val emoji: String? = null,
)
