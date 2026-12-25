package io.github.frxdwashere.knowly.core.identity

import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Safe live login/sync proof path.
 *
 * This is the highest-value proof that can run without opening any
 * data feature: a short sequence of READ-ONLY GETs, invoked
 * explicitly (diagnostics / maintainer proof), never at startup,
 * never automatically, and never with a service-role key.
 *
 * What it can prove, in order:
 * 1. a valid public config was compiled in (boolean only);
 * 2. the Auth endpoint answers anonymously;
 * 3. the signed-in session is accepted server-side and belongs to
 *    the account the client thinks it does (`/auth/v1/user` id
 *    match — the id itself is never stored in the report);
 * 4. the owner can read exactly their own sync row scope
 *    (`user_app_state`, `select=user_id` only — no payload);
 * 5. anonymous and (when a disposable stranger session is supplied)
 *    signed-in-stranger reads of the sync tables are denied/empty.
 *
 * Honesty rules:
 * - An empty anonymous/stranger read is only a PASS when step 4
 *   proved an owner row exists; otherwise empty may just mean an
 *   empty table, so the step is INCONCLUSIVE, never PASS.
 * - A non-empty anonymous/stranger read is a hard FAIL (exposure).
 * - This is a partial slice of the authorization harness catalogue
 *   (ANON-01 sync tables, SYNC-16 read side, session proof). It
 *   NEVER creates [GateEvidence] and never opens a gate: SYNC /
 *   SOCIAL / REALTIME still require their full harness runs.
 * - Reports carry booleans, HTTP statuses, and stable detail codes
 *   only — no URL, key, token, email, account id, or response body.
 */

/** Boolean-only cloud state for diagnostics surfaces. */
data class CloudDiagnostics(
    val configPresent: Boolean,
    val configValid: Boolean,
    val accountGateOpen: Boolean,
    val syncGateOpen: Boolean,
    val socialGateOpen: Boolean,
    val realtimeGateOpen: Boolean,
    val signedIn: Boolean,
) {
    /** Safe to log/share: booleans only, no identifiers or values. */
    fun summaryLine(): String =
        "configPresent=$configPresent configValid=$configValid " +
            "accountGateOpen=$accountGateOpen syncGateOpen=$syncGateOpen " +
            "socialGateOpen=$socialGateOpen realtimeGateOpen=$realtimeGateOpen " +
            "signedIn=$signedIn"

    companion object {
        fun from(
            config: CloudConfig?,
            gates: FeatureGates,
            signedIn: Boolean,
        ): CloudDiagnostics = CloudDiagnostics(
            configPresent = config != null,
            configValid = config?.isValid == true,
            accountGateOpen = gates.isOpen(CloudFeature.ACCOUNT),
            syncGateOpen = gates.isOpen(CloudFeature.SYNC),
            socialGateOpen = gates.isOpen(CloudFeature.SOCIAL),
            realtimeGateOpen = gates.isOpen(CloudFeature.REALTIME),
            signedIn = signedIn,
        )
    }
}

enum class LiveProofOutcome { PASS, FAIL, INCONCLUSIVE, SKIPPED }

data class LiveProofStep(
    /** Stable step id, e.g. "session_proof". */
    val id: String,
    val outcome: LiveProofOutcome,
    val httpStatus: Int? = null,
    /** Stable machine-readable detail code; never a server message. */
    val detail: String,
)

data class LiveProofReport(
    val diagnostics: CloudDiagnostics,
    val steps: List<LiveProofStep>,
    val runAtEpochMs: Long,
) {
    val anyFail: Boolean get() = steps.any { it.outcome == LiveProofOutcome.FAIL }

    /** First failing detail code, for error surfacing; null if none. */
    val firstFailureCode: String?
        get() = steps.firstOrNull { it.outcome == LiveProofOutcome.FAIL }?.detail

    /** Safe to log/share: booleans, statuses, and detail codes only. */
    fun summaryLines(): List<String> =
        listOf(diagnostics.summaryLine()) + steps.map { step ->
            "${step.id}=${step.outcome}" +
                (step.httpStatus?.let { " http=$it" } ?: "") +
                " detail=${step.detail}"
        }
}

