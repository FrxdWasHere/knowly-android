package io.github.frxdwashere.knowly.core.identity

import java.net.URI
import java.util.Base64

/**
 * Cloud feature policy. Owner ruling 2026-12-27 ("Remove gates"):
 * sync/social/realtime/rooms/competition/share are LIVE against the
 * real Supabase backend in production wiring ([FeatureGates.live]);
 * they are no longer held behind dashboard/moderation/schema or
 * authorization-harness evidence. What remains is not a gate but
 * authentication and safety invariants: a valid public client config,
 * an account (non-demo, non-local) profile, and — for everything
 * except the sign-in flow itself — a live session. Demo/local/
 * signed-out still make zero requests, and server RLS errors are
 * surfaced in UI, never masked with fake data.
 *
 * [FeatureGates.closed] remains the default for tests/previews and
 * for builds with no valid public config compiled in.
 */

/** Cloud surfaces, all live in production wiring (2026-12-27). */
enum class CloudFeature {
    ACCOUNT,
    SYNC,
    SHARE_READ,
    SHARE_WRITE,
    SOCIAL,
    REALTIME,
    ROOMS,
    COMPETITION,
    PUBLISHED_DECKS,
    LINK_PREVIEW,
    GIF,
    PUSH,
}

/**
 * Which library the user is looking at. DEMO and LOCAL can never hold a
 * session or reach the network — demo isolation is a type-level fact,
 * not a UI flag (audit §4 delta).
 */
enum class ProfileKind { DEMO, LOCAL, ACCOUNT }

/**
 * Recorded proof that the stranger-shaped authorization harness passed
 * for [feature] against a named environment (audit §7.4). Presence of
 * this record in a build is a deliberate, reviewed act; it is never
 * created from server responses or user input.
 */
data class GateEvidence(
    val feature: CloudFeature,
    val harnessRunId: String,
    val environment: String,
    val passedAtEpochMs: Long,
) {
    init {
        require(harnessRunId.isNotBlank()) { "harnessRunId must name the evidence pack" }
        require(environment.isNotBlank()) { "environment must be named (staging/prod)" }
        require(passedAtEpochMs > 0) { "passedAtEpochMs must be a real timestamp" }
    }
}

/**
 * Public client configuration only: project URL + publishable/anon key.
 * These ship in every client and are safe to embed; authorization is
 * the server's job (RLS). A service-role/secret key is rejected here so
 * it can never be wired in by mistake — if one ever appears in a build,
 * the fix is rotation, not deletion (audit §5.3).
 */
