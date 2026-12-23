package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.BinderLabel

/**
 * Binder-label logic, ported from web `src/lib/labels.ts`, the
 * store's upsert/delete, and `matchesLabelFilter` in
 * `src/lib/library-sort.ts`.
 */
object BinderLabelLogic {
    /** Web `LABEL_COLORS`, in picker order. */
    val COLORS: List<String> = listOf(
        "blue", "green", "amber", "rose", "violet", "cyan",
    )

    /** Web normalize: an unknown colour token reads back as blue. */
    fun normalizeColor(color: String?): String =
        if (color in COLORS) color!! else "blue"

    fun labelById(labels: List<BinderLabel>, id: String): BinderLabel? =
        labels.firstOrNull { it.id == id }

    /** Web upsert: replace in place by id, otherwise append. */
    fun upsert(
        labels: List<BinderLabel>,
        label: BinderLabel,
    ): List<BinderLabel> =
        if (labels.any { it.id == label.id }) {
            labels.map { if (it.id == label.id) label else it }
        } else {
            labels + label
        }

    /** Picker toggle: stick if absent, peel if present (order kept). */
    fun toggle(labelIds: List<String>, id: String): List<String> =
        if (id in labelIds) labelIds.filter { it != id }
        else labelIds + id

    /** Web `matchesLabelFilter`: "all" passes everything. */
    fun matchesFilter(labelIds: List<String>, filter: String): Boolean =
        filter == "all" || filter in labelIds

    /** How many of [labelIdLists] carry [labelId] (manager counts). */
    fun stuckCount(
        labelId: String,
        vararg labelIdLists: List<List<String>>,
    ): Int = labelIdLists.sumOf { lists ->
        lists.count { labelId in it }
    }
}