/**
 * Explicit-call, read-only live proof runner. Constructing it makes
 * no request. [run] performs at most 7 GETs and writes nothing.
 */
class LiveProofRunner(
    private val config: CloudConfig?,
    private val gates: FeatureGates,
    private val http: HttpExecutor = UrlConnectionHttpExecutor(),
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    /**
     * @param owner the signed-in session to prove, if any.
     * @param stranger a disposable signed-in non-owner session for
     *   the SYNC-16 read check; null in the app (step SKIPPED),
     *   supplied only by the manual harness with throwaway accounts.
     */
    suspend fun run(
        owner: Session?,
        stranger: Session? = null,
    ): LiveProofReport {
        val diagnostics = CloudDiagnostics.from(config, gates, owner != null)
        val valid = config?.takeIf { it.isValid }
        if (valid == null) {
            val detail = if (config == null) "config_missing" else "config_invalid"
            return report(
                diagnostics,
                listOf(
                    step("config", LiveProofOutcome.FAIL, detail = detail),
                    step("auth_health", LiveProofOutcome.SKIPPED, detail = "not_configured"),
                    step("session_proof", LiveProofOutcome.SKIPPED, detail = "not_configured"),
                    step("owner_sync_read", LiveProofOutcome.SKIPPED, detail = "not_configured"),
                    step("anon_sync_read", LiveProofOutcome.SKIPPED, detail = "not_configured"),
                    step("stranger_sync_read", LiveProofOutcome.SKIPPED, detail = "not_configured"),
                ),
            )
        }
        val base = valid.projectUrl.trimEnd('/')
        val steps = mutableListOf(
            step("config", LiveProofOutcome.PASS, detail = "config_present_valid"),
        )
        steps += authHealth(valid, base)
        steps += sessionProof(valid, base, owner)
        val ownerRead = ownerSyncRead(valid, base, owner)
        steps += ownerRead.step
        steps += deniedRead(
            id = "anon_sync_read",
            valid = valid,
            base = base,
            accessToken = null,
            ownerFilter = null,
            ownerRowPresent = ownerRead.ownerRowPresent,
            exposedDetail = "anon_exposed",
            deniedDetail = "anon_denied",
            emptyKnownDetail = "anon_empty_owner_row_known",
            emptyUnseededDetail = "anon_empty_unseeded",
        )
        steps += strangerSyncRead(valid, base, owner, stranger, ownerRead.ownerRowPresent)
        return report(diagnostics, steps)
    }

    private fun report(
        diagnostics: CloudDiagnostics,
        steps: List<LiveProofStep>,
    ): LiveProofReport = LiveProofReport(diagnostics, steps, clock())

    private fun step(
        id: String,
        outcome: LiveProofOutcome,
        httpStatus: Int? = null,
        detail: String,
    ): LiveProofStep = LiveProofStep(id, outcome, httpStatus, detail)

    private suspend fun get(
        valid: CloudConfig,
        url: String,
        accessToken: String?,
    ): HttpResponse = http.execute(
        HttpRequest(
            method = "GET",
            url = url,
            headers = supabaseHeaders(valid, accessToken),
        ),
    )

    private suspend fun authHealth(valid: CloudConfig, base: String): LiveProofStep =
        try {
            val response = get(valid, "$base/auth/v1/health", accessToken = null)
            when {
                response.isSuccess ->
                    step("auth_health", LiveProofOutcome.PASS, response.status, "auth_reachable")
                response.status == 401 || response.status == 403 ->
                    step("auth_health", LiveProofOutcome.FAIL, response.status, "auth_key_rejected")
                else ->
                    step("auth_health", LiveProofOutcome.INCONCLUSIVE, response.status, "auth_unexpected_status")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            step("auth_health", LiveProofOutcome.INCONCLUSIVE, detail = unreachable(e))
        }

    private suspend fun sessionProof(
        valid: CloudConfig,
        base: String,
        owner: Session?,
    ): LiveProofStep {
        if (owner == null) {
            return step("session_proof", LiveProofOutcome.SKIPPED, detail = "no_session")
        }
        return try {
            val response = get(valid, "$base/auth/v1/user", owner.accessToken)
            when {
                response.isSuccess -> {
                    val serverId = runCatching {
                        Json.parseToJsonElement(response.body)
                            .jsonObject["id"]?.jsonPrimitive?.content
                    }.getOrNull()
                    when {
                        serverId == owner.accountId.value ->
                            step("session_proof", LiveProofOutcome.PASS, response.status, "session_proven")
                        serverId == null ->
                            step("session_proof", LiveProofOutcome.INCONCLUSIVE, response.status, "session_id_unreadable")
                        else ->
                            step("session_proof", LiveProofOutcome.FAIL, response.status, "identity_mismatch")
                    }
                }
                response.status == 401 || response.status == 403 ->
                    step("session_proof", LiveProofOutcome.FAIL, response.status, "session_rejected")
                else ->
                    step("session_proof", LiveProofOutcome.INCONCLUSIVE, response.status, "session_unexpected_status")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            step("session_proof", LiveProofOutcome.INCONCLUSIVE, detail = unreachable(e))
        }
    }

    private data class OwnerRead(
        val step: LiveProofStep,
        /** True/false when proven; null when unknown (skip/error). */
        val ownerRowPresent: Boolean?,
    )

    private suspend fun ownerSyncRead(
        valid: CloudConfig,
        base: String,
        owner: Session?,
    ): OwnerRead {
        if (owner == null) {
            return OwnerRead(
                step("owner_sync_read", LiveProofOutcome.SKIPPED, detail = "no_session"),
                ownerRowPresent = null,
            )
        }
        return try {
            val response = get(
                valid,
                "$base/rest/v1/user_app_state?select=user_id" +
                    "&user_id=eq.${enc(owner.accountId.value)}&limit=1",
                owner.accessToken,
            )
            when {
                response.isSuccess -> {
                    val ids = rowUserIds(response.body)
                    when {
                        ids == null -> OwnerRead(
                            step("owner_sync_read", LiveProofOutcome.INCONCLUSIVE, response.status, "owner_read_unreadable"),
                            ownerRowPresent = null,
                        )
                        ids.any { it != owner.accountId.value } -> OwnerRead(
                            step("owner_sync_read", LiveProofOutcome.FAIL, response.status, "unscoped_row_returned"),
                            ownerRowPresent = null,
                        )
                        ids.isNotEmpty() -> OwnerRead(
                            step("owner_sync_read", LiveProofOutcome.PASS, response.status, "owner_row_present"),
                            ownerRowPresent = true,
                        )
                        else -> OwnerRead(
                            step("owner_sync_read", LiveProofOutcome.PASS, response.status, "owner_row_absent"),
                            ownerRowPresent = false,
                        )
                    }
                }
                response.status == 401 || response.status == 403 -> OwnerRead(
                    step("owner_sync_read", LiveProofOutcome.FAIL, response.status, "owner_read_denied"),
                    ownerRowPresent = null,
                )
                else -> OwnerRead(
                    step("owner_sync_read", LiveProofOutcome.INCONCLUSIVE, response.status, "owner_read_unexpected_status"),
                    ownerRowPresent = null,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            OwnerRead(
                step("owner_sync_read", LiveProofOutcome.INCONCLUSIVE, detail = unreachable(e)),
                ownerRowPresent = null,
            )
        }
    }

    private suspend fun strangerSyncRead(
        valid: CloudConfig,
        base: String,
        owner: Session?,
        stranger: Session?,
        ownerRowPresent: Boolean?,
    ): LiveProofStep {
        if (stranger == null) {
            return step("stranger_sync_read", LiveProofOutcome.SKIPPED, detail = "no_stranger_session")
        }
        if (owner == null) {
            return step("stranger_sync_read", LiveProofOutcome.SKIPPED, detail = "no_owner_session")
        }
        if (stranger.accountId == owner.accountId) {
            return step("stranger_sync_read", LiveProofOutcome.SKIPPED, detail = "stranger_is_owner")
        }
        return deniedRead(
            id = "stranger_sync_read",
            valid = valid,
            base = base,
            accessToken = stranger.accessToken,
            ownerFilter = owner.accountId.value,
            ownerRowPresent = ownerRowPresent,
            exposedDetail = "stranger_exposed",
            deniedDetail = "stranger_denied",
            emptyKnownDetail = "stranger_empty_owner_row_known",
            emptyUnseededDetail = "stranger_empty_unseeded",
        )
    }

    /**
     * Read both sync tables as a non-owner. Any returned row is an
     * exposure FAIL; all-denied is PASS; empty is PASS only when an
     * owner row is known to exist, else INCONCLUSIVE.
     */
    private suspend fun deniedRead(
        id: String,
        valid: CloudConfig,
        base: String,
        accessToken: String?,
        ownerFilter: String?,
        ownerRowPresent: Boolean?,
        exposedDetail: String,
        deniedDetail: String,
        emptyKnownDetail: String,
        emptyUnseededDetail: String,
    ): LiveProofStep {
        var sawEmpty = false
        var sawInconclusive: LiveProofStep? = null
        var lastStatus: Int? = null
        for (table in listOf("user_app_state", "user_app_state_chunks")) {
            val filter = ownerFilter?.let { "&user_id=eq.${enc(it)}" }.orEmpty()
            val response = try {
                get(valid, "$base/rest/v1/$table?select=user_id$filter&limit=1", accessToken)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                sawInconclusive = step(id, LiveProofOutcome.INCONCLUSIVE, detail = unreachable(e))
                continue
            }
            lastStatus = response.status
            when {
                response.isSuccess -> {
                    val ids = rowUserIds(response.body)
                    when {
                        ids == null -> sawInconclusive = step(
                            id, LiveProofOutcome.INCONCLUSIVE, response.status, "denied_read_unreadable",
                        )
                        ids.isNotEmpty() -> return step(
                            id, LiveProofOutcome.FAIL, response.status, exposedDetail,
                        )
                        else -> sawEmpty = true
                    }
                }
                response.status == 401 || response.status == 403 -> Unit // denied: good
                else -> sawInconclusive = step(
                    id, LiveProofOutcome.INCONCLUSIVE, response.status, "denied_read_unexpected_status",
                )
            }
        }
        return when {
            sawInconclusive != null -> sawInconclusive
            sawEmpty && ownerRowPresent == true ->
                step(id, LiveProofOutcome.PASS, lastStatus, emptyKnownDetail)
            sawEmpty ->
                step(id, LiveProofOutcome.INCONCLUSIVE, lastStatus, emptyUnseededDetail)
            else -> step(id, LiveProofOutcome.PASS, lastStatus, deniedDetail)
        }
    }

    /** user_id values of a PostgREST array body; null if unreadable. */
    private fun rowUserIds(body: String): List<String>? = runCatching {
        val rows = Json.parseToJsonElement(body) as? JsonArray ?: return null
        rows.map { row ->
            row.jsonObject["user_id"]?.jsonPrimitive?.content ?: return null
        }
    }.getOrNull()

    /** Class name only: messages can embed the URL/host. */
    private fun unreachable(e: Exception): String =
        "unreachable_${e.javaClass.simpleName}"

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
