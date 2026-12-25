package io.github.frxdwashere.knowly.core.sync

import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.CloudFeature
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.GateEvidence
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncReadinessTest {

    private val config = CloudConfig(
        projectUrl = "https://example.supabase.co",
        publishableKey = "sb_publishable_testkey",
    )

    private fun openSyncGates() = FeatureGates(
        enabled = setOf(CloudFeature.SYNC),
        evidence = mapOf(
            CloudFeature.SYNC to GateEvidence(
                feature = CloudFeature.SYNC,
                harnessRunId = "test-run",
                environment = "staging",
                passedAtEpochMs = 1_700_000_000_000L,
            ),
        ),
    )

    @Test
    fun `login-ready build is still not sync-ready without harness evidence`() {
        // The current shipped shape: valid config, signed in, but
        // SYNC flag off and no harness evidence recorded.
        val readiness = SyncReadiness.evaluate(
            config = config,
            gates = FeatureGates(
                enabled = setOf(CloudFeature.ACCOUNT),
                evidence = emptyMap(),
            ),
            profile = ProfileKind.ACCOUNT,
            signedIn = true,
        )
        assertFalse(readiness.ready)
        assertTrue(readiness.configPresent)
        assertTrue(readiness.configValid)
        assertFalse(readiness.featureEnabled)
        assertFalse(readiness.evidenceRecorded)
        assertTrue(SyncBlocker.FEATURE_DISABLED in readiness.blockers)
        assertTrue(SyncBlocker.MISSING_EVIDENCE in readiness.blockers)
        assertEquals("run_authorization_harness_sync", readiness.nextStep)
    }

    @Test
    fun `ready only when every layer agrees`() {
        val readiness = SyncReadiness.evaluate(
            config = config,
            gates = openSyncGates(),
            profile = ProfileKind.ACCOUNT,
            signedIn = true,
        )
        assertTrue(readiness.ready)
        assertTrue(readiness.blockers.isEmpty())
        assertEquals("ready", readiness.nextStep)
    }

    @Test
    fun `each closed layer is named as a blocker`() {
        val noConfig = SyncReadiness.evaluate(
            config = null,
            gates = openSyncGates(),
            profile = ProfileKind.ACCOUNT,
            signedIn = true,
        )
        assertEquals(listOf(SyncBlocker.MISSING_CONFIG), noConfig.blockers)
        assertEquals("compile_valid_public_config", noConfig.nextStep)
        assertFalse(noConfig.configPresent)

        val signedOut = SyncReadiness.evaluate(
            config = config,
            gates = openSyncGates(),
            profile = ProfileKind.ACCOUNT,
            signedIn = false,
        )
        assertEquals(listOf(SyncBlocker.SIGNED_OUT), signedOut.blockers)
        assertEquals("sign_in", signedOut.nextStep)

        val demo = SyncReadiness.evaluate(
            config = config,
            gates = openSyncGates(),
            profile = ProfileKind.DEMO,
            signedIn = true,
        )
        assertEquals(listOf(SyncBlocker.DEMO_PROFILE), demo.blockers)
        assertEquals("switch_to_account_profile", demo.nextStep)

        val evidenceButFlagOff = SyncReadiness.evaluate(
            config = config,
            gates = openSyncGates().copy(enabled = emptySet()),
            profile = ProfileKind.ACCOUNT,
            signedIn = true,
        )
        assertEquals(
            listOf(SyncBlocker.FEATURE_DISABLED), evidenceButFlagOff.blockers,
        )
        assertEquals(
            "enable_sync_flag_in_build_with_evidence",
            evidenceButFlagOff.nextStep,
        )
    }

    @Test
    fun `summary line carries booleans and codes only`() {
        val summary = SyncReadiness.evaluate(
            config = config,
            gates = FeatureGates.closed(),
            profile = ProfileKind.LOCAL,
            signedIn = false,
        ).summaryLine()
        assertFalse(summary.contains("sb_publishable_testkey"))
        assertFalse(summary.contains("supabase.co"))
        assertTrue(summary.contains("syncReady=false"))
        assertTrue(summary.contains("nextStep=run_authorization_harness_sync"))
    }
}
