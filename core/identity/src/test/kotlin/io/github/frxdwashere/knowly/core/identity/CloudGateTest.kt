package io.github.frxdwashere.knowly.core.identity

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CloudGateTest {

    private val config = CloudConfig(
        projectUrl = "https://example.supabase.co",
        publishableKey = "sb_publishable_testkey",
    )

    private fun evidence(feature: CloudFeature) = GateEvidence(
        feature = feature,
        harnessRunId = "harness-2026-12-20",
        environment = "staging",
        passedAtEpochMs = 1_700_000_000_000,
    )

    private fun openGates(feature: CloudFeature) = FeatureGates(
        enabled = setOf(feature),
        evidence = mapOf(feature to evidence(feature)),
    )

    @Test
    fun `closed gates deny everything`() {
        val decision = NetworkPolicy.decide(
            ProfileKind.ACCOUNT, signedIn = true, CloudFeature.SYNC,
            FeatureGates.closed(), config,
        )
        assertFalse(decision.allowed)
        assertTrue(DenyReason.FEATURE_DISABLED in decision.reasons)
        assertTrue(DenyReason.MISSING_EVIDENCE in decision.reasons)
    }

    @Test
    fun `live gates open every feature for signed-in account only`() {
        // Owner ruling 2026-12-27 ("Remove gates").
        val gates = FeatureGates.live()
        for (feature in CloudFeature.entries) {
            assertTrue("$feature live", gates.isOpen(feature))
            assertTrue(
                NetworkPolicy.decide(
                    ProfileKind.ACCOUNT, signedIn = true, feature,
                    gates, config,
                ).allowed,
            )
            // Demo/local/signed-out/unconfigured still deny: those are
            // auth invariants, not feature gates.
            assertFalse(
                NetworkPolicy.decide(
                    ProfileKind.DEMO, signedIn = true, feature,
                    gates, config,
                ).allowed,
            )
            assertFalse(
                NetworkPolicy.decide(
                    ProfileKind.ACCOUNT, signedIn = false, feature,
                    gates, config,
                ).allowed,
            )
            assertFalse(
                NetworkPolicy.decide(
                    ProfileKind.ACCOUNT, signedIn = true, feature,
                    gates, null,
                ).allowed,
            )
        }
        // Evidence names the ruling, never claims harness proof.
        assertTrue(
            gates.evidence.values.all {
                it.harnessRunId.contains("owner-ruling-remove-gates")
            },
        )
    }

    @Test
    fun `flag without evidence still denies`() {
        val gates = FeatureGates(enabled = setOf(CloudFeature.SYNC))
        val decision = NetworkPolicy.decide(
            ProfileKind.ACCOUNT, signedIn = true, CloudFeature.SYNC, gates, config,
        )
        assertFalse(decision.allowed)
        assertEquals(listOf(DenyReason.MISSING_EVIDENCE), decision.reasons)
    }

    @Test
    fun `demo and local profiles deny even with open gate`() {
        val gates = openGates(CloudFeature.SOCIAL)
        for (profile in listOf(ProfileKind.DEMO, ProfileKind.LOCAL)) {
            val decision = NetworkPolicy.decide(
                profile, signedIn = true, CloudFeature.SOCIAL, gates, config,
            )
            assertFalse("$profile must be denied", decision.allowed)
        }
    }

    @Test
    fun `signed out denies session features but not sign-in flow`() {
        val gates = openGates(CloudFeature.ACCOUNT)
        assertFalse(
            NetworkPolicy.decide(
                ProfileKind.ACCOUNT, signedIn = false, CloudFeature.ACCOUNT, gates, config,
            ).allowed,
        )
        assertTrue(
            NetworkPolicy.decide(
                ProfileKind.ACCOUNT, signedIn = false, CloudFeature.ACCOUNT,
                gates, config, requiresSession = false,
            ).allowed,
        )
    }

    @Test
    fun `fully open gate allows`() {
        val decision = NetworkPolicy.decide(
            ProfileKind.ACCOUNT, signedIn = true, CloudFeature.SYNC,
            openGates(CloudFeature.SYNC), config,
        )
        assertTrue(decision.allowed)
    }

    @Test
    fun `missing or half config boots local-only`() {
        val gates = openGates(CloudFeature.SYNC)
        val missing = NetworkPolicy.decide(
            ProfileKind.ACCOUNT, true, CloudFeature.SYNC, gates, null,
        )
        assertTrue(DenyReason.MISSING_CONFIG in missing.reasons)
        val half = NetworkPolicy.decide(
            ProfileKind.ACCOUNT, true, CloudFeature.SYNC, gates,
            CloudConfig("https://example.supabase.co", ""),
        )
        assertTrue(DenyReason.INVALID_CONFIG in half.reasons)
    }

    @Test
    fun `service role and secret keys are rejected`() {
        fun jwt(role: String): String {
            val encoder = Base64.getUrlEncoder().withoutPadding()
            val header = encoder.encodeToString("""{"alg":"HS256"}""".toByteArray())
            val payload = encoder.encodeToString("""{"role":"$role"}""".toByteArray())
            return "$header.$payload.signature"
        }
        assertFalse(
            CloudConfig("https://example.supabase.co", jwt("service_role")).isValid,
        )
        assertFalse(
            CloudConfig("https://example.supabase.co", "sb_secret_abc").isValid,
        )
        assertTrue(CloudConfig("https://example.supabase.co", jwt("anon")).isValid)
        assertTrue(config.isValid)
    }

    @Test
    fun `cleartext and credential-bearing urls are rejected`() {
        assertFalse(
            CloudConfig("http://example.supabase.co", "sb_publishable_x").isValid,
        )
        assertFalse(
            CloudConfig("https://user:pass@example.supabase.co", "sb_publishable_x").isValid,
        )
    }

    @Test
    fun `supabase transport is unconstructable while gate closed`() {
        assertNull(SupabaseAuthTransport.createOrNull(config, FeatureGates.closed()))
        assertNull(SupabaseAuthTransport.createOrNull(null, openGates(CloudFeature.ACCOUNT)))
        try {
            SupabaseAuthTransport(config, FeatureGates.closed())
            fail("construction must throw while gate is closed")
        } catch (expected: GateClosedException) {
            assertEquals(CloudFeature.ACCOUNT, expected.feature)
        }
    }

    @Test
    fun `config toString never echoes the key`() {
        assertFalse(config.toString().contains("sb_publishable_testkey"))
    }
}
