package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.core.domain.BinderLabelLogic
import io.github.frxdwashere.knowly.core.model.BinderLabel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * Web wire codec for the `state:labels` blob: a JSON array of
 * `{id, name, color, emoji?}`. Decoding mirrors web
 * `normalizeLabel` fail-soft per entry: a non-object, a missing or
 * empty id, or a non-string name drops the entry; an unknown
 * colour reads back as blue; the rest survive. Duplicate ids keep
 * the first, so a corrupt blob cannot shadow a real label.
 */
object BinderLabelCodec {
    const val BLOB_KEY: String = "state:labels"

    fun decode(blobJson: String?): List<BinderLabel> {
        if (blobJson.isNullOrBlank()) return emptyList()
        val root = runCatching { Json.parseToJsonElement(blobJson) }
            .getOrNull() as? JsonArray ?: return emptyList()
        val seen = HashSet<String>()
        return root.mapNotNull { element ->
            val obj = runCatching { element.jsonObject }.getOrNull()
                ?: return@mapNotNull null
            fun str(key: String): String? =
                (obj[key] as? JsonPrimitive)
                    ?.takeIf { it.isString }?.contentOrNull
            val id = str("id")?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            if (!seen.add(id)) return@mapNotNull null
            val name = str("name") ?: return@mapNotNull null
            BinderLabel(
                id = id,
                name = name,
                color = BinderLabelLogic.normalizeColor(str("color")),
                emoji = str("emoji")?.takeIf { it.isNotBlank() },
            )
        }
    }

    fun encode(labels: List<BinderLabel>): String = buildJsonArray {
        labels.forEach { label ->
            add(
                buildJsonObject {
                    put("id", label.id)
                    put("name", label.name)
                    put(
                        "color",
                        BinderLabelLogic.normalizeColor(label.color),
                    )
                    label.emoji?.takeIf { it.isNotBlank() }
                        ?.let { put("emoji", it) }
                },
            )
        }
    }.toString()
}
