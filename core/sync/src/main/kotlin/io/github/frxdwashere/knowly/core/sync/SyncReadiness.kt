package io.github.frxdwashere.knowly.core.sync

import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.CloudFeature
import io.github.frxdwashere.knowly.core.identity.DenyReason
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.NetworkPolicy
import io.github.frxdwashere.knowly.core.identity.ProfileKind

/**
 * Sync enablement readiness: a pure, read-only evaluation of every
 * layer that must agree before sync may run. Evaluating readiness
 * enables nothing, mutates no gate, and makes no network request —
 * it exists so diagnostics/UI can say exactly which layer blocks
 * sync (and what the next proof step is) instead of a vague
 * "sync unavailable".
 *
 * [ready] is true only when [NetworkPolicy] would allow a sync call
 * right now: valid public config + SYNC flag on + recorded
 * authorization-harness evidence + account profile + live session.
 * Until the harness evidence exists, [nextStep] stays
 * "run_authorization_harness_sync" no matter how healthy login is:
 * a proven login is not sync proof.
 */
enum class SyncBlocker {
    DEMO_PROFILE,
    LOCAL_PROFILE,
    SIGNED_OUT,
    FEATURE_DISABLED,
    MISSING_EVIDENCE,
    MISSING_CONFIG,
    INVALID_CONFIG,
}

data class SyncReadiness(
    val configPresent: Boolean,
    val configValid: Boolean,
    val featureEnabled: Boolean,
    val evidenceRecorded: Boolean,
    val signedIn: Boolean,
    val blockers: List<SyncBlocker>,
    /** Stable code for the next proof/enablement step. */
    val nextStep: String,
) {
    val ready: Boolean get() = blockers.isEmpty()

    /** Safe to log/share: booleans and blocker codes only. */
    fun summaryLine(): String =
        "syncReady=$ready configPresent=$configPresent configValid=$configValid " +
            "featureEnabled=$featureEnabled evidenceRecorded=$evidenceRecorded " +
            "signedIn=$signedIn blockers=$blockers nextStep=$nextStep"

    companion object {
        fun evaluate(
            config: CloudConfig?,
            gates: FeatureGates,
            profile: ProfileKind,
            signedIn: Boolean,
        ): SyncReadiness {
            val decision = NetworkPolicy.decide(
                profile = profile,
                signedIn = signedIn,
                feature = CloudFeature.SYNC,
                gates = gates,
                config = config,
            )
            val blockers = decision.reasons.map { reason ->
                when (reason) {
                    DenyReason.DEMO_PROFILE -> SyncBlocker.DEMO_PROFILE
                    DenyReason.LOCAL_ONLY_PROFILE -> SyncBlocker.LOCAL_PROFILE
                    DenyReason.SIGNED_OUT -> SyncBlocker.SIGNED_OUT
                    DenyReason.FEATURE_DISABLED -> SyncBlocker.FEATURE_DISABLED
                    DenyReason.MISSING_EVIDENCE -> SyncBlocker.MISSING_EVIDENCE
                    DenyReason.MISSING_CONFIG -> SyncBlocker.MISSING_CONFIG
                    DenyReason.INVALID_CONFIG -> SyncBlocker.INVALID_CONFIG
                }
            }
            val nextStep = when {
                blockers.isEmpty() -> "ready"
                SyncBlocker.MISSING_CONFIG in blockers ||
                    SyncBlocker.INVALID_CONFIG in blockers ->
                    "compile_valid_public_config"
                SyncBlocker.MISSING_EVIDENCE in blockers ->
                    "run_authorization_harness_sync"
                SyncBlocker.FEATURE_DISABLED in blockers ->
                    "enable_sync_flag_in_build_with_evidence"
                SyncBlocker.DEMO_PROFILE in blockers ||
                    SyncBlocker.LOCAL_PROFILE in blockers ->
                    "switch_to_account_profile"
                SyncBlocker.SIGNED_OUT in blockers -> "sign_in"
                else -> "ready"
            }
            return SyncReadiness(
                configPresent = config != null,
                configValid = config?.isValid == true,
                featureEnabled = CloudFeature.SYNC in gates.enabled,
                evidenceRecorded =
                    gates.evidence[CloudFeature.SYNC]?.feature == CloudFeature.SYNC,
                signedIn = signedIn,
                blockers = blockers,
                nextStep = nextStep,
            )
        }
    }
}
