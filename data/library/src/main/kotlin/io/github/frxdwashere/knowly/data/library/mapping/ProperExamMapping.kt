package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.core.contracts.ExamExport
import io.github.frxdwashere.knowly.core.contracts.ExamImportParser
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamAttempt
import io.github.frxdwashere.knowly.core.model.ExamAttemptItem
import io.github.frxdwashere.knowly.core.model.examPaperFingerprint
import io.github.frxdwashere.knowly.core.model.isExamPaperFingerprint
import io.github.frxdwashere.knowly.data.library.db.ProperExamAttemptEntity
import io.github.frxdwashere.knowly.data.library.db.ProperExamEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Proper Exam row mapping. The paper payload is the exact web wire
 * shape; the attempt payload is a local JSON object (attempts are
 * history, not an authored file). No JSON nulls are emitted:
 * a missing fingerprint omits the key, matching the import rule.
 */

fun Exam.toProperExamEntity(profile: String): ProperExamEntity =
    ProperExamEntity(
        profile = profile,
        examId = id,
        title = title,
        subject = subject,
        payloadJson = ExamExport.toJsonString(this),
        fingerprint = examPaperFingerprint(this),
        archived = archived,
        favorite = favorite,
        updatedAtMs = updatedAt,
    )

/** Null when the stored payload no longer validates (never faked). */
fun ProperExamEntity.toExam(): Exam? =
    ExamImportParser.parseStored(payloadJson, examId)

fun ExamAttempt.toProperExamAttemptEntity(
    profile: String,
): ProperExamAttemptEntity = ProperExamAttemptEntity(
    profile = profile,
    attemptId = id,
    examId = examId,
    // Only a well-formed stamp is stored (web PR #95 32-hex
    // allowlist at every boundary); anything else is legacy-null.
    fingerprint = paperFingerprint?.takeIf(::isExamPaperFingerprint),
    payloadJson = examAttemptToJson(this),
    percentage = percentage,
    passed = passed,
    submittedAtMs = submittedAt,
)

fun ProperExamAttemptEntity.toExamAttempt(): ExamAttempt? =
    examAttemptFromJson(payloadJson)

fun examAttemptToJson(attempt: ExamAttempt): String = buildJsonObject {
    put("id", attempt.id)
    put("examId", attempt.examId)
    attempt.paperFingerprint?.takeIf(::isExamPaperFingerprint)
        ?.let { put("paperFingerprint", it) }
    put("startedAt", attempt.startedAt)
    put("submittedAt", attempt.submittedAt)
    put("durationMs", attempt.durationMs)
    put("score", attempt.score)
    put("total", attempt.total)
    put("percentage", attempt.percentage)
    put("passed", attempt.passed)
    put(
        "items",
        buildJsonArray {
            attempt.items.forEach { item ->
                add(
                    buildJsonObject {
                        put("questionId", item.questionId)
                        put("given", item.given)
                        put("earned", item.earned)
                        put("possible", item.possible)
                        put("correct", item.correct)
                        put("selfMarked", item.selfMarked)
                    },
                )
            }
        },
    )
}.toString()

fun examAttemptFromJson(text: String): ExamAttempt? {
    val root = runCatching { Json.parseToJsonElement(text) }
        .getOrNull() as? JsonObject ?: return null
    fun str(key: String): String? =
        (root[key] as? JsonPrimitive)?.contentOrNull
    fun long(key: String): Long? =
        (root[key] as? JsonPrimitive)?.longOrNull
    // Non-finite numbers (1e400 -> Infinity) never survive a
    // boundary read (web PR #95 import sanitisation).
    fun double(key: String): Double? =
        (root[key] as? JsonPrimitive)?.doubleOrNull
            ?.takeIf { it.isFinite() }
    fun bool(key: String): Boolean? =
        (root[key] as? JsonPrimitive)?.booleanOrNull
    val id = str("id")?.takeIf { it.isNotBlank() } ?: return null
    val examId = str("examId")?.takeIf { it.isNotBlank() } ?: return null
    val items = (root["items"] as? JsonArray)?.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        fun iStr(key: String): String? =
            (obj[key] as? JsonPrimitive)?.contentOrNull
        fun iDouble(key: String): Double? =
            (obj[key] as? JsonPrimitive)?.doubleOrNull
                ?.takeIf { it.isFinite() }
        fun iBool(key: String): Boolean =
            (obj[key] as? JsonPrimitive)?.booleanOrNull ?: false
        val questionId = iStr("questionId") ?: return@mapNotNull null
        ExamAttemptItem(
            questionId = questionId,
            given = iStr("given") ?: "",
            earned = iDouble("earned") ?: 0.0,
            possible = iDouble("possible") ?: 0.0,
            correct = iBool("correct"),
            selfMarked = iBool("selfMarked"),
        )
    } ?: emptyList()
    return ExamAttempt(
        id = id,
        examId = examId,
        // Malformed stamp = unstamped legacy attempt, never a
        // binding to a revision that cannot exist.
        paperFingerprint = str("paperFingerprint")
            ?.takeIf(::isExamPaperFingerprint),
        startedAt = long("startedAt") ?: 0L,
        submittedAt = long("submittedAt") ?: 0L,
        durationMs = long("durationMs") ?: 0L,
        items = items,
        score = double("score") ?: 0.0,
        total = double("total") ?: 0.0,
        percentage = (double("percentage") ?: 0.0).coerceIn(0.0, 100.0),
        passed = bool("passed") ?: false,
    )
}
