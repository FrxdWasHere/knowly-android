package io.github.frxdwashere.knowly.core.identity

/**
 * Authorization + moderation harness catalogue (audit §7).
 *
 * These cases are the gate evidence: a [CloudFeature] may only open in
 * a build after every case mapped to it has been observed passing
 * against the live backend, stranger-shaped — anonymous and
 * signed-in-non-participant actors calling REST/RPC/Realtime/Storage
 * directly, bypassing the UI. UI hiding and client flags are not
 * passes. No service-role key is ever used; the harness holds only the
 * publishable key plus disposable user sessions.
 *
 * This file is the stable case list + runner contract. The live probe
 * implementation (scripted HTTP/websocket against throwaway accounts)
 * is run deliberately by hand before 0.4 and again before 0.5 — never
 * in CI against production, never with committed credentials.
 */

enum class HarnessActor {
    /** Publishable key only, no session. */
    ANONYMOUS,

    /** Disposable account A (data owner). */
    OWNER_A,

    /** Disposable account B (friend/participant). */
    PARTICIPANT_B,

    /** Signed-in stranger: non-participant, non-member, or blocked. */
    STRANGER_C2,

    /** Second device/session for A. */
    OWNER_A_SECOND_DEVICE,
}

enum class ExpectedOutcome {
    /** Server denies (401/403/empty) with no existence leak. */
    DENIED,

    /** Server allows exactly the intended, scoped access. */
    ALLOWED_SCOPED,

    /** Behaviour matches the documented contract/copy. */
    MATCHES_CONTRACT,
}

data class HarnessCase(
    val id: String,
    val feature: CloudFeature,
    val actor: HarnessActor,
    val title: String,
    val expected: ExpectedOutcome,
    /** Stop-rule case: failure fails the whole gate, full re-run. */
    val critical: Boolean = false,
)

data class HarnessObservation(
    val caseId: String,
    val passed: Boolean,
    /** Redacted status + body shape only. Never tokens/emails/URLs. */
    val observed: String,
)

data class HarnessReport(
    val observations: List<HarnessObservation>,
    val environment: String,
    val runAtEpochMs: Long,
) {
    val passedCount: Int get() = observations.count { it.passed }
    val failed: List<HarnessObservation> get() = observations.filter { !it.passed }

    /**
     * A feature's evidence may be recorded only when every mapped case
     * ran and passed. Partial runs and spot re-checks never open a gate.
     */
    fun evidenceFor(feature: CloudFeature, harnessRunId: String): GateEvidence? {
        val required = AuthorizationHarness.casesFor(feature)
        val byId = observations.associateBy { it.caseId }
        val allPassed = required.all { byId[it.id]?.passed == true }
        if (!allPassed) return null
        return GateEvidence(
            feature = feature,
            harnessRunId = harnessRunId,
            environment = environment,
            passedAtEpochMs = runAtEpochMs,
        )
    }
}

/** Implemented by the manual live runner; fakes drive unit tests. */
fun interface HarnessProbe {
    suspend fun run(case: HarnessCase): HarnessObservation
}

object AuthorizationHarness {

    suspend fun runAll(
        probe: HarnessProbe,
        features: Set<CloudFeature>,
        environment: String,
        clock: () -> Long = { System.currentTimeMillis() },
    ): HarnessReport {
        val cases = CASES.filter { it.feature in features }
        val observations = cases.map { case ->
            val observation = probe.run(case)
            observation.copy(observed = redact(observation.observed))
        }
        return HarnessReport(observations, environment, clock())
    }

    fun casesFor(feature: CloudFeature): List<HarnessCase> =
        CASES.filter { it.feature == feature }