data class CloudConfig(
    val projectUrl: String,
    val publishableKey: String,
) {
    /** Human-safe validation problems; empty means usable. Never echoes the key. */
    fun problems(): List<String> {
        val problems = mutableListOf<String>()
        val uri = runCatching { URI(projectUrl) }.getOrNull()
        when {
            uri == null -> problems += "project URL is not a valid URI"
            uri.scheme != "https" -> problems += "project URL must be https"
            uri.host.isNullOrBlank() -> problems += "project URL must have a host"
            uri.userInfo != null -> problems += "project URL must not embed credentials"
            uri.query != null || uri.fragment != null ->
                problems += "project URL must not carry a query or fragment"
            !uri.path.isNullOrEmpty() && uri.path != "/" ->
                // Endpoints are appended to this base; a path (e.g. a
                // pasted /auth/v1) would silently break every call.
                problems += "project URL must be the project origin, no path"
        }
        val key = publishableKey.trim()
        when {
            key.isEmpty() -> problems += "publishable key is missing"
            key.any { it.isWhitespace() } ->
                problems += "publishable key must not contain whitespace"
            key.startsWith("sb_secret_") ->
                problems += "secret keys must never ship in the app"
            key.startsWith("sb_publishable_") -> Unit
            isJwtWithRole(key, "service_role") ->
                problems += "service-role keys must never ship in the app"
            isJwtWithRole(key, "anon") || isJwtWithRole(key, "authenticated") -> Unit
            else -> problems += "key is not a recognised publishable/anon key"
        }
        return problems
    }

    val isValid: Boolean get() = problems().isEmpty()

    override fun toString(): String =
        "CloudConfig(projectUrl=$projectUrl, publishableKey=<redacted>)"

    companion object {
        /**
         * Build-time entry point (BuildConfig fields fed from
         * gradle properties / environment / CI variables). Fail
         * closed: a missing, blank, half, or invalid pair — including
         * a secret/service-role key wired in by mistake — yields null,
         * and null config means no live transport is constructable
         * and the app boots local-only. Values are trimmed; nothing
         * here logs or echoes either value.
         */
        fun fromPublicClientValues(
            projectUrl: String?,
            publishableKey: String?,
        ): CloudConfig? {
            val url = projectUrl?.trim().orEmpty()
            val key = publishableKey?.trim().orEmpty()
            if (url.isEmpty() || key.isEmpty()) return null
            return CloudConfig(url, key).takeIf { it.isValid }
        }
    }

    private fun isJwtWithRole(key: String, role: String): Boolean {
        val parts = key.split('.')
        if (parts.size != 3) return false
        // JWT segments are unpadded base64url; restore padding so a
        // legacy anon/service-role JWT is recognised at any length.
        val segment = parts[1]
        val padded = segment + "=".repeat((4 - segment.length % 4) % 4)
        val payload = runCatching {
            String(Base64.getUrlDecoder().decode(padded), Charsets.UTF_8)
        }.getOrNull() ?: return false
        // Whitespace-tolerant role claim match; this is a tripwire
        // against wiring a privileged key, not JWT verification.
        return Regex(""""role"\s*:\s*"$role"""").containsMatchIn(payload)
    }
}

/** Per-feature flags + evidence. [closed] is the only default. */
data class FeatureGates(
    val enabled: Set<CloudFeature> = emptySet(),
    val evidence: Map<CloudFeature, GateEvidence> = emptyMap(),
) {
    fun isOpen(feature: CloudFeature): Boolean =
        feature in enabled && evidence[feature]?.feature == feature

    companion object {
        /** Every live path off. Tests/previews/unconfigured builds. */
        fun closed(): FeatureGates = FeatureGates()

        /**
         * Production live posture (owner ruling 2026-12-27): every
         * cloud feature enabled. The evidence record names the ruling
         * honestly — it is NOT authorization-harness proof, and live
         * behaviour is proven only by live tests/probes, not by this
         * flag. Callers must still require valid config + account
         * profile + session via [NetworkPolicy].
         */
        fun live(): FeatureGates = FeatureGates(
            enabled = CloudFeature.entries.toSet(),
            evidence = CloudFeature.entries.associateWith { feature ->
                GateEvidence(
                    feature = feature,
                    harnessRunId = "owner-ruling-remove-gates-2026-12-27" +
                        " (live enablement; not an authorization harness)",
                    environment = "supabase-prod",
                    passedAtEpochMs = 1_798_329_600_000, // 2026-12-27 UTC
                )
            },
        )
    }
}

enum class DenyReason {
    DEMO_PROFILE,
    LOCAL_ONLY_PROFILE,
    SIGNED_OUT,
    FEATURE_DISABLED,
    MISSING_EVIDENCE,
    MISSING_CONFIG,
    INVALID_CONFIG,
}

data class NetworkDecision(
    val allowed: Boolean,
    val reasons: List<DenyReason> = emptyList(),
) {
    companion object {
        val Allowed = NetworkDecision(allowed = true)
        fun denied(vararg reasons: DenyReason) =
            NetworkDecision(allowed = false, reasons = reasons.toList())
    }
}

/** Thrown before any transport call when a gate is closed. */
class GateClosedException(
    val feature: CloudFeature,
    val reasons: List<DenyReason>,
) : Exception("Cloud feature $feature is gated off: $reasons")

object NetworkPolicy {
    /**
     * The single decision every repository and transport factory makes.
     * [requiresSession] is false only for the account sign-in/sign-up/
     * reset flow itself; demo/local profiles are denied even there, so
     * a demo can never even attempt authentication.
     */
    fun decide(
        profile: ProfileKind,
        signedIn: Boolean,
        feature: CloudFeature,
        gates: FeatureGates,
        config: CloudConfig?,
        requiresSession: Boolean = true,
    ): NetworkDecision {
        val reasons = mutableListOf<DenyReason>()
        when (profile) {
            ProfileKind.DEMO -> reasons += DenyReason.DEMO_PROFILE
            ProfileKind.LOCAL -> reasons += DenyReason.LOCAL_ONLY_PROFILE
            ProfileKind.ACCOUNT -> Unit
        }
        if (requiresSession && !signedIn) reasons += DenyReason.SIGNED_OUT
        if (feature !in gates.enabled) reasons += DenyReason.FEATURE_DISABLED
        if (gates.evidence[feature]?.feature != feature) {
            reasons += DenyReason.MISSING_EVIDENCE
        }
        when {
            config == null -> reasons += DenyReason.MISSING_CONFIG
            !config.isValid -> reasons += DenyReason.INVALID_CONFIG
        }
        return if (reasons.isEmpty()) {
            NetworkDecision.Allowed
        } else {
            NetworkDecision(allowed = false, reasons = reasons)
        }
    }

    /** Construction-time check for live transports (no profile/session yet). */
    fun requireConstructable(
        feature: CloudFeature,
        gates: FeatureGates,
        config: CloudConfig?,
    ) {
        val decision = decide(
            profile = ProfileKind.ACCOUNT,
            signedIn = true,
            feature = feature,
            gates = gates,
            config = config,
        )
        if (!decision.allowed) throw GateClosedException(feature, decision.reasons)
    }
}
