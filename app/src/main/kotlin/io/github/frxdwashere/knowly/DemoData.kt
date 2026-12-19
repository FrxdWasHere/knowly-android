package io.github.frxdwashere.knowly

import android.content.Context
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.feature.home.DemoDeck
import io.github.frxdwashere.knowly.feature.home.DemoQuestion
import org.json.JSONArray
import org.json.JSONObject

/**
 * Loads the bundled demo decks from assets into feature UI models.
 * Demo profile only: parsed in memory, never exported or synced, and no
 * network is involved. A malformed asset yields an empty list rather than
 * a crash; the shell then shows its honest empty states.
 */
object DemoData {
    private const val ASSET_NAME = "demo-decks.json"

    fun load(context: Context): List<DemoDeck> = try {
        val text = context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
        parse(text)
    } catch (e: Exception) {
        emptyList()
    }

    internal fun parse(text: String): List<DemoDeck> {
        val decks = JSONObject(text).optJSONArray("decks") ?: return emptyList()
        return (0 until decks.length()).mapNotNull { i ->
            val deck = decks.optJSONObject(i) ?: return@mapNotNull null
            val questions = deck.optJSONArray("questions") ?: JSONArray()
            DemoDeck(
                id = deck.optString("id"),
                title = deck.optString("title"),
                subject = deck.optString("subject"),
                description = deck.optString("description"),
                questions = (0 until questions.length()).mapNotNull { j ->
                    questions.optJSONObject(j)?.let(::parseQuestion)
                },
            )
        }
    }

    private fun parseQuestion(q: JSONObject): DemoQuestion {
        val typeWireName = q.optString("type")
        return DemoQuestion(
            id = q.optString("id"),
            type = QuestionType.fromWireName(typeWireName),
            typeWireName = typeWireName,
            prompt = q.optString("question"),
            answer = q.optString("answer"),
            options = q.optJSONArray("options").toStringList(),
            correctOptions = q.optJSONArray("correctOptions").toStringList(),
            concept = q.optString("concept"),
            difficulty = q.optString("difficulty"),
            whyCorrect = q.optJSONObject("tutor")?.optString("whyCorrect")
                ?.takeIf { it.isNotBlank() },
            details = detailsOf(q),
        )
    }

    /** Answer detail lines for generic types, shown only after reveal. */
    private fun detailsOf(q: JSONObject): List<String> {
        val lines = mutableListOf<String>()
        q.optJSONArray("pairs")?.let { pairs ->
            for (i in 0 until pairs.length()) {
                val pair = pairs.optJSONObject(i) ?: continue
                lines += "${pair.optString("left")} — ${pair.optString("right")}"
            }
        }
        lines += q.optJSONArray("items").toStringList()
        val wordBank = q.optJSONArray("wordBank").toStringList()
        if (wordBank.isNotEmpty()) lines += wordBank.joinToString(separator = " · ")
        return lines
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { i -> optString(i).takeIf { it.isNotEmpty() } }
    }
}