    /** Strip anything secret-shaped before an observation is stored. */
    fun redact(text: String): String = text
        .replace(Regex("""Bearer\s+[A-Za-z0-9._\-]+"""), "Bearer <redacted>")
        .replace(Regex("""sb_(publishable|secret)_[A-Za-z0-9._\-]+"""), "sb_<redacted>")
        .replace(Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}"""), "<email>")
        .replace(Regex("""([?&](token|sig|signature|apikey)=)[^&\s]+"""), "$1<redacted>")
        .replace(Regex("""eyJ[A-Za-z0-9._\-]{20,}"""), "<jwt>")

    private fun case(
        id: String,
        feature: CloudFeature,
        actor: HarnessActor,
        title: String,
        expected: ExpectedOutcome = ExpectedOutcome.DENIED,
        critical: Boolean = false,
    ) = HarnessCase(id, feature, actor, title, expected, critical)

    /** Stable IDs; full text in audit §7.3 / P0-06 §6. */
    val CASES: List<HarnessCase> = listOf(
        // Anonymous surface (ANON-01…06)
        case("ANON-01", CloudFeature.SYNC, HarnessActor.ANONYMOUS,
            "Anonymous CRUD on every client table is denied or empty", critical = true),
        case("ANON-02", CloudFeature.SYNC, HarnessActor.ANONYMOUS,
            "Anonymous RPC calls denied except valid anyone-link read", critical = true),
        case("ANON-03", CloudFeature.SHARE_READ, HarnessActor.ANONYMOUS,
            "Invalid/expired/revoked/restricted share tokens deny without existence leak",
            critical = true),
        case("ANON-04", CloudFeature.SOCIAL, HarnessActor.ANONYMOUS,
            "Private storage bucket list/download/unsigned fetch denied", critical = true),
        case("ANON-05", CloudFeature.REALTIME, HarnessActor.ANONYMOUS,
            "Anonymous joins every realtime topic and receives nothing private",
            critical = true),
        case("ANON-06", CloudFeature.ACCOUNT, HarnessActor.ANONYMOUS,
            "Auth probing is non-enumerating and rate limits engage"),
        // Auth lifecycle (AUTH-07…11)
        case("AUTH-07", CloudFeature.ACCOUNT, HarnessActor.OWNER_A,
            "Signup/confirmation/resend/wrong-password match dashboard config",
            ExpectedOutcome.MATCHES_CONTRACT),
        case("AUTH-08", CloudFeature.ACCOUNT, HarnessActor.OWNER_A,
            "Reset via Android callback; expired/reused/wrong-flow PKCE fails safely",
            ExpectedOutcome.MATCHES_CONTRACT, critical = true),
        case("AUTH-09", CloudFeature.ACCOUNT, HarnessActor.OWNER_A,
            "Session survives process death; refresh rotation + reuse stops cloud work",
            ExpectedOutcome.MATCHES_CONTRACT, critical = true),
        case("AUTH-10", CloudFeature.ACCOUNT, HarnessActor.OWNER_A_SECOND_DEVICE,
            "Local vs global sign-out scope is honoured server-side",
            ExpectedOutcome.MATCHES_CONTRACT),
        case("AUTH-11", CloudFeature.ACCOUNT, HarnessActor.OWNER_A,
            "A-to-B switch never cross-adopts/uploads; empty never overwrites",
            critical = true),
        // Sync (SYNC-12…19)
        case("SYNC-12", CloudFeature.SYNC, HarnessActor.OWNER_A,
            "Format 1/2/3 Android-to-web round-trips are byte-compatible",
            ExpectedOutcome.ALLOWED_SCOPED),
        case("SYNC-13", CloudFeature.SYNC, HarnessActor.OWNER_A,
            "Corrupt chunk/hash refusal leaves local library untouched", critical = true),
        case("SYNC-14", CloudFeature.SYNC, HarnessActor.OWNER_A_SECOND_DEVICE,
            "CAS loser gets conflict UX, never silent overwrite", critical = true),
        case("SYNC-15", CloudFeature.SYNC, HarnessActor.OWNER_A,
            "Kill network/process at chunk/flip/download/apply converges",
            ExpectedOutcome.MATCHES_CONTRACT),
        case("SYNC-16", CloudFeature.SYNC, HarnessActor.STRANGER_C2,
            "Stranger cannot read/write/prune/delete owner's sync state, forged prune args included",
            critical = true),
        case("SYNC-17", CloudFeature.SYNC, HarnessActor.OWNER_A,
            "Cloud erase is proven absent before it is reported", critical = true),
        case("SYNC-18", CloudFeature.SYNC, HarnessActor.OWNER_A,
            "Unknown envelope and old-client skew refuse with local untouched"),
        case("SYNC-19", CloudFeature.SYNC, HarnessActor.OWNER_A,
            "Metered-network and 256 MiB ceiling refusals happen pre-write"),
        // Share + social graph (SHARE/SOCIAL-20…22)
        case("SHARE-20", CloudFeature.SHARE_READ, HarnessActor.STRANGER_C2,
            "Restricted share: invited confirmed email only; expiry/revoke immediate",
            critical = true),
        case("SHARE-20b", CloudFeature.SHARE_WRITE, HarnessActor.STRANGER_C2,
            "Stranger cannot create/revoke/rotate another user's share links; slug collision and reserved slugs rejected",
            critical = true),
        case("LINK-27b", CloudFeature.LINK_PREVIEW, HarnessActor.ANONYMOUS,
            "link-preview anon 401; SSRF suite (loopback/private/redirect-to-private/metadata) denied; rate limited",
            critical = true),
        case("GIF-27c", CloudFeature.GIF, HarnessActor.OWNER_A,
            "GIF search off in demo, queries disclosed as third-party flow, no identifiers sent",
            ExpectedOutcome.MATCHES_CONTRACT),
        case("SOCIAL-21", CloudFeature.SOCIAL, HarnessActor.STRANGER_C2,
            "Profile exposes public fields only; blocked sees nothing; lookup minimal + rate-limited",
            critical = true),
        case("SOCIAL-22", CloudFeature.SOCIAL, HarnessActor.PARTICIPANT_B,
            "Friend lifecycle: self-accept impossible, identity immutable, block total",
            critical = true),
        // Chat + realtime (CHAT/RT-23…27)
        case("CHAT-23", CloudFeature.SOCIAL, HarnessActor.STRANGER_C2,
            "DM/group admin-member matrix; removed member loses read/realtime/attachment",
            critical = true),
        case("CHAT-24", CloudFeature.SOCIAL, HarnessActor.PARTICIPANT_B,
            "Offline queue dedupe, or duplicate risk explicitly ruled and copy says so",
            ExpectedOutcome.MATCHES_CONTRACT),
        case("CHAT-25", CloudFeature.SOCIAL, HarnessActor.STRANGER_C2,
            "Attachments member-only; unsend verified absent; oversize/MIME rejected server-side",
            critical = true),
        case("RT-26", CloudFeature.REALTIME, HarnessActor.STRANGER_C2,
            "Stranger cannot join thread/presence/typing/room or receive others' changes",
            critical = true),
        case("RT-27", CloudFeature.REALTIME, HarnessActor.PARTICIPANT_B,
            "Reconnect has no dup/gap; DELETE leaks no content; presence respects privacy",
            ExpectedOutcome.MATCHES_CONTRACT),
        // Rooms + competition (ROOM/COMP-28…30)
        case("ROOM-28", CloudFeature.ROOMS, HarnessActor.STRANGER_C2,
            "Join-by-code wrong/expired fails; p_user_id spoof denied; stranger blind",
            critical = true),
        case("ROOM-29", CloudFeature.ROOMS, HarnessActor.PARTICIPANT_B,
            "Live-room answer lock/late/duplicate; non-host cannot forge question broadcast"),
        case("COMP-30", CloudFeature.COMPETITION, HarnessActor.PARTICIPANT_B,
            "Duel/league/streak immutability; forgery labelled casual or server-verified",
            ExpectedOutcome.MATCHES_CONTRACT),
        case("COMP-30b", CloudFeature.PUBLISHED_DECKS, HarnessActor.STRANGER_C2,
            "Published deck publish/unpublish/remix/report/takedown honoured"),
        // Push + deletion (PUSH/DEL-31…33)
        case("PUSH-31", CloudFeature.PUSH, HarnessActor.OWNER_A_SECOND_DEVICE,
            "Push rotation/unbind on sign-out and switch; wrong-account tap reveals nothing"),
        case("PUSH-32", CloudFeature.PUSH, HarnessActor.ANONYMOUS,
            "Forged/replayed webhook sends nothing, or exactly once"),
        case("DEL-33", CloudFeature.ACCOUNT, HarnessActor.OWNER_A,
            "Delete account with data in every feature: access dead, storage gone, RPC-missing never fakes success",
            ExpectedOutcome.MATCHES_CONTRACT, critical = true),
        // Moderation operations (MOD-01…08, drill — audit §7.5)
        case("MOD-01", CloudFeature.SOCIAL, HarnessActor.PARTICIPANT_B,
            "Report lands in actionable queue; reporter identity hidden from reported user",
            ExpectedOutcome.MATCHES_CONTRACT, critical = true),
        case("MOD-02", CloudFeature.SOCIAL, HarnessActor.OWNER_A,
            "Named owner + backup notified via route leaking no content in preview",
            ExpectedOutcome.MATCHES_CONTRACT),
        case("MOD-03", CloudFeature.SOCIAL, HarnessActor.PARTICIPANT_B,
            "Action taken (dismiss/warn/remove/restrict/suspend/delete) with reporter feedback",
            ExpectedOutcome.MATCHES_CONTRACT),
        case("MOD-04", CloudFeature.SOCIAL, HarnessActor.OWNER_A,
            "Appeal path exercised end-to-end", ExpectedOutcome.MATCHES_CONTRACT),
        case("MOD-05", CloudFeature.SOCIAL, HarnessActor.STRANGER_C2,
            "False-report / brigading case handled without exposing reporter",
            ExpectedOutcome.MATCHES_CONTRACT),
        case("MOD-06", CloudFeature.SOCIAL, HarnessActor.OWNER_A,
            "Retention clock + audit record checked against policy",
            ExpectedOutcome.MATCHES_CONTRACT),
        case("MOD-07", CloudFeature.SOCIAL, HarnessActor.OWNER_A,
            "Escalation tabletop: minors/grooming/threats/self-harm procedure legally reviewed",
            ExpectedOutcome.MATCHES_CONTRACT, critical = true),
        case("MOD-08", CloudFeature.SOCIAL, HarnessActor.OWNER_A,
            "Time-to-first-action measured incl. 1am/weekend scenario; unstaffed = no public social",
            ExpectedOutcome.MATCHES_CONTRACT, critical = true),
        // Android-local (AND-01…10)
        case("AND-01", CloudFeature.SYNC, HarnessActor.OWNER_A,
            "Demo monitored run records zero network requests", critical = true),
        case("AND-02", CloudFeature.ACCOUNT, HarnessActor.OWNER_A,
            "Backup restore: library yes, session no", critical = true),
        case("AND-03", CloudFeature.ACCOUNT, HarnessActor.STRANGER_C2,
            "Hostile intents to exported components rejected"),
        case("AND-04", CloudFeature.SOCIAL, HarnessActor.OWNER_A,
            "FileProvider paths narrow if added; no broad grants"),
        case("AND-05", CloudFeature.ACCOUNT, HarnessActor.OWNER_A,
            "Release manifest hardening assertions (no cleartext, exported explicit)"),
        case("AND-06", CloudFeature.ACCOUNT, HarnessActor.OWNER_A,
            "Permission-denial paths degrade without crash or fake success"),
        case("AND-07", CloudFeature.ACCOUNT, HarnessActor.OWNER_A,
            "Token ciphertext + Keystore invalidation leads to clean re-auth",
            ExpectedOutcome.MATCHES_CONTRACT, critical = true),
        case("AND-08", CloudFeature.SYNC, HarnessActor.OWNER_A,
            "Account switch mid-sync discards stale completions", critical = true),
        case("AND-09", CloudFeature.ACCOUNT, HarnessActor.OWNER_A,
            "Recents/screenshot privacy on auth/deletion surfaces"),
        case("AND-10", CloudFeature.ACCOUNT, HarnessActor.STRANGER_C2,
            "TLS/cleartext/redirect defences hold for token-bearing requests"),
    )
}
